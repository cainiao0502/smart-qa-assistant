package com.nailinai.ragent.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.config.ConfigSecretCipher;
import com.nailinai.ragent.config.McpProperties;
import com.nailinai.ragent.dto.request.McpServerUpsertRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MCP 自定义配置落盘时的凭据加密。
 *
 * <p>内存里保持明文（启动 MCP 进程需要），写文件的副本必须加密；
 * 重新加载时用同一主密钥还原。未配置主密钥时保持明文（有告警），
 * 不能因此让配置读取崩溃。</p>
 */
class McpServerRegistrySecretStorageTest {

    @TempDir
    Path tempDir;

    private ConfigSecretCipher cipher(byte fill) {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, fill);
        return new ConfigSecretCipher(Base64.getEncoder().encodeToString(key));
    }

    @Test
    @DisplayName("落盘加密：文件不含明文凭据，重新加载可还原")
    void persistedFile_shouldEncryptSecretsAndReload() throws Exception {
        Path file = tempDir.resolve("custom-servers.json");
        McpServerRegistry registry = new McpServerRegistry(
                new McpProperties(), new ObjectMapper(), file.toString(), cipher((byte) 1));
        registry.load();
        registry.createCustomServer(request("server-1", "sk-original", "Bearer original", "secret-value"));

        String raw = Files.readString(file);
        assertThat(raw)
                .doesNotContain("sk-original")
                .doesNotContain("Bearer original")
                .doesNotContain("secret-value")
                .contains("v1:");

        McpServerRegistry reloaded = new McpServerRegistry(
                new McpProperties(), new ObjectMapper(), file.toString(), cipher((byte) 1));
        reloaded.load();
        McpProperties.ServerProperties server = reloaded.getAllServers().get("server-1");
        assertThat(server.getApiKey()).isEqualTo("sk-original");
        assertThat(server.getHeaders()).containsEntry("Authorization", "Bearer original");
        assertThat(server.getEnvironment()).containsEntry("MINIMAX_API_KEY", "secret-value");
    }

    @Test
    @DisplayName("主密钥不匹配：不丢配置、不崩溃，密文保持原样")
    void wrongKey_shouldKeepCiphertextWithoutCrashing() throws Exception {
        Path file = tempDir.resolve("custom-servers.json");
        McpServerRegistry registry = new McpServerRegistry(
                new McpProperties(), new ObjectMapper(), file.toString(), cipher((byte) 1));
        registry.load();
        registry.createCustomServer(request("server-1", "sk-original", "Bearer original", "secret-value"));

        McpServerRegistry reloaded = new McpServerRegistry(
                new McpProperties(), new ObjectMapper(), file.toString(), cipher((byte) 2));
        reloaded.load();

        McpProperties.ServerProperties server = reloaded.getAllServers().get("server-1");
        assertThat(server.getApiKey()).startsWith("v1:");
    }

    @Test
    @DisplayName("未配置主密钥：保持明文可读，不阻断管理功能")
    void noCipher_shouldKeepPlaintext() throws Exception {
        Path file = tempDir.resolve("custom-servers.json");
        McpServerRegistry registry = new McpServerRegistry(
                new McpProperties(), new ObjectMapper(), file.toString());
        registry.load();
        registry.createCustomServer(request("server-1", "sk-original", "Bearer original", "secret-value"));

        assertThat(Files.readString(file)).contains("sk-original");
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
