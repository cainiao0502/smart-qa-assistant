package com.nailinai.ragent.infra.observability;

import com.nailinai.ragent.infra.chat.ChatResponse;
import com.nailinai.ragent.infra.chat.LlmRequest;
import com.nailinai.ragent.infra.chat.TokenUsage;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GenAiTelemetryTest {

    private SimpleMeterRegistry registry;
    private GenAiTelemetry telemetry;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        registry = new SimpleMeterRegistry();
        ObjectProvider<Tracer> tracerProvider = mock(ObjectProvider.class);
        when(tracerProvider.getIfAvailable()).thenReturn(null);
        telemetry = new GenAiTelemetry(registry, tracerProvider);
    }

    @Test
    @DisplayName("chat 成功：记录 token 指标与操作耗时；无 Tracer 时 span 退化为 no-op")
    void traceChat_shouldRecordTokenMetrics() {
        ChatResponse response = new ChatResponse(
                "ok", "test-provider", List.of(), "stop",
                new TokenUsage(1200, 300, 800, 0));

        ChatResponse result = telemetry.traceChat("test-provider", "deepseek", LlmRequest.of("hi"), () -> response);

        assertThat(result).isSameAs(response);
        assertThat(counter("input").count()).isEqualTo(1200);
        assertThat(counter("output").count()).isEqualTo(300);
        assertThat(counter("cache_read").count()).isEqualTo(800);
        assertThat(registry.get("gen_ai.client.operation.duration")
                .tag("gen_ai.operation.name", "chat")
                .timer().count()).isEqualTo(1);
        assertThat(telemetry.currentTraceId()).isNull();
    }

    @Test
    @DisplayName("工具失败：错误计数增加，异常原样上抛")
    void traceTool_failure_shouldCountErrorAndRethrow() {
        IllegalStateException failure = new IllegalStateException("tool down");

        assertThatThrownBy(() -> telemetry.traceTool("kb_lookup", "builtin", () -> {
            throw failure;
        })).isSameAs(failure);

        Counter errors = registry.get("gen_ai.client.operation.errors")
                .tag("gen_ai.operation.name", "execute_tool")
                .tag("error.type", "IllegalStateException")
                .counter();
        assertThat(errors.count()).isEqualTo(1);
    }

    private Counter counter(String tokenType) {
        return registry.get("gen_ai.client.token.usage")
                .tag("gen_ai.token.type", tokenType)
                .tag("gen_ai.provider.name", "test-provider")
                .tag("gen_ai.request.model", "deepseek")
                .counter();
    }
}