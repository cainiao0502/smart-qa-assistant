# ADR 0007：OpenAI 兼容 API 采用薄适配层

## 背景

RAGent 已有自己的 `/api/chat/stream` SSE 协议（thinking / message / agent_step /
references / done 等）。要让外部客户端接入，有两条路：

1. 让客户端适配自定义 SSE 协议；
2. 提供 OpenAI `/v1/chat/completions` 兼容层，复用现有业务链路。

作品集场景需要展示「可被生态消费」的能力，任何 OpenAI SDK 改 `base_url` 即可接入
比自定义协议更有说服力。

## 决策

- **薄适配层，不复制业务逻辑**：`/v1` 控制器只做请求/响应映射，实际仍走
  `ChatService.chat` / `ChatService.streamChat`，因此护栏、会话锁、KB RBAC、
  Agent 循环、引用校验、审计与限流全部复用。
- **传输解耦**：新增 `ChatStreamSink`。前端 SSE 用 `SseChatStreamSink`（事件名与
  序列化保持不变），OpenAI 用 `OpenAiChatStreamSink`（chunk / `[DONE]`）。
- **API Key 只存 SHA-256**：key 是 32 字节 `SecureRandom`，有足够熵，不需要慢哈希；
  原始值只在创建响应返回一次，列表只给前缀。
- **默认无状态会话**：OpenAI 客户端默认每请求生成 `openai-<userId>-<uuid>`；
  需要多轮时传 `ragent.session_id`，服务端按归属校验后复用历史。
- **兼容优先**：未知 model 别名回落默认 KB；`temperature`/`max_tokens` 等采样参数
  暂不支持并明确忽略，而不是报错导致 SDK 不可用。

## 后果

正面：

- 任意 OpenAI SDK/客户端可直接使用；`/v1/models` 把知识库暴露为 `kb:<id>`。
- 业务逻辑单一事实来源，避免 `/api` 与 `/v1` 行为漂移。
- 传输层可测试：chunk 顺序、`[DONE]` 唯一性、错误路径都有单测。

负面：

- 协议转换层需要持续跟进 OpenAI 字段变化；当前只覆盖 chat completions 子集。
- 采样参数、tools/function calling 尚未映射，能力边界需要在 API.md 明示。
- Swagger UI 与 `/v1` 文档默认暴露，生产需 `APP_OPENAPI_ENABLED=false` 关闭。

## 备选方案

- **只提供自定义 SSE**：接入成本转嫁给客户端，放弃生态兼容信号。
- **引入 Spring AI / 现成 OpenAI server 框架**：会绕过现有 Agent/RAG 链路，
  等于维护第二套业务实现。
- **把 `/api/chat/stream` 直接改名为 `/v1/chat/completions`**：破坏前端协议，
  且内部事件（agent_step/tool_result）无法映射为 OpenAI 标准 chunk。