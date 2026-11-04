package com.nailinai.ragent.integration;

import com.nailinai.ragent.apikey.ApiKeyServiceImpl;
import com.nailinai.ragent.entity.ApiKey;
import com.nailinai.ragent.mapper.ApiKeyMapper;
import org.apache.ibatis.datasource.pooled.PooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.defaults.DefaultSqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * API Key 持久化契约：真实 PG + Flyway V3，验证插入/查询/撤销/唯一约束。
 */
@Testcontainers(disabledWithoutDocker = true)
class ApiKeyPersistenceTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("pgvector/pgvector:pg16");

    static ApiKeyMapper mapper;
    static JdbcTemplate jdbc;
    static Long userId;

    @BeforeAll
    static void migrateAndConfigureMybatis() {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        jdbc = new JdbcTemplate(new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
        jdbc.update("INSERT INTO t_user (username, password_hash) VALUES ('it_api_key', 'x')");
        userId = jdbc.queryForObject("SELECT id FROM t_user WHERE username = 'it_api_key'", Long.class);

        PooledDataSource dataSource = new PooledDataSource(
                "org.postgresql.Driver", postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Environment environment = new Environment("it", new JdbcTransactionFactory(), dataSource);
        Configuration configuration = new Configuration(environment);
        configuration.addMapper(ApiKeyMapper.class);
        SqlSessionFactory factory = new DefaultSqlSessionFactory(configuration);
        mapper = factory.openSession(true).getMapper(ApiKeyMapper.class);
    }

    @Test
    @DisplayName("插入/按 hash 查询/按用户列表/撤销")
    void insertAndRevoke_shouldWorkOnRealPostgres() {
        String raw = "sk-rag-it-key";
        ApiKey key = new ApiKey();
        key.setUserId(userId);
        key.setName("integration");
        key.setKeyPrefix(raw.substring(0, Math.min(raw.length(), 16)));
        key.setKeyHash(ApiKeyServiceImpl.hashKey(raw));
        key.setScopes("chat:write");
        key.setCreatedAt(LocalDateTime.now());

        assertThat(mapper.insert(key)).isEqualTo(1);
        assertThat(key.getId()).isNotNull();

        ApiKey found = mapper.selectByHash(key.getKeyHash());
        assertThat(found).isNotNull();
        assertThat(found.getUserId()).isEqualTo(userId);
        assertThat(found.getRevokedAt()).isNull();

        List<ApiKey> keys = mapper.selectByUser(userId);
        assertThat(keys).extracting(ApiKey::getName).contains("integration");

        assertThat(mapper.revoke(key.getId(), userId)).isEqualTo(1);
        assertThat(mapper.revoke(key.getId(), userId)).as("second revoke is a no-op").isZero();
        assertThat(mapper.selectByHash(key.getKeyHash()).getRevokedAt()).isNotNull();
    }

    @Test
    @DisplayName("key_hash 唯一约束：重复插入失败")
    void duplicateHash_shouldViolateUniqueConstraint() {
        String raw = "sk-rag-duplicate";
        ApiKey first = key(raw, "first");
        ApiKey second = key(raw, "second");
        mapper.insert(first);

        assertThatThrownBy(() -> mapper.insert(second))
                .isInstanceOf(org.apache.ibatis.exceptions.PersistenceException.class)
                .hasMessageContaining("duplicate key");
    }

    private static ApiKey key(String raw, String name) {
        ApiKey key = new ApiKey();
        key.setUserId(userId);
        key.setName(name);
        key.setKeyPrefix(raw.substring(0, Math.min(raw.length(), 16)));
        key.setKeyHash(ApiKeyServiceImpl.hashKey(raw));
        key.setScopes("chat:write");
        key.setCreatedAt(LocalDateTime.now());
        return key;
    }
}