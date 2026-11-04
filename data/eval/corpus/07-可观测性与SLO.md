# 可观测性与 SLO

## 1. SLO 目标

| 指标 | 目标 | 统计口径 |
|---|---|---|
| 可用性 | 99.9% / 月 | 非 5xx 请求占比 |
| 首 token P95 | 2.5 秒 | 流式回答从请求到第一个 message 事件 |
| 检索 P95 | 400 毫秒 | 单次 retrieve 调用 |
| Agent run P95 | 90 秒 | 从 createRun 到终态 |

99.9% 月度可用性对应约 43 分钟错误预算。错误预算消耗超过 50% 时冻结非必要变更。

## 2. 指标

核心 Prometheus 指标：

- `gen_ai_client_token_usage_total`：按 provider/model/token 类型统计；
- `gen_ai_client_operation_duration`：LLM 调用耗时；
- `rag_retrieval_duration`：检索耗时；
- `agent_run_duration`：按终态统计运行耗时；
- `sse_connections_active`：当前活跃 SSE 连接数；
- `chat_feedback_total`：赞/踩反馈计数。

## 3. Trace 与日志

一次聊天应能在 Tempo/Jaeger 中看到完整链路：
`chat.request → rag.retrieve → gen_ai.chat → gen_ai.execute_tool → sse.stream`。

日志通过 MDC 携带 `traceId`、`spanId`、`runId`、`sessionId` 四个关联字段。
任何一行 Agent 日志都能回连到具体运行与 trace。

## 4. 告警

| 告警 | 条件 | 处理 |
|---|---|---|
| 5xx 升高 | 5 分钟错误率 > 2% | 查看最近发布与 DB 连接 |
| 首 token 变慢 | P95 > 3 秒持续 10 分钟 | 检查 LLM 供应商与队列 |
| SSE 连接堆积 | 活跃连接 > 500 | 检查客户端断连与心跳 |
| 嵌入失败 | 失败率 > 5% 持续 5 分钟 | 检查供应商余额与熔断状态 |

## 5. 看板

Grafana 提供 5 个看板：总览、LLM、RAG、Agent、入库。
应用内 `/dashboard` 提供运行量、成功率、成本、延迟与反馈的个人/管理员视图。