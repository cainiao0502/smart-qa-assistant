# 📡 Mini Ragent API 文档

> 后端默认运行在 `http://localhost:8080`

## 通用说明

### 响应格式

所有接口统一返回 `Result<T>` 结构：

```json
{
  "code": "SUCCESS",
  "message": "success",
  "data": { ... }
}
```

### 错误码

| code | 说明 |
|------|------|
| `SUCCESS` | 请求成功 |
| `BAD_REQUEST` | 参数校验失败或业务逻辑错误 |
| `NOT_FOUND` | 资源不存在 |
| `INTERNAL_ERROR` | 服务器内部错误 |
| `UNAUTHORIZED` | 未登录或登录已过期 |
| `FORBIDDEN` | 无权限访问 |
| `CONFLICT` | 冲突（如会话正在处理中，请稍后再试） |

错误响应示例：

```json
{
  "code": "NOT_FOUND",
  "message": "session not found: abc123",
  "data": null
}
```

---

## 1. 聊天 `/api/chat`

### 1.1 同步聊天

```
POST /api/chat
Content-Type: application/json
```

**请求体：**

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| sessionId | string | ✅ | 会话ID |
| question | string | ✅ | 用户问题 |
| kbId | long | ❌ | 知识库ID，不传则为通用对话 |
| topK | int | ❌ | 旧版兼容字段，聊天接口忽略；由管理员检索配置决定 |
| scoreThreshold | double | ❌ | 旧版兼容字段，聊天接口忽略；由管理员检索配置决定 |
| documentIds | long[] | ❌ | 限定检索的文档ID列表 |
| fileTypes | string[] | ❌ | 限定检索的文件类型 |
| documentNameKeyword | string | ❌ | 文档名关键词过滤 |
| skillNames | string[] | ❌ | 启用的Skill名称列表 |
| agentEnabled | boolean | ❌ | 是否启用Agent增强模式 |

**响应体 `data`：**

```json
{
  "runId": "run-abc123",
  "runStatus": "COMPLETED",
  "answer": "这是AI的回答...",
  "answerMode": "agent",
  "clarification": null,
  "retrievalConfig": {
    "topK": 4,
    "scoreThreshold": 0.600,
    "originalQuery": "原始问题",
    "effectiveQuery": "改写后的问题",
    "queryRewritten": true,
    "reranked": false
  },
  "references": [...],
  "toolCalls": [...],
  "agentPlan": [...],
  "currentActionKey": "",
  "completedTaskKeys": [...],
  "agentSteps": [...]
}
```

`answerMode` 取值：

| 值 | 说明 |
|------|------|
| `rag` | 已选择知识库且未开启 Agent 时，使用检索证据生成回答并返回引用 |
| `no_evidence` | 检索没有返回可用片段，直接提示用户补充关键词或检查知识库选择 |
| `agent` | 用户开启 Agent 或选择 Skill 后，走 Agent 编排和工具调用 |
| `chat` | 直连 LLM（SYSTEM 意图） |
| `clarify` | 澄清追问，`clarification` 字段为追问内容，`answer` 同步回填 |

### 1.2 流式聊天（SSE）

```
POST /api/chat/stream
Content-Type: application/json
Accept: text/event-stream
```

请求体与同步聊天相同。

**SSE 事件类型：**

| 事件名 | 说明 | data 格式 |
|--------|------|-----------|
| `start` | 流开始 | `{"sessionId":"...","kbId":1}` |
| `ping` | 心跳（每10秒） | `{"ts":1234567890}` |
| `thinking` | 思考内容增量 | `{"delta":"思考片段..."}` |
| `message` | 回答内容增量 | `{"delta":"回答片段..."}` |
| `clarify` | 澄清追问（问题模糊时触发，随后发 `done` 结束流） | `{"clarification":"追问内容"}` |
| `run_status` | Agent运行状态变更 | `{"runId":"...","status":"RUNNING"}` |
| `agent_step` | Agent执行步骤 | AgentStep对象 |
| `agent_plan` | Agent计划更新 | `{"runId":"...","tasks":[...],"currentActionKey":"...","completedTaskKeys":[...]}` |
| `tool_result` | 工具调用结果 | ToolCallTrace对象 |
| `tool_calls` | 全部工具调用汇总 | ToolCallTrace数组 |
| `references` | 参考来源 | ReferenceChunk数组 |
| `done` | 流结束，包含完整响应 | ChatResponse对象 |
| `error` | 错误 | `{"message":"错误信息"}` |

### 1.3 获取会话消息

```
GET /api/chat/sessions/{sessionId}/messages
```

**响应：** `ChatMessage` 数组

### 1.4 获取会话列表

```
GET /api/chat/sessions
```

**响应：**

```json
[
  {
    "sessionId": "sess-abc",
    "title": "关于部署的问题",
    "preview": "",
    "kbId": 1,
    "kbName": "default_kb",
    "messageCount": 6,
    "lastActivityAt": "2025-01-15T10:30:00"
  }
]
```

### 1.5 删除会话

```
DELETE /api/chat/sessions/{sessionId}
```

### 1.6 获取Agent运行详情

```
GET /api/chat/runs/{runId}
```

**响应：** AgentRunDetail 对象，包含运行状态、步骤列表、最终回答、`usage`（token/成本/耗时）与 `traceId`。

### 1.7 提交回答反馈

```
POST /api/chat/runs/{runId}/feedback
Content-Type: application/json
Authorization: Bearer <token>

{
  "rating": -1,                       // 1 = 有帮助，-1 = 没帮助
  "reasonCodes": ["citation_wrong"],  // 可选
  "comment": "引用页码不对"           // 可选
}
```

同一用户对同一 run 重复提交按 upsert 处理。仅 run 的 owner 可提交（fail-closed）。

