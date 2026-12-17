# Agent 轨迹评估

## 文件

| 文件 | 用途 |
|---|---|
| `agent-eval-set-ci.json` | CI 子集（8 案例，基于 CloudNexus 测试语料，不依赖 MCP 外部进程） |
| `agent-eval-set.json` | 完整 12 案例（含 MCP 超时/审批/预算，本地运行） |
| `prepare_agent_kb.py` | 自动开启 Agent/Skill 开关、建库、共享给评估账号并上传 `data/kb-cloudnexus/documents/` 样本文件等待 `INDEXED` |
| `run_agent_eval.py` | 跑分器：调用 `/api/chat`，读取 run detail 的 steps 与 usage（支持 `--kb-id` 覆盖目标库） |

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

前置：后端已启动，并已上传 CloudNexus 文档到知识库（或先跑一次 `prepare_agent_kb.py` 获取 `kb_id`）。

```bash
python data/eval/agent/run_agent_eval.py \
  --base-url http://127.0.0.1:8080 \
  --username agent-eval --password agent-eval-pass \
  --kb-id <your_kb_id> \
  --eval-set data/eval/agent/agent-eval-set-ci.json \
  --output data/eval/agent/agent-eval-report.json
```

完整 12 案例（含 MCP 超时/审批/预算用例 `E09`–`E12`）需要预先在 `data/mcp/custom-servers.json` 启动具备 `tst-make_image`、`tst-slow_call`、`tst-read_ledger`、`tst-fetch_external` 工具的测试 MCP Server，再使用 `agent-eval-set.json`。

## CI 运行

`.github/workflows/eval.yml` 的 `agent-eval` job 会：

1. 起 PostgreSQL(pgvector) + Redis service，并用 `db/migration`（Flyway）建表；
2. 以 `APP_BOOTSTRAP_ADMIN_*` 与 `APP_AGENT_EVAL_ENABLED=true` 启动后端；
3. 运行 `prepare_agent_kb.py` 创建知识库、开启 Agent/Skill 开关并上传 3 份 CloudNexus 核心文档（含 PDF 与 MD）等待 `INDEXED`；
4. 运行 `run_agent_eval.py --kb-id "$KB_ID" --eval-set agent-eval-set-ci.json`；
5. 上传 `agent-eval-report.json`，并按 `AGENT_EVAL_MIN_ACCURACY`（默认 0）决定是否失败。

缺少 `APP_LLM_API_KEY` / `EMBEDDING_API_KEY` 时该 job 告警跳过，不阻塞 PR。

## 指标口径

* `toolChoiceAccuracy`：通过案例数 / 总案例数
* `avgSteps`：平均步骤数（含 plan / tool_call / final）
* `avgInputTokens` / `avgOutputTokens`：每条平均 token 消耗
* `p95WallMs`：端到端耗时 P95
