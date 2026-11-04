-- ============================================================================
-- V3：OpenAI 兼容接口的 API Key。
--
-- 只存 SHA-256(raw key)，原始 key 仅在创建响应返回一次；key_prefix 用于列表识别。
-- user_id 外键级联删除：账号删除后其 key 一并失效。
-- ============================================================================

CREATE TABLE IF NOT EXISTS api_key (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES t_user(id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL,
    key_prefix VARCHAR(24) NOT NULL,
    key_hash CHAR(64) NOT NULL UNIQUE,
    scopes VARCHAR(200) NOT NULL DEFAULT 'chat:write',
    last_used_at TIMESTAMP,
    expires_at TIMESTAMP,
    revoked_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_api_key_user ON api_key (user_id);