package com.nailinai.ragent.config;

import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springdoc.ai.customizers.McpToolDefinitionContext;

import static org.assertj.core.api.Assertions.assertThat;

class McpToolCustomizerTest {

    private final McpToolDefinitionContext context =
            new McpToolDefinitionContext("tool", "description", "{}");

    @Test
    @DisplayName("只放行 /mcp-tools/**，并且全部标记为 safe（GET，不触发人工审批）")
    void onlyMcpToolPathsShouldBeExposed() {
        var customizer = new OpenApiConfig().ragentMcpToolCustomizer();

        McpToolDefinitionContext allowed = customizer.customize(context,
                "/mcp-tools/kb_lookup", PathItem.HttpMethod.GET, new Operation());
        assertThat(allowed.isExclude()).isFalse();
        assertThat(allowed.getSafeEndpoint()).isTrue();

        McpToolDefinitionContext denied = customizer.customize(
                new McpToolDefinitionContext("tool", "description", "{}"),
                "/api/kb", PathItem.HttpMethod.GET, new Operation());
        assertThat(denied.isExclude()).isTrue();
    }
}