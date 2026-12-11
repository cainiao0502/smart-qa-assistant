package com.nailinai.ragent.infra.embedding;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.infra.config.AiProperties;

/**
 * Embedding 客户端的统一构造入口。
 *
 * <p>启动期（env 候选）与管理端 reload（DB 候选）共用，避免批大小/重试参数在两处漂移。
 * Embedding 只有 OpenAI 兼容协议（Anthropic 没有 embedding API）。</p>
 */
public final class EmbeddingClientFactory {

    private static final int DEFAULT_CACHE_SIZE = 256;

    private EmbeddingClientFactory() {
    }

    public static EmbeddingClient create(AiProperties.Candidate candidate,
                                         AiProperties properties,
                                         ObjectMapper objectMapper) {
        return create(candidate, properties, objectMapper, DEFAULT_CACHE_SIZE);
    }

    public static EmbeddingClient create(AiProperties.Candidate candidate,
                                         AiProperties properties,
                                         ObjectMapper objectMapper,
                                         int cacheSize) {
        EmbeddingClient client = new OpenAICompatibleEmbeddingClient(
                candidate.getProvider(),
                candidate.getBaseUrl(),
                candidate.getApiKey(),
                candidate.getModel(),
                objectMapper,
                properties.getEmbedding().getBatchSize(),
                properties.getEmbedding().getMaxAttempts(),
                properties.getEmbedding().getBackoffMs()
        );
        return cacheSize > 0 ? new CachingEmbeddingClient(client, cacheSize) : client;
    }
}
