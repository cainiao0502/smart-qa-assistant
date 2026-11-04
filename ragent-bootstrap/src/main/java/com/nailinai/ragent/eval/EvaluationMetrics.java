package com.nailinai.ragent.eval;

/**
 * 检索质量指标。
 *
 * <p>文档级指标：以「检索命中的文档名是否包含期望文档名」为相关性判定。</p>
 *
 * <ul>
 *   <li>{@code recallAtK} = hitCount / expectedCount（期望为空时定义为 1.0）</li>
 *   <li>{@code precisionAtK} = hitCount / retrievedCount（无返回时定义为 0.0）</li>
 *   <li>{@code mrrAtK} = 首个相关文档排名的倒数（无命中记 0）</li>
 *   <li>{@code ndcgAtK} = DCG@k / IDCG@k（二值相关性；期望为空时定义为 1.0）</li>
 * </ul>
 *
 * <p>recall/precision 按汇总口径（micro）计算；MRR/NDCG 是逐查询指标，
 * {@link EvaluationReport#aggregate} 里取各查询均值（macro）。</p>
 */
public record EvaluationMetrics(
        int hitCount,
        int expectedCount,
        int retrievedCount,
        double recallAtK,
        double precisionAtK,
        double mrrAtK,
        double ndcgAtK
) {

    public static EvaluationMetrics of(int hitCount, int expectedCount, int retrievedCount) {
        return of(hitCount, expectedCount, retrievedCount, 0.0, 0.0);
    }

    public static EvaluationMetrics of(int hitCount,
                                       int expectedCount,
                                       int retrievedCount,
                                       double mrrAtK,
                                       double ndcgAtK) {
        double recall = expectedCount == 0 ? 1.0 : (double) hitCount / expectedCount;
        double precision = retrievedCount == 0 ? 0.0 : (double) hitCount / Math.max(retrievedCount, 1);
        return new EvaluationMetrics(
                hitCount, expectedCount, retrievedCount,
                clamp(recall), clamp(precision), clamp(mrrAtK), clamp(ndcgAtK));
    }

    public static EvaluationMetrics empty() {
        return new EvaluationMetrics(0, 0, 0, 0.0, 0.0, 0.0, 0.0);
    }

    private static double clamp(double value) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }
}