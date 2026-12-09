package com.nailinai.ragent.mcp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * MCP stdio 进程的 Docker 沙箱包装（可选，默认关闭）。
 *
 * <p>stdio MCP 的 launch-command 是管理员配置的任意命令，直接 ProcessBuilder 启动
 * 等于把宿主机执行权交给配置。开启后包一层 {@code docker run}：
 * 默认断网、只读根文件系统、内存/CPU 限额，工作目录只读挂载。</p>
 *
 * <p>默认关闭是刻意的：Docker 不可用或镜像不存在时，fail-closed 会让 MCP 整体不可用。
 * 生产建议开启；本地/单机默认保持原行为，但审批闸门仍然生效。</p>
 */
@Component
public class McpSandboxRunner {

    private static final Logger log = LoggerFactory.getLogger(McpSandboxRunner.class);

    private final boolean enabled;
    private final String image;
    private final String network;
    private final String memory;
    private final String cpus;
    private final boolean readOnlyRoot;

    public McpSandboxRunner(
            @Value("${app.mcp.sandbox.enabled:false}") boolean enabled,
            @Value("${app.mcp.sandbox.image:ragent-mcp-runner:latest}") String image,
            @Value("${app.mcp.sandbox.network:none}") String network,
            @Value("${app.mcp.sandbox.memory:256m}") String memory,
            @Value("${app.mcp.sandbox.cpus:0.5}") String cpus,
            @Value("${app.mcp.sandbox.read-only-root:true}") boolean readOnlyRoot) {
        this.enabled = enabled;
        this.image = image;
        this.network = network;
        this.memory = memory;
        this.cpus = cpus;
        this.readOnlyRoot = readOnlyRoot;
    }

    public List<String> wrap(List<String> launchCommand, String workingDirectory) {
        if (!enabled) {
            return launchCommand;
        }
        if (launchCommand == null || launchCommand.isEmpty()) {
            return launchCommand;
        }
        if (!StringUtils.hasText(image)) {
            throw new IllegalStateException("MCP sandbox enabled but image is empty");
        }
        List<String> command = new ArrayList<>();
        command.add("docker");
        command.add("run");
        command.add("--rm");
        command.add("-i");
        command.add("--network=" + network);
        command.add("--memory=" + memory);
        command.add("--cpus=" + cpus);
        if (readOnlyRoot) {
            command.add("--read-only");
        }
        if (StringUtils.hasText(workingDirectory)) {
            command.add("-v");
            command.add(workingDirectory + ":/workspace:ro");
            command.add("-w");
            command.add("/workspace");
        }
        command.add(image);
        command.addAll(launchCommand);
        // 启动命令可能携带 --api-key/--header 等凭据，日志必须先脱敏
        log.info("MCP stdio will run in sandbox: {}", McpSecretRedactor.redactLaunchCommand(command));
        return command;
    }

    public boolean isEnabled() {
        return enabled;
    }
}