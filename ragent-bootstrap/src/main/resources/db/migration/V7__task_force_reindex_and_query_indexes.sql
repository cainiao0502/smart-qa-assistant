-- ============================================================================
-- V7：文档任务 force_reindex 标记 + 会话/运行查询的复合索引。
--
-- 1) document_task.force_reindex：worker 领取任务后据此决定是否跳过
--    「文档已 INDEXED」的短路，避免普通索引重复解析 + 重新 embedding。
-- 2) 索引针对实际查询模式：
--    - listSessions: chat_message(owner_user_id) 分组取会话、按 created_at 排序
--    - 会话标题子查询: chat_message(session_id, created_at, id) 取首条用户消息
--    - 用量报表: agent_run(owner_user_id, created_at) / agent_run(created_at) 范围聚合
--
-- 说明：普通 CREATE INDEX 会在建索引期间持有写锁；数据量大时应改在维护窗口执行，
-- 或由 DBA 用 CONCURRENTLY 预先创建（本迁移保留 IF NOT EXISTS 以保持幂等）。
-- ============================================================================

ALTER TABLE document_task
    ADD COLUMN IF NOT EXISTS force_reindex BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_chat_message_owner_session_created
    ON chat_message (owner_user_id, session_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_chat_message_session_created
    ON chat_message (session_id, created_at, id);

CREATE INDEX IF NOT EXISTS idx_agent_run_owner_created
    ON agent_run (owner_user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_run_created
    ON agent_run (created_at DESC);
