# SaaS 多租户隔离与资源配额底层架构白皮书

> 文档编号：CN-ARCH-MT-J01
> 适用对象：大型企业安全评审委员会、系统架构师

## 1. 计算、存储与向量索引的三层租户隔离

1. **逻辑与物理数据隔离**：公有云 SaaS 共享集群所有核心业务表均强制携带 `tenant_id` 分片键并通过 PostgreSQL Row-Level Security（RLS）做第二道兜底防御；对于 `Ultimate` 专有版或金融大客户，提供独立的 Kubernetes Namespace 与专属 PostgreSQL 物理实例。
2. **pgvector 向量检索隔离策略**：知识库向量表在执行 HNSW 近似检索前，严格绑定当前认证会话的 `owner_user_id` 与组织授权 RBAC 范围（Fail-Closed 契约：缺少租户或所有者上下文的查询请求在进入检索器前直接拒绝抛出异常）。
3. **存储加密密钥隔离**：每租户独立生成 AES-256-GCM 数据密钥（DEK），即便同一台物理 SSD 上的相邻扇区存放了不同租户的文件分片，也绝对无法相互解密。

## 2. 分布式令牌桶限流与突发机制实现

控制网关采用 Redis Lua 原子脚本实现滑动令牌桶（Token Bucket）：
* 每个组织拥有两个关联参数：`steadyRate`（稳态每秒补充令牌数，如 Enterprise 为 `500/s`）与 `burstCapacity`（桶最大容量，2026-10 修正后 `Enterprise` 为 `1,000` 个令牌，`Pro` 为 `150` 个）。
* 在系统空闲时，令牌桶最多蓄满 `burstCapacity` 个令牌；遇到瞬间大促洪峰时，允许在不超过 10 秒窗口内把桶内积攒的 1,000 个突发令牌一次性消费完毕，随后平滑回落至 `500 QPS` 稳态速率。若仍超出则返回 `42903` 与精确 `Retry-After`。

## 3. 异步入库 Outbox 与断线自愈机制

文档上传入库（`PARSING -> CHUNKING -> EMBEDDING -> INDEXING`）与 Webhook 出站投递均基于 PostgreSQL `SKIP LOCKED` Outbox 队列表实现租约抢占（默认单任务租约 600 秒，最多重试 3 次，指数退避基数 30 秒）。即使某个应用容器实例在执行向量化途中突然 OOM 重启，其余健康节点也会在租约到期后自动接管断点续跑，保证不丢单不漏建索引。
