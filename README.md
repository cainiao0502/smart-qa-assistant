# 🤖 智能问答助手（Smart QA Assistant）

[![CI](https://github.com/cainiao0502/smart-qa-assistant/actions/workflows/ci.yml/badge.svg)](https://github.com/cainiao0502/smart-qa-assistant/actions/workflows/ci.yml)
一个基于 Java 21 + Spring Boot 4 + Vue 3 的 🤖 Agent / RAG 应用：把文档入库、混合检索、工具调用、流式回答与多步 Agent 执行串成一条完整可运行的主链路 🚀

它的重点在于两件事：

1. 🔄 **完整的执行闭环**：实现 `Plan -> Act -> Observe -> Replan -> Finish`，由模型自主拆解任务、选择工具、观察结果并调整计划。
2. 🖥️ **端到端可跑通**：文档入库、SSE 聊天、MCP 管理、Skill 调试、用户认证与运行轨迹展示均已落地。

## 🎯 项目定位

一个可运行的 Agent / RAG 应用，覆盖从知识录入到多步执行的完整链路：

- 📤 文档上传、解析、切分、向量化、检索
- 💬 基于知识库的多轮聊天（含会话级并发串行化保护）
- 📡 SSE 流式回答（心跳、断线检测、部分输出兜底）
- 🔌 MCP Server 的配置、启停和工具调用
- 🧩 Skill 的注册、管理和调试执行
- 🔁 Agent Runtime 的多步循环、轨迹记录和最终回答分离
- 🔐 用户注册/登录（sa-token + BCrypt）与会话隔离
- 🛡️ 输入护栏（Guardrail）：长度限制 + Prompt 注入检测，请求进入 LLM 链路前拦截
- 📊 RAG 检索质量评估：评估集 + recall@k / precision@k + 查询改写/重排消融对比

一句话概括 ✍️：

> 独立实现一个 Java Agent 系统 🤖，支持 RAG 检索、SSE 流式聊天、MCP 工具调用、Skill 调试与多步 Agent Runtime，并对运行状态一致性、会话并发和失败场景做了稳定性处理 🛡️。

## ⚡ 核心能力

### 🤖 1. Agent Runtime

- 🔁 多步执行循环，按步骤进行规划、调用工具、观察结果和重新规划（最大步数可配置，默认 8）
- 🛡️ planner_guard 保护：Planner 试图在非最终任务未完成时提前结束会被拦截，强制继续或转为信息缺口响应
- 💾 支持运行记录与步骤记录持久化（agent_run / agent_step 表）
- 📝 将"执行过程"和"最终回答"解耦，降低中间推理对输出的污染
- 🛡️ 工具执行失败自动降级为 PARTIAL 状态，不中断整轮对话；支持取消信号

### 📚 2. RAG 主链路

- 📤 支持 `txt`、`md`、`pdf`、`docx` 等文档上传（PDF 走 PDFBox 按页提取 + 可选视觉 OCR 兜底，其余文本格式走 Apache Tika）
- ✂️ 语义切分（标题/段落/句子边界，围栏代码块与 Markdown 表格保持完整），写入 PostgreSQL + pgvector（HNSW 索引）
- 🔍 混合检索：关键词通道 + 向量通道 → 去重 → Rerank（语义 + 词汇加权）
- ✏️ 查询改写（query rewrite），提升检索召回
- ⏳ 异步索引入库（PARSING → CHUNKING → EMBEDDING → INDEXING 分阶段进度追踪）
- 📊 检索质量可量化：`data/kb-cloudnexus/eval/eval-set.json` 评估集 + 文档级指标（recall@k / precision@k）+ 语义级指标（LLM-as-judge：faithfulness / answerRelevancy）+ 查询改写/重排四组合消融对比

### 💬 3. 聊天与流式输出

- 📦 会话消息持久化 + 会话列表/删除
- 📡 SSE 流式聊天：`thinking` / `message` / `agent_step` / `tool_result` / `references` / `done` 全事件协议，10 秒心跳
- 🔐 会话级并发控制：同一会话同时发起的消息会被拒绝（CONFLICT），保证上下文串行一致
- 🧮 上下文窗口管理：在条数截断之上增加 token 预算控制，从最旧消息裁剪并保证最近多轮连续
- 🛡️ 输入护栏：超长/空问题与 Prompt 注入句式在进入 LLM 前被拦截（可配置开关）
- 🛡️ 对流式回答中断、部分输出等情况做了状态回写和数据兜底

### 🔌 4. MCP 与 Skill

- 🛠️ 支持 stdio 类型 MCP Server 的真实启动与停止（ProcessBuilder + JSON-RPC + 进程树销毁）
- 📋 支持 MCP 工具目录发现与调用（工具缓存、超时控制）
- 🧩 支持 Skill 注册、管理和调试执行（提示词注入型）
- 🖥️ 前端提供独立页面进行运维和验证
- 🧷 **入站 MCP Server（可选）**：`/mcp` 暴露 `kb_lookup` / `kb_catalog` / `document_detail`
  三个只读工具，Claude Desktop/Cursor 可直接接入；API Key 鉴权 + 每用户 KB RBAC，
  默认关闭（`APP_MCP_SERVER_ENABLED=true` 开启）

### 🔐 5. 认证与多模型

- 🔑 sa-token + BCrypt 注册/登录/登出，Bearer Token，30 天会话
- 🌐 多模型路由：文本模型支持 OpenAI 兼容与 Anthropic 协议，向量模型统一由管理员配置；
  候选带健康检查、熔断与 3 次重试
- 🔌 **OpenAI 兼容 API**：`/v1/models` + `/v1/chat/completions`（流式/非流式），
  任意 OpenAI SDK 改 `base_url` 即可接入；API Key 自助创建/撤销，`/swagger-ui.html` 可交互调试

### 🧭 6. 生产化能力（2026-11）

- 🔬 **Contextual Retrieval**：入库时为切片生成文档级上下文（默认关闭，可开关/降级）
- 📄 **PDF 结构化解析**：PDFBox 按页提取，切片带页码/章节元数据，引用可回溯、前端可预览
- 🧵 **多实例可靠性**：会话锁/限流可切 Redis；文档入库用 `SKIP LOCKED` outbox + 租约 + 指数重试
- 🛡️ **MCP 安全**：HTTP/SSE SSRF 防护（私网/云元数据阻断 + allowlist）；stdio 可选 Docker 沙箱
- 🧾 **审计与记忆**：工具调用/审批落 `audit_log`；`user_memory` 支持长期偏好注入（抽取默认关闭）
- ♻️ **运行恢复**：每步 checkpoint 落 `agent_run.state_json`，进程中断后可从断点继续
  （不重放已完成/在飞工具），`POST /api/chat/runs/{runId}/resume`
- 🗣️ **运行中插话**：`POST /api/chat/runs/{runId}/steer` 在长流程中途补充约束，
  消息进入下一轮 Planner 轨迹（不改 system prompt、不绕过审批）
- 🧬 **子代理（可选）**：`spawn_subagent` 把独立子任务交给有独立上下文/步数预算的子 run，
  通过 `parent_run_id` 追溯；默认关闭，层级上限防无限递归
- 📈 **可观测性与评估**：OTel GenAI 追踪、Grafana/Langfuse、RAGAS 五项、MRR/NDCG、Agent 轨迹 CI
- 📊 **用量看板**：`/dashboard` 管理员看运行量/成功率/成本/延迟/反馈，普通用户看个人用量
- 👥 **知识库共享（RBAC）**：OWNER/EDITOR/VIEWER 三种角色，按用户名分享；
  服务化部署下知识库由管理员统一上传，并用「普通用户可检索」开关控制可见范围；
  检索、文档、写操作与删库分别按角色放行
- ⚙️ **Prompt 配置中心（管理端）**：RAG/查询改写/上下文压缩/记忆抽取等 9 个安全模板
  可在管理端编辑、预览、发布与回滚；发布即生效，DB 或坏内容自动回落默认模板
- 🎛️ **每 KB 检索配置（管理端）**：按知识库覆盖 topK/阈值/通道/重排/CE/上下文扩展；
  优先级为请求 > KB > 全局，TTL 缓存，DB 故障回落全局
- 🧠 **模型供应商 DB 化（管理端）**：权威配置入口。文本模型 `primary/utility/judge` +
  向量模型 `embedding` 的 CRUD、协议（OpenAI / Anthropic）、AES-GCM 密钥、保存即热重载；
  自动/手动热重载与熔断健康；无 DB 行回落 env，缺 secret 时写密钥/reload 密文 503
- 📈 **压测与混沌**：`perf/stub` + k6 场景 + 混沌清单；补 SSE/检索/模型 failover/
  队列/限流/配置缓存指标与 Grafana 面板（见 `docs/perf/README.md`）

## 🛠️ 技术栈

### ☕ 后端

- ☕ Java 21
- ⚡ Spring Boot 4.x（多模块：framework / infra-ai / bootstrap）
- 🗄️ MyBatis + PostgreSQL + pgvector（HNSW）
- 🔄 sa-token + Redis（认证与会话存储）
- 📄 Apache Tika
- 🧪 JUnit 5 + Mockito + AssertJ

### 🖼️ 前端

- 🖼️ Vue 3 + Vite + 自研 UI 组件
- 📝 marked + highlight.js + DOMPurify + pdfjs-dist
- ✨ 纯 CSS 动效

### 🤖 AI 与工具链

- 🤖 OpenAI 兼容聊天/Embedding 接口（多供应商路由）
- 🔧 MCP 工具调用
- 🧩 本地 Skill 注册与调试

## 🏗️ 系统结构

```text
ChatServiceImpl (会话锁 -> 意图路由)
  -> ChatAgentOrchestrator
  -> AgentRuntimeService
       -> AgentPlannerService（LLM 决策 + planner_guard 防过早终止）
       -> ToolExecutorRegistry
            -> kb_lookup / kb_catalog / document_detail
            -> MCP tools
            -> Skills
       -> ObservationBuilder
       -> AgentRunStore
  -> FinalAnswerComposer
```

模块划分：

```text
ragent-parent/
├─ ragent-framework/   🧱 通用框架：Result/异常体系/JSON/Token 预估
├─ ragent-infra-ai/    🤖 AI 基础设施：Chat/Embedding 客户端、多模型路由
└─ ragent-bootstrap/   🚀 主应用：agent、chat、kb、document、mcp、skill、user
```

## 🖥️ 前端页面

- 💬 `ChatView`：聊天、流式回答、工具调用展示、引用展示
- 📁 `DocumentView`：文档上传、列表、异步索引状态
- 📚 `KnowledgeBaseView`：知识库管理
- 🔌 `McpView`：MCP Server 配置、启停、工具发现
- 🧩 `SkillView`：Skill 管理和调试执行
- ⚙️ `AdminLayout`（管理员控制台，旧入口 `/manage` 默认转到 `/knowledge`，管理员可带 `/admin/*` 进入）：
  - **运营与账号**：运营概览（`/admin/overview`）、用户管理（`/admin/users`）、审计日志（`/admin/audit`）
  - **助手能力**：MCP 服务（`/admin/mcp`）、Skill（`/admin/skills`）、Prompt 模板（`/admin/prompts`）
  - **检索与模型**：检索配置（`/admin/retrieval`）、模型候选（`/admin/models`）、功能开关（`/admin/features`）
- 👤 `LoginView` / `SettingsView`（`/profile` 重定向到 `/settings`）：登录注册与个人中心

### 🔐 权限模型（服务化）

| 能力 | 管理员 | 普通用户 |
|------|--------|----------|
| 文本 / 向量模型供应商配置 | ✅ | — |
| 用户管理（改角色、启用/停用、解除锁定） | ✅ | — |
| 知识库创建、文档上传、删除、成员管理 | ✅ | — |
| 知识库可见性开关（普通用户可检索） | ✅ | — |
| 聊天、查询被打开的 KB、引用卡片 | ✅ | ✅ |
| 个人 API Key（`/v1` 程序化接入） | ✅ | — |
| 自己的会话历史与长期记忆 | ✅ | ✅ |

普通用户看不到模型配置、知识库写入口与 API Key 管理；每个知识库由管理员用
`userRetrievable` 开关控制是否对普通用户可检索。V10 迁移后该开关默认关闭，
已有知识库需要管理员逐个打开普通用户才可检索。

管理员可在 `/admin/users` 查看用户、调整角色（`admin` / `user`）、启用/停用账号与解除
登录锁定。V11 迁移统一了角色值为小写并新增 `t_user.enabled`；停用账号会立即登出并吊销
其名下 API Key，不能修改/停用自己，也不能降级或停用最后一个启用的管理员。

## 🚀 快速启动

### 🐳 方式一：Docker Compose 一键启动（推荐）

前置要求：Docker + Docker Compose。

```bash
# 1. 准备配置：复制模板并填入 API key（LLM/Embedding 至少配一组，否则后端起不来）
cp .env.example .env

# 2. 构建并启动（首次会自动建表：17 张表 + pgvector 扩展 + 默认知识库）
docker compose up -d --build
```

启动后：
- 🖥️ 前端：`http://localhost:8081`
- 🔧 后端 API：`http://localhost:8080`
- 📘 Swagger UI：`http://localhost:8080/swagger-ui.html`（默认关闭；设 `APP_OPENAPI_ENABLED=true` 开启，开启入站 MCP 时也会自动开启）
- 📦 数据持久化在 named volume（pgdata / redisdata / uploads / appdata），`docker compose down` 不丢数据；要彻底重置加 `-v`

> 注意：`.env` 是 compose 的必需文件（含 API key），缺失时 `docker compose up` 会直接报错。

#### 🔌 OpenAI SDK 接入（可选）

1. 登录后创建 API Key（原始 key 只返回一次）：

```bash
TOKEN=$(curl -s localhost:8080/api/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"demo","password":"demo12345"}' | python -c 'import sys,json;print(json.load(sys.stdin)["data"]["token"])')
curl -s localhost:8080/api/api-keys -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"name":"sdk-demo"}'
```

2. 任意 OpenAI SDK 指向 `/v1`：

```python
from openai import OpenAI
client = OpenAI(base_url="http://localhost:8080/v1", api_key="sk-rag-...")
for chunk in client.chat.completions.create(
        model="kb:1", stream=True,
        messages=[{"role": "user", "content": "项目支持哪些文档格式？"}]):
    print(chunk.choices[0].delta.content or "", end="")
```

`model` 可用 `ragent` 或 `kb:<id>`；`ragent.session_id` 可复用服务端多轮历史。完整契约见 `API.md` 第 12 节。

#### 🧷 MCP Server 接入（可选）

在 `.env` 设置 `APP_MCP_SERVER_ENABLED=true` 并重启，服务端会在 `/mcp` 暴露三个只读工具
（`kb_lookup` / `kb_catalog` / `document_detail`），使用同一个 API Key 鉴权：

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

工具内部仍按 API Key 所属用户做 KB RBAC。注意：MCP 开启时 springdoc 的 grouped 文档会关闭
（框架在 grouped spec 下无法把默认 spec 传给 MCP），`/v3/api-docs` 与 Swagger UI 仍可用。
完整说明见 `API.md` 第 13 节。

### 🔧 方式二：本地手工启动

#### 1️⃣ 环境准备

- ☕ JDK 21
- 📦 Node.js 22.22.2+ 或 24.15+（CI/Docker 使用 Node 24）
- 🐘 PostgreSQL + pgvector 扩展
- 🍃 Redis

#### 2️⃣ 初始化数据库

空库无需手工建表：应用启动时 Flyway 自动执行 `db/migration/` 下的版本化迁移
（V1 基线 + V2-V12 增量，含 pgvector 扩展与全部表/索引）。只需先创建数据库：

```bash
# 创建数据库（若已存在会报错，忽略即可）
psql -U postgres -c "CREATE DATABASE ragent"
```

- 已有库（无 `flyway_schema_history`）：`baseline-on-migrate=true` 会把现有 schema
  标记为 V1，再执行 V2+ 增量（全部幂等），不会重复建表。
- **建表唯一来源是 `db/migration/`**：原仓库根 `database.sql` 已移除（它自 V3 起就没再
  跟进，导致集成测试跑在比生产更旧的 schema 上）。它只作为冻结快照保留在
  `src/test/resources/legacy/pre-flyway-schema.sql`，供 `FlywayMigrationTest` 模拟旧库。
  长期 schema 变更请新增 `V13__*.sql`。
- 特殊环境可关闭 Flyway：`APP_FLYWAY_ENABLED=false`；需要旧版启动期幂等 DDL 回退时
  再开 `APP_SCHEMA_INITIALIZER_ENABLED=true`。

#### 3️⃣ 配置环境变量
在项目根目录复制模板：

```bash
cp .env.example .env
```

各配置项的名称、含义与默认值见 `.env.example` 📄。（真实 `.env` 请勿提交，已在 `.gitignore` 中）

如需启用 MCP 🔌：

```env
APP_MCP_ENABLED=true
```

#### 4️⃣ 启动后端
```bash
cd ragent-bootstrap
mvn spring-boot:run
```

默认端口：`http://localhost:8080`

#### 5️⃣ 启动前端
```bash
cd miniagent-front
npm install
npm run dev
```

默认地址：`http://localhost:5173`

## 🎬 推荐演示链路

本地跑通后 🎬，可按下面顺序体验完整主链路：

1. 🔐 登录（自助注册默认关闭；需要时设 `APP_REGISTRATION_ENABLED=true`，或用预置管理员）
2. 📚 创建知识库
3. 📤 上传文档并观察异步索引状态
4. 💬 在聊天页发起问题，展示检索增强回答
5. 📡 演示 SSE 流式输出
6. 🔌 在 MCP 页启动一个 Server 并调用工具
7. 🧩 在 Skill 页执行一次 Skill 调试
8. 🤖 展示 Agent 运行轨迹或工具调用过程

## 📈 可观测性（可选）

默认只开 Actuator + Prometheus（`/actuator/health`、`/actuator/prometheus`）。需要完整
trace 树与看板时，叠加 observability compose：

```bash
# Grafana 管理员口令必填（没有弱默认值）
export GF_SECURITY_ADMIN_PASSWORD='<strong-password>'
docker compose -f docker-compose.yml \
  -f deploy/observability/docker-compose.observability.yml up -d
```

- Grafana：`http://localhost:3000`（admin / 上一步设置的口令，含 RAGent Overview 仪表盘；
  已覆盖 SSE 活跃/TTFB、检索通道、模型 failover/熔断、文档队列、限流与配置缓存）
- Prometheus：`http://localhost:9090`
- 压测/混沌步骤与 stub 基线见 `docs/perf/README.md`
- Tempo：接收 OTLP trace，可在 Grafana 里按 traceId 查询
- 前端 RunDetail 会展示 traceId；也可在 `.env` 打开 `APP_OTLP_TRACING_ENABLED=true` 后接入
  Langfuse / Phoenix 等 OTLP 后端；自托管 Langfuse 见
  `deploy/observability/docker-compose.langfuse.yml`（需 `NEXTAUTH_SECRET`/`SALT`/`LANGFUSE_DB_PASSWORD`）

> 成本看板依赖 `ai.pricing.*`（每百万 token 单价）；默认 0 表示未配置，不会给出误导性成本数字。

## 📚 架构决策记录

关键取舍写在 `docs/adr/`，包含背景、决策、后果与备选方案（自研 Agent Runtime、
pgvector、查询改写默认关闭、混合融合、工具审批、MCP 沙箱）。被推翻的决策不删除，
新增 ADR 说明替代方案。

## 🧪 测试

后端已补充核心链路单元测试（JUnit 5 + Mockito + AssertJ），覆盖：

- `AgentRuntimeServiceTest`：多步循环、工具调用闭环、失败降级、取消信号、最大步数兜底、过早终止保护
- `AgentPlannerServiceTest`：决策解析、空响应降级、非法 JSON 重试、document_detail 参数修复
- `IntentClassifierTest`：规则直判与 LLM 意图路由、CLARIFY 默认文案、异常兜底
- `MultiChannelRetrieverTest`：多通道聚合、通道故障隔离、后处理器顺序
- `ContextWindowManagerTest`：token 预算裁剪、最近消息保留下限
- `RagEvaluatorTest`：recall@k / precision@k 计算、文档名匹配、多查询汇总
- `RagSemanticEvaluatorTest`：LLM-as-judge 打分解析、非法响应降级、分数钳制
- `GuardrailManagerTest`：长度限制、Prompt 注入检测（中英文）、规则短路、可开关
- `ChatServiceImplTest`：护栏/并发锁拦截、CLARIFY/DIRECT/AGENT 分支、编排失败状态回写、锁释放
- `ToolExecutorRegistryTest`：跨源工具重名（内置 / Skill / MCP）收敛为单个声明、查找与声明的优先级一致、内置重名在启动期失败
- `SkillControllerTest`：用户端技能目录不携带 SKILL.md 正文、管理端详情接口照旧返回正文
- `AsyncSafeSaInterceptorTest`：管理员墙路径边界（MCP / Skill 管理 admin-only，技能目录为白名单例外）

运行方式：

```bash
mvn -pl ragent-bootstrap test
```

> 提示：首次构建前先 `mvn -pl ragent-framework,ragent-infra-ai install`（或直接 `mvn -pl ragent-bootstrap -am test`），保证依赖模块使用当前源码而非本地仓库旧版本。

### 前端测试

```bash
cd miniagent-front
npm run test:unit          # Vitest：SSE 解析/消息归一化/会话存储/流式引擎/组件
npx playwright install chromium && npm run test:e2e
```

E2E 使用 `tests/e2e/mock-server.mjs` 模拟登录、流式聊天与反馈接口，不需要启动后端；
覆盖「登录 → 流式提问 → 反馈 → 刷新恢复历史」主链路。CI 中 `frontend` job 跑单测与构建，
`frontend-e2e` job 安装 Chromium 后跑 Playwright。

### RAG 评估（可选）

标准测试知识库与评估集：`data/kb-cloudnexus/`（95 份文档含 `.md`/`.pdf`/`.txt` / 137 条查询，覆盖单跳、表格、多跳、新旧条款冲突、时效过滤、改写、英文、干扰、长尾、边界），切片与分词复用生产实现。

```bash
# 生成/更新语料种子（需要 .env 里的 EMBEDDING_*）
mvn -pl ragent-bootstrap -am test -Dtest=EvalSeedGeneratorTest -Deval.seed.generate=true

APP_EVAL_ENABLED=true APP_EVAL_EXIT_AFTER_RUN=true APP_EVAL_SET_PATH=../data/kb-cloudnexus/eval/eval-set.json \
  mvn -pl ragent-bootstrap spring-boot:run
```

启动日志会输出：
- 消融列的 recall@k / precision@k / MRR@k / NDCG@k 对比（含生产阈值列）；
- 若再开启 `APP_EVAL_SEMANTIC_ENABLED=true`，追加 RAGAS 五项语义评估。

测试知识库与评测集结构详见 `data/kb-cloudnexus/README.md`；Agent 轨迹评测详见 `data/eval/agent/README.md`。

## 📊 适用场景

可作为以下场景的技术底座：

- 🏢 企业内部知识库问答（权限模型可按用户/部门维度扩展）
- 🔌 Agent 工具接入平台（MCP 外部工具 + 动作级人工审批）
- 📚 带评测回归的 RAG 应用（检索消融实验 + Agent 轨迹评测）

## ⚠️ 说明

- 🏗️ 这是一个个人作品项目，聚焦主链路闭环与架构清晰度，欢迎交流
- 🔒 本地运行配置与密钥不纳入版本管理（`.env`、`data/mcp/custom-servers.json` 已在 `.gitignore`）
- 📖 接口与配置说明以 `API.md`、`.env.example` 及代码为准
