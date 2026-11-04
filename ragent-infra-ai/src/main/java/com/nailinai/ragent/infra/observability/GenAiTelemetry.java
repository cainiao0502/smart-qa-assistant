package com.nailinai.ragent.infra.observability;

import com.nailinai.ragent.infra.chat.ChatResponse;
import com.nailinai.ragent.infra.chat.LlmRequest;
import com.nailinai.ragent.infra.chat.TokenUsage;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * LLM / Agent 可观测性门面：按 OpenTelemetry GenAI 语义约定埋 span，同时写 Micrometer 指标。
 *
 * <p><b>为什么不直接用 Spring AI 的 observability</b>：本项目的 ChatClient / Embedding /
 * Rerank / MCP 都是自研 HTTP 客户端，Spring AI 的自动埋点覆盖不到；但语义约定可以复用。
 * 这里把「span 名称 + gen_ai.* 属性 + token 指标」收敛到一个门面，业务代码只包一层
 * {@code telemetry.traceXxx(...)}，避免埋点散落各处。</p>
 *
 * <p><b>Tracer 是可选依赖</b>：{@code micrometer-tracing-bridge-otel} 存在时由 Spring Boot
 * 自动装配；单测或未启用 tracing 时 {@link ObjectProvider} 取不到，span 自动退化为 no-op，
 * 指标仍然照常记录。</p>
 */
@Component
public class GenAiTelemetry {

    public static final String OPERATION_CHAT = "chat";
    public static final String OPERATION_EMBEDDINGS = "embeddings";
    public static final String OPERATION_RERANK = "rerank";
    public static final String OPERATION_TOOL = "execute_tool";
    public static final String OPERATION_RETRIEVAL = "retrieval";
    public static final String OPERATION_AGENT = "invoke_agent";

    private static final String SPAN_CHAT = "gen_ai.chat";
    private static final String SPAN_EMBEDDINGS = "gen_ai.embeddings";
    private static final String SPAN_RERANK = "gen_ai.rerank";
    private static final String SPAN_TOOL = "gen_ai.execute_tool";
    private static final String SPAN_RETRIEVAL = "gen_ai.retrieval";
    private static final String SPAN_AGENT = "gen_ai.invoke_agent";

    private final MeterRegistry meterRegistry;
    private final ObjectProvider<Tracer> tracerProvider;

    public GenAiTelemetry(MeterRegistry meterRegistry, ObjectProvider<Tracer> tracerProvider) {
        this.meterRegistry = meterRegistry;
        this.tracerProvider = tracerProvider;
    }

    // ------------------------------------------------------------------
    // 业务埋点入口
    // ------------------------------------------------------------------

    public ChatResponse traceChat(String provider, String model, LlmRequest request,
                                  Supplier<ChatResponse> call) {
        Map<String, String> tags = chatTags(provider, model, request, false);
        return trace(SPAN_CHAT, OPERATION_CHAT, tags, call, (response, span) -> {
            String actualProvider = response.provider() == null || response.provider().isBlank()
                    ? provider : response.provider();
            span.tag("gen_ai.provider.name", actualProvider);
            span.tag("gen_ai.response.finish_reasons", response.finishReason());
            TokenUsage usage = response.usage();
            if (usage != null && !usage.isEmpty()) {
                span.tag("gen_ai.usage.input_tokens", String.valueOf(usage.inputTokens()));
                span.tag("gen_ai.usage.output_tokens", String.valueOf(usage.outputTokens()));
                if (usage.cachedTokens() > 0) {
                    span.tag("gen_ai.usage.cache_read.input_tokens", String.valueOf(usage.cachedTokens()));
                }
                recordTokens(actualProvider, model, usage);
            }
        });
    }

    public void traceStreamChat(String provider, String model, LlmRequest request, Runnable call) {
        Map<String, String> tags = chatTags(provider, model, request, true);
        trace(SPAN_CHAT, OPERATION_CHAT, tags, () -> {
            call.run();
            return null;
        }, null);
    }

    public <T> T traceEmbedding(String provider, String model, int batchSize, Supplier<T> call) {
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("gen_ai.operation.name", OPERATION_EMBEDDINGS);
        tags.put("gen_ai.provider.name", safe(provider));
        tags.put("gen_ai.request.model", safe(model));
        tags.put("gen_ai.request.batch_size", String.valueOf(batchSize));
        return trace(SPAN_EMBEDDINGS, OPERATION_EMBEDDINGS, tags, call, null);
    }

    public <T> T traceRerank(String provider, String model, int candidates, Supplier<T> call) {
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("gen_ai.operation.name", OPERATION_RERANK);
        tags.put("gen_ai.provider.name", safe(provider));
        tags.put("gen_ai.request.model", safe(model));
        tags.put("rag.rerank.candidates", String.valueOf(candidates));
        return trace(SPAN_RERANK, OPERATION_RERANK, tags, call, null);
    }

    public <T> T traceTool(String toolName, String source, Supplier<T> call) {
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("gen_ai.operation.name", OPERATION_TOOL);
        tags.put("gen_ai.tool.name", safe(toolName));
        tags.put("gen_ai.tool.source", safe(source));
        return trace(SPAN_TOOL, OPERATION_TOOL, tags, call, null);
    }

    public <T> T traceRetrieval(Long kbId, String query, Supplier<T> call) {
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("gen_ai.operation.name", OPERATION_RETRIEVAL);
        tags.put("rag.kb.id", kbId == null ? "" : String.valueOf(kbId));
        tags.put("rag.query.length", String.valueOf(query == null ? 0 : query.length()));
        return trace(SPAN_RETRIEVAL, OPERATION_RETRIEVAL, tags, call, null);
    }