### 1.8 查询回答反馈

```
GET /api/chat/runs/{runId}/feedback
```

返回当前用户对该 run 的反馈；未评价时 `data` 为 `null`。

### 1.9 恢复被中断的运行

```
POST /api/chat/runs/{runId}/resume
Authorization: Bearer <token>
```

**前提：**

- 仅 run 的所有者可以恢复（非本人返回 404）；
- 仅 `INTERRUPTED` 状态可恢复（其余状态返回 `CONFLICT`）；
- 同一会话的并发恢复会命中会话锁，返回 `CONFLICT`。

**响应：** 与同步聊天相同的 `ChatResponse`——恢复是同步的，返回时最终回答已生成并落库。

**语义：**

- 进程重启后，`AgentRunRecoveryRunner` 会把遗留的 `RUNNING` 运行标记为 `INTERRUPTED`；
  运行过程每完成一步都会把快照写入 `agent_run.state_json` 并刷新心跳。
- 已完成的主循环（`loopCompleted=true`）只重新生成最终回答，不重跑 Planner。
- 恢复不会重放「中断时正在执行」的工具调用：该调用会以 `INTERRUPTED` 步骤记录，
  并提示模型先核实实际状态，避免对写操作造成重复副作用。
- 若进程在「保存回答之后、写终态之前」挂掉，恢复只补写终态并返回既有回答，不重复计费。

### 1.10 运行中插话

```
POST /api/chat/runs/{runId}/steer
Authorization: Bearer <token>
Content-Type: application/json

{ "message": "只查 2026 年的数据" }
```

**前提：** 仅 run 所有者、且 run 处于 `RUNNING` 状态；消息最长 500 字。

**语义：**

- 消息在**下一轮 Planner 决策前**进入轨迹（`steering` 步骤），模型据此调整方向；
- 不修改 system prompt、不绕过工具审批、不计入 `maxSteps` 步数预算；
- 单次运行最多排队 `app.agent.steering.max-messages`（默认 5）条，超出返回 `CONFLICT`；
- 流式运行会额外下发 `steering` SSE 事件（`{"runId":"...","message":"..."}`）。

---

## 2. 知识库 `/api/kb`

> 服务化部署下知识库由管理员统一运营：创建 / 改名 / 删除 / 上传文档 / 成员管理
> 仅 **admin** 可调用；普通用户只能读取与检索被管理员打开「普通用户可检索」开关的库。
> 已保留 OWNER/EDITOR/VIEWER 规则给管理端与后续“内部员工 RAG”扩展。

### 2.1 创建知识库

```
POST /api/kb
Content-Type: application/json
```

> 仅管理员。

**请求体：**

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| name | string | ✅ | 知识库名称 |
| description | string | ❌ | 描述 |

### 2.2 获取知识库列表

```
GET /api/kb
```

**响应：**

```json
[
  {
    "id": 1,
    "name": "default_kb",
    "description": "Mini Ragent default knowledge base",
    "createdAt": "2025-01-01T00:00:00",
    "updatedAt": "2025-01-01T00:00:00",
    "role": "OWNER",
    "ownerUserId": 1,
    "userRetrievable": false
  }
]
```

普通用户的列表只包含自己可读的库：管理员打开 `userRetrievable` 的库、自己拥有的库、
以及被分享的库。管理员列表返回全部库。`role` 为 `VIEWER` 表示只读。

### 2.3 删除知识库

```
DELETE /api/kb/{kbId}
```

仅管理员可删除。管理端仍保留 owner/editor 规则；普通用户不再有删库入口。

### 2.4 成员列表

```
GET /api/kb/{kbId}/members
```

**响应：** `KbMemberResponse` 数组，owner 排在最前（`role=OWNER`）：

```json
[
  { "userId": 1, "username": "alice", "role": "OWNER", "owner": true },
  { "userId": 2, "username": "bob", "role": "EDITOR", "owner": false },
  { "userId": 3, "username": "carol", "role": "VIEWER", "owner": false }
]
```

仅管理员或知识库所有者可查看成员列表。可检索权限本身不会公开成员用户名和 ID。

### 2.5 分享 / 修改角色

```
POST /api/kb/{kbId}/members
Content-Type: application/json

{ "username": "bob", "role": "EDITOR" }
```

`userId` 与 `username` 二选一；`role` 取 `VIEWER`（默认）或 `EDITOR`。
当前 HTTP 写接口仅管理员可调用；重复分享同一用户按 upsert 改角色处理；不能把 owner 自己加为成员。

### 2.6 移除成员

```
DELETE /api/kb/{kbId}/members/{userId}
```

仅管理员可操作。

### 2.7 普通用户可见性开关

```
PUT /api/kb/{kbId}/visibility
Authorization: Bearer <admin-token>
Content-Type: application/json

{ "userRetrievable": true }
```

仅管理员可调用。打开后，普通用户在知识库列表中能看到该库并在聊天问答中检索；
这个开关不会授权查看文档目录、全文、切片、原文件或索引任务。关闭后，未被单独分享的普通用户不可见也不可检索（管理员及库成员不受影响）。

> **权限矩阵**：
> - **管理员**：全部知识库的读 / 写 / 管理成员 / 删库 / 可见性开关；
> - **普通用户**：问答检索 `userRetrievable=true` 的库（以及自己拥有/被分享的库）；直接读取文档源内容需要是知识库成员或所有者；
> - 写操作（创建、上传、重建索引、删除、成员管理、可见性）统一要求管理员。
> 无权限访问返回 404（不暴露知识库存在）；只读用户尝试写返回 `FORBIDDEN`。

---

## 3. 文档管理 `/api`

### 3.1 上传文档

