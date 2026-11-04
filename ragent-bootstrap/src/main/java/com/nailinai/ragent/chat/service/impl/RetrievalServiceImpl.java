package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.retrieve.ChannelStatus;
import com.nailinai.ragent.chat.retrieve.EffectiveRetrievalConfig;
import com.nailinai.ragent.chat.retrieve.KbRetrievalConfigService;
import com.nailinai.ragent.chat.retrieve.MultiChannelRetriever;
import com.nailinai.ragent.chat.retrieve.NeighborContextExpander;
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
        EffectiveRetrievalConfig config = resolveConfig(request, defaultTopK, defaultScoreThreshold);
        int topK = config == null
                ? resolveTopK(request.getTopK(), defaultTopK)
                : config.topK();
        double scoreThreshold = config == null
                ? resolveScoreThreshold(request.getScoreThreshold(), defaultScoreThreshold)
                : config.scoreThreshold();
        String originalQuery = request.getQuestion().trim();

        if (request.getKbId() == null) {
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

        List<Float> embedding = embeddingClient.embed(effectiveQuery);
        String embeddingLiteral = toVectorLiteral(embedding);

        SearchRequest searchRequest = SearchRequest.of(
                request.getKbId(),
                effectiveQuery,
                embeddingLiteral,
                topK,
                request.getDocumentIds(),
                request.getFileTypes(),
                request.getDocumentNameKeyword(),
                // 归属过滤（fail-closed）：只允许检索 owner 的知识库，null 在 SearchRequest.of 处
                // fail-fast。取值走 UserIdHolder——检索可能运行在异步线程（agent 循环）里，
                // 直接读 Sa-Token 的 ThreadLocal 会失败；chat 链路由 ChatController 按
                // capture/set/clear 三步约定传播，评估/管理调试路径显式绑定库 owner。
                UserIdHolder.get(),
                config == null ? null : config.options()
        );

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
                : telemetry.traceRetrieval(request.getKbId(), effectiveQuery,
                        () -> multiChannelRetriever.retrieve(searchRequest, searchContext, channelStatuses));
        List<String> degradedChannels = channelStatuses.stream()
                .filter(ChannelStatus::degraded)
                .map(ChannelStatus::channel)
                .toList();

        // 阈值过滤由 ThresholdFilterPostProcessor（order 300，处理器链末位）完成，
        // 并按证据量纲分开标定：有向量证据的命中走通用融合分阈值（cross-encoder 生效时
        // 可配独立阈值），关键词独有命中走关键词通道自己的归一 ts_rank 门槛——
        // 不再用同一个 cosine 量纲阈值一刀切（旧实现把关键词通道整体绞杀在阈值处，
        // 且该逻辑内联在本类，评估链手动装配时会与生产悄悄分叉）。
        List<DocumentChunk> chunks = results.stream()
                .map(SearchResult::chunk)
                .toList();

        // small-to-big：阈值过滤只作用于命中切片本身，命中后再扩展相邻切片正文
        chunks = neighborContextExpander.expand(request.getKbId(), chunks, config);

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
                                                   int defaultTopK,
                                                   double defaultScoreThreshold) {
        return kbRetrievalConfigService == null
                ? null
                : kbRetrievalConfigService.resolve(request.getKbId(), request.getTopK(),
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