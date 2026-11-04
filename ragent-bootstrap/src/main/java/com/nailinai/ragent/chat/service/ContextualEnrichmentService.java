package com.nailinai.ragent.chat.service;

/**
 * Contextual Retrieval（Anthropic 方案）：为每个切片生成 50-100 token 的文档级上下文，
 * 前置到 embedding 与关键词索引输入中，缓解「切片自身缺少指代/章节信息」。
 *
 * <p>默认关闭；失败时返回空串，调用方退化为原始切片，不阻断入库。</p>
 */
public interface ContextualEnrichmentService {

    /** @return 上下文文本；未启用/失败/空切片时返回空串 */
    String buildContext(String documentName, String documentText, String chunkText);
}