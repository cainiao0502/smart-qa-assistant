-- ============================================================================
-- V10：管理员统一模型供应商配置（协议 / 能力 / 维度）+ 知识库可见性开关。
--
-- 背景：
--   模型供应商、文本模型、向量模型统一由管理员配置，普通用户只消费服务。
--   - protocol: OPENAI（/chat/completions）或 ANTHROPIC（/messages）
--   - capability: CHAT / EMBEDDING（RERANK / VISION 本期不做，列值预留）
--   - dimension: 向量模型维度，必须与 app.rag.embedding-dim / VECTOR(1024) 一致
--
-- 知识库可见性：
--   - user_retrievable = TRUE 时普通用户可检索；默认 FALSE，
--     由管理员在 UI 中逐个打开。
--
-- 本文件在发布后不可变；后续变更另起 V11。
-- ============================================================================

ALTER TABLE model_candidate
    ADD COLUMN IF NOT EXISTS protocol VARCHAR(16) NOT NULL DEFAULT 'OPENAI';

ALTER TABLE model_candidate
    ADD COLUMN IF NOT EXISTS capability VARCHAR(16) NOT NULL DEFAULT 'CHAT';

ALTER TABLE model_candidate
    ADD COLUMN IF NOT EXISTS dimension INT;

-- 旧的 role 约束只允许 primary/utility/judge；向量模型使用 role='embedding'
ALTER TABLE model_candidate
    DROP CONSTRAINT IF EXISTS ck_model_candidate_role;

ALTER TABLE model_candidate
    ADD CONSTRAINT ck_model_candidate_role
        CHECK (role IN ('primary', 'utility', 'judge', 'embedding'));

ALTER TABLE knowledge_base
    ADD COLUMN IF NOT EXISTS user_retrievable BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_knowledge_base_user_retrievable
    ON knowledge_base (user_retrievable)
    WHERE user_retrievable = TRUE;

COMMENT ON COLUMN model_candidate.protocol IS 'OPENAI / ANTHROPIC';
COMMENT ON COLUMN model_candidate.capability IS 'CHAT / EMBEDDING / RERANK / VISION';
COMMENT ON COLUMN model_candidate.dimension IS 'Embedding dimension; must match app.rag.embedding-dim';
COMMENT ON COLUMN knowledge_base.user_retrievable IS 'Whether non-admin users may retrieve this knowledge base';
