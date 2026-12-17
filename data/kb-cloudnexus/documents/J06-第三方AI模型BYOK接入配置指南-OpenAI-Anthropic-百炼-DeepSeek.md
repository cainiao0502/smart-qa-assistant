# 第三方 AI 模型 BYOK 接入配置与多候选容灾路由指南

> 文档编号：CN-AI-BYOK-J06
> 适用版本：`Pro`（限 1 个主对话 + 1 个向量路由）、`Enterprise`（最多 10 个路由策略）、`Ultimate`（无限制）

## 1. 支持的模型接入协议与主流供应商示例

云枢智联 `NexusAI` 路由引擎原生兼容两大主流国际推理协议：**OpenAI Chat Completions / Embeddings 协议** 与 **Anthropic Messages 协议**。客户凭外部供应商官方 API Key 即可配置：

| 供应商名称 | 推荐接入协议 | 标准 Base URL 示例 | 常见模型标识示例 |
|---|---|---|---|
| OpenAI 官方 | `OPENAI` | `https://api.openai.com/v1` | `gpt-4.1`, `text-embedding-3-small` |
| Anthropic 官方 | `ANTHROPIC` | `https://api.anthropic.com` | `claude-sonnet-4-5`, `claude-haiku-4-5` |
| 阿里云百炼（DashScope） | `OPENAI`（兼容模式） | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen3-max`, `qwen3-embedding-0.6b` |
| DeepSeek 深度求索 | `OPENAI` | `https://api.deepseek.com/v1` | `deepseek-chat`, `deepseek-reasoner` |
| 私有化内网 vLLM / SGLang | `OPENAI` | `http://10.20.1.50:8000/v1`（仅 `Ultimate` 内网可达） | 客户自部署合规开源模型 |

## 2. 向量模型维度（Embedding Dimension）锁定警告！

**高危操作警示**：每个知识库一旦完成初始化并存入第一条切片向量，其底层 PostgreSQL pgvector 向量列维度即被绑定（平台默认为 **1024 维**，适配 `qwen3-embedding-0.6b` 等主流中文模型）。
* 切勿在已存有上千条切片的知识库中途把 BYOK Embedding 模型随意更换成维度不匹配的模型（例如把 1024 维换成 OpenAI `text-embedding-3-large` 的 3072 维或 1536 维），否则会立刻报错并导致新旧向量无法在同一 HNSW 索引中检索！
* 确需更换不同向量模型或不同维度时，必须先配置新模型候选，再在知识库管理页点击「**全量重建索引**」（Re-index All Documents）。

## 3. 主备熔断与健康检查（仅 Enterprise / Ultimate）

在配置多个对话模型候选时，系统支持配置优先级（Priority）与自动故障转移：
* 若首选模型连续 **3 次** 返回 HTTP 5xx、429 或单次首字响应超时，路由器将在 30 秒内临时将该候选置为半开熔断态，并自动把后续请求无缝切换至次高优先级的备用供应商（如百炼主路由故障时自动切往 DeepSeek 备用路由），保障核心业务问答零中断。
