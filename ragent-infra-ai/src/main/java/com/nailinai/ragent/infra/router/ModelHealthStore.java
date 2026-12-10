package com.nailinai.ragent.infra.router;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class ModelHealthStore {

    private static final Logger log = LoggerFactory.getLogger(ModelHealthStore.class);

    private static final int FAILURE_THRESHOLD = 2;
    private static final Duration DEFAULT_OPEN_DURATION = Duration.ofSeconds(30);

    private final Map<String, HealthState> states = new ConcurrentHashMap<>();
    private final Duration openDuration;

    public ModelHealthStore() {
        this(DEFAULT_OPEN_DURATION);
    }

    /** 测试用：可缩短熔断打开时长。 */
    ModelHealthStore(Duration openDuration) {
        this.openDuration = openDuration == null ? DEFAULT_OPEN_DURATION : openDuration;
    }

    /**
     * 熔断键：能力 + 供应商 + 模型。
     *
     * <p>集中在这里构造，避免路由器与管理端各拼一套字符串导致状态查不到
     * （键改名后管理端曾一直显示 CLOSED）。</p>
     */
    public static String chatKey(String provider, String model) {
        return "chat:" + provider + ":" + model;
    }

    public static String embeddingKey(String provider, String model) {
        return "embedding:" + provider + ":" + model;
    }

    public boolean allowCall(String provider) {
        HealthState state = states.computeIfAbsent(provider, k -> new HealthState());
        synchronized (state) {
            CircuitState current = state.state;
            if (current == CircuitState.CLOSED) {
                return true;
            }
            if (current == CircuitState.OPEN) {
                if (Instant.now().isAfter(state.openedAt.plus(openDuration))) {
                    state.state = CircuitState.HALF_OPEN;
                    // 本次调用就是唯一探测：直接把许可发给自己，其他并发请求 CAS 失败。
                    // 探测方必须保证在 finally 里 settle（success/failure/neutral），
                    // 否则许可会永久停留在 1。
                    state.probePermit.set(1);
                    log.info("Circuit breaker for provider {} moved to HALF_OPEN", provider);
                    return true;
                }
                return false;
            }
            // HALF_OPEN: allow single probe
            return state.probePermit.compareAndSet(0, 1);
        }
    }

    /**
     * 中性结果：调用既没证明供应商健康、也没证明故障（请求超长、消费端断连、
     * 上游无终态回调等）。只归还探测许可，不改变熔断状态。
     */
    public void markNeutral(String provider) {
        HealthState state = states.get(provider);
        if (state == null) {
            return;
        }
        synchronized (state) {
            if (state.state == CircuitState.HALF_OPEN) {
                state.probePermit.set(0);
            }
        }
    }

    public void markSuccess(String provider) {
        HealthState state = states.get(provider);
        if (state == null) {
            return;
        }
        synchronized (state) {
            state.failures.set(0);
            if (state.state != CircuitState.CLOSED) {
                state.state = CircuitState.CLOSED;
                // 探测成功恢复 CLOSED，归还探测许可供下次熔断周期使用
                state.probePermit.set(0);
                log.info("Circuit breaker for provider {} recovered to CLOSED", provider);
            }
        }
    }

    public void markFailure(String provider) {
        HealthState state = states.computeIfAbsent(provider, k -> new HealthState());
        synchronized (state) {
            int count = state.failures.incrementAndGet();
            if (state.state == CircuitState.HALF_OPEN) {
                state.state = CircuitState.OPEN;
                state.openedAt = Instant.now();
                log.warn("Circuit breaker for provider {} moved to OPEN (half-open probe failed)", provider);
                return;
            }
            if (count >= FAILURE_THRESHOLD && state.state == CircuitState.CLOSED) {
                state.state = CircuitState.OPEN;
                state.openedAt = Instant.now();
                log.warn("Circuit breaker for provider {} moved to OPEN (failures={})", provider, count);
            }
        }
    }

    public CircuitState getState(String provider) {
        HealthState state = states.get(provider);
        if (state == null) {
            return CircuitState.CLOSED;
        }
        synchronized (state) {
            return state.state;
        }
    }

    /** 当前 OPEN 的 provider 数量（低基数，供 Prometheus gauge 使用）。 */
    public int openCount() {
        return countState(CircuitState.OPEN);
    }

    /** 当前 HALF_OPEN 的 provider 数量。 */
    public int halfOpenCount() {
        return countState(CircuitState.HALF_OPEN);
    }

    private int countState(CircuitState target) {
        int count = 0;
        for (HealthState state : states.values()) {
            if (state.state == target) {
                count++;
            }
        }
        return count;
    }

    public enum CircuitState {
        CLOSED,
        OPEN,
        HALF_OPEN
    }

    private static class HealthState {
        final AtomicInteger failures = new AtomicInteger(0);
        // HALF_OPEN 状态下的单次探测许可：0=可用，1=已发放。
        // 在 allowCall 内 state 锁保护下 CAS 发放，探测成功/进入下一轮 HALF_OPEN 时重置。
        final AtomicInteger probePermit = new AtomicInteger(0);
        volatile CircuitState state = CircuitState.CLOSED;
        volatile Instant openedAt = Instant.EPOCH;
    }
}