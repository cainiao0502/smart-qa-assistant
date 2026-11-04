package com.nailinai.ragent.eval;

import java.util.List;

/**
 * RAG 评估集中的单条查询。
 *
 * <p>旧字段（question / expectedDocuments / topK）保持兼容；新增字段全部可选，
 * 用于评估集扩容后的分层统计与生成质量评估：</p>
 *
 * @param question          用户问题（检索输入）
 * @param expectedDocuments 期望命中的文档名关键词（与 {@code document_name} 做包含匹配）
 * @param topK              该条查询的召回数量；为空时使用评估集全局 topK
 * @param id                稳定标识（分层统计/回归对比用）
 * @param expectedChunks    期望命中的切片文本关键词（可选，用于 chunk 级指标）
 * @param expectedAnswer    参考答案（可选，用于 answer correctness）
 * @param category          single_hop / multi_hop / table / negative / paraphrase / ...
 * @param difficulty        easy / medium / hard
 */
public record RagEvaluationQuery(
        String question,
        List<String> expectedDocuments,
        Integer topK,
        String id,
        List<String> expectedChunks,
        String expectedAnswer,
        String category,
        String difficulty
) {

    public RagEvaluationQuery {
        expectedDocuments = expectedDocuments == null ? List.of() : List.copyOf(expectedDocuments);
        expectedChunks = expectedChunks == null ? List.of() : List.copyOf(expectedChunks);
        category = category == null ? "unspecified" : category;
        difficulty = difficulty == null ? "unspecified" : difficulty;
    }

    /** 兼容旧评估集与既有单测的三参构造 */
    public RagEvaluationQuery(String question, List<String> expectedDocuments, Integer topK) {
        this(question, expectedDocuments, topK, null, List.of(), null, "unspecified", "unspecified");
    }
}