package com.nailinai.ragent.infra.router;

import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import com.nailinai.ragent.infra.observability.GenAiTelemetry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.Assert;

import java.util.List;

/**
 * Embedding 多候选路由。
 *
 * <p>与 {@link ModelRouter} 分开实现两个接口：ModelRouter 同时实现 ChatClient + EmbeddingClient
 * 会让 Spring 把同一个 Bean 当成两种类型的候选，导致按接口注入时串味（C3 回归）。
 * 这里只实现 EmbeddingClient，Bean 类型边界清晰。</p>
 */
public class EmbeddingRouter implements EmbeddingClient {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingRouter.class);

    private final List<EmbeddingClient> candidates;
    private final ModelHealthStore healthStore;
    private final GenAiTelemetry telemetry;

    public EmbeddingRouter(List<EmbeddingClient> candidates, ModelHealthStore healthStore) {
        this(candidates, healthStore, null);
    }

    public EmbeddingRouter(List<EmbeddingClient> candidates,
                           ModelHealthStore healthStore,
                           GenAiTelemetry telemetry) {
        Assert.notNull(candidates, "embedding candidates must not be null");
        Assert.notEmpty(candidates, "embedding candidates must not be empty");
        this.candidates = List.copyOf(candidates);
        this.healthStore = healthStore;
        this.telemetry = telemetry;
    }

    @Override
    public String name() {
        return "embedding-router";
    }

    @Override
    public String model() {
        return "router";
    }

    @Override
    public List<Float> embed(String text) {
        IllegalStateException lastException = null;
        for (EmbeddingClient candidate : candidates) {
            String provider = candidate.name();
            if (!healthStore.allowCall(provider)) {
                recordCircuitSkip(provider);
                log.info("Skip embedding provider {} due to open circuit breaker", provider);
                continue;
            }
            try {
                List<Float> result = telemetry == null
                        ? candidate.embed(text)
                        : telemetry.traceEmbedding(provider, candidate.model(), 1, () -> candidate.embed(text));
                healthStore.markSuccess(provider);
                return result;
            } catch (RuntimeException ex) {
                healthStore.markFailure(provider);
                recordFailover(provider);
                lastException = new IllegalStateException(
                        "embedding provider " + provider + " failed: " + ex.getMessage(), ex);
                log.warn("Embedding provider {} failed, trying next candidate", provider, ex);
            }
        }
        throw lastException == null
                ? new IllegalStateException("no embedding provider available")
                : lastException;
    }

    @Override
    public List<List<Float>> embedBatch(List<String> texts) {
        IllegalStateException lastException = null;
        for (EmbeddingClient candidate : candidates) {
            String provider = candidate.name();
            if (!healthStore.allowCall(provider)) {
                recordCircuitSkip(provider);
                log.info("Skip embedding batch provider {} due to open circuit breaker", provider);
                continue;
            }
            try {
                List<List<Float>> result = telemetry == null
                        ? candidate.embedBatch(texts)
                        : telemetry.traceEmbedding(provider, candidate.model(), texts.size(),
                                () -> candidate.embedBatch(texts));
                healthStore.markSuccess(provider);
                return result;
            } catch (RuntimeException ex) {
                healthStore.markFailure(provider);
                recordFailover(provider);
                lastException = new IllegalStateException(
                        "embedding batch provider " + provider + " failed: " + ex.getMessage(), ex);
                log.warn("Embedding batch provider {} failed, trying next candidate", provider, ex);
            }
        }
        throw lastException == null
                ? new IllegalStateException("no embedding provider available")
                : lastException;
    }

    private void recordFailover(String provider) {
        if (telemetry != null) {
            telemetry.recordModelFailover(provider);
        }
    }

    private void recordCircuitSkip(String provider) {
        if (telemetry != null) {
            telemetry.recordCircuitSkip(provider);
        }
    }
}