package com.nailinai.ragent.chat.service.impl;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 会话级执行串行化守卫。
 *
 * <p>同一会话的并发消息会互相污染上下文：历史读取不一致、消息落库顺序错乱、
 * Agent 运行记录互相覆盖。因此需要保证同一 {@code sessionId} 的消息严格串行执行。</p>
 *
 * <p><b>两种模式：</b></p>
 * <ul>
 *   <li>{@code app.lock.mode=local}（默认）：JVM 内 {@link ReentrantLock} + LRU，单机足够；</li>
 *   <li>{@code app.lock.mode=redis}：Redis {@code SET key token NX PX lease}，释放用 Lua
 *       compare-and-delete，保证多实例下同一会话只有一个执行者。Redis 故障时回退本地锁
 *       并打 WARN（可用性优先；串行化在故障窗口内退化为单实例保证）。</li>
 * </ul>
 *
 * <p><b>锁的有界性：</b>本地模式用 access-order LRU 限制 sessionId 数量，防止伪造
 * sessionId 撑爆内存。Redis 模式通过 TTL 自动过期。</p>
 */
@Component
public class SessionExecutionGuard {

    private static final Logger log = LoggerFactory.getLogger(SessionExecutionGuard.class);

    private static final int MAX_LOCKS = 4096;
    private static final int MAX_RELEASE_RETRIES = 3;
    private static final String KEY_PREFIX = "ragent:lock:session:";

    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    /** 续租：仍是自己的锁才延长 TTL，避免把已被他人重新获取的锁续命。 */
    private static final DefaultRedisScript<Long> RENEW_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('pexpire', KEYS[1], ARGV[2]) else return 0 end",
            Long.class);

    private final Object lockGate = new Object();
    /** access-order LRU；淘汰逻辑显式实现，绝不淘汰仍在持有的锁（见 evictOneUnlockedLock）。 */
    private final Map<String, ReentrantLock> locks = new LinkedHashMap<>(64, 0.75f, true);

    /** 本地模式 release 需要知道持有者 token；Redis 模式同一 JVM 内也用它做 compare-delete */
    private final Map<String, String> heldTokens = new ConcurrentHashMap<>();

    /** sessionId -> 续租任务；释放时先取消，避免把已结束的锁继续续命。 */
    private final Map<String, ScheduledFuture<?>> renewals = new ConcurrentHashMap<>();

    private volatile ScheduledExecutorService renewalScheduler;

    private StringRedisTemplate redisTemplate;
    private MeterRegistry meterRegistry;
    private String mode = "local";
    private long leaseSeconds = 900;
    private String instanceId = "local";

    @Autowired(required = false)
    public void setStringRedisTemplate(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Autowired(required = false)
    public void setMeterRegistry(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Value("${app.lock.mode:local}")
    public void setMode(String mode) {
        this.mode = mode == null ? "local" : mode.trim().toLowerCase();
    }

    @Value("${app.lock.lease-seconds:900}")
    public void setLeaseSeconds(long leaseSeconds) {
        this.leaseSeconds = Math.max(30, leaseSeconds);
    }

    @Value("${app.instance.id:local}")
    public void setInstanceId(String instanceId) {
        this.instanceId = instanceId == null ? "local" : instanceId;
    }

    /**
     * 尝试获取指定会话的执行锁（非阻塞）。
     *
     * @return true 表示获取成功（该会话当前无其他消息在处理）；false 表示已被占用
     */
    public boolean tryAcquire(String sessionId) {
        if (useRedis()) {
            try {
                String token = instanceId + ":" + UUID.randomUUID();
                Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                        KEY_PREFIX + sessionId, token, Duration.ofSeconds(leaseSeconds));
                if (Boolean.TRUE.equals(acquired)) {
                    heldTokens.put(sessionId, token);
                    scheduleRenewal(sessionId, token);
                    return true;
                }
                countContention();
                return false;
            } catch (RuntimeException ex) {
                // Redis 故障回退本地：串行化在故障窗口内退化为单实例保证，不阻断聊天
                countRedisFallback();
                log.warn("Redis session lock failed, falling back to local lock: {}", ex.getMessage());
            }
        }
        synchronized (lockGate) {
            ReentrantLock lock = locks.get(sessionId);
            if (lock == null) {
                if (locks.size() >= MAX_LOCKS) {
                    evictOneUnlockedLock();
                }
                lock = new ReentrantLock();
                locks.put(sessionId, lock);
            }
            boolean acquired = lock.tryLock();
            if (!acquired) {
                countContention();
            }
            return acquired;
        }
    }

    /**
     * 释放指定会话的执行锁。仅允许持有者释放，避免误释放其他线程的锁。
     */
    public void release(String sessionId) {
        if (useRedis()) {
            // 先停续租，避免释放后又被续命
            cancelRenewal(sessionId);
            String token = heldTokens.get(sessionId);
            if (token != null) {
                try {
                    redisTemplate.execute(RELEASE_SCRIPT, List.of(KEY_PREFIX + sessionId), token);
                    // 只有 Lua 确认删除后才丢弃 token：若先 remove 再执行，
                    // 一次瞬时 Redis 故障会让 key 残留到 TTL，整个会话被误锁十几分钟。
                    heldTokens.remove(sessionId, token);
                    return;
                } catch (RuntimeException ex) {
                    if (meterRegistry != null) {
                        meterRegistry.counter("ragent.lock.redis_unlock_failure").increment();
                    }
                    log.warn("Redis session unlock failed; retaining token for retry: {}", ex.getMessage());
                    scheduleReleaseRetry(sessionId, token, 1);
                }
            }
        }
        ReentrantLock lock;
        synchronized (lockGate) {
            lock = locks.get(sessionId);
        }
        if (lock != null && lock.isHeldByCurrentThread()) {
            lock.unlock();
        }
    }

    /** 有界重试释放：Redis 瞬时故障后仍能尽快清掉 key，而不是等到 TTL。 */
    private void scheduleReleaseRetry(String sessionId, String token, int attempt) {
        long delaySeconds = 1L << Math.min(attempt - 1, 4);
        scheduler().schedule(() -> {
            if (!token.equals(heldTokens.get(sessionId))) {
                return;
            }
            try {
                redisTemplate.execute(RELEASE_SCRIPT, List.of(KEY_PREFIX + sessionId), token);
                heldTokens.remove(sessionId, token);
            } catch (RuntimeException ex) {
                if (attempt < MAX_RELEASE_RETRIES) {
                    scheduleReleaseRetry(sessionId, token, attempt + 1);
                } else {
                    log.warn("Redis session unlock retries exhausted for session {}; key will expire by TTL",
                            sessionId);
                }
            }
        }, delaySeconds, TimeUnit.SECONDS);
    }

    private void scheduleRenewal(String sessionId, String token) {
        long intervalSeconds = Math.max(1, leaseSeconds / 3);
        ScheduledFuture<?> future = scheduler().scheduleWithFixedDelay(
                () -> renewLease(sessionId, token), intervalSeconds, intervalSeconds, TimeUnit.SECONDS);
        ScheduledFuture<?> previous = renewals.put(sessionId, future);
        if (previous != null) {
            previous.cancel(false);
        }
    }

    /** 包级可见便于单测直接验证续租语义。 */
    void renewLease(String sessionId, String token) {
        if (!token.equals(heldTokens.get(sessionId))) {
            cancelRenewal(sessionId);
            return;
        }
        try {
            Long renewed = redisTemplate.execute(RENEW_SCRIPT,
                    List.of(KEY_PREFIX + sessionId), token, String.valueOf(leaseSeconds));
            if (renewed == null || renewed == 0L) {
                log.warn("Session lock lease lost for session {}; stopping renewal", sessionId);
                cancelRenewal(sessionId);
                heldTokens.remove(sessionId, token);
            }
        } catch (RuntimeException ex) {
            // 瞬时故障不丢 token：下一 tick 继续尝试；长时间不可用由 TTL 兜底
            log.warn("Session lock renewal failed for session {}: {}", sessionId, ex.getMessage());
        }
    }

    private void cancelRenewal(String sessionId) {
        ScheduledFuture<?> future = renewals.remove(sessionId);
        if (future != null) {
            future.cancel(false);
        }
    }

    private ScheduledExecutorService scheduler() {
        ScheduledExecutorService current = renewalScheduler;
        if (current != null) {
            return current;
        }
        synchronized (lockGate) {
            if (renewalScheduler == null) {
                renewalScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "session-lock-renewal");
                    thread.setDaemon(true);
                    return thread;
                });
            }
            return renewalScheduler;
        }
    }

    @PreDestroy
    public void shutdown() {
        renewals.values().forEach(future -> future.cancel(false));
        renewals.clear();
        ScheduledExecutorService current = renewalScheduler;
        if (current != null) {
            current.shutdownNow();
        }
    }

    /**
     * 容量到上限时只淘汰「未被持有且无人排队」的锁。
     *
     * <p>旧实现用 removeEldestEntry 无差别淘汰，可能把另一个线程正在持有的锁移出表；
     * 该线程释放时找不到条目，而新请求会为同一 session 建一个新锁，导致同一会话并发执行。</p>
     */
    private void evictOneUnlockedLock() {
        var iterator = locks.entrySet().iterator();
        while (iterator.hasNext()) {
            ReentrantLock candidate = iterator.next().getValue();
            if (!candidate.isLocked() && candidate.getQueueLength() == 0) {
                iterator.remove();
                return;
            }
        }
        log.warn("Local session lock table reached {} entries and all are in use; allowing temporary growth",
                MAX_LOCKS);
    }

    private boolean useRedis() {
        return "redis".equals(mode) && redisTemplate != null;
    }

    private void countContention() {
        if (meterRegistry != null) {
            meterRegistry.counter("ragent.lock.contention").increment();
        }
    }

    private void countRedisFallback() {
        if (meterRegistry != null) {
            meterRegistry.counter("ragent.lock.redis_fallback").increment();
        }
    }
}