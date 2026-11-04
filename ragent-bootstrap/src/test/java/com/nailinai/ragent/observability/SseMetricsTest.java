package com.nailinai.ragent.observability;

import com.nailinai.ragent.chat.service.impl.SseChatStreamSink;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SseMetricsTest {

    @Test
    @DisplayName("SSE 活跃数、首 token 延迟与完成原因")
    void recordsStreamLifecycle() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SseMetrics metrics = new SseMetrics(registry);
        SseChatStreamSink sink = new SseChatStreamSink(new NoopEmitter(), metrics);

        assertThat(registry.get("ragent.sse.active").gauge().value()).isEqualTo(1.0);

        assertThat(sink.send("message", Map.of("delta", "hi"))).isTrue();
        assertThat(registry.get("ragent.sse.ttfb").timer().count()).isEqualTo(1);

        sink.complete();

        assertThat(registry.get("ragent.sse.active").gauge().value()).isEqualTo(0.0);
        assertThat(registry.get("ragent.sse.streams.total")
                .tag("result", "completed").counter().count()).isEqualTo(1.0);
    }

    private static final class NoopEmitter extends SseEmitter {
        @Override
        public void send(SseEventBuilder builder) {
            // 不实际写 HTTP，只验证 sink 生命周期
        }
    }
}