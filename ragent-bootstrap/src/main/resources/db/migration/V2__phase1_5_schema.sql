-- ============================================================================
--  V2：Phase 1-5 增量（可观测性/反馈/Contextual Retrieval/outbox/RBAC/审计/记忆）。
--
--  设计约束：
--  - 全部语句幂等（IF NOT EXISTS / DO 块条件判断），因此对「已有库 baseline 到 V1」
--    和「空库 V1 之后继续执行」都安全。
--  - 包含早期 DatabaseSchemaInitializer 负责的兼容补列，保证老库 baseline 后
--    仍能补齐缺失列（该初始化器现已默认关闭）。
--  - 本文件发布后不再修改；后续变更新增 V3、V4……
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 旧库兼容：document_chunk.chunk_tokens / tsv（早期版本基于 chunk_text，中文无效）
-- ---------------------------------------------------------------------------
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'document_chunk' AND column_name = 'chunk_tokens'
    ) THEN
        ALTER TABLE document_chunk ADD COLUMN chunk_tokens TEXT;
        ALTER TABLE document_chunk DROP COLUMN IF EXISTS tsv;
        ALTER TABLE document_chunk ADD COLUMN tsv tsvector
            GENERATED ALWAYS AS (to_tsvector('simple', coalesce(chunk_tokens, ''))) STORED;
    END IF;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_indexes WHERE indexname = 'idx_document_chunk_tsv'
    ) THEN
        CREATE INDEX idx_document_chunk_tsv ON document_chunk USING gin (tsv);
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 旧库兼容：chat_message / agent_run / knowledge_base 的归属与可空性
-- ---------------------------------------------------------------------------
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'chat_message' AND column_name = 'tool_calls_json'
    ) THEN
        ALTER TABLE chat_message ADD COLUMN tool_calls_json JSONB;
    END IF;
END $$;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'chat_message' AND column_name = 'kb_id' AND is_nullable = 'NO'
    ) THEN
        ALTER TABLE chat_message ALTER COLUMN kb_id DROP NOT NULL;
    END IF;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'chat_message' AND column_name = 'owner_user_id'
    ) THEN
        ALTER TABLE chat_message ADD COLUMN owner_user_id BIGINT;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_chat_message_owner ON chat_message (owner_user_id);

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'agent_run' AND column_name = 'kb_id' AND is_nullable = 'NO'
    ) THEN
        ALTER TABLE agent_run ALTER COLUMN kb_id DROP NOT NULL;
    END IF;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'agent_run' AND column_name = 'owner_user_id'
    ) THEN
        ALTER TABLE agent_run ADD COLUMN owner_user_id BIGINT;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_agent_run_owner ON agent_run (owner_user_id);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'knowledge_base' AND column_name = 'owner_user_id'
    ) THEN
        ALTER TABLE knowledge_base ADD COLUMN owner_user_id BIGINT;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_knowledge_base_owner ON knowledge_base (owner_user_id);

CREATE TABLE IF NOT EXISTS t_user (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(32) NOT NULL DEFAULT 'USER',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_t_user_username ON t_user (username);
CREATE INDEX IF NOT EXISTS idx_t_user_role ON t_user (role);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'document_task' AND column_name = 'retry_count'
    ) THEN
        ALTER TABLE document_task ADD COLUMN retry_count INT NOT NULL DEFAULT 0;
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- Phase 1：可观测性 / 成本 / run 快照
-- ---------------------------------------------------------------------------
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64);
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS cost_usd NUMERIC(12,6);
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS heartbeat_at TIMESTAMP;
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS resume_count INT NOT NULL DEFAULT 0;
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS state_json JSONB;
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS parent_run_id VARCHAR(64);

CREATE INDEX IF NOT EXISTS idx_agent_run_trace ON agent_run (trace_id);
CREATE INDEX IF NOT EXISTS idx_agent_run_parent ON agent_run (parent_run_id);

ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64);
ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS span_id VARCHAR(32);
ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS tool_call_id VARCHAR(64);
ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128);

CREATE INDEX IF NOT EXISTS idx_agent_step_trace ON agent_step (trace_id);

-- ---------------------------------------------------------------------------
-- Phase 1：回答反馈（同一用户对同一 run 只保留一条）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS run_feedback (
    id BIGSERIAL PRIMARY KEY,
    run_id VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    rating SMALLINT NOT NULL,
    reason_codes JSONB,
    comment TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_run_feedback_user UNIQUE (user_id, run_id)
);

CREATE INDEX IF NOT EXISTS idx_run_feedback_run ON run_feedback (run_id);
CREATE INDEX IF NOT EXISTS idx_run_feedback_created ON run_feedback (created_at);

-- ---------------------------------------------------------------------------
-- Phase 2：Contextual Retrieval 与切片元数据
-- ---------------------------------------------------------------------------
ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS context_header TEXT;
ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS metadata JSONB;

CREATE INDEX IF NOT EXISTS idx_document_chunk_metadata
    ON document_chunk USING gin (metadata);

-- ---------------------------------------------------------------------------
-- Phase 3.3：文档入库 outbox（租约领取 + 指数重试）
-- ---------------------------------------------------------------------------
ALTER TABLE document_task ADD COLUMN IF NOT EXISTS lease_owner VARCHAR(128);
ALTER TABLE document_task ADD COLUMN IF NOT EXISTS lease_until TIMESTAMP;
ALTER TABLE document_task ADD COLUMN IF NOT EXISTS attempts INT NOT NULL DEFAULT 0;
ALTER TABLE document_task ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMP;

CREATE INDEX IF NOT EXISTS idx_document_task_claim
    ON document_task (status, next_attempt_at, id)
    WHERE status IN ('PENDING', 'FAILED');

-- ---------------------------------------------------------------------------
-- Phase 3.5：审计日志
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS audit_log (
    id BIGSERIAL PRIMARY KEY,
    actor_user_id BIGINT,
    action VARCHAR(64) NOT NULL,
    resource_type VARCHAR(64),
    resource_id VARCHAR(128),
    args_hash VARCHAR(64),
    result_status VARCHAR(32),
    trace_id VARCHAR(64),
    detail JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_audit_actor_time ON audit_log (actor_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_action_time ON audit_log (action, created_at DESC);

-- ---------------------------------------------------------------------------
-- Phase 3.6：长期偏好记忆
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS user_memory (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    memory_type VARCHAR(32) NOT NULL DEFAULT 'fact',
    content TEXT NOT NULL,
    confidence NUMERIC(3,2) NOT NULL DEFAULT 0.80,
    source_run_id VARCHAR(64),
    last_used_at TIMESTAMP,
    expires_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_user_memory_user ON user_memory (user_id, created_at DESC);

-- ---------------------------------------------------------------------------
-- Phase 4.1：知识库共享（owner 之外按 VIEWER/EDITOR 授权）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS kb_member (
    kb_id BIGINT NOT NULL REFERENCES knowledge_base(id),
    user_id BIGINT NOT NULL,
    role VARCHAR(16) NOT NULL DEFAULT 'VIEWER',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (kb_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_kb_member_user ON kb_member (user_id);