```
POST /api/kb/{kbId}/documents/upload
Content-Type: multipart/form-data
```

**参数：**

| 字段 | 类型 | 说明 |
|------|------|------|
| file | File | 文档文件（支持 txt、md、pdf） |

**响应：** DocumentResponse 对象

### 3.2 获取文档列表

```
GET /api/kb/{kbId}/documents
```

文档列表、详情、原文件和任务信息只对管理员、知识库所有者及成员开放。仅有普通问答检索权限的用户会收到 404。

### 3.3 获取文档详情

```
GET /api/documents/{docId}
```

**响应：** 包含文档原文内容和切片列表。

### 3.4 触发文档索引

```
POST /api/documents/{docId}/index?forceReindex=false
```

异步操作，立即返回任务信息。前端通过轮询 `/api/tasks/{taskId}` 获取进度。

**响应：**

```json
{
  "id": 1,
  "docId": 5,
  "kbId": 1,
  "status": "PENDING",
  "progress": "PENDING",
  "errorMessage": null,
  "createdAt": "2025-01-15T10:00:00",
  "updatedAt": "2025-01-15T10:00:00"
}
```

**任务状态流转：** `PENDING` → `RUNNING` → `SUCCESS` / `FAILED`

**进度阶段：** `PENDING` → `PARSING` → `CHUNKING` → `CONTEXTUALIZING` → `EMBEDDING` → `INDEXING`

### 3.5 删除文档

```
DELETE /api/documents/{docId}
```

### 3.6 原文预览/下载

```
GET /api/documents/{docId}/file
Authorization: Bearer <token>
```

返回原文件流（`Content-Disposition: inline`），前端 PDF.js 用带 Authorization 的请求读取。
归属校验与文档详情一致：越权返回 404。

---

## 4. 异步任务 `/api/tasks`

### 4.1 查询任务状态

```
GET /api/tasks/{taskId}
```

前端每 1.5 秒轮询一次，直到 status 为 `SUCCESS` 或 `FAILED`。

---

## 5. MCP Server `/api/mcp`

### 5.1 获取MCP概览

```
GET /api/mcp/servers
```

**响应：**

```json
{
  "enabled": true,
  "requestTimeoutMs": 30000,
  "toolCacheSeconds": 300,
  "serverCount": 2,
  "enabledServerCount": 1,
  "availableServerCount": 1,
  "totalToolCount": 5,
  "servers": [...]
}
```

### 5.2 创建MCP Server

```
POST /api/mcp/servers
Content-Type: application/json
```

**请求体：**

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| serverId | string | ✅ | Server唯一标识 |
| enabled | boolean | ❌ | 是否启用（默认true） |
| type | string | ❌ | 传输类型（默认 streamable-http） |
| baseUrl | string | ❌ | HTTP类型的Server地址 |
| apiKey | string | ❌ | API密钥 |
| command | string | ❌ | stdio类型的启动命令 |
| args | string[] | ❌ | 命令参数 |
| workingDirectory | string | ❌ | 工作目录 |
| toolNamePrefix | string | ❌ | 工具名前缀 |
| allowedTools | string[] | ❌ | 允许的工具列表 |
| headers | map | ❌ | HTTP请求头 |
| environment | map | ❌ | 环境变量 |

### 5.3 更新MCP Server

```
PUT /api/mcp/servers/{serverId}
```

请求体同创建。

### 5.4 删除MCP Server

```
DELETE /api/mcp/servers/{serverId}
```

### 5.5 启动MCP Server

```
POST /api/mcp/servers/{serverId}/start
```

### 5.6 停止MCP Server

```
POST /api/mcp/servers/{serverId}/stop
```

---

## 6. Skill `/api/skills`

### 6.1 获取Skill列表

```
GET /api/skills
```

**响应：**

```json
[
  {
    "name": "codeagent",
    "title": "Code Agent",
    "description": "Use the codeagent skill as an executable tool to transform retrieved coding context into implementation guidance.",
    "toolName": "codeagent_transform",
    "executorType": "llm",
    "executable": true
  }
]
```

### 6.2 获取Skill详情

```
GET /api/skills/{name}
```

### 6.3 创建Skill

```
POST /api/skills
Content-Type: application/json
```

### 6.4 更新Skill

```
PUT /api/skills/{name}
```

### 6.5 删除Skill

```
DELETE /api/skills/{name}
```

### 6.6 导入Skill

```
POST /api/skills/import
Content-Type: multipart/form-data
```

| 参数 | 类型 | 说明 |
|------|------|------|
| file | File | Skill定义文件 |
| name | string | 自定义名称（可选） |
| overwrite | boolean | 是否覆盖同名Skill（默认false） |

### 6.7 执行Skill（调试）

```
POST /api/skills/{name}/execute
Content-Type: application/json
```

**请求体：**

```json
{
  "question": "帮我写一个排序算法",
  "arguments": { "language": "java" }
}
```

**响应：**

```json
{
  "skillName": "codeagent",
  "question": "帮我写一个排序算法",
  "summary": "执行摘要",
  "output": "执行结果",
  "trace": "执行轨迹"
}
```

### 6.8 重新加载Skill

```
POST /api/skills/reload
```

从磁盘重新加载所有Skill定义。

---

### 6.9 获取技能目录（用户端）

```
GET /api/skills/available
```

对话页用它列出「可勾选启用的技能」，**普通登录用户即可访问**（`/api/skills/**` 其余接口均要求 `admin` 角色）。

**响应：** `SkillDefinitionResponse` 数组——仅元数据，**不含 SKILL.md 正文**：

```json
[
  {
    "name": "codeagent",
    "title": "Code Agent",
    "description": "Use the codeagent skill as an executable tool to transform retrieved coding context into implementation guidance.",
    "toolName": "codeagent_transform",
    "executorType": "llm_transform",
    "executable": true
  }
]
```

