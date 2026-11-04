# MCP 集成与安全

## 1. 传输类型

平台支持三种 MCP 传输：

| 类型 | 适用场景 | 配置字段 |
|---|---|---|
| streamable-http | 远程服务，推荐 | baseUrl / headers |
| SSE | 兼容旧版远程服务 | baseUrl |
| stdio | 本机子进程 | command / args / workingDirectory |

stdio 服务必须遵守「stdout 只输出 JSON-RPC」的约定，日志一律写 stderr。
stdout 混入日志会导致协议解析失败。

## 2. SSRF 防护

HTTP/SSE 类型的 `baseUrl` 在每次请求前解析主机并校验：

- 阻断 loopback（127.0.0.0/8、::1）；
- 阻断私网（10/8、172.16/12、192.168/16）与 link-local；
- 阻断云元数据地址 169.254.169.254；
- 阻断 IPv6 ULA 与 multicast；
- 不自动跟随重定向，避免 302 绕过。

内网自建 MCP 可通过 `app.mcp.ssrf-allowlist` 按主机名精确放行，不支持 CIDR 与通配符。

## 3. stdio 沙箱

`app.mcp.sandbox.enabled` 默认关闭。开启后 stdio 服务运行在 Docker 中：

```
docker run --rm -i --network=none --memory=256m --cpus=0.5 --read-only \
  -v <workingDirectory>:/workspace:ro -w /workspace <image> <command...>
```

沙箱开启但 Docker 不可用时，系统**拒绝启动** stdio 服务，而不是静默回退到本机执行。
这是 fail-closed 设计：宁可不提供能力，也不把命令执行权无声交给配置方。

## 4. 工具审批

审批依据 MCP 协议自带的 annotations：

- `readOnlyHint=true` 且无副作用声明：默认放行；
- `destructiveHint` 或 `openWorldHint`：要求人工确认；
- 未声明任何 annotations：按最保守档处理，要求确认。

审批结果三态：APPROVED / REJECTED / UNAVAILABLE。超时、连接断开、同步接口没有审批通道，
一律按未授权处理，绝不放行。同一 run 内同一调用签名批准一次后不重复打扰，下一次 run 必须重新确认。

## 5. 其他限制

- 工具列表缓存 300 秒；
- 单次 MCP 请求超时 30 秒；
- 工具输出超过上限会截断并标记，避免撑爆模型上下文。