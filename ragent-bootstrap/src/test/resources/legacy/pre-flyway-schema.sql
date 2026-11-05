-- ============================================================================
-- 冻结的「Flyway 之前」schema 快照（原仓库根 database.sql）。
--
-- 用途：FlywayMigrationTest 模拟存量部署——那种库没有 flyway_schema_history，
-- 由这份脚本建出，随后应由 Flyway baseline 到 V1 并只执行 V2+ 增量。
--
-- ⚠️ 这是历史快照，**不要再往这里加表/列**：它故意停在引入 Flyway 时的状态。
-- 线上与测试的建表唯一来源是 src/main/resources/db/migration/。
-- ============================================================================

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS knowledge_base (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    -- 归属隔离：知识库按 owner 划分租户，检索侧 fail-closed 依赖本列
    owner_user_id BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE IF EXISTS knowledge_base
    ALTER COLUMN description TYPE TEXT;

-- 知识库共享（Phase 4.1）：owner 之外的用户按 VIEWER/EDITOR 授权。
-- owner 仍以 knowledge_base.owner_user_id 为唯一事实来源，不在本表重复记录 OWNER，
-- 避免两处不一致（转移所有权时无需同步成员表）。
CREATE TABLE IF NOT EXISTS kb_member (
    kb_id BIGINT NOT NULL REFERENCES knowledge_base(id),
    user_id BIGINT NOT NULL,
    role VARCHAR(16) NOT NULL DEFAULT 'VIEWER',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (kb_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_kb_member_user ON kb_member(user_id);

-- Add owner_user_id if the table already exists without it
DO $$ BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'knowledge_base' AND column_name = 'owner_user_id'
    ) THEN
        ALTER TABLE knowledge_base ADD COLUMN owner_user_id BIGINT;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_knowledge_base_owner ON knowledge_base(owner_user_id);

CREATE TABLE IF NOT EXISTS document (
    id BIGSERIAL PRIMARY KEY,
    kb_id BIGINT NOT NULL REFERENCES knowledge_base(id),
    name VARCHAR(255) NOT NULL,
    file_type VARCHAR(32) NOT NULL,
    storage_path VARCHAR(512) NOT NULL,
    content TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'UPLOADED',
    error_message TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Add error_message column if table already exists without it
DO $$ BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'document' AND column_name = 'error_message'
    ) THEN
        ALTER TABLE document ADD COLUMN error_message TEXT;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_document_kb_id ON document(kb_id);
CREATE INDEX IF NOT EXISTS idx_document_status ON document(status);

CREATE TABLE IF NOT EXISTS document_chunk (
    id BIGSERIAL PRIMARY KEY,
    kb_id BIGINT NOT NULL REFERENCES knowledge_base(id),
    doc_id BIGINT NOT NULL REFERENCES document(id),
    chunk_index INT NOT NULL,
    chunk_text TEXT NOT NULL,
    -- 关键词检索的分词契约：入库与查询两侧共用 KeywordTokenizer（英文整词 + 中文 2-gram）。
    -- tsv 生成列基于它建 GIN 索引；两侧分词实现一旦不一致，索引静默失配、关键词通道归零
    chunk_tokens TEXT,
    -- Contextual Retrieval：切片级文档上下文，前置到 embedding 与 chunk_tokens 输入
    context_header TEXT,
    -- 切片元数据：page / section / type / tableId 等
    metadata JSONB,
    -- simple 分词器按空格切词，恰好适合已分好词的 chunk_tokens（对中文原文无效，勿改回 chunk_text）
    tsv tsvector GENERATED ALWAYS AS (to_tsvector('simple', coalesce(chunk_tokens, ''))) STORED,
    token_estimate INT NOT NULL DEFAULT 0,
    paragraph_index INT DEFAULT 0,
    -- 维度必须与 ai.embedding 所选模型的输出维度一致，换模型时需同步修改此处并重建索引：
    --   Qwen/Qwen3-Embedding-0.6B = 1024
    --   text-embedding-ada-002 / MiniMax embo-01 = 1536
    embedding VECTOR(1024) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_document_chunk UNIQUE (doc_id, chunk_index)
);

-- Add paragraph_index column if table already exists without it
DO $$ BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'document_chunk' AND column_name = 'paragraph_index'
    ) THEN
        ALTER TABLE document_chunk ADD COLUMN paragraph_index INT DEFAULT 0;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_document_chunk_doc_id ON document_chunk(doc_id);
CREATE INDEX IF NOT EXISTS idx_document_chunk_kb_id ON document_chunk(kb_id);
CREATE INDEX IF NOT EXISTS idx_document_chunk_tsv ON document_chunk USING gin (tsv);
CREATE INDEX IF NOT EXISTS idx_document_chunk_metadata ON document_chunk USING gin (metadata);

-- 旧库升级：Phase 2 Contextual Retrieval / 元数据列
ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS context_header TEXT;
ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS metadata JSONB;

-- Use HNSW index for efficient approximate nearest neighbor search.
-- HNSW handles kb_id + embedding combined queries better than IVFFlat.
-- Requires pgvector >= 0.5.0.
CREATE INDEX IF NOT EXISTS idx_document_chunk_embedding
    ON document_chunk
    USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);

