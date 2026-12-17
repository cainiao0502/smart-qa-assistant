package com.nailinai.ragent.chat.retrieve;

import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.mapper.DocumentChunkMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class KeywordSearchChannel implements SearchChannel {

    public static final String CHANNEL_NAME = "keyword";
    private static final Logger log = LoggerFactory.getLogger(KeywordSearchChannel.class);
    private final DocumentChunkMapper documentChunkMapper;
    private final boolean enabled;
    private final int candidateMultiplier;
    /**
     * 是否按候选集最大值归一到 [0,1]。
     *
     * <p>默认 false：使用 ts_rank_cd 绝对分。归一化会让「本批最差」恒为 0、
     * 「本批最好」恒为 1，阈值语义随候选集漂移；绝对分才能按量纲标定门槛。
     * 保留开关是为了兼容旧评估口径。</p>
     */
    private final boolean normalizeByMax;

    /** 单测/旧调用点兼容（默认绝对分） */
    public KeywordSearchChannel(DocumentChunkMapper documentChunkMapper,
                                boolean enabled,
                                int candidateMultiplier) {
        this(documentChunkMapper, enabled, candidateMultiplier, false);
    }

    @Autowired
    public KeywordSearchChannel(DocumentChunkMapper documentChunkMapper,
                                @Value("${app.rag.channel.keyword.enabled:true}") boolean enabled,
                                @Value("${app.rag.rerank.candidate-multiplier:3}") int candidateMultiplier,
                                @Value("${app.rag.channel.keyword.normalize-by-max:false}") boolean normalizeByMax) {
        this.documentChunkMapper = documentChunkMapper;
        this.enabled = enabled;
        this.candidateMultiplier = Math.max(1, candidateMultiplier);
        this.normalizeByMax = normalizeByMax;
    }

    @Override
    public String name() {
        return CHANNEL_NAME;
    }

    @Override
    public List<SearchResult> search(SearchRequest request) {
        RetrievalOptions options = request.options();
        boolean effectiveEnabled = options == null ? enabled : options.keywordEnabledOr(enabled);
        List<Long> kbIds = request.resolvedKbIds();
        if (!effectiveEnabled || kbIds.isEmpty() || !StringUtils.hasText(request.effectiveQuery())) {
            return List.of();
        }

        // 分词与入库侧（chunk_tokens）共用 KeywordTokenizer：两侧契约，失配即静默零召回
        String tsQuery = KeywordTokenizer.toTsQueryOr(request.effectiveQuery());
        if (tsQuery == null) {
            return List.of();
        }

        int effectiveMultiplier = options == null
                ? candidateMultiplier
                : options.candidateMultiplierOr(candidateMultiplier);
        int candidateLimit = Math.max(request.topK(), request.topK() * effectiveMultiplier);

        try {
            // 走 GIN 索引（tsv @@ tsquery）+ ts_rank 评分，替代旧的 24 × ILIKE 全表扫描。
            // 旧实现对 chunk_tokens 为 NULL 的历史行无法命中——启动回填（ChunkTokenBackfillRunner）
            // 负责在服务前补齐。
            List<DocumentChunk> chunks = kbIds.size() == 1
                    ? documentChunkMapper.selectTopKByKeyword(
                            kbIds.get(0),
                            tsQuery,
                            request.documentIds(),
                            normalizeFileTypes(request.fileTypes()),
                            normalizeKeyword(request.documentNameKeyword()),
                            candidateLimit,
                            request.ownerUserId())
                    : documentChunkMapper.selectTopKByKeywordInKbs(
                            kbIds,
                            tsQuery,
                            request.documentIds(),
                            normalizeFileTypes(request.fileTypes()),
                            normalizeKeyword(request.documentNameKeyword()),
                            candidateLimit,
                            request.ownerUserId());

            double maxRank = normalizeByMax
                    ? chunks.stream()
                            .map(DocumentChunk::getScore)
                            .filter(score -> score != null && score > 0)
                            .mapToDouble(Double::doubleValue)
                            .max()
                            .orElse(1.0)
                    : 1.0;

            List<SearchResult> results = new ArrayList<>(chunks.size());
            for (DocumentChunk chunk : chunks) {
                double rawScore = chunk.getScore() == null ? 0.0 : chunk.getScore();
                double score = normalizeByMax && maxRank > 0 ? rawScore / maxRank : rawScore;
                results.add(SearchResult.of(CHANNEL_NAME, chunk, score));
            }
            return results;
        } catch (RuntimeException ex) {
            log.warn("keyword search failed for kbId={}, query={}: {}",
                    request.kbId(), request.effectiveQuery(), ex.getMessage());
            // 交给 MultiChannelRetriever 记为 degraded；返回空列表会被误判为「通道正常但无命中」
            throw new IllegalStateException("keyword channel failed: " + ex.getMessage(), ex);
        }
    }

    private List<String> normalizeFileTypes(List<String> fileTypes) {
        if (fileTypes == null || fileTypes.isEmpty()) {
            return null;
        }
        List<String> normalized = fileTypes.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .map(value -> value.toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
        return normalized.isEmpty() ? null : normalized;
    }

    private String normalizeKeyword(String keyword) {
        if (!StringUtils.hasText(keyword)) {
            return null;
        }
        return keyword.trim();
    }
}
