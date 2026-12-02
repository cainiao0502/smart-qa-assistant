package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.AgentStepEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Delete;

import java.util.List;

@Mapper
public interface AgentStepMapper {

    @Insert("""
            INSERT INTO agent_step (run_id, step_index, step_type, tool_name, tool_call_id, arguments_json, reason, observation_summary, status, duration_ms, idempotency_key)
            VALUES (#{runId}, #{stepIndex}, #{stepType}, #{toolName}, #{toolCallId}, CAST(#{argumentsJson} AS jsonb), #{reason}, #{observationSummary}, #{status}, #{durationMs}, #{idempotencyKey})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AgentStepEntity agentStep);

    @Select("""
            SELECT id,
                   run_id AS runId,
                   step_index AS stepIndex,
                   step_type AS stepType,
                   tool_name AS toolName,
                   tool_call_id AS toolCallId,
                   arguments_json::text AS argumentsJson,
                   reason,
                   observation_summary AS observationSummary,
                   status,
                   duration_ms AS durationMs,
                   idempotency_key AS idempotencyKey,
                   created_at AS createdAt,
                   updated_at AS updatedAt
            FROM agent_step
            WHERE run_id = #{runId}
            ORDER BY step_index ASC, id ASC
            """)
    List<AgentStepEntity> selectByRunId(String runId);

    /**
     * 批量取多个 run 的步骤：会话详情页一次加载 N 条助手消息时，
     * 逐条查询会变成 N 次往返。
     */
    @Select("""
            <script>
            SELECT id,
                   run_id AS runId,
                   step_index AS stepIndex,
                   step_type AS stepType,
                   tool_name AS toolName,
                   tool_call_id AS toolCallId,
                   arguments_json::text AS argumentsJson,
                   reason,
                   observation_summary AS observationSummary,
                   status,
                   duration_ms AS durationMs,
                   idempotency_key AS idempotencyKey,
                   created_at AS createdAt,
                   updated_at AS updatedAt
            FROM agent_step
            WHERE run_id IN
            <foreach collection="runIds" item="runId" open="(" separator="," close=")">
                #{runId}
            </foreach>
            ORDER BY run_id, step_index ASC, id ASC
            </script>
            """)
    List<AgentStepEntity> selectByRunIds(@org.apache.ibatis.annotations.Param("runIds") List<String> runIds);

    @Delete("""
            DELETE FROM agent_step
            WHERE run_id IN (SELECT run_id FROM agent_run WHERE kb_id = #{kbId})
            """)
    int deleteByKbId(Long kbId);
}