> 正文只在模型调用 `load_skill` 工具时进入本轮上下文（渐进式披露第二层），不通过 HTTP 下发给普通用户；需要正文的管理端场景请用 6.2 的详情接口。

---

## 7. 认证 `/api/auth`

> 除 `login` / `register` 外，所有 `/api/**` 接口均需携带 `Authorization: Bearer <token>`。
>
> 其中平台级高危能力与管理接口仅 `admin` 角色可访问：`/api/admin/**`、`/api/mcp/**`、`/api/retrieval/debug/**`，以及 `/api/skills/**` —— **例外是 `GET /api/skills/available`**（技能目录，普通用户可见，用于对话页勾选技能）。普通用户访问受保护路径返回 `FORBIDDEN`。

### 7.1 注册

```
POST /api/auth/register
Content-Type: application/json
```

**请求体：**

```json
{
  "username": "testuser",
  "password": "<your-password>"
}
```

**响应：** `LoginResponse`（含 `token` 与用户信息），注册成功即自动登录。

### 7.2 登录

```
POST /api/auth/login
Content-Type: application/json
```

**请求体：**

```json
{
  "username": "testuser",
  "password": "<your-password>"
}
```

**响应：**

```json
{
  "token": "xxxx-xxxx-xxxx",
  "user": {
    "id": 1,
    "username": "testuser",
    "role": "user"
  }
}
```

### 7.3 登出

```
POST /api/auth/logout
```

### 7.4 获取当前用户

```
GET /api/auth/me
```

**响应：** 当前登录用户信息。

---

## 8. 会话并发控制

同一会话同时发起多条消息时，后到的请求会收到：

```json
{
  "code": "CONFLICT",
  "message": "当前会话正在处理中，请稍后再试",
  "data": null
}
```

保证同一会话的消息串行执行，避免上下文互相污染。流式接口（SSE）会在 `error` 事件中返回相同提示。

---

## 9. 长期记忆 `/api/memory`

### 9.1 查看我的记忆

```
GET /api/memory
```

返回当前用户的记忆列表（`type/content/confidence/sourceRunId` 等）。抽取默认关闭，
开启后由 utility 模型异步从完成对话中提取偏好/事实。

### 9.2 删除我的记忆

```
DELETE /api/memory/{memoryId}
```

只允许删除当前用户自己的记录；不存在或他人记录返回 404。

---

## 10. 用量与质量看板

> 时间参数为 ISO-8601 本地时间（`2026-11-01T00:00:00`），缺省最近 7 天，最长 90 天。
> `/api/admin/**` 仅管理员可访问；`/api/me/usage` 所有登录用户可用（只看自己）。

### 10.1 管理员概览

```
GET /api/admin/metrics/overview?from=...&to=...
```

**响应 `data`：** 运行次数/完成/失败、成功率、token、成本、平均与 P95 耗时、
正/负反馈数与好评率。

### 10.2 管理员时间序列

```
GET /api/admin/metrics/timeseries?metric=runs|tokens|cost|feedback&bucket=hour|day&from=...&to=...
```

**响应 `data`：** `[{ "bucket": "2026-11-01T00:00:00", "value": 12 }]`。
非法 `metric` / `bucket` 返回 `BAD_REQUEST`。

### 10.3 个人用量

```
GET /api/me/usage?from=...&to=...
```

**响应 `data`：** 当前用户的运行次数、token、成本、平均与 P95 耗时（只统计本人发起的 Agent 运行）。

---

## 11. API Key `/api/api-keys`

> 仅管理员可用（服务化部署下普通用户不开放程序化接入）。原始 key **只在创建响应返回一次**，
> 服务端只保存 SHA-256；后续列表只返回 `keyPrefix`。

### 11.1 创建

```
POST /api/api-keys
Authorization: Bearer <token>
Content-Type: application/json

{ "name": "my-script", "expiresAt": "2027-01-01T00:00:00" }
```

**响应 `data`：**

```json
{
  "id": 1,
  "name": "my-script",
  "keyPrefix": "sk-rag-abcd1234",
  "scopes": "chat:write",
  "apiKey": "sk-rag-...",
  "expiresAt": "2027-01-01T00:00:00",
  "createdAt": "2026-11-04T12:00:00"
}
```

`expiresAt` 可省略（永不过期）；过去的 `expiresAt` 返回 `BAD_REQUEST`。

### 11.2 列表 / 撤销

```
GET    /api/api-keys
DELETE /api/api-keys/{id}
```

列表不返回原始 key；撤销只能操作本人的 key，重复撤销返回 404。

---

## 12. OpenAI 兼容接口 `/v1`

> 认证：`Authorization: Bearer sk-rag-...`。该路径不经过 sa-token，只认 API Key。
> 接口文档：`/swagger-ui.html`（`public-v1` 分组）。

### 12.1 模型列表

```
GET /v1/models
Authorization: Bearer sk-rag-...
```

返回：

```json
{
  "object": "list",
  "data": [
    { "id": "ragent", "object": "model", "owned_by": "ragent" },
    { "id": "kb:12", "object": "model", "owned_by": "demo-kb" }
  ]
}
```

`kb:<id>` 是当前 key 所属用户可读的知识库别名；`ragent` 使用默认/第一个可读知识库。

### 12.2 Chat Completions

```
POST /v1/chat/completions
Authorization: Bearer sk-rag-...
Content-Type: application/json

{
  "model": "kb:12",
  "messages": [{ "role": "user", "content": "项目支持哪些文档格式？" }],
  "stream": false,
  "ragent": {
    "session_id": "openai-7-existing",
    "agent_enabled": true
  }
}
```

