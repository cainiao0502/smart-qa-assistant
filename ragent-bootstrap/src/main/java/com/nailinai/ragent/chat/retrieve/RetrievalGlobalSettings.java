package com.nailinai.ragent.chat.retrieve;

import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 全局检索参数快照（{@code app.rag.*}）。
 *
 * <p>每 KB 覆盖为 null 的字段从这里取值；管理端「effective 预览」也用它作为底线。
 * 只读对象，启动后不变。</p>
 */
@Component
@Getter
public class RetrievalGlobalSettings {

    private final int topK;
    /** 由 reference-distance-threshold 换算：融合分下限 = 1 - distance。 */
    private final double scoreThreshold;
    private final boolean queryRewriteEnabled;
    private final boolean vectorEnabled;
    private final boolean keywordEnabled;
    private final double keywordMinScore;
    private final int diversityMaxPerDoc;
    private final boolean rerankEnabled;
    private final int candidateMultiplier;
    private final boolean crossEncoderEnabled;
    private final double crossEncoderMinFusedScore;
    private final boolean contextExpansionEnabled;
    private final int contextExpansionWindow;

    public RetrievalGlobalSettings(
            @Value("${app.rag.top-k:4}") int topK,
            @Value("${app.rag.reference-distance-threshold:0.6}") double referenceDistanceThreshold,
            @Value("${app.rag.query-rewrite.enabled:false}") boolean queryRewriteEnabled,
            @Value("${app.rag.channel.vector.enabled:true}") boolean vectorEnabled,
            @Value("${app.rag.channel.keyword.enabled:true}") boolean keywordEnabled,
            @Value("${app.rag.channel.keyword.min-score:0.0}") double keywordMinScore,
            @Value("${app.rag.diversity.max-per-doc:0}") int diversityMaxPerDoc,
            @Value("${app.rag.rerank.enabled:true}") boolean rerankEnabled,
            @Value("${app.rag.rerank.candidate-multiplier:3}") int candidateMultiplier,
            @Value("${app.rag.rerank.cross-encoder.enabled:false}") boolean crossEncoderEnabled,
            @Value("${app.rag.rerank.cross-encoder.min-fused-score:0.0}") double crossEncoderMinFusedScore,
            @Value("${app.rag.context-expansion.enabled:true}") boolean contextExpansionEnabled,
            @Value("${app.rag.context-expansion.window:1}") int contextExpansionWindow) {
        this.topK = clamp(topK, 1, 20);
        this.scoreThreshold = clamp(1 - referenceDistanceThreshold, 0.0, 1.0);
        this.queryRewriteEnabled = queryRewriteEnabled;
        this.vectorEnabled = vectorEnabled;
        this.keywordEnabled = keywordEnabled;
        this.keywordMinScore = Math.max(0.0, keywordMinScore);
        this.diversityMaxPerDoc = Math.max(0, diversityMaxPerDoc);
        this.rerankEnabled = rerankEnabled;
        this.candidateMultiplier = Math.max(1, candidateMultiplier);
        this.crossEncoderEnabled = crossEncoderEnabled;
        this.crossEncoderMinFusedScore = Math.max(0.0, crossEncoderMinFusedScore);
        this.contextExpansionEnabled = contextExpansionEnabled;
        this.contextExpansionWindow = Math.max(0, contextExpansionWindow);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}