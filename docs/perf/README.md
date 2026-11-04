# 压测与混沌

目标：在没有真实供应商额度的情况下，验证聊天/检索主链路的延迟、错误率、熔断与降级行为，
并把结果与指标面板对上。这里的数字是**本机 stub 基线**，不是生产容量承诺。

## 目录

```text
perf/
├─ stub/server.mjs          OpenAI 兼容 stub（chat/stream/embedding/rerank）
├─ stub/smoke.mjs           无 k6 环境的最小并发冒烟（p50/p95/错误率）
├─ k6/chat-smoke.js         单请求冒烟
├─ k6/chat-load.js          聊天 ramp-up 压测
├─ k6/retrieval-load.js     检索调试接口压测
├─ k6/admin-config-load.js  管理端配置读取压测
└─ chaos/provider-chaos.sh  供应商 429/500/timeout/reset 注入
```

## 1. 启动 stub

```bash
node perf/stub/server.mjs
# 默认 http://127.0.0.1:19090
```

`/control` 可动态调整：

```bash
curl -X POST http://127.0.0.1:19090/control -H 'Content-Type: application/json' \
  -d '{"mode":"ok","latencyMs":30,"chunkDelayMs":15,"failEvery":0}'
```

模式：`ok | 429 | 500 | timeout | reset | half-stream | malformed`。
`failEvery=n` 表示每 n 个请求注入一次当前模式；`resetCount:true` 清零计数。

确定性 embedding 固定 1024 维，因此可直接配合 `APP_RAG_EMBEDDING_DIM=1024`。

## 2. 用 stub 启动应用

```bash
APP_MCP_ENABLED=false \
APP_LLM_PROVIDER=stub \
APP_LLM_BASE_URL=http://127.0.0.1:19090/v1 \
APP_LLM_API_KEY=stub-key \
APP_LLM_CHAT_MODEL=stub-model \
EMBEDDING_BASE_URL=http://127.0.0.1:19090/v1 \
EMBEDDING_API_KEY=stub-key \
EMBEDDING_MODEL=stub-embedding \
AI_RERANK_ENABLED=false \
java -jar ragent-bootstrap/target/ragent-bootstrap-0.0.1-SNAPSHOT.jar
```

> 本机若设置了 `HTTP_PROXY/HTTPS_PROXY`，请同时设置
> `NO_PROXY=localhost,127.0.0.1,::1`（`HttpProxySupport` 会按 `NO_PROXY` 跳过代理）。
> 否则请求会先发给代理，stub 会表现为超时/连接中断。

## 3. 最小冒烟（无需 k6）

```bash
export API_KEY=sk-rag-...   # 登录后 /api/api-keys 创建
BASE_URL=http://127.0.0.1:8080 REQUESTS=20 CONCURRENCY=4 \
  node perf/stub/smoke.mjs
```

2026-11-04 本机基线（stub 延迟 30ms + chunk 15ms，PG 55432，20 请求 / 4 并发）：

```json
{
  "total": 20,
  "errors": 0,
  "errorRate": 0,
  "elapsedMs": 1269,
  "rps": 15.76,
  "p50Ms": 247.6,
  "p95Ms": 343.9
}
```

这不是容量上限：只证明 stub 链路、Agent 主路径与指标采集在本地可重复跑通。
压测启动显式关闭 `APP_MCP_ENABLED`：远端 MCP stdio 的 `npx` 冷启动/发现会把
planner 首轮工具目录查询拖到超时，属于环境噪声，不是聊天主链路性能。

## 4. k6 场景

```bash
# 单请求冒烟
k6 run -e BASE_URL=http://127.0.0.1:8080 -e API_KEY=sk-rag-... \
  perf/k6/chat-smoke.js

# 聊天 ramp-up（默认 1→10 VU，20s up / 60s hold）
k6 run -e BASE_URL=http://127.0.0.1:8080 -e API_KEY=sk-rag-... \
  perf/k6/chat-load.js

# 检索调试接口（需要 admin sa-token 与已有 KB）
k6 run -e BASE_URL=http://127.0.0.1:8080 -e ADMIN_TOKEN=... -e KB_ID=2 \
  perf/k6/retrieval-load.js

# 管理端配置读取
k6 run -e BASE_URL=http://127.0.0.1:8080 -e ADMIN_TOKEN=... -e KB_ID=2 \
  perf/k6/admin-config-load.js
```

阈值：聊天/检索 `http_req_failed < 1%`；聊天 p95 < 8s、检索 p95 < 3s、管理端配置 p95 < 1s。
stub 的延迟与故障注入会改变这些数字，报告时必须同时记录 `/control` 状态。

## 5. 指标对照

| 指标 | 含义 |
|---|---|
| `ragent_sse_active` | 当前打开的 SSE 流 |
| `ragent_sse_ttfb_seconds` | 首 token 延迟（publishPercentileHistogram） |
| `ragent_sse_streams_total{result}` | completed / error / disconnect |
| `ragent_retrieval_channel_duration_seconds` | 通道耗时（channel/status） |
| `ragent_retrieval_channel_degraded_total` | 通道降级次数 |
| `ragent_retrieval_postprocessor_duration_seconds` | 后处理器耗时 |
| `ragent_model_failover_total{provider}` | 供应商失败切换次数 |
| `ragent_model_circuit_open` / `half_open` | 熔断状态计数 |
| `ragent_document_queue_depth` | 可领取入库任务数 |
| `ragent_ratelimit_rejected_total{bucket}` | 限流拒绝 |
| `ragent_lock_contention_total` | 会话锁竞争 |
| `ragent_lock_redis_fallback_total` | Redis 锁故障回退 |
| `ragent_config_prompt_cache_total{result}` | Prompt 缓存 hit/default/db/degraded |
| `ragent_config_retrieval_cache_total{result}` | KB 检索配置缓存 |

Grafana `RAGent Overview` 已加入 SSE、检索、模型、队列、限流与配置缓存面板。

## 6. 混沌

供应商故障注入：

```bash
BASE_URL=http://127.0.0.1:8080 API_KEY=sk-rag-... ./perf/chaos/provider-chaos.sh
```

DB 延迟/断连、Redis 停机、压测中 reload、坏模板、密文篡改的步骤与预期见
`perf/chaos/README.md`。

## 7. 已知限制

- 本仓库当前机器未安装 k6；k6 脚本已提交但本次实测使用 `perf/stub/smoke.mjs`。
- Node smoke 只覆盖非流式 `/v1/chat/completions`；SSE TTFB 从服务端指标读取。
- 所有数字来自本地单实例 + stub，不包含真实供应商网络与多实例 Redis 协调开销。