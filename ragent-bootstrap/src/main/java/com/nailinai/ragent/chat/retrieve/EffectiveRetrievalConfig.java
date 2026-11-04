package com.nailinai.ragent.chat.retrieve;

/**
 * 一次检索实际使用的参数（全局默认 + 每 KB 覆盖 + 请求显式值合并后的结果）。
 *
 * <p>由 {@code KbRetrievalConfigService} 解析；通道/后处理器只读本对象，
 * 不再各自回查配置，避免同一次检索内多个类看到不同版本。</p>
 */
public record EffectiveRetrievalConfig(
        int topK,
        double scoreThreshold,
        boolean queryRewriteEnabled,
        boolean vectorEnabled,
        boolean keywordEnabled,
        double keywordMinScore,
        int diversityMaxPerDoc,
        boolean rerankEnabled,
        int candidateMultiplier,
        boolean crossEncoderEnabled,
        double crossEncoderMinFusedScore,
        boolean contextExpansionEnabled,
        int contextExpansionWindow
) {

    /** 通道需要的覆盖项：null 表示沿用通道自身配置（兼容旧调用点/单测）。 */
    public RetrievalOptions options() {
        return new RetrievalOptions(vectorEnabled, keywordEnabled, candidateMultiplier);
    }
}