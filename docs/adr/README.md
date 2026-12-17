# 架构决策记录（ADR）

记录「为什么不选另一条路」，避免后来者只看到现状而重复论证。
格式参考 Michael Nygard 的 ADR：背景 → 决策 → 后果 → 备选方案。

| 编号 | 决策 | 关键约束 |
|---|---|---|
| [0001](0001-custom-agent-runtime.md) | 保留自研 Agent Runtime | 新能力走 `AgentTurnHook` / `ToolExecutor` 扩展点 |
| [0002](0002-pgvector.md) | 向量检索用 PostgreSQL + pgvector | `ef_search` 必须按评估集标定；换模型要迁移维度 |
| [0003](0003-query-rewrite-off.md) | 查询改写默认关闭 | 没有消融证据的查询理解能力不默认开 |
| [0004](0004-hybrid-fusion.md) | 混合检索默认加权融合，RRF 为实验模式 | 切 RRF 必须重新标定阈值 |
| [0005](0005-tool-approval.md) | MCP 工具三态人工审批，默认 fail-closed | 服务端未声明 annotations 按最保守档处理 |
| [0006](0006-mcp-sandbox.md) | HTTP MCP 做 SSRF 防护；stdio 沙箱可选但 fail-closed | Docker 不可用时拒绝启动 stdio，而非本地执行 |
| [0007](0007-openai-compatible-api.md) | OpenAI 兼容 API 采用薄适配层，复用 ChatService | 采样参数与 tools 暂不支持；生产关闭 Swagger |
| [0008](0008-inbound-mcp-server.md) | 入站 MCP Server 用 springdoc 转 OpenAPI，GET-only | MCP 开启时关闭 grouped 文档；工具错误以内容返回 |
| [0009](0009-prompt-template-config.md) | Prompt 模板入库，classpath/内置默认兜底 | 只模板化安全子集；读穿缓存 + 短 TTL 负缓存；多实例最多一个 TTL 旧值 |
| [0010](0010-per-kb-retrieval-config.md) | 每知识库检索配置，请求 > KB > 全局 | 只开放可安全按库调整的旋钮；读穿缓存；不按库改融合模式/权重 |
| [0011](0011-db-model-candidates.md) | 模型候选入库，AES-GCM + 显式热重载 | 只管理 Chat 模型；缺 secret fail-closed；写操作不自动生效 |
| [0012](0012-admin-model-provider.md) | 管理员统一模型供应商，文本 + 向量，保存即热重载 | 向量维度固定 1024；普通用户只消费；KB 可见性按库开关 |
| [0013](0013-admin-user-management.md) | 管理员用户管理：改角色/启停/解锁 | 不能操作自己；保留最后一个启用的管理员；停用吊销会话与 API Key |

## 新增 ADR 的约定

- 编号递增，文件名 `NNNN-短横线标题.md`；
- 「后果」必须同时写正面与负面；不写「没有任何缺点」这类套话；
- 引用的评估/压测数字必须能追溯到仓库内的报告或配置注释；
- 被推翻的决策不要删除，改为「已废弃」并新增一条说明替代方案。