`top_k` 和 `score_threshold` 为旧版兼容字段，聊天请求会采用管理员的全局或知识库检索配置。

**非流式响应：** 标准 `chat.completion`，额外字段：

- `usage`：`prompt_tokens / completion_tokens / total_tokens`；
- `x_ragent`：`session_id / resolved_model / run_id / trace_id / references`；
- 响应头 `X-Ragent-Session-Id`。

**流式响应（`stream: true`）：** 标准 `chat.completion.chunk`，最后 `data: [DONE]`。
`thinking` 事件映射为 `delta.reasoning_content`；`agent_step/tool_result/ping` 等内部事件不输出。
`stream_options.include_usage=true` 时在最终 chunk 前追加 usage chunk。

```text
data: {"id":"chatcmpl-...","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant"},"finish_reason":null}]}

data: {"id":"chatcmpl-...","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":"支持 "},"finish_reason":null}]}

data: {"id":"chatcmpl-...","object":"chat.completion.chunk","choices":[{"index":0,"delta":{},"finish_reason":"stop"}],"x_ragent":{...}}

data: [DONE]
```

**会话语义：** 只取 `messages` 中最后一条 `user` 消息作为本轮问题；多轮上下文通过
`ragent.session_id` 复用服务端历史。未传时生成 `openai-<userId>-<uuid>` 并回传；
传入他人 session ID 返回 404。

**模型解析：** `ragent.kb_id` > `model: kb:<id>` > `APP_OPENAI_DEFAULT_KB_ID` >
第一个可读知识库；未知 model 别名（如 `gpt-4o-mini`）回落默认 KB，实际值见
`x_ragent.resolved_model`。

**暂不支持：** `temperature` / `top_p` / `max_tokens` / `tools` 等采样与工具参数会被忽略；
`messages` 中的图片 part 也会忽略。错误统一为：

```json
{ "error": { "message": "...", "type": "invalid_request_error", "param": null, "code": "invalid_api_key" } }
```

| HTTP | 场景 |
|---|---|
| 401 | key 缺失/无效/过期/撤销 |
| 403 | key 缺少 `chat:write` scope |
| 400 | 请求无效、无可用知识库、上下文超长 |
| 404 | session 不属于当前用户 / 知识库不可读 |
| 429 | 超过 `app.ratelimit.openai.*` 限流 |
| 500 | 服务端/模型异常 |

---

## 13. 入站 MCP Server `/mcp`

> 默认关闭。设置 `APP_MCP_SERVER_ENABLED=true` 重启后启用；`APP_MCP_SERVER_BASE_URL`
> 指定工具回放调用本服务的地址（容器内默认 `http://127.0.0.1:8080`）。
> 传输为 MCP Streamable HTTP，`/mcp` 与 `/mcp-tools/**` 都需要
> `Authorization: Bearer sk-rag-...`，且 key 需要 `chat:write` scope。

### 13.1 工具

| 工具 | 参数 | 返回 |
|---|---|---|
| `kb_lookup` | `kbId`（必填）、`query`（必填） | 按管理员配置检索片段，并返回摘要与引用 |
| `kb_catalog` | `kbId`（必填） | 文档目录（数量 + 文档列表） |
| `document_detail` | `kbId`（必填）、`docId` / `documentName` 二选一 | 文档详情与切片引用 |

所有工具都是 GET（只读），不会触发人工审批。`kb_lookup` 走知识库问答权限，普通用户仅能访问已开放检索的库。
`kb_catalog` 与 `document_detail` 会返回文档元数据或切片，只对管理员、知识库所有者和成员开放。
无权限调用返回错误内容：

```json
{ "error": "knowledge base not found", "code": "NOT_FOUND" }
```

### 13.2 JSON-RPC 示例

```bash
# initialize（响应头返回 Mcp-Session-Id）
curl -i -X POST localhost:8080/mcp \
  -H "Authorization: Bearer sk-rag-..." \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"curl","version":"1"}}}'

# tools/list / tools/call：带上 Mcp-Session-Id
curl -X POST localhost:8080/mcp \
  -H "Authorization: Bearer sk-rag-..." \
  -H "Mcp-Session-Id: <id>" \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"kb_catalog","arguments":{"kbId":1}}}'
```

客户端配置（Claude Desktop / Cursor 等）：

```json
{
  "mcpServers": {
    "ragent": {
      "url": "http://localhost:8080/mcp",
      "headers": { "Authorization": "Bearer sk-rag-..." }
    }
  }
}
```

### 13.3 注意

- MCP 开启时 springdoc 的 `GroupedOpenApi` 会自动关闭（grouped spec 会导致 MCP
  等待默认 spec 超时、0 工具）；`/v3/api-docs` 与 Swagger UI 仍可访问。
- `/mcp-tools/**` 是工具回放端点，通常只由 MCP Server 内部调用；直接调用同样需要 API Key。
- 工具错误以 `{error, code}` 文本返回；springdoc 适配层不会把 HTTP 错误映射为
  MCP `isError`，客户端/模型应按内容判断。

## 14. 管理端 Prompt 配置中心 `/api/admin/prompts`

> 仅管理员可访问（`AsyncSafeSaInterceptor` 对 `/api/admin/**` 做 admin 校验）。
> 发布/回滚/重置写入 `audit_log`，审计 detail 只包含 key/version/checksum，不落 Prompt 正文。
> 聊天热路径只读内存缓存，默认 TTL 60s；发布在当前实例立即生效，多实例最多一个 TTL 后一致。

### 14.1 可配置模板

