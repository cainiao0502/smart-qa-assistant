package com.nailinai.ragent.chat.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MCP 子进程环境白名单：只继承运行时必需变量，应用机密一律剔除。
 */
class McpChildEnvironmentTest {

    @Test
    @DisplayName("剔除后端机密，保留运行时、代理与 Docker 变量")
    void shouldDropSecretsAndKeepRuntimeEssentials() {
        Map<String, String> parent = new LinkedHashMap<>();
        parent.put("PATH", "/usr/bin");
        parent.put("HOME", "/home/user");
        parent.put("SystemRoot", "C:\\Windows");
        parent.put("DOCKER_HOST", "tcp://docker:2375");
        parent.put("HTTP_PROXY", "http://proxy:3128");
        parent.put("APP_CONFIG_SECRET", "super-secret");
        parent.put("APP_LLM_API_KEY", "sk-xxx");
        parent.put("SPRING_DATASOURCE_PASSWORD", "db-pass");
        parent.put("SPRING_REDIS_PASSWORD", "redis-pass");
        parent.put("EMBEDDING_API_KEY", "emb-key");

        Map<String, String> filtered = McpProcessManagerImpl.filterInheritedEnvironment(parent);

        assertThat(filtered)
                .containsEntry("PATH", "/usr/bin")
                .containsEntry("HOME", "/home/user")
                .containsEntry("SystemRoot", "C:\\Windows")
                .containsEntry("DOCKER_HOST", "tcp://docker:2375")
                .containsEntry("HTTP_PROXY", "http://proxy:3128")
                .doesNotContainKeys("APP_CONFIG_SECRET", "APP_LLM_API_KEY",
                        "SPRING_DATASOURCE_PASSWORD", "SPRING_REDIS_PASSWORD", "EMBEDDING_API_KEY");
    }

    @Test
    @DisplayName("null 环境返回空 map，不抛异常")
    void shouldHandleNullParent() {
        assertThat(McpProcessManagerImpl.filterInheritedEnvironment(null)).isEmpty();
    }
}
