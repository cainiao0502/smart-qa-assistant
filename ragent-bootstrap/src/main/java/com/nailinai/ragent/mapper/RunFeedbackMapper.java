package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.RunFeedback;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface RunFeedbackMapper {

    @Insert("""
            INSERT INTO run_feedback (run_id, user_id, rating, reason_codes, comment)
            VALUES (#{runId}, #{userId}, #{rating}, CAST(#{reasonCodesJson} AS jsonb), #{comment})
            ON CONFLICT (user_id, run_id) DO UPDATE
            SET rating = EXCLUDED.rating,
                reason_codes = EXCLUDED.reason_codes,
                comment = EXCLUDED.comment,
                updated_at = CURRENT_TIMESTAMP
            """)
    int upsert(RunFeedback feedback);

    @Select("""
            SELECT id, run_id AS runId, user_id AS userId, rating,
                   reason_codes::text AS reasonCodesJson, comment,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM run_feedback
            WHERE run_id = #{runId} AND user_id = #{userId}
            """)
    RunFeedback selectByRunAndUser(@Param("runId") String runId, @Param("userId") Long userId);

    /**
     * 负反馈候选：join agent_run 取问题与最终回答，供离线评估集回流。
     * 只导出当前知识库/时间范围内的数据，避免把全量用户反馈一次性拉出。
     */
    @Select("""
            SELECT f.run_id AS "runId",
                   f.rating AS "rating",
                   f.reason_codes::text AS "reasonCodesJson",
                   f.comment AS "comment",
                   r.user_goal AS "question",
                   r.final_answer AS "answer",
                   r.kb_id AS "kbId",
                   f.created_at AS "createdAt"
            FROM run_feedback f
            INNER JOIN agent_run r ON r.run_id = f.run_id
            WHERE f.rating = -1 AND f.created_at >= #{since}
            ORDER BY f.created_at DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> selectNegativeCandidates(@Param("since") LocalDateTime since,
                                                       @Param("limit") int limit);
}