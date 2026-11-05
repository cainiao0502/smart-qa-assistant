# Agent 轨迹评估

## 文件

| 文件 | 用途 |
|---|---|
| `agent-eval-set-ci.json` | CI 子集（8 案例，不依赖 MCP 外部进程） |
| `agent-eval-set.json` | 完整 12 案例（含 MCP 超时/审批/预算，本地运行） |
| `run_agent_eval.py` | 跑分器：调用 `/api/chat`，读取 run detail 的 steps 与 usage |

## 判定模式

| 模式 | 语义 |
|---|---|
| `must_include` / `superset` | 期望工具全部出现，允许额外工具 |
| `must_exclude` | 列出的工具一个都不许出现 |
| `expect_skipped` | 指定工具必须出现且状态为 SKIPPED（被守卫拦截） |
| `exact` | 工具名序列与期望完全一致（顺序敏感） |
| `subset` | 期望序列是实际序列的有序子序列 |

附加断言：`answerKeywords`（回答必须包含关键词）、`maxSteps`、`recoverAfterFailure`。

## 本地运行

前置：后端已启动、知识库 `kbId=2` 已灌入 `data/eval/seed.sql`、账号可登录。

```bash
python data/eval/agent/run_agent_eval.py \
  --base-url http://127.0.0.1:8080 \
  --username agent-eval --password agent-eval-pass \
  --eval-set data/eval/agent/agent-eval-set-ci.json \
  --output data/eval/agent/agent-eval-report.json
```

完整 12 案例需要先启动测试 MCP Server（见 `.workbuddy/mcp-approval-test-server.py` 与 `data/mcp/custom-servers.json`），再使用 `agent-eval-set.json`。

## CI 运行

`eval.yml` 的 `agent-eval` job 会：

1. 起 PostgreSQL(pgvector) + Redis service；
2. 用 `db/migration`（Flyway）建表，再执行 `data/eval/seed.sql`；
3. 以 `APP_AGENT_EVAL_ENABLED=true` 启动后端（初始化 `agent-eval` 用户，id=1 与 seed 的 KB owner 对齐）；
4. 运行 `agent-eval-set-ci.json`；
5. 上传 `agent-eval-report.json`，并按 `AGENT_EVAL_MIN_ACCURACY`（默认 0）决定是否失败。

缺少 `APP_LLM_API_KEY` / `EMBEDDING_API_KEY` 时该 job 告警跳过，不阻塞 PR。

## 指标口径

- `toolChoiceAccuracy`：轨迹判定通过率（当前作为工具选择准确率的代理指标）。
- `avgSteps` / `avgInputTokens` / `avgOutputTokens` / `avgWallMs`：逐案例均值。
- `p95WallMs`：墙钟延迟 P95。
- `usage` 来自 `GET /api/chat/runs/{runId}` 的 `usage`（`RunUsage`），不再 SSH 生产库。