| key | 用途 | 必需占位符 |
|---|---|---|
| `chat.rag_system` | RAG 模式 system prompt | 无 |
| `chat.rag_user` | RAG 模式 user prompt | `question`、`history`、`context`（允许 `document_catalog`） |
| `chat.general_system` | 未选知识库时的 system prompt | 无 |
| `chat.direct_user` | 未选知识库时的 user prompt | `question`、`history` |
| `chat.query_rewrite` | 查询改写 | `question` |
| `agent.compaction_system` | 上下文压缩 system | 无 |
| `agent.compaction_user` | 上下文压缩 user | `observations` |
| `ingest.contextual_enrichment` | 入库上下文补全 | `document_name`、`document`、`chunk` |
| `memory.extract` | 长期记忆抽取 | `question`、`answer` |

发布时校验：非空、≤ 32,768 字符、必需占位符齐全、不允许未知 `{{...}}`。
无 ACTIVE 行时使用 classpath / 内置默认模板；DB 异常或运行期读到非法内容时回退
lastGood → 默认，不会阻断聊天。

### 14.2 列表与详情

```bash
TOKEN=<sa-token>
curl -s localhost:8080/api/admin/prompts -H "Authorization: Bearer $TOKEN"
curl -s localhost:8080/api/admin/prompts/chat.rag_system -H "Authorization: Bearer $TOKEN"
```

详情响应（节选）：

```json
{
  "code": "SUCCESS",
  "data": {
    "key": "chat.rag_system",
    "label": "RAG System Prompt",
    "activeVersion": 2,
    "customized": true,
    "content": "You are Mini Ragent...",
    "defaultContent": "You are Mini Ragent...",
    "requiredVariables": [],
    "allowedVariables": [],
    "updatedAt": "2026-11-04T12:00:00",
    "versions": [
      { "version": 2, "status": "ACTIVE", "checksum": "...", "createdAt": "..." },
      { "version": 1, "status": "ARCHIVED", "checksum": "...", "createdAt": "..." }
    ]
  }
}
```

### 14.3 发布 / 回滚 / 重置 / 预览

```bash
# 发布并立即激活新版本
curl -s -X POST localhost:8080/api/admin/prompts/chat.rag_system/versions \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"content":"You are Mini Ragent...\n\nAnswer in Chinese.","note":"tone tweak"}'

# 回滚到历史版本
curl -s -X POST localhost:8080/api/admin/prompts/chat.rag_system/versions/1/activate \
  -H "Authorization: Bearer $TOKEN"

# 归档当前自定义版本，恢复默认模板（幂等）
curl -s -X POST localhost:8080/api/admin/prompts/chat.rag_system/reset \
  -H "Authorization: Bearer $TOKEN"

# 预览：不写库，不会改变当前生效模板
curl -s -X POST localhost:8080/api/admin/prompts/chat.rag_user/preview \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"content":"Q={{question}}\nH={{history}}\nC={{context}}","variables":{"question":"项目支持哪些文档格式？","history":"","context":"[来源: README.md, 片段#0]\n支持 txt/md/pdf"}}'
```

预览响应：

```json
{
  "code": "SUCCESS",
  "data": {
    "rendered": "Q=项目支持哪些文档格式？\nH=\nC=[来源: README.md, 片段#0]\n支持 txt/md/pdf",
    "missingVariables": []
  }
}
```

### 14.4 错误与回退

| 场景 | 行为 |
|---|---|
| 未知 key | 404 `NOT_FOUND` |
| 缺少必需占位符 / 未知占位符 / 空内容 / 超长 | 400 `BAD_REQUEST` |
| 并发发布版本号冲突 | 409 `CONFLICT`，刷新后重试 |
| DB 异常 / 无 ACTIVE 行 | 聊天使用缓存、lastGood 或默认模板，不返回 5xx |
| 运维手工写入非法内容 | 运行期校验失败，回退 lastGood/默认并打 error 日志 |

## 15. 管理端每 KB 检索配置 `/api/admin/kb/{kbId}/retrieval-config`

> 仅管理员可访问。所有字段可为 `null`：**null = 继承全局 `app.rag.*`**。
> 单知识库聊天使用本表生效值；本表未覆盖的字段继承全局默认。多知识库联合检索使用全局配置。
> 更新/重置写 `audit_log`；热路径只读内存缓存（默认 TTL 60s）。

### 15.1 查询

```bash
TOKEN=<sa-token>
curl -s localhost:8080/api/admin/kb/1/retrieval-config -H "Authorization: Bearer $TOKEN"
```

响应分三层：

```json
{
  "code": "SUCCESS",
  "data": {
    "kbId": 1,
    "overrides": {
      "kbId": 1, "topK": 8, "scoreThreshold": 0.3,
      "vectorEnabled": true, "keywordEnabled": true,
      "rerankEnabled": false, "candidateMultiplier": 5,
      "crossEncoderEnabled": false, "contextExpansionEnabled": true,
      "contextExpansionWindow": 2, "updatedAt": "2026-11-04T12:00:00"
    },
    "effective": {
      "topK": 8, "scoreThreshold": 0.3, "queryRewriteEnabled": false,
      "vectorEnabled": true, "keywordEnabled": true, "keywordMinScore": 0.0,
      "diversityMaxPerDoc": 0, "rerankEnabled": false, "candidateMultiplier": 5,
      "crossEncoderEnabled": false, "crossEncoderMinFusedScore": 0.1,
      "contextExpansionEnabled": true, "contextExpansionWindow": 2
    },
    "global": {
      "topK": 4, "scoreThreshold": 0.4, "queryRewriteEnabled": false,
      "vectorEnabled": true, "keywordEnabled": true, "keywordMinScore": 0.0,
      "diversityMaxPerDoc": 0, "rerankEnabled": true, "candidateMultiplier": 3,
      "crossEncoderEnabled": true, "crossEncoderMinFusedScore": 0.1,
      "contextExpansionEnabled": true, "contextExpansionWindow": 1
    }
  }
}
```

