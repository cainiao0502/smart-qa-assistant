package com.nailinai.ragent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 上下文启动冒烟：验证 application.yml、Flyway 迁移与全部 Bean 装配能真实启动。
 *
 * <p>其余测试都是 Mockito 直接 new 对象，没有任何用例覆盖「整个 Spring 上下文能不能起来」——
 * 一个写错的属性名、缺失的 Bean 依赖或迁移脚本错误，要等到部署时才会暴露。
 * 本机无 Docker 时自动跳过（与其它 Testcontainers 用例一致），CI 必跑。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class ApplicationContextSmokeTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("pgvector/pgvector:pg16");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        // Redis 不参与启动装配：Lettuce 是惰性连接，指向一个不会有人监听的端口即可
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> "63999");
        // 关掉后台轮询，避免测试期间产生噪音写库
        registry.add("app.document.worker.enabled", () -> "false");
        registry.add("app.lock.mode", () -> "local");
        registry.add("app.registration.enabled", () -> "false");
        registry.add("management.tracing.enabled", () -> "false");
        registry.add("app.bootstrap-admin.username", () -> "");
        registry.add("app.bootstrap-admin.password", () -> "");
        // CI 环境无 .env：InfraAiAutoConfiguration 要求 chat/embedding 至少各有一条非空 api-key 才能装配 Bean
        registry.add("APP_LLM_API_KEY", () -> "smoke-test-chat-key");
        registry.add("EMBEDDING_API_KEY", () -> "smoke-test-embedding-key");
    }

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("Spring 上下文可启动，关键 Bean 与迁移后的表存在")
    void contextLoads() {
        assertThat(context.getBean(com.nailinai.ragent.chat.service.ChatService.class)).isNotNull();
        assertThat(context.getBean(com.nailinai.ragent.agent.AgentRuntimeService.class)).isNotNull();
        assertThat(context.getBean(com.nailinai.ragent.user.service.UserService.class)).isNotNull();
        assertThat(context.getBean(com.nailinai.ragent.mcp.SsrfGuard.class)).isNotNull();
        assertThat(context.getBean(com.nailinai.ragent.feature.FeatureFlagService.class)).isNotNull();
        assertThat(context.getBean(com.nailinai.ragent.feature.FeatureFlagMapper.class).select())
                .isEqualTo(com.nailinai.ragent.feature.FeatureFlagState.disabled());
    }
}
