# data 目录说明

这个目录用于存放测试知识库、评测脚本以及运行期会读取的本地配置数据。

## 1. 测试知识库与评测集

- `data/kb-cloudnexus/`
  - 标准大型 RAG 测试知识库（CloudNexus 虚构产品线，共 95 份文档含 `.md` / `.pdf` / `.txt` + 137 条分层评测问答集 `eval/eval-set.json`，详见 `data/kb-cloudnexus/README.md`）。
- `data/eval/agent/`
  - Agent 工具调用轨迹评估脚本与案例集（`agent-eval-set-ci.json` / `agent-eval-set.json` / `prepare_agent_kb.py` / `run_agent_eval.py`）。

## 2. Skill 与 MCP 模板/运行态配置

### 可提交模板
- `data/skills/codeagent/SKILL.md`
  - 随项目分发的示例可执行 Skill
- `data/mcp/custom-servers.example.json`
  - 自定义 MCP 配置模板

### 仅本地使用的运行态内容（已加入 `.gitignore`）
- `data/mcp/custom-servers.json`
  - 本地实际使用的 MCP 配置，可能包含 API Key、工作目录、命令参数等敏感信息
- `data/skills/readme/`
  - 本地实验性或业务私有 Skill

## 3. 首次启用自定义 MCP

如果需要使用自定义 MCP，请先复制模板：

```powershell
Copy-Item data/mcp/custom-servers.example.json data/mcp/custom-servers.json
```

然后按本机环境补充 `command`、`args`、`toolNamePrefix`、`environment` 与 API Key。
