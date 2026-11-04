# ADR 0002：向量检索使用 PostgreSQL + pgvector，不引入独立向量库

- 状态：已采纳
- 日期：2026-11

## 背景

项目的数据规模是「单实例、单库、个人/小团队知识库」，主要成本是运维复杂度而不是
十亿级向量吞吐。候选：pgvector、Milvus、Qdrant、Elasticsearch。

## 决策

使用 PostgreSQL + pgvector：

- `document_chunk.embedding VECTOR(1024)`，HNSW 索引显式写出参数
  `WITH (m = 16, ef_construction = 64)`；
- 查询侧通过连接初始化参数设置 `SET hnsw.ef_search = ${APP_RAG_HNSW_EF_SEARCH:40}`；
- 向量通道与关键词通道在同一个数据库事务/连接池内完成，不需要跨系统一致性补偿；
- 切片元数据（页码、章节、上下文头）与向量同表，检索结果一次取回。

## 后果

- 正面：零额外中间件；备份、迁移、权限与现有 `knowledge_base` 归属模型共用一套；
  事务内可同时写切片与索引状态。
- 负面：HNSW 参数与内存随数据增长需要重新标定；超大规模（千万级以上）不如专用向量库。
- 约束：`ef_search` 必须按评估集/压测标定，不能凭默认值上线；换 embedding 模型必须
  同时迁移列维度并全量重建索引（项目已在入库路径校验维度不一致）。

## 备选方案

- Milvus/Qdrant：为当前规模引入额外部署、备份与双写一致性成本，收益不足。
- Elasticsearch：可同时做 BM25 与向量，但资源占用与运维复杂度显著高于 PostgreSQL。