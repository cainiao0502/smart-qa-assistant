# ADR 0008：入站 MCP Server 用 springdoc 转 OpenAPI，GET-only

## 背景

已有 outbound MCP client（stdio/HTTP），但外部 Agent（Claude Desktop、Cursor）无法直接
使用 RAGent 的知识库能力。需要把 `kb_lookup` / `kb_catalog` / `document_detail`
以 MCP tool 暴露，同时保持每用户 KB RBAC 与 API Key 鉴权。

## 决策

- **springdoc MCP + Spring AI WebMVC 传输**：`springdoc-openapi-starter-webmvc-mcp`
  把 OpenAPI operation 转成 MCP tool，`spring-ai-starter-mcp-server-webmvc` 提供
  `/mcp` Streamable HTTP 传输。
- **工具端点 GET-only**：`/mcp-tools/**` 三个只读端点，全部标记 safe，不触发人工审批。
  写操作不进入 MCP 目录。
- **白名单 + 路径排除**：`McpToolCustomizer` 只放行 `/mcp-tools/**`；
  `paths-to-exclude` 排除 `/api/**`、`/v1/**`，避免聊天与管理接口被自动暴露。
- **鉴权沿用 API Key**：`ApiKeyAuthenticationFilter` 覆盖 `/mcp` 与 `/mcp-tools/**`；
  springdoc 的 `McpAuditMdcFilter` 会把入站 `Authorization` 转发给工具回放请求，
  回放再次经过过滤器并绑定 `UserIdHolder`，因此工具内部 RBAC 是 per-user 的。
- **MCP 开启时关闭 GroupedOpenApi**：grouped spec 存在时 springdoc 无法把默认 spec
  写入 MCP 等待的缓存，表现为启动等待 180s 后 0 工具；Swagger 默认 `/v3/api-docs` 仍可用。
- **`base-url` 可配置**：默认 `http://127.0.0.1:${server.port}`，容器部署可指向
  内部服务地址。

## 后果

正面：

- 任意 MCP 客户端可直接接入；工具 schema 自动来自 OpenAPI，无需手写 JSON Schema。
- 复用现有 tool executor、KB RBAC、API Key 与审计，不复制业务逻辑。
- 默认关闭，且只读 GET，降低误暴露风险。

负面：

- 工具调用是 HTTP 回放（`base-url`），比进程内调用多一跳；多实例部署需保证
  `base-url` 指向可访问的实例。
- springdoc 适配层不会把工具 HTTP 错误映射为 MCP `isError`，错误以
  `{error, code}` 文本返回，需要客户端/模型自行判断。
- MCP 开启时失去 grouped Swagger 文档（框架限制），需要时只能二选一。

## 备选方案

- **手写 JSON-RPC MCP Server**：完全可控，但需要自行实现 initialize/tools/list/
  tools/call 与 Streamable HTTP 会话，维护成本高。
- **Spring AI `@McpTool` 原生工具**：可进程内执行，但需自行解决每请求用户身份与
  Spring Security 上下文传播。
- **外部 MCP gateway 代理 REST**：多一个部署组件，且鉴权/身份透传仍需自建。