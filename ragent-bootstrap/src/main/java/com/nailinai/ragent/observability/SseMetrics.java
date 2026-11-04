package com.nailinai.ragent.observability;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * SSE 流式链路指标：活跃连接数、首 token 延迟、发送失败与结束原因。
 */
@Component
public class SseMetrics {

    private final MeterRegistry registry;
    private final AtomicInteger active = new AtomicInteger();

    public SseMetrics(MeterRegistry registry) {
        this.registry = registry;
        Gauge.builder("ragent.sse.active", active, AtomicInteger::get)
                .description("Currently open SSE streams")
                .register(registry);
    }

    public void streamOpened() {
        active.incrementAndGet();
    }

    public void streamClosed(String result) {
        active.decrementAndGet();
        registry.counter("ragent.sse.streams.total", "result", result).increment();
    }

    /** 从 sink 创建到首个正文/思考事件写出。 */
    public void firstToken(long startedNanos) {
        io.micrometer.core.instrument.Timer.builder("ragent.sse.ttfb")
                .publishPercentileHistogram()
                .register(registry)
                .record(System.nanoTime() - startedNanos, TimeUnit.NANOSECONDS);
    }

    public void sendFailure(String event) {
        registry.counter("ragent.sse.send.failures", "event", event == null ? "" : event).increment();
    }
}