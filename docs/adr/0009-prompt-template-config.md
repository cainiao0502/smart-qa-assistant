# ADR 0009：Prompt 模板入库，classpath/内置默认兜底

## 背景

提示词此前分散在三类位置：`prompt/rag-system.txt`、`prompt/rag-user.txt` 两个 classpath
资源，以及 `PromptBuilder`、`ContextCompactionService`、`ContextualEnrichmentServiceImpl`、
`UserMemoryServiceImpl`、`RetrievalServiceImpl` 等类里的硬编码文本块。调整语气、格式或
检索改写规则必须改代码重新发布，且没有版本、审计与回滚能力。

但并非所有提示词都适合交给配置中心：`AgentPlannerService` 的 system prompt 与
`submit_plan` / `finish` 工具契约、`IntentClassifier` 的 JSON 输出契约、
`RagSemanticEvaluator` 的 judge 评分契约强耦合，管理员改坏会让整条链路失效。

## 决策

- **只模板化安全子集**：RAG system/user、通用助手、直接回答、查询改写、上下文压缩、
  入库上下文补全、长期记忆抽取共 9 个 key；Planner / Intent / RAGAS judge /
  FinalAnswerComposer 工具后缀 / 视觉前缀保持硬编码。
- **V4 `prompt_template` 版本表**：每个 key 多版本，部分唯一索引保证最多一条 ACTIVE；
  发布即在事务内归档旧版并插入新 ACTIVE，历史版本可回滚；`reset` 归档当前 ACTIVE。
- **无 DB 行 = 默认模板**：`PromptDefaults` 集中保存 classpath 资源与内置常量，
  升级后行为逐字节不变，不 seed 数据。
- **读穿缓存 + 短 TTL 负缓存**：聊天热路径只读 `ConcurrentHashMap`，默认 TTL 60s；
  DB 异常或运行期读到非法内容时使用 lastGood → 默认，并以 5s 负缓存避免每请求撞
  连接超时。
- **发布强校验**：非空、≤ 32,768 字符、必需占位符齐全、不允许未知 `{{...}}`；
  并发发布由 `(template_key, version)` 与 ACTIVE 唯一索引兜底，冲突返回 409。
- **管理面**：`/api/admin/prompts` 全部 admin-only；发布/回滚/重置写 `audit_log`，
  detail 只放 key/version/checksum，不落正文。

## 后果

正面：

- 调语气、格式、改写规则不再需要重新发布；有版本、审计与一键回滚。
- DB 故障、坏模板、误发布都不会阻断聊天：缓存/默认兜底，`reset` 可恢复。
- 默认路径与升级前逐字节一致，存量部署零迁移成本。

负面：

- 多实例发布只在当前实例立即生效，其余实例最多一个 TTL（默认 60s）的旧内容；
  本期不做 Redis 广播。
- 发布后到下次缓存过期之间，本实例立即生效而其他实例可能仍旧值，排障时需要意识到这一点。
- 模板化范围是白名单，新增可配置项要改 `PromptTemplateKeys` + `PromptDefaults` + 测试；
  这不是一个“任意提示词都能在后台改”的系统。

## 备选方案

- **把所有提示词都入库**：灵活，但 Planner/Intent/judge 的 JSON 与工具契约会被非结构化
  编辑破坏，故障表现为整条链路不可用，收益不抵风险。
- **继续用 classpath 文件 + 重启生效**：无版本、审计、回滚，也无法在不重启的情况下调优。
- **引入 Apollo/Nacos 等配置中心**：多实例广播与灰度更完整，但多一个外部依赖，
  与当前单库部署模型不匹配；本期先用 DB + 短 TTL 覆盖需求。
- **每次请求查 DB**：实现简单但把配置库变成聊天热路径，DB 抖动会直接放大为聊天超时；
  读穿缓存是刻意的取舍。