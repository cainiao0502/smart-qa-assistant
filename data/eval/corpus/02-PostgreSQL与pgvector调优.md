# PostgreSQL 与 pgvector 调优记录

> 数据库版本：PostgreSQL 16.3
> 向量扩展：pgvector 0.8.0
> 数据规模：约 12 万切片，1024 维，余弦距离

## 1. 内存参数

生产库与业务库同机部署，内存 4 GB，参数按「给向量索引留足缓存」标定：

| 参数 | 生产值 | 说明 |
|---|---|---|
| shared_buffers | 512MB | 约为内存的 12.5% |
| effective_cache_size | 2GB | 告诉优化器操作系统可用的页缓存 |
| work_mem | 16MB | 单查询排序/哈希内存 |
| maintenance_work_mem | 256MB | 建 HNSW 索引时临时内存 |
| max_connections | 120 | 应用连接池上限 20，预留管理连接 |

`work_mem` 不要盲目调大：并发高时它是「每排序节点」配额，调大容易触发 OOM。

## 2. HNSW 索引参数

```sql
CREATE INDEX idx_document_chunk_embedding
    ON document_chunk
    USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);
```

- `m = 16`：每个节点的邻居数，越大召回越高、索引越大；
- `ef_construction = 64`：建索引时的候选队列，越大索引质量越好、构建越慢；
- `ef_search`：查询时动态设置，生产值为 64，pgvector 默认值是 40。

连接建立时执行 `SET hnsw.ef_search = 64`。实测把 `ef_search` 降到 32 以下时，
长尾查询的 recall 会明显下降；升到 128 以上则 P95 检索延迟上升约 30%-40%，
当前数据规模下 64 是折中点。

## 3. 连接池

应用侧 HikariCP 配置：maximum-pool-size 20，minimum-idle 5，connection-timeout 10 秒，
idle-timeout 5 分钟，max-lifetime 20 分钟。连接初始化 SQL 固定设置 `hnsw.ef_search`，
避免连接复用时参数漂移。

## 4. 嵌入维度与模型

切片表 `embedding` 列固定为 `VECTOR(1024)`，对应 Qwen3-Embedding-0.6B 的输出维度。
更换嵌入模型前必须确认新模型维度仍为 1024；维度不一致时入库会直接失败，
需要新增列、双写迁移并全量重建索引，不能原地 ALTER 后继续写入。

## 5. 维护

- 每周日凌晨 3 点执行 `VACUUM (ANALYZE) document_chunk`；
- 大批量重建索引放在变更窗口内，使用 `REINDEX INDEX CONCURRENTLY`；
- 监控 `pg_stat_activity` 中超过 60 秒的查询，长事务会拖住 autovacuum。