CREATE TABLE IF NOT EXISTS chat_message (
    id BIGSERIAL PRIMARY KEY,
    session_id VARCHAR(64) NOT NULL,
    kb_id BIGINT REFERENCES knowledge_base(id),
    run_id VARCHAR(64),
    role VARCHAR(16) NOT NULL,
    content TEXT NOT NULL,
    references_json JSONB,
    tool_calls_json JSONB,
    -- 归属隔离：会话消息归属用户，跨租户读取由该列拦截
    owner_user_id BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Allow kb_id to be NULL for general assistant mode (no knowledge base)
ALTER TABLE chat_message ALTER COLUMN kb_id DROP NOT NULL;

-- Add owner_user_id if the table already exists without it
DO $$ BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'chat_message' AND column_name = 'owner_user_id'
    ) THEN
        ALTER TABLE chat_message ADD COLUMN owner_user_id BIGINT;
    END IF;
END $$;

DO $$ BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'chat_message' AND column_name = 'tool_calls_json'
    ) THEN
        ALTER TABLE chat_message ADD COLUMN tool_calls_json JSONB;
    END IF;
END $$;

DO $$ BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'chat_message' AND column_name = 'run_id'
    ) THEN
        ALTER TABLE chat_message ADD COLUMN run_id VARCHAR(64);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_chat_message_session_id ON chat_message(session_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_kb_id ON chat_message(kb_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_run_id ON chat_message(run_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_owner ON chat_message(owner_user_id);

CREATE TABLE IF NOT EXISTS agent_run (
    id BIGSERIAL PRIMARY KEY,
    run_id VARCHAR(64) NOT NULL UNIQUE,
    session_id VARCHAR(64) NOT NULL,
    kb_id BIGINT NOT NULL REFERENCES knowledge_base(id),
    user_goal TEXT NOT NULL,
    status VARCHAR(32) NOT NULL,
    final_answer TEXT,
    -- 运行统计（可观测性）：LLM 调用次数与 token 用量，供成本统计/OTel GenAI 语义约定导出
    llm_calls INT,
    input_tokens INT,
    output_tokens INT,
    cached_tokens INT,
    reasoning_tokens INT,
    duration_ms BIGINT,
    owner_user_id BIGINT,
    -- OTel 关联与成本（Phase 1）
    trace_id VARCHAR(64),
    cost_usd NUMERIC(12,6),
    heartbeat_at TIMESTAMP,
    resume_count INT NOT NULL DEFAULT 0,
    state_json JSONB,
    -- 子代理：指向创建它的父 run（顶层运行为 NULL）
    parent_run_id VARCHAR(64),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Add run-statistics columns if the table already exists without them
DO $$ BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'agent_run' AND column_name = 'llm_calls'
    ) THEN
        ALTER TABLE agent_run ADD COLUMN llm_calls INT;
        ALTER TABLE agent_run ADD COLUMN input_tokens INT;
        ALTER TABLE agent_run ADD COLUMN output_tokens INT;
        ALTER TABLE agent_run ADD COLUMN cached_tokens INT;
        ALTER TABLE agent_run ADD COLUMN reasoning_tokens INT;
        ALTER TABLE agent_run ADD COLUMN duration_ms BIGINT;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_agent_run_session_id ON agent_run(session_id);
CREATE INDEX IF NOT EXISTS idx_agent_run_kb_id ON agent_run(kb_id);
CREATE INDEX IF NOT EXISTS idx_agent_run_status ON agent_run(status);
CREATE INDEX IF NOT EXISTS idx_agent_run_owner ON agent_run(owner_user_id);
CREATE INDEX IF NOT EXISTS idx_agent_run_trace ON agent_run(trace_id);

-- 旧库升级：Phase 1 可观测性/成本列（逐列 IF NOT EXISTS，部分迁移的库也能幂等补齐）
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64);
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS cost_usd NUMERIC(12,6);
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS heartbeat_at TIMESTAMP;
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS resume_count INT NOT NULL DEFAULT 0;
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS state_json JSONB;
ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS parent_run_id VARCHAR(64);
CREATE INDEX IF NOT EXISTS idx_agent_run_parent ON agent_run(parent_run_id);

CREATE TABLE IF NOT EXISTS agent_step (
    id BIGSERIAL PRIMARY KEY,
    run_id VARCHAR(64) NOT NULL REFERENCES agent_run(run_id),
    step_index INT NOT NULL,
    step_type VARCHAR(32) NOT NULL,
    tool_name VARCHAR(128),
    arguments_json JSONB,
    reason TEXT,
    observation_summary TEXT,
    status VARCHAR(32) NOT NULL,
    duration_ms BIGINT,
    -- OTel 关联与幂等（Phase 1/3）
    trace_id VARCHAR(64),
    span_id VARCHAR(32),
    tool_call_id VARCHAR(64),
    idempotency_key VARCHAR(128),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_agent_step_run_id ON agent_step(run_id);
CREATE INDEX IF NOT EXISTS idx_agent_step_status ON agent_step(status);
CREATE INDEX IF NOT EXISTS idx_agent_step_trace ON agent_step(trace_id);

-- 旧库升级：Phase 1/3 trace 与幂等列
ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64);
ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS span_id VARCHAR(32);
ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS tool_call_id VARCHAR(64);
ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128);

-- 文档异步入库任务表：每次用户触发文档索引时创建一条记录，用于追踪异步处理的状态和进度
CREATE TABLE IF NOT EXISTS document_task (
    id BIGSERIAL PRIMARY KEY,                          -- 任务主键，前端轮询时使用
    doc_id BIGINT NOT NULL REFERENCES document(id),    -- 关联的文档 ID
    kb_id BIGINT NOT NULL REFERENCES knowledge_base(id),-- 关联的知识库 ID
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',     -- 任务状态：PENDING / RUNNING / SUCCESS / FAILED
    progress VARCHAR(32) NOT NULL DEFAULT 'PENDING',   -- 执行步骤：PENDING / PARSING / CHUNKING / EMBEDDING / INDEXING
    error_message TEXT,                                 -- 失败时的错误信息
    parse_duration_ms BIGINT,                           -- 解析步骤耗时（毫秒）
    chunk_duration_ms BIGINT,                           -- 切分步骤耗时（毫秒）
    embed_duration_ms BIGINT,                           -- 向量化步骤耗时（毫秒）
    index_duration_ms BIGINT,                           -- 写入步骤耗时（毫秒）
    retry_count INT NOT NULL DEFAULT 0,                 -- 失败重试计数，超过上限不再重试
    -- 多实例 outbox：租约领取（SKIP LOCKED）+ 指数重试
    lease_owner VARCHAR(128),
    lease_until TIMESTAMP,
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Add duration columns if table already exists without them
DO $$ BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'document_task' AND column_name = 'parse_duration_ms'
    ) THEN
        ALTER TABLE document_task ADD COLUMN parse_duration_ms BIGINT;
        ALTER TABLE document_task ADD COLUMN chunk_duration_ms BIGINT;
        ALTER TABLE document_task ADD COLUMN embed_duration_ms BIGINT;
        ALTER TABLE document_task ADD COLUMN index_duration_ms BIGINT;
    END IF;
END $$;

-- Add retry_count if the table already exists without it（DocumentTaskScheduler 失败重试计数）
DO $$ BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'document_task' AND column_name = 'retry_count'
    ) THEN
        ALTER TABLE document_task ADD COLUMN retry_count INT NOT NULL DEFAULT 0;
    END IF;
