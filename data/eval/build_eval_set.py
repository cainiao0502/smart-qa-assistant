#!/usr/bin/env python3
"""生成 data/eval/eval-set.json（v2 扩展评估集）。

用法：python data/eval/build_eval_set.py
校验：所有 expectedDocuments 必须存在于 data/eval/corpus/，id 唯一，topK 合法。
"""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent
CORPUS_DIR = ROOT / "corpus"

D1 = "01-生产部署手册.md"
D2 = "02-PostgreSQL与pgvector调优.md"
D3 = "03-混合检索管线.md"
D4 = "04-Agent运行时设计.md"
D5 = "05-MCP集成与安全.md"
D6 = "06-权限与审计.md"
D7 = "07-可观测性与SLO.md"
D8 = "08-故障处置手册.md"
D9 = "09-成本与配额.md"
D10 = "10-发布与回滚流程.md"
D11 = "11-产品边界与不支持项.md"
D12 = "12-术语表.md"

QUERIES = [
    # ---------- single_hop ----------
    ("生产环境应用节点有几台？单台规格是多少？", [D1], ["2 核 / 4 GB", "app-01", "app-02"], "2 台，每台 2 核 4 GB。", "single_hop", "easy"),
    ("生产 JVM 的 Xmx 设置是多少？", [D1], ["Xmx1536m"], "1536m。", "single_hop", "easy"),
    ("Nginx 为 SSE 长连接关闭了哪个缓冲选项？", [D1], ["proxy_buffering off"], "proxy_buffering off，并设置 proxy_read_timeout 600s。", "single_hop", "medium"),
    ("生产 PostgreSQL 的 shared_buffers 是多少？", [D2], ["shared_buffers", "512MB"], "512MB。", "single_hop", "easy"),
    ("work_mem 和 maintenance_work_mem 的生产值分别是多少？", [D2], ["work_mem", "16MB", "256MB"], "work_mem 16MB，maintenance_work_mem 256MB。", "single_hop", "medium"),
    ("PostgreSQL 的 max_connections 配置为多少？", [D2], ["max_connections", "120"], "120。", "single_hop", "easy"),
    ("HNSW 索引的 m 和 ef_construction 参数是多少？", [D2], ["m = 16", "ef_construction = 64"], "m=16，ef_construction=64。", "single_hop", "medium"),
    ("生产环境的 hnsw.ef_search 是多少？pgvector 默认值是多少？", [D2], ["ef_search", "64", "40"], "生产 64，默认 40。", "single_hop", "medium"),
    ("切片的目标长度和重叠字符数是多少？", [D3], ["500 字符", "80 字符"], "500 字符，重叠 80 字符。", "single_hop", "easy"),
    ("默认融合模式下语义和词法的权重分别是多少？", [D3], ["0.75", "0.25"], "语义 0.75，词法 0.25。", "single_hop", "medium"),
    ("重排使用的 cross-encoder 模型名是什么？", [D3], ["BAAI/bge-reranker-v2-m3"], "BAAI/bge-reranker-v2-m3。", "single_hop", "medium"),
    ("small-to-big 的相邻切片窗口大小是多少？", [D3], ["window=1", "相邻"], "window=1。", "single_hop", "easy"),
    ("Agent 运行时的默认最大步数是多少？", [D4], ["最大步数为 8"], "8 步。", "single_hop", "easy"),
    ("每个任务的工具调用上限是多少次？", [D4], ["每任务工具调用上限：3 次"], "3 次。", "single_hop", "easy"),
    ("单次运行最多允许排队多少条插话？", [D4], ["最多排队 5 条"], "5 条。", "single_hop", "easy"),
    ("子代理的层级上限和默认最大步数是多少？", [D4], ["层级上限 2", "默认 3 步"], "层级 2，子 run 默认 3 步。", "single_hop", "medium"),
    ("stdio 沙箱默认的内存和 CPU 限额是多少？", [D5], ["256m", "0.5"], "内存 256m，CPU 0.5。", "single_hop", "medium"),
    ("MCP 单次请求的超时时间是多少？", [D5], ["30 秒"], "30 秒。", "single_hop", "easy"),
    ("MCP 工具列表的缓存时间是多少？", [D5], ["缓存 300 秒"], "300 秒。", "single_hop", "easy"),
    ("审计日志保留多少天？", [D6], ["保留 180 天"], "180 天。", "single_hop", "medium"),
    ("VIEWER 尝试写操作会返回什么？", [D6], ["VIEWER", "403"], "403 FORBIDDEN。", "single_hop", "medium"),
    ("非成员访问知识库时返回什么？", [D6], ["404", "不暴露"], "统一 404，不暴露知识库存在。", "single_hop", "medium"),
    ("系统可用性 SLO 和首 token P95 目标分别是多少？", [D7], ["99.9%", "2.5 秒"], "可用性 99.9%，首 token P95 2.5 秒。", "single_hop", "medium"),
    ("检索 P95 和 Agent run P95 的目标是多少？", [D7], ["400 毫秒", "90 秒"], "检索 400 毫秒，Agent run 90 秒。", "single_hop", "medium"),
    ("99.9% 月度可用性对应多少错误预算？", [D7], ["43 分钟"], "约 43 分钟。", "single_hop", "medium"),
    ("平台月度预算和单用户每日 token 配额是多少？", [D9], ["25 美元", "200,000"], "月度 25 美元，单用户每日 200,000 token。", "single_hop", "medium"),
    ("单文件上传上限和单文档解析字符上限是多少？", [D11], ["20MB", "200,000"], "上传 20MB，解析 200,000 字符。", "single_hop", "medium"),
    ("SSE 连接的总超时是多少？", [D11], ["10 分钟"], "10 分钟。", "single_hop", "easy"),

    # ---------- table ----------
    ("应用节点表格中 app-02 的内网地址是什么？", [D1], ["10.20.0.12"], "10.20.0.12。", "table", "easy"),
    ("PostgreSQL 参数表中 effective_cache_size 的生产值是多少？", [D2], ["effective_cache_size", "2GB"], "2GB。", "table", "medium"),
    ("MCP 三种传输类型分别对应哪些配置字段？", [D5], ["streamable-http", "SSE", "stdio", "baseUrl", "command"], "streamable-http/SSE 用 baseUrl（SSE 仅 baseUrl），stdio 用 command/args/workingDirectory。", "table", "hard"),
    ("知识库角色表中 EDITOR 能做什么、不能做什么？", [D6], ["EDITOR", "上传/删除文档", "管理成员"], "可读写文档与重建索引，但不能管理成员或删库。", "table", "medium"),
    ("SLO 表格中首 token P95 的统计口径是什么？", [D7], ["第一个 message 事件"], "从请求到第一个 message 事件。", "table", "hard"),
    ("配额表中单次运行最大步数和单文档解析字符上限分别是多少？", [D9], ["8", "200,000"], "8 步，200,000 字符。", "table", "medium"),
    ("发布阶段表中 canary 的流量比例和观察时长是多少？", [D10], ["10%", "30 分钟"], "10% 流量，观察 30 分钟。", "table", "medium"),
    ("工具失败分类表中 INVALID_ARGUMENTS 的模型应对策略是什么？", [D4], ["INVALID_ARGUMENTS", "修正参数"], "修正参数。", "table", "medium"),
    ("计价表中输入命中缓存的单价是多少？", [D9], ["0.014"], "0.014 USD / 1M tokens。", "table", "medium"),
    ("不支持项表格中列出的团队/组织层现状是什么？", [D11], ["团队/组织层", "不支持"], "不支持，只有知识库级共享。", "table", "medium"),

    # ---------- multi_hop ----------
    ("生产 JVM 的 Xmx 和 PostgreSQL shared_buffers 分别是多少？", [D1, D2], ["Xmx1536m", "512MB"], "JVM Xmx 1536m，shared_buffers 512MB。", "multi_hop", "hard"),
    ("切片长度 500/80 与生产 ef_search=64 分别来自哪两份文档？", [D3, D2], ["500 字符", "ef_search", "64"], "切片来自混合检索管线，ef_search 来自 PostgreSQL 调优。", "multi_hop", "hard"),
    ("Agent 默认 8 步，对应的单用户每日 token 配额是多少？", [D4, D9], ["最大步数为 8", "200,000"], "8 步；每日 200,000 token。", "multi_hop", "hard"),
    ("checkpoint 的心跳超时是多久？运行中断后应按哪份手册处置？", [D4, D8], ["5 分钟", "INTERRUPTED", "resume"], "5 分钟；按故障处置手册的运行中断章节，调用 resume。", "multi_hop", "hard"),
    ("错误预算消耗超过 50% 时，发布流程要求做什么？", [D7, D10], ["错误预算", "50%", "冻结非必要变更"], "冻结非必要变更（发布门禁也会阻断红灯项）。", "multi_hop", "hard"),
    ("MCP 高风险工具审批决定会写入哪类审计事件？", [D5, D6], ["审批", "approval.decide"], "审批三态，审计动作 approval.decide。", "multi_hop", "hard"),
    ("发布门禁中的 recall 阈值是多少？预算吃紧时应关闭哪些高成本能力？", [D10, D9], ["0.95", "语义评估", "子代理"], "recall ≥ 0.95；预算 100% 时关闭语义评估与子代理。", "multi_hop", "hard"),
    ("知识库级共享支持哪些角色？团队层配额支持吗？", [D6, D11], ["OWNER", "EDITOR", "VIEWER", "团队/组织层"], "支持 OWNER/EDITOR/VIEWER；团队层不支持。", "multi_hop", "hard"),
    ("双节点部署对应多少可用性 SLO？", [D1, D7], ["双节点", "99.9%"], "双节点部署，可用性目标 99.9%。", "multi_hop", "medium"),
    ("stdio 沙箱开启但 Docker 不可用会怎样？产品边界如何描述？", [D5, D11], ["拒绝启动", "fail-closed", "不支持"], "拒绝启动 stdio（fail-closed），属于明确的能力边界。", "multi_hop", "hard"),

    # ---------- paraphrase ----------
    ("机器配置是多少？", [D1], ["2 核 / 4 GB"], "2 核 4 GB 双节点。", "paraphrase", "easy"),
    ("答案是怎么被找出来的？", [D3], ["向量通道", "关键词通道", "融合"], "向量 + 关键词双通道召回，融合后 cross-encoder 重排，取 topK=4。", "paraphrase", "medium"),
    ("跑偏了能不能中途纠正？", [D4], ["插话", "steering"], "可以，运行中插话会在下一轮 Planner 决策前进入轨迹。", "paraphrase", "medium"),
    ("谁可以改文档？", [D6], ["EDITOR", "上传/删除文档"], "OWNER 和 EDITOR 可以，VIEWER 只能读。", "paraphrase", "medium"),
    ("怎么知道系统变慢了？", [D7], ["首 token P95", "检索 P95", "告警"], "看 SLO 指标与告警：首 token P95 > 3 秒、5xx 错误率 > 2% 等。", "paraphrase", "medium"),
    ("进程挂了之后还能接着跑吗？", [D8, D4], ["INTERRUPTED", "resume", "checkpoint"], "可以，run 标记为 INTERRUPTED 后调用 resume 从 checkpoint 继续。", "paraphrase", "hard"),
    ("上线怎么放量？", [D10], ["canary", "10%", "50%"], "staging → canary 10% → 50% → 100%。", "paraphrase", "medium"),
    ("用这个系统大概花多少钱？", [D9], ["25 美元", "0.14", "0.28"], "月度预算 25 美元；输入 0.14、输出 0.28 USD/1M tokens。", "paraphrase", "medium"),

    # ---------- english ----------
    ("What is the HNSW ef_search value in production?", [D2], ["ef_search", "64"], "64 (default 40).", "english", "medium"),
    ("Which reranker model is used by the retrieval pipeline?", [D3], ["BAAI/bge-reranker-v2-m3"], "BAAI/bge-reranker-v2-m3.", "english", "medium"),
    ("What does the SSRF guard block?", [D5], ["loopback", "169.254.169.254", "私网"], "Loopback, private networks, link-local, cloud metadata and IPv6 ULA.", "english", "hard"),
    ("What is the monthly error budget for 99.9% availability?", [D7], ["43 分钟"], "About 43 minutes.", "english", "medium"),
    ("Which transport types does MCP support?", [D5], ["stdio", "SSE", "streamable-http"], "stdio, SSE and streamable-http.", "english", "medium"),
    ("What is the maximum upload size?", [D11], ["20MB"], "20MB.", "english", "easy"),

    # ---------- distractor ----------
    ("生产部署里 JVM 的初始堆 Xms 是多少？", [D1], ["Xms1024m"], "1024m（不要和成本文档里的预算数字混淆）。", "distractor", "medium"),
    ("MCP 工具审批的三态是什么？", [D5], ["APPROVED", "REJECTED", "UNAVAILABLE"], "APPROVED / REJECTED / UNAVAILABLE。", "distractor", "hard"),
    ("删除知识库需要什么角色？", [D6], ["删除知识库", "OWNER"], "仅 OWNER。", "distractor", "medium"),
    ("HNSW 的 ef_construction 生产值是多少？", [D2], ["ef_construction = 64"], "64。", "distractor", "hard"),
    ("canary 阶段观察多久？", [D10], ["canary", "30 分钟"], "30 分钟。", "distractor", "medium"),
    ("token 的输入和输出单价分别是多少？", [D9], ["0.14", "0.28"], "输入 0.14，输出 0.28 USD/1M tokens。", "distractor", "medium"),

    # ---------- long_tail ----------
    ("数据库维护中，超过多久的查询需要关注？", [D2], ["60 秒", "长事务"], "超过 60 秒的查询/长事务会拖住 autovacuum。", "long_tail", "hard"),
    ("发布后检查里要求确认 traceId 能在哪个系统查到？", [D10], ["traceId", "Tempo"], "Tempo。", "long_tail", "hard"),
    ("审计日志为什么不保存完整参数？", [D6], ["SHA-256", "不保存密钥"], "只保存摘要与必要上下文，避免泄露密钥、文件内容或密码。", "long_tail", "hard"),
    ("系统会自动删除用户数据吗？", [D11], ["自动删除用户数据", "不支持"], "不会，记忆与反馈需用户主动删除。", "long_tail", "medium"),
    ("术语表如何定义 error budget？", [D12], ["error budget", "43 分钟"], "允许的不可用时间，99.9% 月度目标约 43 分钟。", "long_tail", "medium"),
    ("P1 故障的升级时限是多少？", [D8], ["P1", "15 分钟"], "15 分钟内升级到平台工程组值班。", "long_tail", "medium"),

    # ---------- boundary ----------
    ("系统支持扫描件 OCR 吗？", [D11], ["OCR", "不支持"], "不支持（主链路）；图片型 PDF 解析为空文本。", "boundary", "medium"),
    ("支持团队级配额和计费分摊吗？", [D11], ["团队/组织层", "不支持"], "不支持，只有知识库级共享。", "boundary", "medium"),
    ("支持 API Key 认证吗？", [D11], ["API Key", "不支持"], "不支持，目前只支持登录 token。", "boundary", "medium"),
    ("支持网页爬虫连接器吗？", [D11], ["网页爬虫", "不支持"], "不支持，需先上传文件。", "boundary", "medium"),
    ("支持跨地域容灾吗？", [D11], ["跨地域容灾", "不支持"], "不支持，单地域部署。", "boundary", "medium"),
]


def main():
    corpus = sorted(p.name for p in CORPUS_DIR.glob("*.md"))
    corpus_set = set(corpus)
    queries = []
    seen_ids = set()
    for index, (question, docs, chunks, answer, category, difficulty) in enumerate(QUERIES, start=1):
        qid = f"q{index:03d}"
        if qid in seen_ids:
            sys.exit(f"duplicate id: {qid}")
        seen_ids.add(qid)
        missing = [d for d in docs if d not in corpus_set]
        if missing:
            sys.exit(f"{qid} expected documents missing from corpus: {missing}")
        queries.append({
            "id": qid,
            "question": question,
            "expectedDocuments": docs,
            "expectedChunks": chunks,
            "expectedAnswer": answer,
            "category": category,
            "difficulty": difficulty,
            "topK": 4,
        })

    payload = {
        "kbId": 2,
        "topK": 4,
        "version": "2.0",
        "description": "扩展评估集：12 份语料 / 73 条查询，覆盖单跳、表格、多跳、改写、英文、干扰、长尾与边界。",
        "corpus": corpus,
        "queries": queries,
    }
    out = ROOT / "eval-set.json"
    out.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {out} with {len(queries)} queries over {len(corpus)} documents")


if __name__ == "__main__":
    main()