    public <T> T traceAgentRun(String runId, String sessionId, Supplier<T> call) {
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("gen_ai.operation.name", OPERATION_AGENT);
        tags.put("gen_ai.agent.name", "ragent");
        tags.put("gen_ai.conversation.id", safe(sessionId));
        tags.put("app.run.id", safe(runId));
        return trace(SPAN_AGENT, OPERATION_AGENT, tags, call, null);
    }

    /**
     * 手动开启 agent 根 span（runId 在进入循环后才生成，无法用 traceAgentRun 包住整个方法）。
     * 调用方必须在 finally 中 {@link SpanHandle#close()}。
     */
    public SpanHandle startAgentRunSpan(String sessionId, Long kbId) {
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("gen_ai.operation.name", OPERATION_AGENT);
        tags.put("gen_ai.agent.name", "ragent");
        tags.put("gen_ai.conversation.id", safe(sessionId));
        tags.put("rag.kb.id", kbId == null ? "" : String.valueOf(kbId));
        return startSpan(SPAN_AGENT, tags);
    }

    // ------------------------------------------------------------------
    // trace id 关联
    // ------------------------------------------------------------------

    public String currentTraceId() {
        Tracer tracer = tracerProvider.getIfAvailable();
        if (tracer == null) {
            return null;
        }
        Span span = tracer.currentSpan();
        return span == null ? null : span.context().traceId();
    }

    public String currentSpanId() {
        Tracer tracer = tracerProvider.getIfAvailable();
        if (tracer == null) {
            return null;
        }
        Span span = tracer.currentSpan();
        return span == null ? null : span.context().spanId();
    }

    /** 供应商失败后切换到下一候选；provider 是被跳过的故障方。 */
    public void recordModelFailover(String provider) {
        meterRegistry.counter("ragent.model.failover.total", "provider", safe(provider)).increment();
    }

    /** 因熔断打开而跳过候选（未发起调用）。 */
    public void recordCircuitSkip(String provider) {
        meterRegistry.counter("ragent.model.circuit.skip.total", "provider", safe(provider)).increment();
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private <T> T trace(String spanName,
                        String operation,
                        Map<String, String> tags,
                        Supplier<T> call,
                        BiConsumer<T, SpanHandle> onSuccess) {
        SpanHandle handle = startSpan(spanName, tags);
        long startNanos = System.nanoTime();
        try {
            T result = call.get();
            if (onSuccess != null) {
                onSuccess.accept(result, handle);
            }
            return result;
        } catch (RuntimeException ex) {
            handle.error(ex);
            meterRegistry.counter("gen_ai.client.operation.errors",
                    "gen_ai.operation.name", operation,
                    "error.type", ex.getClass().getSimpleName()).increment();
            throw ex;
        } finally {
            meterRegistry.timer("gen_ai.client.operation.duration",
                    "gen_ai.operation.name", operation)
                    .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
            handle.close();
        }
    }

    private SpanHandle startSpan(String spanName, Map<String, String> tags) {
        Tracer tracer = tracerProvider.getIfAvailable();
        if (tracer == null) {
            return SpanHandle.noop();
        }
        Span span = tracer.nextSpan().name(spanName).start();
        for (Map.Entry<String, String> tag : tags.entrySet()) {
            if (tag.getValue() != null && !tag.getValue().isBlank()) {
                span.tag(tag.getKey(), tag.getValue());
            }
        }
        return new SpanHandle(span, tracer.withSpan(span));
    }

    private Map<String, String> chatTags(String provider, String model, LlmRequest request, boolean stream) {
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("gen_ai.operation.name", OPERATION_CHAT);
        tags.put("gen_ai.provider.name", safe(provider));
        tags.put("gen_ai.request.model", safe(model));
        tags.put("gen_ai.request.stream", String.valueOf(stream));
        tags.put("gen_ai.request.message_count",
                String.valueOf(request == null ? 0 : request.messages().size()));
        tags.put("gen_ai.request.tool_count",
                String.valueOf(request == null ? 0 : request.tools().size()));
        return tags;
    }

    private void recordTokens(String provider, String model, TokenUsage usage) {
        incrementToken("input", provider, model, usage.inputTokens());
        incrementToken("output", provider, model, usage.outputTokens());
        if (usage.cachedTokens() > 0) {
            // OTel semconv 用 cache_read；这里保持同一命名，便于和 Langfuse/Phoenix 对齐
            incrementToken("cache_read", provider, model, usage.cachedTokens());
        }
    }

    private void incrementToken(String type, String provider, String model, int tokens) {
        if (tokens <= 0) {
            return;
        }
        meterRegistry.counter("gen_ai.client.token.usage",
                        "gen_ai.token.type", type,
                        "gen_ai.provider.name", safe(provider),
                        "gen_ai.request.model", safe(model))
                .increment(tokens);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    /** span 句柄：Tracer 不存在时所有方法 no-op，业务代码无需判空。 */
    public static final class SpanHandle implements AutoCloseable {
        private final Span span;
        private final Tracer.SpanInScope scope;

        private SpanHandle(Span span, Tracer.SpanInScope scope) {
            this.span = span;
            this.scope = scope;
        }

        static SpanHandle noop() {
            return new SpanHandle(null, null);
        }

        public void tag(String key, String value) {
            if (span != null && value != null && !value.isBlank()) {
                span.tag(key, value);
            }
        }

        public void error(Throwable ex) {
            if (span != null) {
                span.error(ex);
            }
        }

        public String traceId() {
            return span == null ? null : span.context().traceId();
        }

        public String spanId() {
            return span == null ? null : span.context().spanId();
        }

        @Override
        public void close() {
            if (scope != null) {
                scope.close();
            }
            if (span != null) {
                span.end();
            }
        }
    }
}