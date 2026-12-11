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

    /** 运行时热替换：管理端保存后与新候选原子切换，进行中的请求继续用旧快照。 */
    private volatile List<EmbeddingClient> candidates;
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
        warnIfMixedVectorSpaces();
    }

    /**
     * 原子替换候选列表。空列表被拒绝：Embedding 是入库/检索的硬依赖，
     * 没有候选时宁可保留旧路由并报错，也不要让运行时变成“静默不可用”。
     */
    public void reloadCandidates(List<EmbeddingClient> newCandidates) {
        Assert.notNull(newCandidates, "embedding candidates must not be null");
        Assert.notEmpty(newCandidates, "embedding candidates must not be empty");
        this.candidates = List.copyOf(newCandidates);
        warnIfMixedVectorSpaces();
    }

    /** 当前生效候选数量（健康检查与测试用）。 */
    public int candidateCount() {
        return candidates.size();
    }

    /** 启动时提示候选跨模型：它们不会互为备份，避免运维误以为有容灾。 */
    private void warnIfMixedVectorSpaces() {
        if (candidates.size() < 2) {
            return;
        }
        String first = candidates.get(0).model();
        if (!org.springframework.util.StringUtils.hasText(first)) {
            return;
        }
        List<String> others = candidates.stream()
                .skip(1)
                .map(EmbeddingClient::model)
                .filter(model -> !java.util.Objects.equals(first, model))
                .toList();
        if (!others.isEmpty()) {
            log.warn("Embedding candidates span multiple models {} (first={}). Only candidates sharing the first "
                    + "model's vector space will be used or failed over; the others are ignored.", others, first);
        }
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
        String vectorSpace = expectedVectorSpace();
        for (EmbeddingClient candidate : candidates) {
            String provider = candidate.name();
            String healthKey = healthKey(candidate);
            if (!sameVectorSpace(candidate, vectorSpace)) {
                continue;
            }
            if (!healthStore.allowCall(healthKey)) {
                recordCircuitSkip(provider);
                log.info("Skip embedding provider {} due to open circuit breaker", provider);
                continue;
            }
            try {
                List<Float> result = telemetry == null
                        ? candidate.embed(text)
                        : telemetry.traceEmbedding(provider, candidate.model(), 1, () -> candidate.embed(text));
                healthStore.markSuccess(healthKey);
                return result;
            } catch (RuntimeException ex) {
                healthStore.markFailure(healthKey);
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
        String vectorSpace = expectedVectorSpace();
        for (EmbeddingClient candidate : candidates) {
            String provider = candidate.name();
            String healthKey = healthKey(candidate);
            if (!sameVectorSpace(candidate, vectorSpace)) {
                continue;
            }
            if (!healthStore.allowCall(healthKey)) {
                recordCircuitSkip(provider);
                log.info("Skip embedding batch provider {} due to open circuit breaker", provider);
                continue;
            }
            try {
                List<List<Float>> result = telemetry == null
                        ? candidate.embedBatch(texts)
                        : telemetry.traceEmbedding(provider, candidate.model(), texts.size(),
                                () -> candidate.embedBatch(texts));
                healthStore.markSuccess(healthKey);
                return result;
            } catch (RuntimeException ex) {
                healthStore.markFailure(healthKey);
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

    /**
     * 本次调用期望的向量空间（以首个候选的模型标识为代表）。
     *
     * <p>不同 embedding 模型即使维度碰巧相同，向量空间也不可比：故障转移到另一个模型会让
     * 检索相似度变成无意义的跨模型数值，且同一知识库会被写入两种向量。宁可失败也不切换。</p>
     */
    private String expectedVectorSpace() {
        if (candidates.isEmpty()) {
            return null;
        }
        String model = candidates.get(0).model();
        if (!org.springframework.util.StringUtils.hasText(model)) {
            // 配置不完整时保守处理：不做故障转移，而不是「未知即放行」
            log.error("First embedding candidate has no model id; cross-model failover stays disabled");
            return null;
        }
        return model;
    }

    private boolean sameVectorSpace(EmbeddingClient candidate, String expected) {
        if (expected == null) {
            // 向量空间未知：只允许首候选
            return candidate == candidates.get(0);
        }
        if (java.util.Objects.equals(expected, candidate.model())) {
            return true;
        }
        log.error("Skip embedding provider {}: model {} does not share the vector space of {} "
                        + "(cross-model failover would corrupt similarity); configure a same-model fallback or re-index",
                candidate.name(), candidate.model(), expected);
        return false;
    }

    /** 熔断键：能力 + 供应商 + 模型，避免与 chat 或其他模型共享熔断状态。 */
    private String healthKey(EmbeddingClient candidate) {
        return ModelHealthStore.embeddingKey(candidate.name(), candidate.model());
    }

    private void recordCircuitSkip(String provider) {
        if (telemetry != null) {
            telemetry.recordCircuitSkip(provider);
        }
    }
}