END $$;

-- 按文档 ID 查询任务（如查某文档的最新任务状态）
CREATE INDEX IF NOT EXISTS idx_document_task_doc_id ON document_task(doc_id);
-- 按状态筛选任务（如查所有正在执行的任务）
CREATE INDEX IF NOT EXISTS idx_document_task_status ON document_task(status);
-- 按状态+时间筛选过期任务，加速 DocumentTaskScheduler.retryStaleTasks
CREATE INDEX IF NOT EXISTS idx_document_task_status_updated
    ON document_task (status, updated_at);
-- outbox 领取索引：PENDING/FAILED + 到期时间
CREATE INDEX IF NOT EXISTS idx_document_task_claim
    ON document_task (status, next_attempt_at, id)
    WHERE status IN ('PENDING', 'FAILED');

-- 旧库升级：Phase 3.3 outbox 租约列
ALTER TABLE document_task ADD COLUMN IF NOT EXISTS lease_owner VARCHAR(128);
ALTER TABLE document_task ADD COLUMN IF NOT EXISTS lease_until TIMESTAMP;
ALTER TABLE document_task ADD COLUMN IF NOT EXISTS attempts INT NOT NULL DEFAULT 0;
ALTER TABLE document_task ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMP;

INSERT INTO knowledge_base (name, description)
SELECT 'default_kb', 'Mini Ragent default knowledge base'
WHERE NOT EXISTS (
    SELECT 1 FROM knowledge_base WHERE name = 'default_kb'
);

-- 用户表：sa-token 登录注册功能依赖（AuthController / UserService / UserMapper）
CREATE TABLE IF NOT EXISTS t_user (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(32) NOT NULL DEFAULT 'USER',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_t_user_username ON t_user(username);
CREATE INDEX IF NOT EXISTS idx_t_user_role ON t_user(role);

-- 回答反馈（Phase 1）：赞/踩 + 原因，按 run 维度记录；同一用户对同一 run 只保留一条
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
CREATE INDEX IF NOT EXISTS idx_run_feedback_run ON run_feedback(run_id);
CREATE INDEX IF NOT EXISTS idx_run_feedback_created ON run_feedback(created_at);

-- 审计日志（Phase 3.5）：工具调用/审批/管理动作；detail 只放脱敏摘要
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
CREATE INDEX IF NOT EXISTS idx_audit_actor_time ON audit_log(actor_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_action_time ON audit_log(action, created_at DESC);

-- 长期记忆（Phase 3.6）：用户偏好/事实；抽取默认关闭，注入 Planner 前有字符上限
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
CREATE INDEX IF NOT EXISTS idx_user_memory_user ON user_memory(user_id, created_at DESC);
