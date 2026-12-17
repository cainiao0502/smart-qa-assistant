-- Allow keyword indexing to continue when an embedding provider is unavailable.
-- Existing rows retain their vectors. New keyword-only rows store NULL and can be
-- vectorized later by a successful reindex.
ALTER TABLE document_chunk
    ALTER COLUMN embedding DROP NOT NULL;

ALTER TABLE document_task
    ADD COLUMN IF NOT EXISTS warning_message TEXT;

CREATE TABLE IF NOT EXISTS platform_feature_flags (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    agent_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    skills_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    mcp_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    updated_by BIGINT,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO platform_feature_flags (id)
VALUES (1)
ON CONFLICT (id) DO NOTHING;
