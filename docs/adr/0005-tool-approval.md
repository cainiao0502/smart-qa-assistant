# ADR 0005：MCP 工具调用采用三态人工审批，默认 fail-closed

- 状态：已采纳
- 日期：2026-11

## 背景

MCP 工具可能产生副作用或访问外部世界。仅靠「模型自己判断」不可靠；
全部拒绝又会让只读工具不可用。

## 决策

`ToolApprovalGate` 按 MCP 协议自带的 annotations 分档：

- `readOnlyHint=true` 且无副作用声明：默认放行；
- `destructiveHint` / `openWorldHint` 或**未声明**：要求人工确认（服务端不表态 ≠ 安全）；
- 审批结果三态：`APPROVED` / `REJECTED` / `UNAVAILABLE`（问不到人）；
- 超时、连接断开、同步接口无审批通道 → 一律按未授权处理，绝不放行；
- 同一 run 内同一调用签名批准一次后不重复打扰，下一次 run 必须重新确认；
- `app.agent.tool-approval.trusted-tools` 是管理员显式白名单，不是默认值。

## 后果

- 正面：高风险调用不会被模型静默执行；审批语义可审计（`audit_log` 记录决定）。
- 负面：多一次人工交互；未声明 annotations 的 MCP 工具默认体验偏保守。
- 约束：审批只在有交互通道（SSE）时可用；子代理继承父 run 的审批策略，
  但子代理的 listener 是 NOOP，因此高风险 MCP 调用会被判为 UNAVAILABLE 而阻断。