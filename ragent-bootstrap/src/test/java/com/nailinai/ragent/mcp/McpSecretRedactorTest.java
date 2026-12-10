package com.nailinai.ragent.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class McpSecretRedactorTest {

    @Test
    @DisplayName("headers/environment 保留键名、值统一掩码")
    void maskValues_shouldKeepKeys() {
        Map<String, String> masked = McpSecretRedactor.maskValues(
                Map.of("Authorization", "Bearer secret", "X-Tenant", "acme"));

        assertThat(masked).containsOnlyKeys("Authorization", "X-Tenant")
                .containsEntry("Authorization", McpSecretRedactor.MASK)
                .containsEntry("X-Tenant", McpSecretRedactor.MASK);
    }

    @Test
    @DisplayName("命令行：敏感开关后的值与 --key=value 形式都被掩码")
    void redactLaunchCommand_shouldMaskSecretArguments() {
        List<String> redacted = McpSecretRedactor.redactLaunchCommand(
                List.of("npx", "server", "--api-key", "sk-123", "--token=abc", "--verbose"));

        assertThat(redacted).containsExactly(
                "npx", "server", "--api-key", McpSecretRedactor.MASK, "--token=" + McpSecretRedactor.MASK, "--verbose");
    }

    @Test
    @DisplayName("日志：key=value 片段被掩码，其余内容保留")
    void redactLogs_shouldMaskInlineSecrets() {
        List<String> redacted = McpSecretRedactor.redactLogs(
                List.of("started with api_key=sk-123", "listening on 3000"));

        assertThat(redacted.get(0)).doesNotContain("sk-123").contains(McpSecretRedactor.MASK);
        assertThat(redacted.get(1)).isEqualTo("listening on 3000");
    }

    @Test
    @DisplayName("日志：Bearer/Basic 之后的真实凭据也整体掩码")
    void redactLogs_shouldMaskBearerAndBasicCredentials() {
        List<String> redacted = McpSecretRedactor.redactLogs(List.of(
                "Authorization: Bearer sk-live-123",
                "proxy-authorization=Basic dXNlcjpwYXNz"));

        assertThat(redacted.get(0)).doesNotContain("sk-live-123")
                .contains("Bearer").contains(McpSecretRedactor.MASK);
        assertThat(redacted.get(1)).doesNotContain("dXNlcjpwYXNz")
                .contains(McpSecretRedactor.MASK);
    }

    @Test
    @DisplayName("日志：ANSI 颜色与 JSON 形态同样被掩码")
    void redactLogs_shouldHandleAnsiAndJson() {
        List<String> redacted = McpSecretRedactor.redactLogs(List.of(
                "\u001B[32mAuthorization: Bearer sk-live-123\u001B[0m",
                "{\"apiKey\":\"sk-json-456\",\"other\":\"keep\"}"));

        assertThat(redacted.get(0)).doesNotContain("sk-live-123").contains(McpSecretRedactor.MASK);
        assertThat(redacted.get(1)).doesNotContain("sk-json-456")
                .contains(McpSecretRedactor.MASK).contains("keep");
    }

    @Test
    @DisplayName("命令行：-H/--header 的下一个参数与 --header=... 整体掩码")
    void redactLaunchCommand_shouldMaskHeaderArguments() {
        List<String> redacted = McpSecretRedactor.redactLaunchCommand(List.of(
                "npx", "server",
                "--header", "Authorization: Bearer sk-1",
                "-H", "X-Api-Key: k-2",
                "--header=X-Token: t-3"));

        assertThat(redacted).containsExactly(
                "npx", "server",
                "--header", McpSecretRedactor.MASK,
                "-H", McpSecretRedactor.MASK,
                "--header=" + McpSecretRedactor.MASK);
    }
}