`overrides` 为 `null` 表示该 KB 没有任何覆盖。

### 15.2 更新 / 恢复继承

```bash
# 只覆盖 topK、关闭重排；其余字段传 null 表示继续继承全局
curl -s -X PUT localhost:8080/api/admin/kb/1/retrieval-config \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"topK":8,"scoreThreshold":null,"queryRewriteEnabled":null,"vectorEnabled":null,
       "keywordEnabled":null,"keywordMinScore":null,"diversityMaxPerDoc":null,
       "rerankEnabled":false,"candidateMultiplier":null,"crossEncoderEnabled":null,
       "crossEncoderMinFusedScore":null,"contextExpansionEnabled":null,
       "contextExpansionWindow":null}'

# 删除全部 KB 覆盖，所有字段回到全局（幂等）
curl -s -X DELETE localhost:8080/api/admin/kb/1/retrieval-config \
  -H "Authorization: Bearer $TOKEN"
```

校验范围：`topK` 1-20、`scoreThreshold` 0-1、`candidateMultiplier` 1-10、
`contextExpansionWindow` 0-5，负值/超范围返回 400。KB 不存在返回 404。

### 15.3 生效与回退

- 普通单库聊天优先级：**KB 行 > 全局 `app.rag.*`**。多库联合检索使用全局配置。聊天请求中的旧版 `topK/scoreThreshold` 字段会被忽略。
- 检索调试与离线评估通过内部检索服务调用，可单独指定候选量与阈值。
- 管理端保存/重置在当前实例立即失效缓存；其他实例最多一个 TTL（默认 60s）后一致。
- DB 异常时使用上次缓存 → 全局默认，不阻断检索；短 TTL 负缓存避免连接超时风暴。
- 不在本表配置：重排语义/词法权重、融合模式（weighted/RRF）、关键词归一化口径；
  这些仍由全局配置与评估集标定。

## 16. 管理员模型供应商 `/api/admin/models`

> 仅管理员可访问。统一管理**文本模型**（`CHAT`：`primary` / `utility` / `judge`）与
> **向量模型**（`EMBEDDING`）。文本模型支持 OpenAI 兼容协议与 Anthropic Messages 协议；
> 向量模型只支持 OpenAI 兼容协议（Anthropic 没有 embedding API），维度必须等于
> `APP_RAG_EMBEDDING_DIM`（pgvector 列为 `VECTOR(1024)`）。
> 密钥只存 AES-GCM 密文与掩码。
>
> **保存即生效**：CRUD 成功后会自原子热重载 chat / role / embedding 路由；
> 手动 `POST /reload` 保留作兜底。重载失败不影响进行中的请求（旧快照继续服务）。

### 16.1 配置加密密钥

```bash
# 生成 32 字节 Base64 主密钥并写入 .env（不要提交）
openssl rand -base64 32
# APP_CONFIG_SECRET=<输出>
```

- 未配置时：只能使用 env 模型；创建候选/reload 含密文的 DB 行返回 **503**。
- 启动期读到 DB 启用行但 secret 缺失/非法：**启动失败（fail-closed）**，不会静默用 env。
- DB 不可达：启动时告警并保留 env；显式 reload 返回错误。

### 16.2 候选字段

| 字段 | 类型 | 说明 |
|------|------|------|
| role | string | `primary` / `utility` / `judge` / `embedding` |
| capability | string | `CHAT`（默认）或 `EMBEDDING` |
| protocol | string | `OPENAI`（默认）或 `ANTHROPIC`；`EMBEDDING` 只能 OPENAI |
| provider | string | 供应商标识（日志 / 熔断键用） |
| baseUrl | string | OpenAI 兼容填到 `/v1`；Anthropic 填 `https://api.anthropic.com` 或 `/v1` 均可 |
| model | string | 模型名 |
| apiKey | string | 创建必填；更新留空表示保留；`clearApiKey=true` 表示清除 |
| dimension | int | 仅向量模型：必须是 `1024`（与 pgvector 列一致） |
| priority | int | 越小越优先，默认 100 |
| enabled | boolean | 默认 true |

### 16.3 候选 CRUD

```bash
TOKEN=<sa-token>
curl -s localhost:8080/api/admin/models/candidates -H "Authorization: Bearer $TOKEN"

# OpenAI 兼容文本模型
curl -s -X POST localhost:8080/api/admin/models/candidates \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"role":"primary","provider":"minimax","baseUrl":"https://api.minimaxi.com/v1",
       "apiKey":"sk-...","model":"MiniMax-M2.7","protocol":"OPENAI","capability":"CHAT",
       "priority":100,"enabled":true}'

# Anthropic 文本模型（工具调用同样支持）
curl -s -X POST localhost:8080/api/admin/models/candidates \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"role":"utility","provider":"anthropic","baseUrl":"https://api.anthropic.com/v1",
       "apiKey":"sk-ant-...","model":"claude-sonnet-4-5","protocol":"ANTHROPIC",
       "capability":"CHAT","priority":100,"enabled":true}'

# 向量模型（维度固定 1024）
curl -s -X POST localhost:8080/api/admin/models/candidates \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"role":"embedding","provider":"embedding","baseUrl":"https://api.example.com/v1",
       "apiKey":"sk-...","model":"qwen3-embedding-0.6b","protocol":"OPENAI",
       "capability":"EMBEDDING","dimension":1024,"priority":100,"enabled":true}'

curl -s -X PUT localhost:8080/api/admin/models/candidates/1 \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"role":"primary","provider":"minimax","baseUrl":"https://api.minimaxi.com/v1",
       "model":"MiniMax-M2.7","protocol":"OPENAI","capability":"CHAT",
       "priority":50,"enabled":true,"clearApiKey":false}'

curl -s -X DELETE localhost:8080/api/admin/models/candidates/1 \
  -H "Authorization: Bearer $TOKEN"
```

