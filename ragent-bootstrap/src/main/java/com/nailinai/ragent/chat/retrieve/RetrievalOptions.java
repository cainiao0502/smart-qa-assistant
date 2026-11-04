package com.nailinai.ragent.chat.retrieve;

/**
 * 检索通道需要的一次性覆盖项。
 *
 * <p>字段可为 null：旧调用点（评估/单测）不传覆盖，通道沿用自身注入的全局配置。
 * 生产链路由 {@link EffectiveRetrievalConfig#options()} 传入非空值。</p>
 */
public record RetrievalOptions(
        Boolean vectorEnabled,
        Boolean keywordEnabled,
        Integer candidateMultiplier
) {

    public boolean vectorEnabledOr(boolean fallback) {
        return vectorEnabled == null ? fallback : vectorEnabled;
    }

    public boolean keywordEnabledOr(boolean fallback) {
        return keywordEnabled == null ? fallback : keywordEnabled;
    }

    public int candidateMultiplierOr(int fallback) {
        return candidateMultiplier == null ? Math.max(1, fallback) : Math.max(1, candidateMultiplier);
    }
}