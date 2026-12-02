package com.nailinai.ragent.config;

import com.pgvector.PGvector;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

@Configuration
public class PgVectorConfig {

    /**
     * 等 Flyway 迁移完成再触发首次取连接，确保扩展与 connection-init-sql 所需环境已就绪。
     */
    @Bean
    @DependsOnDatabaseInitialization
    public PgVectorRegistrar pgVectorRegistrar(DataSource dataSource) {
        return new PgVectorRegistrar(dataSource);
    }

    public static class PgVectorRegistrar {

        public PgVectorRegistrar(DataSource dataSource) {
            try (Connection connection = dataSource.getConnection()) {
                PGvector.registerTypes(connection);
            } catch (SQLException ex) {
                throw new IllegalStateException("failed to register pgvector types", ex);
            }
        }
    }
}
