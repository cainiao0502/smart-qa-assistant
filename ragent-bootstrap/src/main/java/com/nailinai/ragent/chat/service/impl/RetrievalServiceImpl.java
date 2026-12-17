package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.retrieve.ChannelStatus;
import com.nailinai.ragent.chat.retrieve.EffectiveRetrievalConfig;
import com.nailinai.ragent.chat.retrieve.KbRetrievalConfigService;
import com.nailinai.ragent.chat.retrieve.MultiChannelRetriever;
import com.nailinai.ragent.chat.retrieve.NeighborContextExpander;
import com.nailinai.ragent.chat.retrieve.RetrievalOptions;
import com.nailinai.ragent.chat.retrieve.SearchContext;
import com.nailinai.ragent.chat.retrieve.SearchRequest;
import com.nailinai.ragent.chat.retrieve.SearchResult;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import com.nailinai.ragent.infra.observability.GenAiTelemetry;
import com.nailinai.ragent.infra.router.RoleChatClients;
import com.nailinai.ragent.prompt.PromptDefaults;
import com.nailinai.ragent.prompt.PromptTemplateKeys;
import com.nailinai.ragent.prompt.PromptTemplateService;
import com.nailinai.ragent.chat.service.RetrievalService;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class RetrievalServiceImpl implements RetrievalService {

    private static final Logger log = LoggerFactory.getLogger(RetrievalServiceImpl.class);

    private final EmbeddingClient embeddingClient;
    private final ChatClient chatClient;
    private final MultiChannelRetriever multiChannelRetriever;
    private final NeighborContextExpander neighborContextExpander;
    private final boolean queryRewriteEnabled;
    /** 改写结果 LRU：同一问题重复提问、agent 循环内二次检索不再重复付改写调用的钱 */
    private final Map<String, String> rewriteCache;
    /** 按角色分发：改写走 utility 角色的模型（未配置时回落主模型）。setter 注入保持构造器签名不变 */
    private RoleChatClients roleChatClients;
    /** 可观测性门面：单测直接 new 时为 null */
    private GenAiTelemetry telemetry;
    /** Prompt 配置中心；单测直接 new 时为 null，回落到 PromptDefaults */
    private PromptTemplateService promptTemplateService;
    /** 每 KB 检索配置；单测直接 new 时为 null，回落到全局字段 */
    private KbRetrievalConfigService kbRetrievalConfigService;

    public RetrievalServiceImpl(EmbeddingClient embeddingClient,
                                ChatClient chatClient,
                                MultiChannelRetriever multiChannelRetriever,
                                NeighborContextExpander neighborContextExpander,
                                @Value("${app.rag.query-rewrite.enabled:false}") boolean queryRewriteEnabled,
                                @Value("${app.rag.query-rewrite.cache-size:256}") int rewriteCacheSize) {
        this.embeddingClient = embeddingClient;
        this.chatClient = chatClient;
        this.multiChannelRetriever = multiChannelRetriever;
        this.neighborContextExpander = neighborContextExpander;
        this.queryRewriteEnabled = queryRewriteEnabled;
        int boundedCacheSize = Math.max(0, rewriteCacheSize);
        this.rewriteCache = new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                return size() > boundedCacheSize;
            }
        };
    }

    @Override
    public RetrievalResult retrieve(ChatRequest request, int defaultTopK, double defaultScoreThreshold) {
        List<Long> kbIds = request.resolvedKbIds();
        Long primaryKbId = kbIds.isEmpty() ? null : kbIds.get(0);
        EffectiveRetrievalConfig config = resolveConfig(request, kbIds, defaultTopK, defaultScoreThreshold);
        int topK = config == null
                ? resolveTopK(request.getTopK(), defaultTopK)
                : config.topK();
        double scoreThreshold = config == null
                ? resolveScoreThreshold(request.getScoreThreshold(), defaultScoreThreshold)
                : config.scoreThreshold();
        String originalQuery = request.getQuestion().trim();

        if (kbIds.isEmpty()) {
            return RetrievalResult.builder()
                    .originalQuery(originalQuery)
                    .effectiveQuery(originalQuery)
                    .queryRewritten(false)
                    .reranked(false)
                    .degradedChannels(List.of())
                    .chunks(List.of())
                    .build();
        }

        String effectiveQuery = resolveEffectiveQuery(originalQuery, config);
        boolean queryRewritten = !effectiveQuery.equals(originalQuery);

        boolean vectorEnabled = config == null || config.vectorEnabled();
        String embeddingLiteral = null;
        String vectorFailure = null;
        if (vectorEnabled) {
            try {
                List<Float> embedding = embeddingClient.embed(effectiveQuery);
                if (embedding == null || embedding.isEmpty()) {
                    throw new IllegalStateException("embedding provider returned an empty vector");
                }
                embeddingLiteral = toVectorLiteral(embedding);
            } catch (RuntimeException ex) {
                vectorFailure = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                log.warn("Query embedding unavailable, continuing with keyword retrieval for kbIds={}: {}",
                        kbIds, vectorFailure);
            }
        }

        RetrievalOptions retrievalOptions = config == null ? null : config.options();
        if (vectorFailure != null) {
            retrievalOptions = new RetrievalOptions(false,
                    retrievalOptions == null ? null : retrievalOptions.keywordEnabled(),
                    retrievalOptions == null ? null : retrievalOptions.candidateMultiplier());
        }

        SearchRequest searchRequest = kbIds.size() == 1
                ? SearchRequest.of(
                        primaryKbId,
                        effectiveQuery,
                        embeddingLiteral,
                        topK,
                        request.getDocumentIds(),
                        request.getFileTypes(),
                        request.getDocumentNameKeyword(),
                        UserIdHolder.get(),
                        retrievalOptions)
                : SearchRequest.ofMulti(
                        kbIds,
                        effectiveQuery,
                        embeddingLiteral,
                        topK,
                        request.getDocumentIds(),
                        request.getFileTypes(),
                        request.getDocumentNameKeyword(),
                        UserIdHolder.get(),
                        retrievalOptions);

        SearchContext searchContext = SearchContext.of(
                originalQuery,
                effectiveQuery,
                topK,
                scoreThreshold,
                config
        );

        List<ChannelStatus> channelStatuses = new ArrayList<>();
        List<SearchResult> results = telemetry == null
                ? multiChannelRetriever.retrieve(searchRequest, searchContext, channelStatuses)
                : telemetry.traceRetrieval(primaryKbId, effectiveQuery,
                        () -> multiChannelRetriever.retrieve(searchRequest, searchContext, channelStatuses));
        if (vectorFailure != null) {
            // The vector channel sees the temporary override and returns an empty result normally.
            // Preserve the embedding failure as a degraded status for clients and the run inspector.
            channelStatuses.add(ChannelStatus.degraded("vector", vectorFailure));
        }
        List<String> degradedChannels = channelStatuses.stream()
                .filter(ChannelStatus::degraded)
                .map(ChannelStatus::channel)
                .distinct()
                .toList();

        List<DocumentChunk> chunks = results.stream()
                .map(SearchResult::chunk)
                .toList();

        // small-to-big：阈值过滤只作用于命中切片本身，命中后再扩展相邻切片正文
        chunks = neighborContextExpander.expand(primaryKbId, chunks, config);

        boolean reranked = chunks.stream().anyMatch(chunk -> chunk.getRerankScore() != null);

        return RetrievalResult.builder()
                .originalQuery(originalQuery)
                .effectiveQuery(effectiveQuery)
                .queryRewritten(queryRewritten)
                .reranked(reranked)
                .degradedChannels(degradedChannels)
                .chunks(chunks)
                .build();
    }

    /** 查询改写属于小模型任务：配置了 ai.chat.roles.utility 时不再烧主模型 */
    @Autowired(required = false)
    public void setRoleChatClients(RoleChatClients roleChatClients) {
        this.roleChatClients = roleChatClients;
    }

    @Autowired(required = false)
    public void setTelemetry(GenAiTelemetry telemetry) {
        this.telemetry = telemetry;
    }

    @Autowired(required = false)
    public void setPromptTemplateService(PromptTemplateService promptTemplateService) {
        this.promptTemplateService = promptTemplateService;
    }

    @Autowired(required = false)
    public void setKbRetrievalConfigService(KbRetrievalConfigService kbRetrievalConfigService) {
        this.kbRetrievalConfigService = kbRetrievalConfigService;
    }


    private ChatClient rewriteClient() {
        return roleChatClients != null
                ? roleChatClients.forRole(RoleChatClients.ROLE_UTILITY)
                : chatClient;
    }

    private String prompt(String key) {
        return promptTemplateService != null
                ? promptTemplateService.get(key)
                : PromptDefaults.get(key);
    }

    private EffectiveRetrievalConfig resolveConfig(ChatRequest request,
                                                   List<Long> kbIds,
                                                   int defaultTopK,
                                                   double defaultScoreThreshold) {
        if (kbRetrievalConfigService == null) {
            return null;
        }
        // 多知识库联合检索时采用全局基线 + 请求级覆盖，避免单个库的局部覆盖意外改变全部库行为
        Long configKbId = kbIds != null && kbIds.size() == 1 ? kbIds.get(0) : null;
        return kbRetrievalConfigService.resolve(configKbId, request.getTopK(),
                request.getScoreThreshold(), defaultTopK, defaultScoreThreshold);
    }

    private String resolveEffectiveQuery(String originalQuery, EffectiveRetrievalConfig config) {
        boolean rewriteEnabled = config == null ? queryRewriteEnabled : config.queryRewriteEnabled();
        if (!rewriteEnabled || !StringUtils.hasText(originalQuery)) {
            return originalQuery;
        }

        String cached = cachedRewrite(originalQuery);
        if (cached != null) {
            return cached;
        }

        try {
            String prompt = prompt(PromptTemplateKeys.CHAT_QUERY_REWRITE)
                    .replace("{{question}}", originalQuery.strip());

            String rewritten = rewriteClient().chat(prompt);
            if (!StringUtils.hasText(rewritten)) {
                return originalQuery;
            }
            String normalized = rewritten.replaceAll("[\\r\\n]+", " ").trim();
            if (normalized.isEmpty()) {
                return originalQuery;
            }
            // 只缓存成功的改写：改写失败（异常/空响应）退回原文且不落缓存，
            // 避免一次瞬时故障把「原文→原文」钉在缓存里，恢复后仍然跳过改写
            cacheRewrite(originalQuery, normalized);
            return normalized;
        } catch (RuntimeException ex) {
            return originalQuery;
        }
    }

    private String cachedRewrite(String originalQuery) {
        if (rewriteCache.isEmpty()) {
            return null;
        }
        synchronized (rewriteCache) {
            return rewriteCache.get(originalQuery);
        }
    }

    private void cacheRewrite(String originalQuery, String rewritten) {
        synchronized (rewriteCache) {
            rewriteCache.put(originalQuery, rewritten);
        }
    }

    private int resolveTopK(Integer requestedTopK, int defaultTopK) {
        if (requestedTopK == null) {
            return defaultTopK;
        }
        return Math.max(1, Math.min(requestedTopK, 20));
    }

    private double resolveScoreThreshold(Double requestedScoreThreshold, double defaultScoreThreshold) {
        if (requestedScoreThreshold == null) {
            return defaultScoreThreshold;
        }
        return Math.max(0.0, Math.min(requestedScoreThreshold, 1.0));
    }

    private String toVectorLiteral(List<Float> embedding) {
        return embedding.stream()
                .map(value -> Float.isFinite(value) ? String.valueOf(value) : "0.0")
                .collect(Collectors.joining(",", "[", "]"));
    }
}
