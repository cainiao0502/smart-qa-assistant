package com.nailinai.ragent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 旧版启动期幂等 DDL（历史兼容）。
 *
 * <p>schema 现由 Flyway 迁移管理（db/migration/V1、V2…）；本类默认关闭，
 * 仅作为回退开关保留：{@code app.schema.initializer.enabled=true} 时才会执行。
 * 保留它的另一个原因是已有库在 baseline 到 V1 后由 V2 补齐缺失列，行为与本类等价。</p>
 */
@Configuration
@ConditionalOnProperty(prefix = "app.schema.initializer", name = "enabled", havingValue = "true")
public class DatabaseSchemaInitializer {

    private static final Logger log = LoggerFactory.getLogger(DatabaseSchemaInitializer.class);

    /**
     * Order(0)：必须先于 ChunkTokenBackfillRunner（Order(10)）执行——
     * 回填 SQL 依赖本 runner 建出的 chunk_tokens 列，顺序颠倒会导致启动失败
     * （column "chunk_tokens" does not exist，真机启动已复现过一次）。
     */
    @Bean
    @Order(0)
    public ApplicationRunner ensureChatPersistenceSchema(JdbcTemplate jdbcTemplate) {
        return args -> {
            // 旧库升级：document_chunk 没有 chunk_tokens 列时，补列并把旧的 tsv 生成列
            // （基于 chunk_text，simple 分词器对中文无效）重建为基于 chunk_tokens 的版本
            Integer chunkTokensExists = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.columns
                    WHERE table_name = 'document_chunk' AND column_name = 'chunk_tokens'
                    """, Integer.class);
            if (chunkTokensExists == null || chunkTokensExists == 0) {
                jdbcTemplate.execute("ALTER TABLE document_chunk ADD COLUMN chunk_tokens TEXT");
                jdbcTemplate.execute("ALTER TABLE document_chunk DROP COLUMN IF EXISTS tsv");
                jdbcTemplate.execute("""
                        ALTER TABLE document_chunk ADD COLUMN tsv tsvector
                            GENERATED ALWAYS AS (to_tsvector('simple', coalesce(chunk_tokens, ''))) STORED
                        """);
                log.info("document_chunk.chunk_tokens added; tsv generated column rebuilt on chunk_tokens");
            }
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (
                            SELECT 1
                            FROM pg_indexes
                            WHERE indexname = 'idx_document_chunk_tsv'
                        ) THEN
                            CREATE INDEX idx_document_chunk_tsv
                                ON document_chunk USING gin (tsv);
                        END IF;
                    END $$;
                    """);
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (
                            SELECT 1
                            FROM information_schema.columns
                            WHERE table_name = 'chat_message'
                              AND column_name = 'tool_calls_json'
                        ) THEN
                            ALTER TABLE chat_message ADD COLUMN tool_calls_json JSONB;
                        END IF;
                    END $$;
                    """);
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF EXISTS (
                            SELECT 1
                            FROM information_schema.columns
                            WHERE table_name = 'chat_message'
                              AND column_name = 'kb_id'
                              AND is_nullable = 'NO'
                        ) THEN
                            ALTER TABLE chat_message ALTER COLUMN kb_id DROP NOT NULL;
                        END IF;
                    END $$;
                    """);
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (
                            SELECT 1
                            FROM information_schema.columns
                            WHERE table_name = 'agent_run'
                              AND column_name = 'kb_id'
                              AND is_nullable = 'NO'
                        ) THEN
                            ALTER TABLE agent_run ALTER COLUMN kb_id DROP NOT NULL;
                        END IF;
                    END $$;
                    """);
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (
                            SELECT 1
                            FROM information_schema.columns
                            WHERE table_name = 'document_task'
                              AND column_name = 'retry_count'
                        ) THEN
                            ALTER TABLE document_task ADD COLUMN retry_count INT NOT NULL DEFAULT 0;
                        END IF;
                    END $$;
                    """);
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (
                            SELECT 1
                            FROM information_schema.columns
                            WHERE table_name = 'chat_message'
                              AND column_name = 'owner_user_id'
                        ) THEN
                            ALTER TABLE chat_message ADD COLUMN owner_user_id BIGINT;
                        END IF;
                    END $$;
                    """);
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (
                            SELECT 1
                            FROM pg_indexes
                            WHERE indexname = 'idx_chat_message_owner'
                        ) THEN
                            CREATE INDEX idx_chat_message_owner
                                ON chat_message (owner_user_id);
                        END IF;
                    END $$;
                    """);
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (
                            SELECT 1
                            FROM information_schema.columns
                            WHERE table_name = 'agent_run'
                              AND column_name = 'owner_user_id'
                        ) THEN
                            ALTER TABLE agent_run ADD COLUMN owner_user_id BIGINT;
                        END IF;
                    END $$;
                    """);
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (
                            SELECT 1
                            FROM pg_indexes
                            WHERE indexname = 'idx_agent_run_owner'
                        ) THEN
                            CREATE INDEX idx_agent_run_owner
                                ON agent_run (owner_user_id);
                        END IF;
                    END $$;
                    """);
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS t_user (
                        id BIGSERIAL PRIMARY KEY,
                        username VARCHAR(64) NOT NULL UNIQUE,
                        password_hash VARCHAR(255) NOT NULL,
                        role VARCHAR(16) NOT NULL DEFAULT 'user',
                        failed_login_attempts INT NOT NULL DEFAULT 0,
                        locked_until TIMESTAMP,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    );
                    """);
            jdbcTemplate.execute("ALTER TABLE t_user ADD COLUMN IF NOT EXISTS failed_login_attempts INT NOT NULL DEFAULT 0");
            jdbcTemplate.execute("ALTER TABLE t_user ADD COLUMN IF NOT EXISTS locked_until TIMESTAMP");
            jdbcTemplate.execute("ALTER TABLE t_user ADD COLUMN IF NOT EXISTS enabled BOOLEAN NOT NULL DEFAULT TRUE");
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (
                            SELECT 1
                            FROM information_schema.columns
                            WHERE table_name = 'knowledge_base'
                              AND column_name = 'owner_user_id'
                        ) THEN
                            ALTER TABLE knowledge_base ADD COLUMN owner_user_id BIGINT;
                        END IF;
                    END $$;
                    """);
            // 服务化可见性开关：普通用户是否可以检索该知识库（默认关闭）
            jdbcTemplate.execute("ALTER TABLE knowledge_base ADD COLUMN IF NOT EXISTS user_retrievable BOOLEAN NOT NULL DEFAULT FALSE");
            jdbcTemplate.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (
                            SELECT 1
                            FROM pg_indexes
                            WHERE indexname = 'idx_knowledge_base_owner'
                        ) THEN
                            CREATE INDEX idx_knowledge_base_owner
                                ON knowledge_base (owner_user_id);
                        END IF;
                    END $$;
                    """);
            // Phase 1：可观测性/成本列（PG 支持 ADD COLUMN IF NOT EXISTS，旧库升级幂等）
            jdbcTemplate.execute("ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64)");
            jdbcTemplate.execute("ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS cost_usd NUMERIC(12,6)");
            jdbcTemplate.execute("ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS heartbeat_at TIMESTAMP");
            jdbcTemplate.execute("ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS resume_count INT NOT NULL DEFAULT 0");
            jdbcTemplate.execute("ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS state_json JSONB");
            jdbcTemplate.execute("ALTER TABLE agent_run ADD COLUMN IF NOT EXISTS parent_run_id VARCHAR(64)");
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_agent_run_parent ON agent_run(parent_run_id)");
            jdbcTemplate.execute("ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64)");
            jdbcTemplate.execute("ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS span_id VARCHAR(32)");
            jdbcTemplate.execute("ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS tool_call_id VARCHAR(64)");
            jdbcTemplate.execute("ALTER TABLE agent_step ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128)");
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_agent_run_trace ON agent_run(trace_id)");
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_agent_step_trace ON agent_step(trace_id)");
            jdbcTemplate.execute("""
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
                    """);
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_run_feedback_run ON run_feedback(run_id)");
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_run_feedback_created ON run_feedback(created_at)");
            // Phase 2：Contextual Retrieval 与切片元数据
            jdbcTemplate.execute("ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS context_header TEXT");
            jdbcTemplate.execute("ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS metadata JSONB");
            // Phase 3.3：入库 outbox 租约
            jdbcTemplate.execute("ALTER TABLE document_task ADD COLUMN IF NOT EXISTS lease_owner VARCHAR(128)");
            jdbcTemplate.execute("ALTER TABLE document_task ADD COLUMN IF NOT EXISTS lease_until TIMESTAMP");
            jdbcTemplate.execute("ALTER TABLE document_task ADD COLUMN IF NOT EXISTS attempts INT NOT NULL DEFAULT 0");
            jdbcTemplate.execute("ALTER TABLE document_task ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMP");
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_document_task_claim ON document_task (status, next_attempt_at, id) WHERE status IN ('PENDING', 'FAILED')");
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_document_chunk_metadata ON document_chunk USING gin (metadata)");
            // Phase 4.1：知识库共享（owner 之外按 VIEWER/EDITOR 授权）
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS kb_member (
                        kb_id BIGINT NOT NULL REFERENCES knowledge_base(id),
                        user_id BIGINT NOT NULL,
                        role VARCHAR(16) NOT NULL DEFAULT 'VIEWER',
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        PRIMARY KEY (kb_id, user_id)
                    );
                    """);
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_kb_member_user ON kb_member(user_id)");
            jdbcTemplate.execute("""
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
                    """);
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_audit_actor_time ON audit_log(actor_user_id, created_at DESC)");
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_audit_action_time ON audit_log(action, created_at DESC)");
            jdbcTemplate.execute("""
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
                    """);
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_user_memory_user ON user_memory(user_id, created_at DESC)");
            log.info("Database schema check completed for chat_message and agent_run persistence compatibility");
        };
    }
}
