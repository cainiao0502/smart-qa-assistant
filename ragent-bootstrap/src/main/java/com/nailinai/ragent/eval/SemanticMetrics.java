package com.nailinai.ragent.eval;

/**
 * 语义级评估指标（LLM-as-judge，参考 RAGAS 指标定义）。
 *
 * <p>在文档级指标（recall@k / precision@k / MRR / NDCG）之上，
 * 用 LLM 对"问题 - 检索上下文 - 生成回答"三元组打分：</p>
 *
 * @param faithfulness      忠实度：回答是否严格基于检索上下文，未编造上下文之外的信息（0-1）
 * @param answerRelevancy   回答相关性：回答是否准确回应了用户问题（0-1）
 * @param contextPrecision  上下文精确率：检索到的切片中与问题相关的比例（0-1）
 * @param contextRecall     上下文召回率：参考答案中的关键断言被检索上下文覆盖的比例（0-1）
 * @param answerCorrectness 回答正确性：生成回答与参考答案的语义一致程度（0-1）
 */
public record SemanticMetrics(
        double faithfulness,
        double answerRelevancy,
        double contextPrecision,
        double contextRecall,
        double answerCorrectness
) {

    /** 兼容旧两指标调用点 */
    public SemanticMetrics(double faithfulness, double answerRelevancy) {
        this(faithfulness, answerRelevancy, 0.0, 0.0, 0.0);
    }

    public static SemanticMetrics empty() {
        return new SemanticMetrics(0.0, 0.0, 0.0, 0.0, 0.0);
    }
}