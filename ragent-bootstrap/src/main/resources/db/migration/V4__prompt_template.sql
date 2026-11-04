-- ============================================================================
-- V4：Prompt 模板配置中心。
--
-- 不 seed 数据：无 ACTIVE 行时应用使用 classpath / 内置默认模板，升级后行为不变。
-- 每个 template_key 只允许一条 ACTIVE；发布时事务内先归档旧版，再插入新 ACTIVE。
-- content 只存 SHA-256 checksum 供审计与变更检测，不存额外敏感信息。
-- ============================================================================

CREATE TABLE IF NOT EXISTS prompt_template (
    id BIGSERIAL PRIMARY KEY,
    template_key VARCHAR(64) NOT NULL,
    version INT NOT NULL,
    content TEXT NOT NULL,
    checksum CHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    note VARCHAR(200),
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    activated_at TIMESTAMP,
    CONSTRAINT uk_prompt_template_key_version UNIQUE (template_key, version),
    CONSTRAINT ck_prompt_template_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

-- 部分唯一索引：并发发布时由数据库兜底，保证每个 key 最多一条 ACTIVE
CREATE UNIQUE INDEX IF NOT EXISTS uk_prompt_template_active
    ON prompt_template (template_key) WHERE status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_prompt_template_key_created
    ON prompt_template (template_key, created_at DESC);