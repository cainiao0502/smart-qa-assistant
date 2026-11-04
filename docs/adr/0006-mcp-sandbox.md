# ADR 0006：MCP HTTP 访问做 SSRF 防护，stdio 沙箱默认关闭但 fail-closed

- 状态：已采纳
- 日期：2026-11

## 背景

MCP Server 分为 HTTP/SSE 与 stdio 两类：

- HTTP/SSE 的 `baseUrl` 由用户配置，可能指向 loopback、私网或云元数据端点（SSRF）；
- stdio 的 `command` 在本机执行，等价于把命令执行权交给配置方。

## 决策

**HTTP/SSE（默认开启）**：`SsrfGuard` 在每次请求前解析主机并阻断
loopback / 私网 / link-local / multicast / IPv6 ULA / `169.254.169.254`；
重定向不自动跟随；内网自建 MCP 可通过 `app.mcp.ssrf-allowlist` 按主机名放行（不做 CIDR）。

**stdio（`app.mcp.sandbox.enabled` 默认 false）**：开启后 `McpSandboxRunner` 用 Docker 包裹：

```
docker run --rm -i --network=none --memory=256m --cpus=0.5 --read-only \
  -v <workingDirectory>:/workspace:ro -w /workspace <image> <command...>
```

- 沙箱开启但 Docker 不可用 → 拒绝启动 stdio server（fail-closed），不回退本地执行；
- 沙箱关闭时保留本地 `ProcessBuilder`，并在启动日志中明确记录风险；
- Windows 无 Docker 的本地开发场景不静默降级为「看起来安全」。

## 后果

- 正面：默认部署不会被一个恶意 MCP 配置变成 SSRF 跳板或本机 RCE。
- 负面：需要为 stdio MCP 准备沙箱镜像；内网 MCP 需要显式 allowlist。
- 约束：allowlist 只做主机名精确匹配，不做通配/CIDR；新增传输类型必须复用同一套校验。

## 备选方案

- 只做 URL 前缀黑名单：可被 DNS rebinding、重定向与十进制 IP 绕过，不采纳。
- 默认开启沙箱：会让本地开发在没有 Docker 时完全不可用，故默认关闭 + fail-closed。