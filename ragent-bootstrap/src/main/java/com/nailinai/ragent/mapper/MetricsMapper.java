package com.nailinai.ragent.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 仪表盘聚合查询。
 *
 * <p>全部走只读聚合，不引入新表：运行数据在 agent_run，反馈在 run_feedback。
 * 时间桶用 {@code date_trunc(#{bucket}, created_at)}——bucket 由服务层白名单校验，
 * 且作为参数绑定（不是字符串拼接），不存在注入面。</p>
 *
 * <p>口径说明：completed 包含 SUCCESS / PARTIAL / CANCELLED（有产出的结束），
 * failed 只算 FAILED；INTERRUPTED / RUNNING 两者都不计，避免把「中断待恢复」误算成失败。</p>
 */
@Mapper
public interface MetricsMapper {

    @Select("""
            SELECT COUNT(*) AS "runs",
                   COUNT(*) FILTER (WHERE status IN ('SUCCESS', 'PARTIAL', 'CANCELLED')) AS "completed",
                   COUNT(*) FILTER (WHERE status = 'FAILED') AS "failed",
                   COALESCE(SUM(input_tokens), 0) AS "inputTokens",
                   COALESCE(SUM(output_tokens), 0) AS "outputTokens",
                   COALESCE(SUM(cost_usd), 0) AS "costUsd",
                   COALESCE(AVG(duration_ms), 0) AS "avgDurationMs",
                   COALESCE(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY duration_ms), 0) AS "p95DurationMs"
            FROM agent_run
            WHERE created_at >= #{from} AND created_at < #{to}
            """)
    Map<String, Object> selectRunOverview(@Param("from") LocalDateTime from,
                                          @Param("to") LocalDateTime to);

    @Select("""
            SELECT COUNT(*) FILTER (WHERE rating = 1) AS "positive",
                   COUNT(*) FILTER (WHERE rating = -1) AS "negative"
            FROM run_feedback
            WHERE created_at >= #{from} AND created_at < #{to}
            """)
    Map<String, Object> selectFeedbackOverview(@Param("from") LocalDateTime from,
                                               @Param("to") LocalDateTime to);

    @Select("""
            SELECT COUNT(*) AS "runs",
                   COALESCE(SUM(input_tokens), 0) AS "inputTokens",
                   COALESCE(SUM(output_tokens), 0) AS "outputTokens",
                   COALESCE(SUM(cost_usd), 0) AS "costUsd",
                   COALESCE(AVG(duration_ms), 0) AS "avgDurationMs",
                   COALESCE(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY duration_ms), 0) AS "p95DurationMs"
            FROM agent_run
            WHERE owner_user_id = #{userId}
              AND created_at >= #{from} AND created_at < #{to}
            """)
    Map<String, Object> selectUserUsage(@Param("userId") Long userId,
                                        @Param("from") LocalDateTime from,
                                        @Param("to") LocalDateTime to);

    @Select("""
            SELECT date_trunc(#{bucket}, created_at) AS "bucket",
                   COUNT(*) AS "value"
            FROM agent_run
            WHERE created_at >= #{from} AND created_at < #{to}
            GROUP BY 1
            ORDER BY 1
            """)
    List<Map<String, Object>> selectRunCountSeries(@Param("bucket") String bucket,
                                                   @Param("from") LocalDateTime from,
                                                   @Param("to") LocalDateTime to);

    @Select("""
            SELECT date_trunc(#{bucket}, created_at) AS "bucket",
                   COALESCE(SUM(input_tokens), 0) + COALESCE(SUM(output_tokens), 0) AS "value"
            FROM agent_run
            WHERE created_at >= #{from} AND created_at < #{to}
            GROUP BY 1
            ORDER BY 1
            """)
    List<Map<String, Object>> selectTokenSeries(@Param("bucket") String bucket,
                                                @Param("from") LocalDateTime from,
                                                @Param("to") LocalDateTime to);

    @Select("""
            SELECT date_trunc(#{bucket}, created_at) AS "bucket",
                   COALESCE(SUM(cost_usd), 0) AS "value"
            FROM agent_run
            WHERE created_at >= #{from} AND created_at < #{to}
            GROUP BY 1
            ORDER BY 1
            """)
    List<Map<String, Object>> selectCostSeries(@Param("bucket") String bucket,
                                               @Param("from") LocalDateTime from,
                                               @Param("to") LocalDateTime to);

    @Select("""
            SELECT date_trunc(#{bucket}, created_at) AS "bucket",
                   COUNT(*) AS "value"
            FROM run_feedback
            WHERE created_at >= #{from} AND created_at < #{to}
            GROUP BY 1
            ORDER BY 1
            """)
    List<Map<String, Object>> selectFeedbackSeries(@Param("bucket") String bucket,
                                                   @Param("from") LocalDateTime from,
                                                   @Param("to") LocalDateTime to);
}