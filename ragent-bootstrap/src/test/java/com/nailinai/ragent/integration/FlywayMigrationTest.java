package com.nailinai.ragent.integration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Flyway 迁移契约（Testcontainers 真 Postgres + pgvector）。
 *
 * <p>覆盖三条升级路径：</p>
 * <ul>
 *   <li>空库：V1 建基础表，V2 补齐 Phase 1-5 增量；</li>
 *   <li>二次启动：已应用的迁移不重复执行；</li>
 *   <li>已有库（执行过 database.sql、无 flyway 历史）：baseline 到 V1 后只跑 V2，
 *       V2 的幂等语句不会因表/列已存在而失败。</li>
 * </ul>
 */
@Testcontainers(disabledWithoutDocker = true)
class FlywayMigrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("pgvector/pgvector:pg16");

    @Test
    @DisplayName("空库：执行全部迁移建全量表，二次 migrate 不重复执行")
    void emptyDatabase_shouldApplyBaselineAndDelta() throws Exception {
        String database = "flyway_empty";
        createDatabase(database);
        String url = jdbcUrl(database);

        Flyway flyway = flyway(url);
        int expected = flyway.info().all().length;
        assertThat(flyway.migrate().migrationsExecuted)
                .as("first migrate executes every versioned migration").isEqualTo(expected);

        JdbcTemplate jdbc = new JdbcTemplate(dataSource(url));
        assertThat(tableExists(jdbc, "knowledge_base")).isTrue();
        assertThat(tableExists(jdbc, "kb_member")).isTrue();
        assertThat(tableExists(jdbc, "audit_log")).isTrue();
        assertThat(tableExists(jdbc, "user_memory")).isTrue();
        assertThat(tableExists(jdbc, "run_feedback")).isTrue();
        assertThat(tableExists(jdbc, "api_key")).isTrue();
        assertThat(tableExists(jdbc, "prompt_template")).isTrue();
        assertThat(columnExists(jdbc, "prompt_template", "template_key")).isTrue();
        assertThat(tableExists(jdbc, "kb_retrieval_config")).isTrue();
        assertThat(columnExists(jdbc, "kb_retrieval_config", "score_threshold")).isTrue();
        assertThat(tableExists(jdbc, "model_candidate")).isTrue();
        assertThat(columnExists(jdbc, "model_candidate", "api_key_cipher")).isTrue();
        assertThat(columnExists(jdbc, "agent_run", "trace_id")).isTrue();
        assertThat(columnExists(jdbc, "agent_run", "state_json")).isTrue();
        assertThat(columnExists(jdbc, "agent_step", "idempotency_key")).isTrue();
        assertThat(columnExists(jdbc, "document_chunk", "context_header")).isTrue();
        assertThat(columnExists(jdbc, "document_task", "lease_owner")).isTrue();

        assertThat(flyway.migrate().migrationsExecuted).as("second migrate is a no-op").isZero();
        assertThat(flyway.info().current()).isNotNull();
    }

    @Test
    @DisplayName("已有库：database.sql 建好的 schema baseline 到 V1，后续增量幂等执行")
    void existingSchema_shouldBaselineThenApplyDelta() {
        // 模拟升级前的库：Container 启动时由 database.sql 建好全量 schema，
        // 但没有 flyway_schema_history——正是存量部署的实际状态。
        try (PostgreSQLContainer<?> existing = new PostgreSQLContainer<>("pgvector/pgvector:pg16")
                .withCopyFileToContainer(
                        MountableFile.forHostPath(locateRepoFile("database.sql")),
                        "/docker-entrypoint-initdb.d/01-schema.sql")) {
            existing.start();

            Flyway flyway = Flyway.configure()
                    .dataSource(existing.getJdbcUrl(), existing.getUsername(), existing.getPassword())
                    .locations("classpath:db/migration")
                    .baselineOnMigrate(true)
                    .baselineVersion("1")
                    .load();
            int expected = flyway.info().all().length - 1;
            assertThat(flyway.migrate().migrationsExecuted)
                    .as("baseline V1 + execute later migrations only").isEqualTo(expected);

            MigrationInfo current = flyway.info().current();
            assertThat(current).isNotNull();
            assertThat(Arrays.stream(flyway.info().all())
                    .anyMatch(info -> info.getVersion() != null
                            && "1".equals(info.getVersion().getVersion())
                            && info.getState().isApplied()))
                    .as("V1 recorded as baseline")
                    .isTrue();

            JdbcTemplate jdbc = new JdbcTemplate(
                    dataSource(existing.getJdbcUrl(), existing.getUsername(), existing.getPassword()));
            assertThat(columnExists(jdbc, "document_chunk", "metadata")).isTrue();
            assertThat(columnExists(jdbc, "document_task", "next_attempt_at")).isTrue();
            assertThat(tableExists(jdbc, "kb_member")).isTrue();
            assertThat(tableExists(jdbc, "api_key")).isTrue();
        }
    }

    private static Flyway flyway(String url) {
        return Flyway.configure()
                .dataSource(url, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("1")
                .load();
    }

    private static void createDatabase(String name) throws Exception {
        try (Connection connection = dataSource(postgres.getJdbcUrl()).getConnection()) {
            connection.createStatement().execute("CREATE DATABASE " + name);
        }
    }

    private static DataSource dataSource(String url) {
        return dataSource(url, postgres.getUsername(), postgres.getPassword());
    }

    private static DataSource dataSource(String url, String username, String password) {
        return new DriverManagerDataSource(url, username, password);
    }

    private static String jdbcUrl(String database) {
        String url = postgres.getJdbcUrl();
        int query = url.indexOf('?');
        String base = query >= 0 ? url.substring(0, query) : url;
        String suffix = query >= 0 ? url.substring(query) : "";
        return base.substring(0, base.lastIndexOf('/')) + "/" + database + suffix;
    }

    private static boolean tableExists(JdbcTemplate jdbc, String table) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = 'public' AND table_name = ?
                """, Integer.class, table);
        return count != null && count > 0;
    }

    private static boolean columnExists(JdbcTemplate jdbc, String table, String column) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = ? AND column_name = ?
                """, Integer.class, table, column);
        return count != null && count > 0;
    }

    /** 从当前工作目录逐级向上找仓库根的 database.sql（surefire 工作目录 = 模块根） */
    private static Path locateRepoFile(String fileName) {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 4 && dir != null; i++, dir = dir.getParent()) {
            Path candidate = dir.resolve(fileName);
            if (Files.exists(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("找不到 " + fileName + "（应在仓库根）");
    }
}