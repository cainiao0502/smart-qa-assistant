# ADR 0001：保留自研 Agent Runtime，不把核心换成 Spring AI / LangChain4j

- 状态：已采纳
- 日期：2026-11

## 背景

项目需要多步 Planner、原生 function calling、任务级工具预算、人工审批、
上下文压缩与运行恢复。候选方案：

1. 用 Spring AI / LangChain4j 的 Agent 抽象替换自研循环；
2. 保留自研循环，只借用框架的模型客户端与可观测性语义。

## 决策

保留自研 `AgentRuntimeService`（`ragent-bootstrap/.../agent/`）。

- `AgentTurnHook` 作为轮间策略扩展点：上下文压缩、每任务工具预算、审批闸门互不覆盖；
- 工具来源统一为 `ToolExecutorRegistry`（内置 / Skill / MCP），执行前后有结构化失败分类；
- 运行时状态（计划、任务进度、守卫计数、用量）显式建模，可直接落 `agent_run.state_json`
  并支持 checkpoint/resume；
- 模型接入与 OTel GenAI 语义由 `ragent-infra-ai` 提供，不与运行时耦合。

## 后果

- 正面：预算、审批、压缩、恢复等策略可按项目语义精确控制；轨迹可审计；面试可讲细节。
- 负面：需要自己维护循环、超时、取消、熔断与重试；框架生态的现成能力不能直接用。
- 约束：新增能力优先做成 `AgentTurnHook` / `ToolExecutor`，不要在循环里堆 if-else；
  如果未来替换框架，先以适配器方式接入，保持运行时语义不变。

## 备选方案

- 直接换 Spring AI：会丢失任务级预算、审批三态与恢复语义，且现有测试资产无法迁移。
- 换 LangChain4j：同上，且多一层抽象后，工具失败分类与上下文预算更难对齐。