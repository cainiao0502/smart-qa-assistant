package com.nailinai.ragent.mapper;

import com.nailinai.ragent.entity.DocumentTask;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 文档异步入库任务的数据库操作接口。
 */
@Mapper
public interface DocumentTaskMapper {

    /**
     * 插入一条任务记录。
     * 插入后自增主键会自动回填到 task.id，供调用方获取 taskId。
     */
    @Insert("""
            INSERT INTO document_task (doc_id, kb_id, status, progress, error_message,
                warning_message, parse_duration_ms, chunk_duration_ms, embed_duration_ms, index_duration_ms, retry_count, force_reindex)
            VALUES (#{docId}, #{kbId}, #{status}, #{progress}, #{errorMessage}, #{warningMessage},
                #{parseDurationMs}, #{chunkDurationMs}, #{embedDurationMs}, #{indexDurationMs}, #{retryCount},
                COALESCE(#{forceReindex}, FALSE))
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(DocumentTask task);

    /**
     * 按主键查询任务，前端轮询任务状态时使用。
     */
    @Select("""
            SELECT id, doc_id AS docId, kb_id AS kbId, status, progress,
                   error_message AS errorMessage,
                   warning_message AS warningMessage,
                   parse_duration_ms AS parseDurationMs,
                   chunk_duration_ms AS chunkDurationMs,
                   embed_duration_ms AS embedDurationMs,
                   index_duration_ms AS indexDurationMs,
                   retry_count AS retryCount,
                   lease_owner AS leaseOwner,
                   lease_until AS leaseUntil,
                   attempts,
                   next_attempt_at AS nextAttemptAt,
                   force_reindex AS forceReindex,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM document_task
            WHERE id = #{id}
            """)
    DocumentTask selectById(Long id);

    /**
     * 按文档 ID 查询最新一条任务记录，用于判断文档当前是否有正在执行的任务。
     */
    @Select("""
            SELECT id, doc_id AS docId, kb_id AS kbId, status, progress,
                   error_message AS errorMessage,
                   warning_message AS warningMessage,
                   parse_duration_ms AS parseDurationMs,
                   chunk_duration_ms AS chunkDurationMs,
                   embed_duration_ms AS embedDurationMs,
                   index_duration_ms AS indexDurationMs,
                   retry_count AS retryCount,
                   lease_owner AS leaseOwner,
                   lease_until AS leaseUntil,
                   attempts,
                   next_attempt_at AS nextAttemptAt,
                   force_reindex AS forceReindex,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM document_task
            WHERE doc_id = #{docId}
            ORDER BY id DESC
            LIMIT 1
            """)
    DocumentTask selectLatestByDocId(Long docId);

    /**
     * 查询需要重试或恢复的任务：
     * 1. FAILED 且 retry_count < maxRetry（自动重试）
     * 2. RUNNING/PENDING 且 updated_at 早于阈值（服务重启后卡住的任务恢复）
     */
    @Select("""
            SELECT id, doc_id AS docId, kb_id AS kbId, status, progress,
                   error_message AS errorMessage,
                   warning_message AS warningMessage,
                   parse_duration_ms AS parseDurationMs,
                   chunk_duration_ms AS chunkDurationMs,
                   embed_duration_ms AS embedDurationMs,
                   index_duration_ms AS indexDurationMs,
                   retry_count AS retryCount,
                   lease_owner AS leaseOwner,
                   lease_until AS leaseUntil,
                   attempts,
                   next_attempt_at AS nextAttemptAt,
                   force_reindex AS forceReindex,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM document_task
            WHERE (status = 'FAILED' AND retry_count < #{maxRetry})
               OR (status IN ('RUNNING', 'PENDING') AND updated_at < #{staleThreshold})
            ORDER BY id ASC
            LIMIT #{limit}
            """)
    List<DocumentTask> selectRetryCandidates(
            @org.apache.ibatis.annotations.Param("maxRetry") int maxRetry,
            @org.apache.ibatis.annotations.Param("staleThreshold") java.time.LocalDateTime staleThreshold,
            @org.apache.ibatis.annotations.Param("limit") int limit);

    /**
     * 更新任务的状态、进度和错误信息。
     * 异步执行过程中每完成一个步骤都会调用此方法更新进度。
     */
    @Update("""
            UPDATE document_task
            SET status = #{status},
                progress = #{progress},
                error_message = #{errorMessage},
                warning_message = #{warningMessage},
                parse_duration_ms = #{parseDurationMs},
                chunk_duration_ms = #{chunkDurationMs},
                embed_duration_ms = #{embedDurationMs},
                index_duration_ms = #{indexDurationMs},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(DocumentTask task);

    /**
     * 原子认领一个可重试的任务：重置为 PENDING 并递增 retry_count。
     *
     * <p>WHERE 条件与 selectRetryCandidates 的筛选一致：FAILED 且未超重试上限，
     * 或 RUNNING/PENDING 且已停滞。并发触发时只有一个调用方能认领成功（返回 1），
     * 状态已被其他调度方改变的任务返回 0，避免同一文档被两个执行流同时删建 chunk。
     */
    @Update("""
            UPDATE document_task
            SET status = 'PENDING',
                progress = 'PENDING',
                error_message = null,
                warning_message = null,
                retry_count = retry_count + 1,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
              AND ((status = 'FAILED' AND retry_count < #{maxRetry})
                OR (status IN ('RUNNING', 'PENDING') AND updated_at < #{staleThreshold}))
            """)
    int resetForRetry(Long id,
                      @org.apache.ibatis.annotations.Param("staleThreshold") java.time.LocalDateTime staleThreshold,
                      @org.apache.ibatis.annotations.Param("maxRetry") int maxRetry);

    /** 当前可领取的 outbox 任务数（与 claimNext 的 WHERE 条件保持一致）。 */
    @Select("""
            SELECT count(*)
            FROM document_task
            WHERE (status IN ('PENDING', 'FAILED')
                   OR (status = 'RUNNING' AND lease_until IS NOT NULL AND lease_until < CURRENT_TIMESTAMP))
              AND (next_attempt_at IS NULL OR next_attempt_at <= CURRENT_TIMESTAMP)
              AND (lease_until IS NULL OR lease_until < CURRENT_TIMESTAMP)
              AND COALESCE(attempts, 0) < #{maxAttempts}
            """)
    int countClaimable(@Param("maxAttempts") int maxAttempts);

    /**
     * outbox 领取：SKIP LOCKED 保证多实例下同一任务只被一个 worker 拿到。
     * 可领取状态：PENDING / FAILED（到期重试）/ RUNNING 且租约过期（宕机恢复）。
     */
    @Select("""
            WITH candidate AS (
                SELECT id FROM document_task
                WHERE (status IN ('PENDING', 'FAILED')
                       OR (status = 'RUNNING' AND lease_until IS NOT NULL AND lease_until < CURRENT_TIMESTAMP))
                  AND (next_attempt_at IS NULL OR next_attempt_at <= CURRENT_TIMESTAMP)
                  AND (lease_until IS NULL OR lease_until < CURRENT_TIMESTAMP)
                  AND COALESCE(attempts, 0) < #{maxAttempts}
                ORDER BY id
                FOR UPDATE SKIP LOCKED
                LIMIT 1
            )
            UPDATE document_task t
            SET status = 'RUNNING',
                progress = 'PENDING',
                error_message = NULL,
                warning_message = NULL,
                lease_owner = #{leaseOwner},
                lease_until = #{leaseUntil},
                attempts = COALESCE(t.attempts, 0) + 1,
                updated_at = CURRENT_TIMESTAMP
            FROM candidate c
            WHERE t.id = c.id
            RETURNING t.id, t.doc_id AS "docId", t.kb_id AS "kbId", t.status, t.progress,
                      t.retry_count AS "retryCount", t.attempts,
                      t.lease_owner AS "leaseOwner", t.lease_until AS "leaseUntil",
                      t.next_attempt_at AS "nextAttemptAt",
                      t.force_reindex AS "forceReindex",
                      t.created_at AS "createdAt", t.updated_at AS "updatedAt"
            """)
    DocumentTask claimNext(@Param("leaseOwner") String leaseOwner,
                           @Param("leaseUntil") java.time.LocalDateTime leaseUntil,
                           @Param("maxAttempts") int maxAttempts);

    @Update("""
            UPDATE document_task
            SET lease_until = #{leaseUntil},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id} AND lease_owner = #{leaseOwner} AND status = 'RUNNING'
            """)
    int renewLease(@Param("id") Long id,
                   @Param("leaseOwner") String leaseOwner,
                   @Param("leaseUntil") java.time.LocalDateTime leaseUntil);

    @Update("""
            UPDATE document_task
            SET lease_owner = NULL,
                lease_until = NULL,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id} AND lease_owner = #{leaseOwner}
            """)
    int clearLease(@Param("id") Long id, @Param("leaseOwner") String leaseOwner);

    @Update("""
            UPDATE document_task
            SET next_attempt_at = #{nextAttemptAt},
                lease_owner = NULL,
                lease_until = NULL,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int scheduleRetry(@Param("id") Long id,
                      @Param("nextAttemptAt") java.time.LocalDateTime nextAttemptAt);

    /** worker 捕获到未预期异常时兜底置失败，避免任务停在 RUNNING 等租约过期。 */
    @Update("""
            UPDATE document_task
            SET status = 'FAILED',
                progress = 'PENDING',
                error_message = #{errorMessage},
                warning_message = null,
                lease_owner = NULL,
                lease_until = NULL,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int failTask(@Param("id") Long id, @Param("errorMessage") String errorMessage);

    @Delete("""
            DELETE FROM document_task
            WHERE doc_id = #{docId}
            """)
    int deleteByDocId(Long docId);
}
