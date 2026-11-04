package com.nailinai.ragent.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpSandboxRunnerTest {

    @Test
    @DisplayName("默认关闭：原样返回 launch-command")
    void disabled_shouldReturnOriginal() {
        McpSandboxRunner runner = new McpSandboxRunner(false, "image:latest", "none", "256m", "0.5", true);
        List<String> command = List.of("npx", "-y", "server");

        assertThat(runner.wrap(command, null)).isSameAs(command);
    }

    @Test
    @DisplayName("开启：包 docker run，带断网/限额/只读/工作目录挂载")
    void enabled_shouldWrapWithDocker() {
        McpSandboxRunner runner = new McpSandboxRunner(true, "ragent/mcp:1", "none", "256m", "0.5", true);

        List<String> command = runner.wrap(List.of("node", "server.js"), "/srv/mcp");

        assertThat(command).startsWith("docker", "run", "--rm", "-i");
        assertThat(command).contains("--network=none", "--memory=256m", "--cpus=0.5", "--read-only");
        assertThat(command).contains("-v", "/srv/mcp:/workspace:ro", "-w", "/workspace");
        assertThat(command).endsWith("ragent/mcp:1", "node", "server.js");
    }

    @Test
    @DisplayName("开启但 image 为空：fail-closed")
    void enabledWithoutImage_shouldFail() {
        McpSandboxRunner runner = new McpSandboxRunner(true, "", "none", "256m", "0.5", true);

        assertThatThrownBy(() -> runner.wrap(List.of("node", "server.js"), null))
                .isInstanceOf(IllegalStateException.class);
    }
}