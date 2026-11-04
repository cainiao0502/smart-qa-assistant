# ADR 0011：模型候选入库，AES-GCM 加密 + 显式热重载

## 背景

模型候选此前全部来自 `application.yml` / env：`ai.chat.candidates`（主链路）与
`ai.chat.roles.utility/judge`。改供应商、换模型或调整优先级必须改配置并重启；
管理员也无法在页面上看到当前候选与熔断状态。另一方面，密钥是敏感信息，直接入库
等于把明文 API Key 暴露给数据库备份与只读账号。

## 决策

- **V6 `model_candidate`**：管理 Chat 模型的三类候选：
  `primary`（主链路）、`utility`（查询改写/压缩/记忆）、`judge`（评估）。
  **Embedding / Rerank 不入库**——它们与向量维度、rerank 协议强耦合，迁移风险高于收益。
- **密钥只存密文 + 掩码**：`APP_CONFIG_SECRET`（Base64 32 字节）作 AES-GCM 主密钥，
  随机 12 字节 IV，AAD 绑定 `model_candidate:{id}`；密文格式 `v1:base64(iv|ct)`。
  原始 key 仅在创建/更新请求中出现，不落库、不回显、不写日志/审计。
- **fail-closed**：
  - 写密钥或 reload 含密文的 DB 行时，secret 缺失/非法 → 503；
  - 启动期读到 DB 启用行但 secret 缺失/非法 → 应用启动失败，绝不静默回落 env；
  - DB 不可达 → 启动期告警并保留 env（不是配置错误，是基础设施故障）。
- **DB 覆盖 env 的粒度是 role**：某个 role 有启用行则用 DB；没有则继续用 env；
  全部 DB 行删除/禁用后 reload 回到 env。响应用 `source=db/mixed/env` 说明混合来源。
- **显式热重载**：写操作不在服务端自动生效；管理员调用 `POST /api/admin/models/reload`。
  `ModelRouter` / `RoleChatClients` 用 volatile 快照原子替换，在途请求持有旧快照自然结束。
  reload 前先校验/解密全部行，失败不部分应用。
- **可观测**：`GET /health` 按 provider 返回 `CLOSED/OPEN/HALF_OPEN`；熔断 key 仍用 provider 名，
  telemetry 标签不变。
- **管理面**：`/api/admin/models/candidates` CRUD + reload + health，admin-only；
  写操作审计只含 id/role/provider/model/mask。

## 后果

正面：

- 换模型/调优先级/临时停用候选不需要重启；配置与健康状态在同一个管理页可见。
- 密钥不以明文进入数据库、备份或审计；AAD 绑定行 id，密文被搬到别的行无法解密。
- fail-closed 避免「DB 里明明配了新模型，secret 丢了却悄悄用 env 旧模型」的错配。
- 启动期 DB 故障仍可用 env，部署不会因为配置库抖动而起不来。

负面：

- `APP_CONFIG_SECRET` 丢失即无法解密已有 DB 候选；需要把 secret 纳入密钥管理/备份流程，
  否则只能删行重录。
- 多实例 reload 只作用于被调用的实例；其他实例仍用旧路由，需要逐个 reload 或后续接广播。
- DB 候选与 env 候选混合（`source=mixed`）时，实际生效集合需要看 reload 响应与 health，
  排查比「全 env」或「全 DB」略复杂。
- 只管理 Chat 模型；Embedding 换模型仍需迁移向量列并重建索引，不能靠本表热切换。

## 备选方案

- **密钥明文入库 + 只靠 DB 权限**：实现最简单，但备份/只读账号/审计查询都会泄露密钥；
  与项目已有的「API Key 只存 SHA-256」安全基线不一致。
- **不加密，密钥继续只从 env 读，DB 只存 provider/model/优先级**：DB 候选无法独立部署，
  换 key 仍要重启；管理端只能改路由不能改凭证，价值不足。
- **每次请求查 DB 构建 client**：无需 reload，但把配置库变成聊天热路径，且每次构造 HTTP 客户端
  成本高；缓存 client 又需要失效机制，复杂度不低于显式 reload。
- **直接接 Apollo/Nacos**：多实例广播/灰度更完整，但多一个外部依赖；当前单库部署用
  DB + 显式 reload 已覆盖主要场景。
- **把 Embedding/Rerank 也入库**：表面上“完整”，但换 embedding 模型要迁移 `VECTOR(n)` 并
  重建全部索引；把它和可热切换的 Chat 候选混在一起会让运维误以为可以无缝切换。