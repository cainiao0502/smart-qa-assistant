package com.nailinai.ragent.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.config.McpProperties;
import com.nailinai.ragent.dto.request.McpServerUpsertRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class McpServerRegistryUpdateTest {

    @TempDir
    Path tempDir;

    private McpServerRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new McpServerRegistry(
                new McpProperties(), new ObjectMapper(), tempDir.resolve("custom-servers.json").toString());
        registry.load();
        registry.createCustomServer(request("server-1", "sk-original", "Bearer original", "secret-value"));
    }

    @Test
    @DisplayName("编辑时提交掩码值：apiKey / headers / environment 沿用原值，不会被清空")
    void updateWithMaskedValues_shouldPreserveSecrets() {
        McpProperties.ServerProperties updated = registry.getAllServers().get("server-1");
        assertThat(updated.getApiKey()).isEqualTo("sk-original");

        registry.updateCustomServer("server-1",
                request("server-1", "", McpSecretRedactor.MASK, McpSecretRedactor.MASK));

        McpProperties.ServerProperties stored = registry.getAllServers().get("server-1");
        assertThat(stored.getApiKey()).isEqualTo("sk-original");
        assertThat(stored.getHeaders()).containsEntry("Authorization", "Bearer original");
        assertThat(stored.getEnvironment()).containsEntry("MINIMAX_API_KEY", "secret-value");
    }

    @Test
    @DisplayName("显式提交新值：正常覆盖")
    void updateWithNewValues_shouldOverwrite() {
        registry.updateCustomServer("server-1",
                request("server-1", "sk-new", "Bearer new", "new-value"));

        McpProperties.ServerProperties stored = registry.getAllServers().get("server-1");
        assertThat(stored.getApiKey()).isEqualTo("sk-new");
        assertThat(stored.getHeaders()).containsEntry("Authorization", "Bearer new");
        assertThat(stored.getEnvironment()).containsEntry("MINIMAX_API_KEY", "new-value");
    }

    private McpServerUpsertRequest request(String serverId, String apiKey, String header, String env) {
        McpServerUpsertRequest request = new McpServerUpsertRequest();
        request.setServerId(serverId);
        request.setEnabled(true);
        request.setType("streamable-http");
        request.setBaseUrl("https://example.com/mcp");
        request.setApiKey(apiKey);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", header);
        request.setHeaders(headers);
        Map<String, String> environment = new LinkedHashMap<>();
        environment.put("MINIMAX_API_KEY", env);
        request.setEnvironment(environment);
        return request;
    }
}
