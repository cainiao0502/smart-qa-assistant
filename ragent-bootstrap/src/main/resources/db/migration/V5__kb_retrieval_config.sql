-- ============================================================================
-- V5：每知识库检索配置覆盖。
--
-- 所有业务字段均可空：NULL = 继承全局 app.rag.* 默认值。
-- 请求显式 topK/scoreThreshold 仍优先于本表；本表优先于全局默认。
-- 删除知识库时配置级联删除。
-- ============================================================================

CREATE TABLE IF NOT EXISTS kb_retrieval_config (
    kb_id BIGINT PRIMARY KEY REFERENCES knowledge_base(id) ON DELETE CASCADE,
    top_k INT,
    score_threshold DOUBLE PRECISION,
    query_rewrite_enabled BOOLEAN,
    vector_enabled BOOLEAN,
    keyword_enabled BOOLEAN,
    keyword_min_score DOUBLE PRECISION,
    diversity_max_per_doc INT,
    rerank_enabled BOOLEAN,
    candidate_multiplier INT,
    cross_encoder_enabled BOOLEAN,
    cross_encoder_min_fused_score DOUBLE PRECISION,
    context_expansion_enabled BOOLEAN,
    context_expansion_window INT,
    updated_by BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_kb_retrieval_top_k CHECK (top_k IS NULL OR top_k BETWEEN 1 AND 20),
    CONSTRAINT ck_kb_retrieval_score CHECK (score_threshold IS NULL OR score_threshold BETWEEN 0 AND 1),
    CONSTRAINT ck_kb_retrieval_keyword_min CHECK (keyword_min_score IS NULL OR keyword_min_score >= 0),
    CONSTRAINT ck_kb_retrieval_diversity CHECK (diversity_max_per_doc IS NULL OR diversity_max_per_doc >= 0),
    CONSTRAINT ck_kb_retrieval_multiplier CHECK (candidate_multiplier IS NULL OR candidate_multiplier >= 1),
    CONSTRAINT ck_kb_retrieval_ce_min CHECK (cross_encoder_min_fused_score IS NULL OR cross_encoder_min_fused_score >= 0),
    CONSTRAINT ck_kb_retrieval_window CHECK (context_expansion_window IS NULL OR context_expansion_window >= 0)
);