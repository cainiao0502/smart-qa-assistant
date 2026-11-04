package com.nailinai.ragent.chat.retrieve;

import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.infra.rerank.RerankClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.DoubleSummaryStatistics;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class RerankPostProcessor implements SearchPostProcessor {
    private static final Logger log = LoggerFactory.getLogger(RerankPostProcessor.class);

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[\\p{IsHan}]|[a-z0-9]+");
    private static final int RRF_K = 60;

    /**
     * 融合模式。
     *
     * <p>旧实现把 RRF 权重隐式定义为 {@code 1 - semantic - lexical}，默认配置下恒为 0，
     * 于是 {@code rrfWeight} 看起来是个旋钮、实际完全不参与打分——典型安慰剂配置。
     * 现改为显式模式：</p>
     * <ul>
     *   <li>{@code weighted}（默认）：语义 + 词法加权，有 2026-09-27 消融证据；</li>
     *   <li>{@code rrf}：按通道内排名做 Reciprocal Rank Fusion，分数归一化到 [0,1]，
     *       语义/词法权重不参与；属于可选实验模式，启用前需重新标定阈值。</li>
     * </ul>
     */
    public enum FusionMode {
        WEIGHTED,
        RRF
    }

    private final boolean enabled;
    private final double semanticWeight;
    private final double lexicalWeight;
    private final boolean crossEncoderEnabled;
    private final FusionMode fusionMode;
    /** 可选的 cross-encoder 客户端：未启用/未配置时为 null，走启发式重排 */
    private RerankClient rerankClient;
    /** CE 分数缓存：query+chunkId → score，减少重复查询/Agent 二次检索的重排调用 */
    private final int crossEncoderCacheSize;
    private final Map<String, Double> crossEncoderCache;

    public RerankPostProcessor(@Value("${app.rag.rerank.enabled:true}") boolean enabled,
                               @Value("${app.rag.rerank.semantic-weight:0.75}") double semanticWeight,
                               @Value("${app.rag.rerank.lexical-weight:0.25}") double lexicalWeight) {
        this(enabled, semanticWeight, lexicalWeight, false, "weighted", 0);
    }

    public RerankPostProcessor(@Value("${app.rag.rerank.enabled:true}") boolean enabled,
                               @Value("${app.rag.rerank.semantic-weight:0.75}") double semanticWeight,
                               @Value("${app.rag.rerank.lexical-weight:0.25}") double lexicalWeight,
                               @Value("${app.rag.rerank.cross-encoder.enabled:false}") boolean crossEncoderEnabled) {
        this(enabled, semanticWeight, lexicalWeight, crossEncoderEnabled, "weighted", 0);
    }

    public RerankPostProcessor(boolean enabled,
                               double semanticWeight,
                               double lexicalWeight,
                               boolean crossEncoderEnabled,
                               String fusionMode) {
        this(enabled, semanticWeight, lexicalWeight, crossEncoderEnabled, fusionMode, 0);
    }

    @Autowired
    public RerankPostProcessor(@Value("${app.rag.rerank.enabled:true}") boolean enabled,
                               @Value("${app.rag.rerank.semantic-weight:0.75}") double semanticWeight,
                               @Value("${app.rag.rerank.lexical-weight:0.25}") double lexicalWeight,
                               @Value("${app.rag.rerank.cross-encoder.enabled:false}") boolean crossEncoderEnabled,
                               @Value("${app.rag.rerank.fusion-mode:weighted}") String fusionMode,
                               @Value("${app.rag.rerank.cross-encoder.cache-size:10000}") int cacheSize) {
        this.enabled = enabled;
        this.crossEncoderEnabled = crossEncoderEnabled;
        this.fusionMode = parseFusionMode(fusionMode);
        this.crossEncoderCacheSize = Math.max(0, cacheSize);
        this.crossEncoderCache = java.util.Collections.synchronizedMap(
                new LinkedHashMap<>(64, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, Double> eldest) {
                        return size() > crossEncoderCacheSize;
                    }
                });
        double semantic = normalizeWeight(semanticWeight);
        double lexical = normalizeWeight(lexicalWeight);
        // 加权模式的语义 + 词法必须和为 1：旧实现把不足 1 的差额塞给 RRF，
        // 默认配置下那个差额为 0，才出现了「配置了但不起作用」的假象。
        // 现在两路按比例归一到 1，行为与默认配置（0.75 + 0.25）完全一致。
        double sum = semantic + lexical;
        if (sum <= 0) {
            semantic = 0.75;
            lexical = 0.25;
        } else {
            semantic = semantic / sum;
            lexical = lexical / sum;
        }
        this.semanticWeight = semantic;
        this.lexicalWeight = lexical;
    }

    private FusionMode parseFusionMode(String value) {
        if (value != null && "rrf".equalsIgnoreCase(value.trim())) {
            return FusionMode.RRF;
        }
        return FusionMode.WEIGHTED;
    }

    /** 注入可选的 cross-encoder 客户端（ai.rerank.* 未配置时该 bean 为 unavailable 实现） */
    @Autowired(required = false)
    public void setRerankClient(RerankClient rerankClient) {
        this.rerankClient = rerankClient;
    }

    @Override
    public int order() {
        return 200;
    }

    /**
     * 重排：给候选写 rerankScore / hitReason 并<b>按分降序排列</b>，但不做截断。
     *
     * <p>截断（{@code limit(topK)}）自 C2 起归属 {@link ThresholdFilterPostProcessor}
     * （链末位），实现「先筛后取前 K」：被阈值否掉的席位可由更靠后的候选回填，且
     * {@code rerank.enabled=false} 时链上依然存在截断点。本处理器只负责排序语义。</p>
     */
    @Override
    public List<SearchResult> process(List<SearchResult> inputs, SearchContext context) {
        boolean effectiveEnabled = context.config() == null ? enabled : context.config().rerankEnabled();
        boolean effectiveCrossEncoder = context.config() == null
                ? crossEncoderEnabled
                : context.config().crossEncoderEnabled();
        if (!effectiveEnabled || inputs == null || inputs.isEmpty()) {
            return inputs == null ? List.of() : List.copyOf(inputs);
        }

        Set<String> queryTokens = tokenize(context.effectiveQuery());

        // 语义分量归一路径：只有向量通道的命中带 cosine 相似度。关键词通道的 score 是
        // 归一 ts_rank，量纲完全不同，绝不能冒充语义分（旧实现对 score=null 的结果回退
        // rawScore 充当语义分，与 cosine 直接混算）。去重合并后，双通道共同命中的切片
        // 即使主通道是 keyword，其向量侧 cosine 仍保留在 channelScores 里——这里按
        // scoreFrom(vector) 取证，而不是主通道身份，共同命中不再被当成「无语义证据」。
        DoubleSummaryStatistics semanticStats = inputs.stream()
                .map(r -> r.scoreFrom(VectorSearchChannel.CHANNEL_NAME))
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .summaryStatistics();

        // cross-encoder 精排：配置开启且客户端可用时，用「query+候选文本」成对打分替代
        // 向量 cosine 启发式作为语义分量来源（对所有通道统一适用，不再只有向量通道有语义证据）。
        Map<Integer, Double> crossEncoderScores = tryCrossEncoderRerank(inputs, context, effectiveCrossEncoder);
        if (crossEncoderScores != null) {
            // 向链路下游广播 CE 实际生效：ThresholdFilterPostProcessor 据此切换阈值量纲
            context.addFlag(SearchContext.FLAG_CROSS_ENCODER);
        }
        if (effectiveCrossEncoder && crossEncoderScores == null) {
            // cross-encoder 启用但调用失败（供应商异常/超时）：保持上游（去重后）排序，
            // 不做启发式重排——2026-09-27 线上消融证明启发式重排 recall 为负收益
            // （0.906 vs 无重排 0.969），失败时退回启发式等于主动降级检索质量。
            // 截断交给链末位的 ThresholdFilterPostProcessor。
            log.warn("cross-encoder rerank enabled but unavailable, falling back to un-reranked order");
            return List.copyOf(inputs);
        }

        List<SearchResult> inputsList = List.copyOf(inputs);

        // RRF 模式：先算所有候选的跨通道 RRF 原始分，再按候选集最大值归一到 [0,1]。
        // 归一化解决「1/61 ≈ 0.016 与 cosine/CE 的 [0,1] 不可比」的量纲问题；
        // 归一后最佳候选恒为 1.0，阈值需按该量纲重新标定（配置注释已说明）。
        Map<String, Map<Long, Integer>> channelRanks = fusionMode == FusionMode.RRF
                ? buildChannelRanks(inputsList)
                : Map.of();
        double[] rawRrf = new double[inputsList.size()];
        double maxRrf = 0.0;
        if (fusionMode == FusionMode.RRF) {
            for (int index = 0; index < inputsList.size(); index++) {
                rawRrf[index] = computeRrfScore(inputsList.get(index), channelRanks);
                maxRrf = Math.max(maxRrf, rawRrf[index]);
            }
        }

        for (int index = 0; index < inputsList.size(); index++) {
            SearchResult result = inputsList.get(index);
            DocumentChunk chunk = result.chunk();
            double semanticScore = crossEncoderScores != null
                    ? crossEncoderScores.getOrDefault(index, 0.0)
                    : normalizedSemanticScore(result, semanticStats);
            // 词法分量归一路径：computeLexicalScore 是命中 token 占比，天然 ∈ [0,1]，无需再归一。
            double lexicalScore = computeLexicalScore(queryTokens, chunk);
            double rerankScore;
            if (fusionMode == FusionMode.RRF) {
                rerankScore = maxRrf > 0 ? rawRrf[index] / maxRrf : 0.0;
            } else {
                // 加权模式：两路权重已归一到 1，不再有隐式 RRF 分量
                rerankScore = semanticScore * semanticWeight + lexicalScore * lexicalWeight;
            }
            chunk.setRerankScore(rerankScore);
            chunk.setHitReason(buildHitReason(chunk, context, lexicalScore, result, crossEncoderScores != null));
        }

        // 只排序不截断：截断在 ThresholdFilterPostProcessor（先筛后取前 K）
        return inputsList.stream()
                .sorted(Comparator
                        .comparing(SearchResult::chunk,
                                Comparator.comparing(DocumentChunk::getRerankScore,
                                        Comparator.nullsLast(Comparator.reverseOrder())))
                        .thenComparing(SearchResult::rawScore, Comparator.reverseOrder()))
                .toList();
    }

    /**
     * 调用 cross-encoder 重排模型给候选打分。
     *
     * @return index → 相关度分（bge-reranker 的 sigmoid 输出，∈[0,1]）；不可用或失败返回 null（走启发式）
     */
    private Map<Integer, Double> tryCrossEncoderRerank(List<SearchResult> inputs,
                                                       SearchContext context,
                                                       boolean effectiveCrossEncoder) {
        if (!effectiveCrossEncoder || rerankClient == null || !rerankClient.isAvailable() || inputs.size() < 2) {
            return null;
        }
        Map<Integer, Double> cachedScores = new HashMap<>();
        if (crossEncoderCacheSize > 0) {
            boolean allCached = true;
            for (int index = 0; index < inputs.size(); index++) {
                Double cached = crossEncoderCache.get(cacheKey(context.effectiveQuery(), inputs.get(index).chunkId()));
                if (cached == null) {
                    allCached = false;
                    break;
                }
                cachedScores.put(index, cached);
            }
            if (allCached && cachedScores.size() == inputs.size()) {
                log.info("cross-encoder cache hit: candidates={}, queryLength={}",
                        inputs.size(), context.effectiveQuery().length());
                return cachedScores;
            }
        }
        List<String> documents = inputs.stream()
                .map(result -> {
                    DocumentChunk chunk = result.chunk();
                    String name = chunk.getDocumentName() == null ? "" : chunk.getDocumentName() + "\n";
                    return name + chunk.getChunkText();
                })
                .toList();
        try {
            long start = System.currentTimeMillis();
            List<RerankClient.RerankResult> results =
                    rerankClient.rerank(context.effectiveQuery(), documents, inputs.size());
            Map<Integer, Double> scores = new java.util.HashMap<>();
            for (RerankClient.RerankResult result : results) {
                scores.put(result.index(), result.score());
                if (crossEncoderCacheSize > 0 && result.index() >= 0 && result.index() < inputs.size()) {
                    Long chunkId = inputs.get(result.index()).chunkId();
                    if (chunkId != null) {
                        crossEncoderCache.put(cacheKey(context.effectiveQuery(), chunkId), result.score());
                    }
                }
            }
            log.info("cross-encoder rerank applied: provider={}, candidates={}, took={}ms",
                    rerankClient.name(), inputs.size(), System.currentTimeMillis() - start);
            return scores;
        } catch (Exception ex) {
            log.warn("cross-encoder rerank failed, falling back to heuristic rerank: {}", ex.getMessage());
            return null;
        }
    }

    /**
     * 语义分归一：向量通道命中（无论是否为主通道——去重合并后双通道命中保留全部身份）
     * 的 cosine 在候选集内 min-max 归一到 [0,1]；无向量证据的命中记 0，不冒充语义分。
     */
    private double normalizedSemanticScore(SearchResult result, DoubleSummaryStatistics stats) {
        Double score = result.scoreFrom(VectorSearchChannel.CHANNEL_NAME);
        if (score == null) {
            return 0.0;
        }
        double min = stats.getMin();
        double max = stats.getMax();
        if (max <= min) {
            // 候选集中语义分全部相同（或只有一个向量结果），无法区分高低，给满分避免误伤
            return 1.0;
        }
        return (score - min) / (max - min);
    }

    /**
     * 预聚合每个通道内的排名：channel → (chunkId → rank)。
     *
     * <p>排名口径与 {@link DedupPostProcessor} 一致：严格大于者 +1（标准竞赛排名）。
     * 旧实现为每个候选、每个通道各扫一遍全量候选，整体 O(n³)；预聚合后为 O(n²)，
     * 且同一套排名同时供所有候选使用，避免浮点边界下互相矛盾。</p>
     */
    private Map<String, Map<Long, Integer>> buildChannelRanks(List<SearchResult> all) {
        Map<String, List<Map.Entry<Long, Double>>> byChannel = new HashMap<>();
        for (SearchResult result : all) {
            for (Map.Entry<String, Double> hit : result.channelScores().entrySet()) {
                byChannel.computeIfAbsent(hit.getKey(), key -> new ArrayList<>())
                        .add(Map.entry(result.chunkId(), hit.getValue()));
            }
        }
        Map<String, Map<Long, Integer>> ranks = new HashMap<>();
        for (Map.Entry<String, List<Map.Entry<Long, Double>>> entry : byChannel.entrySet()) {
            List<Map.Entry<Long, Double>> channelHits = entry.getValue();
            Map<Long, Integer> rankMap = new HashMap<>();
            for (Map.Entry<Long, Double> hit : channelHits) {
                int rank = 1;
                for (Map.Entry<Long, Double> other : channelHits) {
                    if (other.getValue() > hit.getValue()) {
                        rank++;
                    }
                }
                rankMap.put(hit.getKey(), rank);
            }
            ranks.put(entry.getKey(), rankMap);
        }
        return ranks;
    }

    /**
     * 真 RRF：对切片的<strong>每个</strong>命中通道求 1/(k + 通道内排名) 再求和——
     * 跨通道共同命中得到证据叠加（双通道 ≈ 2×单通道），符合 Reciprocal Rank Fusion 的定义。
     */
    private String cacheKey(String query, Long chunkId) {
        return (query == null ? "" : query) + "|" + chunkId;
    }

    private double computeRrfScore(SearchResult target, Map<String, Map<Long, Integer>> channelRanks) {
        double rrf = 0.0;
        for (Map.Entry<String, Double> hit : target.channelScores().entrySet()) {
            Integer rank = channelRanks.getOrDefault(hit.getKey(), Map.of()).get(target.chunkId());
            if (rank != null) {
                rrf += 1.0 / (RRF_K + rank);
            }
        }
        return rrf;
    }

    private double computeLexicalScore(Set<String> queryTokens, DocumentChunk chunk) {
        if (queryTokens.isEmpty()) {
            return 0.0;
        }
        Set<String> chunkTokens = tokenize((chunk.getDocumentName() == null ? "" : chunk.getDocumentName())
                + " " + chunk.getChunkText());
        if (chunkTokens.isEmpty()) {
            return 0.0;
        }
        long hitCount = queryTokens.stream().filter(chunkTokens::contains).count();
        return hitCount / (double) queryTokens.size();
    }

    private Set<String> tokenize(String text) {
        if (!StringUtils.hasText(text)) {
            return Set.of();
        }
        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        Matcher matcher = TOKEN_PATTERN.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String token = matcher.group().trim();
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private String buildHitReason(DocumentChunk chunk, SearchContext context, double lexicalScore,
                                  SearchResult result, boolean crossEncoderActive) {
        List<String> reasons = new java.util.ArrayList<>();
        if (crossEncoderActive) {
            // cross-encoder 模式：语义分量来自重排模型而非向量 cosine，
            // 此时「向量相似度高于阈值」的表述是错的（真正过阈值的是融合后的 rerankScore）
            reasons.add("cross-encoder 重排分 " + formatDecimal(chunk.getRerankScore())
                    + "，关键词匹配度 " + formatDecimal(lexicalScore));
        } else {
            Double vectorScore = result.scoreFrom(VectorSearchChannel.CHANNEL_NAME);
            if (vectorScore != null) {
                // 只呈现证据值，不断言「高于阈值」：阈值门槛作用于融合分，且由
                // ThresholdFilterPostProcessor 按量纲分标定，对关键词独有命中并不适用
                reasons.add("向量相似度 " + formatDecimal(vectorScore));
            }
            if (chunk.getRerankScore() != null) {
                reasons.add("重排分 " + formatDecimal(chunk.getRerankScore())
                        + "，关键词匹配度 " + formatDecimal(lexicalScore));
            }
        }
        // 列出全部命中通道：双通道共同命中是跨通道证据，对调试可见
        reasons.add("召回通道: " + String.join("+", result.channelScores().keySet()));
        if (!context.originalQuery().equals(context.effectiveQuery())) {
            reasons.add("检索改写：\"" + context.originalQuery() + "\" -> \"" + context.effectiveQuery() + "\"");
        }
        return String.join("；", reasons);
    }

    private double normalizeWeight(double weight) {
        if (weight < 0) return 0.0;
        if (weight > 1) return 1.0;
        return weight;
    }

    private String formatDecimal(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }
}