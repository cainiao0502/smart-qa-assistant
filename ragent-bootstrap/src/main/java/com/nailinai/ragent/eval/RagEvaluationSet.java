package com.nailinai.ragent.eval;

import java.util.List;

/**
 * RAG 评估集：一组带期望答案的查询，用于量化检索质量。
 *
 * @param kbId        评估目标知识库
 * @param topK        全局召回数量（单条查询未指定 topK 时使用）
 * @param queries     评估查询列表
 * @param version     评估集版本（结构/语料变更时递增，报告与基线可追溯）
 * @param description 评估集说明
 * @param corpus      语料文档名清单（与 seed.sql 的 document.name 对齐，防「评估集与库脱节」）
 */
public record RagEvaluationSet(
        Long kbId,
        Integer topK,
        List<RagEvaluationQuery> queries,
        String version,
        String description,
        List<String> corpus
) {

    public RagEvaluationSet {
        queries = queries == null ? List.of() : List.copyOf(queries);
        topK = topK == null ? 4 : topK;
        corpus = corpus == null ? List.of() : List.copyOf(corpus);
    }

    /** 兼容旧评估集与既有单测的三参构造 */
    public RagEvaluationSet(Long kbId, Integer topK, List<RagEvaluationQuery> queries) {
        this(kbId, topK, queries, null, null, List.of());
    }

    public int effectiveTopK(RagEvaluationQuery query) {
        return query.topK() == null ? topK : query.topK();
    }
}