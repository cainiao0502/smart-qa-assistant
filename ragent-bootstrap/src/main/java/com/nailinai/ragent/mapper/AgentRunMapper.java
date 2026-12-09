package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.AgentRunEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Delete;

import java.time.LocalDateTime;

@Mapper
public interface AgentRunMapper {

    @Insert("""
            INSERT INTO agent_run (run_id, session_id, kb_id, user_goal, status, final_answer, owner_user_id, trace_id, parent_run_id, heartbeat_at)
            VALUES (#{runId}, #{sessionId}, #{kbId}, #{userGoal}, #{status}, #{finalAnswer}, #{ownerUserId}, #{traceId}, #{parentRunId}, CURRENT_TIMESTAMP)
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AgentRunEntity agentRun);

    @Select("""
            SELECT id,
                   run_id AS runId,
                   session_id AS sessionId,
                   kb_id AS kbId,
                   user_goal AS userGoal,
                   status,
                   final_answer AS finalAnswer,
                   owner_user_id AS ownerUserId,
                   trace_id AS traceId,
                   parent_run_id AS parentRunId,
                   cost_usd AS costUsd,
                   heartbeat_at AS heartbeatAt,
                   resume_count AS resumeCount,
                   state_json::text AS stateJson,
                   duration_ms AS durationMs,
                   llm_calls AS llmCalls,
                   input_tokens AS inputTokens,
                   output_tokens AS outputTokens,
                   cached_tokens AS cachedTokens,
                   reasoning_tokens AS reasoningTokens,
                   created_at AS createdAt,
                   updated_at AS updatedAt
            FROM agent_run
            WHERE run_id = #{runId}
            """)
    AgentRunEntity selectByRunId(String runId);

    @Update("""
            UPDATE agent_run
            SET status = #{status},
                final_answer = #{finalAnswer},
                cost_usd = #{costUsd},
                duration_ms = #{durationMs},
                llm_calls = #{llmCalls},
                input_tokens = #{inputTokens},
                output_tokens = #{outputTokens},
                cached_tokens = #{cachedTokens},
                reasoning_tokens = #{reasoningTokens},
                updated_at = CURRENT_TIMESTAMP
            WHERE run_id = #{runId}
            """)
    int updateResult(AgentRunEntity agentRun);

    /** 写入可恢复快照并刷新心跳；步骤落库后调用，一次 UPDATE 完成两件事。 */
    @Update("""
            UPDATE agent_run
            SET state_json = CAST(#{stateJson} AS jsonb),
                heartbeat_at = #{heartbeatAt},
                updated_at = CURRENT_TIMESTAMP
            WHERE run_id = #{runId}
            """)
    int updateCheckpoint(@Param("runId") String runId,
                         @Param("stateJson") String stateJson,
                         @Param("heartbeatAt") LocalDateTime heartbeatAt);

    /** 恢复开始：把 run 重新置为 RUNNING，并累加恢复次数。
     *  <p>条件更新：只有仍处于 INTERRUPTED 的 run 才能被恢复。并发/跨实例的两个恢复请求
     *  只有一个能更新成功（返回 1），另一个返回 0 并由调用方转成 CONFLICT，
     *  避免同一 run 被从旧 checkpoint 重放两次。</p> */
    @Update("""
            UPDATE agent_run
            SET status = 'RUNNING',
                heartbeat_at = CURRENT_TIMESTAMP,
                resume_count = COALESCE(resume_count, 0) + 1,
                updated_at = CURRENT_TIMESTAMP
            WHERE run_id = #{runId}
              AND status = 'INTERRUPTED'
            """)
    int markResumed(@Param("runId") String runId);

    /**
     * 多实例/保守模式下的恢复：只把心跳超时的 RUNNING 视为中断。
     * 心跳由每个步骤的 checkpoint 刷新，长 LLM/工具调用最多几十秒，
     * stale-minutes 留足余量即可避免误伤仍在执行的实例。
     */
    @Update("""
            UPDATE agent_run
            SET status = 'INTERRUPTED',
                updated_at = CURRENT_TIMESTAMP
            WHERE status = 'RUNNING'
              AND (heartbeat_at IS NULL OR heartbeat_at < #{cutoff})
            """)
    int markStaleInterrupted(@Param("cutoff") LocalDateTime cutoff);

    /**
     * 单实例启动恢复：新 JVM 里不可能还有本进程的 RUNNING run，
     * 因此启动时可以直接全部标记为 INTERRUPTED（多实例部署必须关闭该模式）。
     */
    @Update("""
            UPDATE agent_run
            SET status = 'INTERRUPTED',
                updated_at = CURRENT_TIMESTAMP
            WHERE status = 'RUNNING'
            """)
    int markAllRunningInterrupted();

    @Delete("""
            DELETE FROM agent_run
            WHERE kb_id = #{kbId}
            """)
    int deleteByKbId(Long kbId);

    /** 历史数据补领：把无主运行归给指定用户。只影响 owner 为 NULL 的行。 */
    @Update("""
            UPDATE agent_run
            SET owner_user_id = #{userId},
                updated_at = CURRENT_TIMESTAMP
            WHERE owner_user_id IS NULL
            """)
    int claimOwnerless(@Param("userId") Long userId);
}
