package com.nailinai.ragent.chat.service.impl;

import io.micrometer.core.instrument.MeterRegistry;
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
    private static final String KEY_PREFIX = "ragent:lock:session:";

    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    private final Object lockGate = new Object();
    private final Map<String, ReentrantLock> locks = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ReentrantLock> eldest) {
            return size() > MAX_LOCKS;
        }
    };

    /** 本地模式 release 需要知道持有者 token；Redis 模式同一 JVM 内也用它做 compare-delete */
    private final Map<String, String> heldTokens = new ConcurrentHashMap<>();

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
        ReentrantLock lock;
        synchronized (lockGate) {
            lock = locks.computeIfAbsent(sessionId, key -> new ReentrantLock());
        }
        boolean acquired = lock.tryLock();
        if (!acquired) {
            countContention();
        }
        return acquired;
    }

    /**
     * 释放指定会话的执行锁。仅允许持有者释放，避免误释放其他线程的锁。
     */
    public void release(String sessionId) {
        if (useRedis()) {
            String token = heldTokens.remove(sessionId);
            if (token != null) {
                try {
                    redisTemplate.execute(RELEASE_SCRIPT, List.of(KEY_PREFIX + sessionId), token);
                    return;
                } catch (RuntimeException ex) {
                    if (meterRegistry != null) {
                        meterRegistry.counter("ragent.lock.redis_unlock_failure").increment();
                    }
                    log.warn("Redis session unlock failed: {}", ex.getMessage());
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