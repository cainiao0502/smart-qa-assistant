-- ============================================================================
-- V6：聊天模型候选（DB 管理 + 加密密钥）。
--
-- 仅管理 Chat 模型：primary（主链路）/ utility（查询改写、压缩、记忆）/ judge（评估）。
-- Embedding / Rerank 仍走 env，避免向量维度迁移风险。
-- api_key_cipher 为 AES-GCM 密文（v1:base64），api_key_mask 仅用于列表展示；
-- 原始 key 不落库、不回显。
-- ============================================================================

CREATE TABLE IF NOT EXISTS model_candidate (
    id BIGSERIAL PRIMARY KEY,
    role VARCHAR(32) NOT NULL DEFAULT 'primary',
    provider VARCHAR(64) NOT NULL,
    base_url VARCHAR(512) NOT NULL,
    api_key_cipher TEXT,
    api_key_mask VARCHAR(64),
    model VARCHAR(128) NOT NULL,
    priority INT NOT NULL DEFAULT 100,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_model_candidate_role CHECK (role IN ('primary', 'utility', 'judge')),
    CONSTRAINT uk_model_candidate_role_provider_model UNIQUE (role, provider, model)
);

CREATE INDEX IF NOT EXISTS idx_model_candidate_role_priority
    ON model_candidate (role, priority, id);