更新时 `apiKey` 省略/空 = 保留原密钥；`clearApiKey=true` = 清除。响应只包含
`apiKeyMask`（如 `sk-r****7890`），永不返回密文或原文。

向量模型注意事项：

- 保存时维度不等于 `app.rag.embedding-dim`（默认 1024）直接 `BAD_REQUEST`；
- 切换向量模型后必须重建索引，否则旧文档与新查询不在同一向量空间；
- DB 有启用的 `EMBEDDING` 行时覆盖 env，否则继续用 `ai.embedding.candidates`；
- 启动期仍需至少一组有效的 env embedding 候选作为 bootstrap（应用启动时先构造路由，
  再由 `reloadAtStartup` 切到 DB 行）。

### 16.4 重载与健康

```bash
curl -s -X POST localhost:8080/api/admin/models/reload -H "Authorization: Bearer $TOKEN"
curl -s localhost:8080/api/admin/models/health -H "Authorization: Bearer $TOKEN"
```

reload 响应：

```json
{
  "code": "SUCCESS",
  "data": {
    "source": "db",
    "primaryCount": 2,
    "embeddingCount": 1,
    "roleCounts": { "utility": 1, "judge": 1 },
    "warnings": []
  }
}
```

`embeddingCount` 是本次生效的向量候选数量（DB 覆盖 env 后）。

来源语义：

| source | 含义 |
|---|---|
| `db` | primary 与角色均来自 DB 启用行 |
| `mixed` | 部分 role 没有 DB 行，继续使用 env 候选 |
| `env` | DB 没有任何启用行，路由回到 env |

健康响应按候选 provider 返回熔断状态（`CLOSED` / `OPEN` / `HALF_OPEN`）。
DB 候选为空时展示 env 候选。写候选/重载操作写入 `audit_log`，detail 只含
id/role/provider/model/mask，不含密钥。

---

## 17. 管理员用户管理 `/api/admin/users`

> 仅管理员可访问（`/api/admin/**` 在管理员墙内）。角色恒为小写 `admin` / `user`，
> 响应永不返回 `passwordHash`；所有写操作写入 `audit_log`。

### 17.1 用户列表

```
GET /api/admin/users?query=&limit=50&offset=0
```

`query` 按用户名不区分大小写模糊匹配；`limit` 上限 200，`offset` 为偏移量。

**响应 `data`：**

```json
{
  "items": [
    {
      "id": 1,
      "username": "alice",
      "role": "user",
      "enabled": true,
      "locked": false,
      "failedLoginAttempts": 0,
      "lockedUntil": null,
      "createdAt": "2026-10-01T08:00:00",
      "updatedAt": "2026-10-01T08:00:00"
    }
  ],
  "total": 1,
  "limit": 50,
  "offset": 0
}
```

`locked` 表示当前是否处于登录失败锁定期内（由 `lockedUntil` 与当前时间计算）。

### 17.2 修改角色

```
PATCH /api/admin/users/{id}/role
Content-Type: application/json
```

```json
{ "role": "admin" }
```

- 角色只能是 `admin` 或 `user`（大小写不敏感，落库统一小写）；
- 不能修改自己的角色，需由其他管理员操作；
- 不能降级最后一个启用的管理员；
- 成功后吊销目标用户全部会话，该用户需重新登录以刷新前端角色；
- 审计动作：`user.role_change`。

### 17.3 启用 / 停用账号

```
PATCH /api/admin/users/{id}/status
Content-Type: application/json
```

```json
{ "enabled": false }
```

- 不能停用当前登录账号；
- 不能停用最后一个启用的管理员；
- 停用立即生效：吊销该用户全部会话与名下全部 API Key，之后登录返回
  `FORBIDDEN`「账号已停用，请联系管理员」；
- 重新启用不会恢复已吊销的 API Key，需要管理员重新签发；
- 审计动作：`user.enable` / `user.disable`。

### 17.4 解除登录锁定

```
POST /api/admin/users/{id}/unlock
```

清零 `failed_login_attempts` 与 `locked_until`，账号可立即重新尝试登录。
审计动作：`user.unlock`。

---

## 18. 平台功能开关与审计日志

### 18.1 读取当前功能开关状态（登录用户可用）

```
GET /api/features
```

用于前端按全局开关控制 Agent、Skill 与 MCP 能力展示，响应头包含 `Cache-Control: no-store`。

**响应 `data`：**

```json
{
  "agentEnabled": false,
  "skillsEnabled": false,
  "mcpEnabled": false,
  "mcpConfigured": false
}
```

### 18.2 管理端读写功能开关 `/api/admin/features`

仅管理员可访问（`/api/admin/**`）。`GET /api/admin/features` 返回同上结构；`PUT /api/admin/features` 更新全局开关（`agentEnabled` 关闭时 `skillsEnabled` 与 `mcpEnabled` 会联动收敛为 `false`，写入 `audit_log`，动作名 `platform.features.update`）：

```json
{
  "agentEnabled": true,
  "skillsEnabled": true,
  "mcpEnabled": false
}
```

### 18.3 管理端审计日志查询 `/api/admin/audit`

```
GET /api/admin/audit?limit=50&offset=0
```

仅管理员可访问。按时间倒序分页返回脱敏后的审计记录（含 `actorUserId`、`action`、`resourceType`、`resourceId`、`argsHash`、`resultStatus`、`traceId`、`detailJson`），不保存完整敏感参数明文。
