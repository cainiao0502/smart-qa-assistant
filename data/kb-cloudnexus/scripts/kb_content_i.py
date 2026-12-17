"""Group I：全量连接器参数百科、RCA 复盘、固件日志、Webhook 载荷与法务红线 PDF（I01 - I07）。"""

from __future__ import annotations

_CONNECTORS: list[tuple[str, str, str, str, str, str]] = [
    ("MySQL 5.7 / 8.0", "关系型数据库", "Starter(仅查) / Pro(读写) / Ent+(CDC)", "3306", "`binlog_format=ROW`, `binlog_row_image=FULL`", "注意 `TINYINT(1)` 默认转布尔、`0000-00-00` 零值日期需开启 `convertZeroDateTimeToNull=true`；`expire_logs_days` 建议 ≥ 7 天避免 `40102`。"),
    ("PostgreSQL 13 ~ 17", "关系型数据库", "Starter(仅查) / Pro(读写) / Ent+(CDC)", "5432", "`wal_level=logical` + `REPLICATION` 权限", "开启心跳表 `_cloudnexus_heartbeat` 每 60s 推进 LSN 防止 WAL 膨胀；支持 `JSONB` 与 `pgvector` 元字段同步。"),
    ("SQL Server 2016+", "关系型数据库", "Pro(增量) / Enterprise+(CDC)", "1433", "开启数据库级及表级 SQL Server CDC", "需启用 SQL Server Agent 清理作业；中文字段推荐源表使用 `NVARCHAR` 防止编码乱码。"),
    ("Oracle 19c / 21c", "商业数据库", "Enterprise(仅只读) / Ultimate(读写)", "1521", "LogMiner / XStream 抽取权限", "在 `Enterprise` 版本下严禁反向写入 Oracle（报错 `40301`）；注意 `VARCHAR2` 字节长度需开启 3 倍 UTF-8 扩容。"),
    ("达梦 DM8", "国产信创库", "Enterprise(只读) / Ultimate(全功能)", "5236", "开启归档日志及 DMHS/JDBC 增量视图", "兼容麒麟 V10 与统信 UOS；字符语义建议建表时设为 `CHAR` 避免截断。"),
    ("OceanBase 4.x", "分布式库", "Enterprise / Ultimate", "2881 / 2883", "OBLogProxy 增量订阅服务", "支持 MySQL 与 Oracle 双租户模式，大表全量初始化建议拆分为 50 万行分片并行拉取。"),
    ("TiDB 7.x / 8.x", "分布式库", "Pro(增量) / Enterprise+(CDC)", "4000", "TiCDC 推送至 Kafka 后桥接或 JDBC 抽取", "无符号 `BIGINT UNSIGNED` 自动升宽映射为 `NUMERIC(20,0)` 防溢出。"),
    ("ClickHouse 23+", "分析型数仓", "Pro / Enterprise / Ultimate", "8123 / 9000", "ReplacingMergeTree 推荐配合 Upsert", "单批推荐 **10,000 ～ 50,000 行** 写入以减少小分区 Part 合并压力，禁止逐条高频 INSERT。"),
    ("Apache Doris / StarRocks", "分析型数仓", "Pro / Enterprise / Ultimate", "9030 / 8030", "Stream Load HTTP 导入通道", "写入端优先走 FE/BE Stream Load；Unique Key 模型天然适配 CDC 删除事件同步。"),
    ("Snowflake", "云数仓", "Enterprise / Ultimate", "443 (HTTPS)", "Snowpipe / Key-Pair JWT 认证", "支持通过 S3/OSS 中转微批大文件加载，适合海外 `ap-sg-1` 与 `eu-de-1` 节点。"),
    ("Apache Kafka 2.8+", "消息中间件", "Pro / Enterprise / Ultimate", "9092 / 9093", "SASL_SSL / SCRAM-SHA-256", "单条处理过慢易引发 Rebalance 超时（`40502`），建议调小 `max.poll.records` 至 200 以内。"),
    ("RocketMQ 5.x", "消息中间件", "Pro / Enterprise / Ultimate", "9876 / 8081", "AccessKey/SecretKey + Topic 订阅组", "支持顺序消息与定时延迟消息投递，兼容阿里云微消息队列商业版。"),
    ("RabbitMQ 3.12+", "消息中间件", "Pro / Enterprise / Ultimate", "5671 (AMQPS)", "VHost + Quorum Queue 确认机制", "建议开启手动 ACK，工作流下游成功落库后再提交 Ack 防止丢消息。"),
    ("飞书开放平台 (Feishu)", "办公协同 SaaS", "Starter(通知) / Pro+(双向)", "443", "AppID + AppSecret + Event Encrypt Key", "支持多维表格双向同步、审批实例回调及互动消息卡片按钮回传。"),
    ("钉钉开放平台 (DingTalk)", "办公协同 SaaS", "Starter(通知) / Pro+(双向)", "443", "Stream 模式或 HTTPS 回调", "支持 OA 审批单拉取、部门通讯录 SCIM 对接及群机器人告警通知。"),
    ("企业微信 (WeCom)", "办公协同 SaaS", "Starter(通知) / Pro+(双向)", "443", "CorpID + AgentSecret + 可信出口 IP", "需将云枢对应地域公网 NAT 出口 IP 配置至企微应用白名单，否则无法获取 `access_token`。"),
    ("Salesforce CRM", "企业级 CRM", "Enterprise / Ultimate", "443", "OAuth 2.0 + Bulk API 2.0", "大批量同步百万级 Lead/Opportunity 建议启用 Bulk API 2.0，节省 API 调用次数配额。"),
    ("金蝶云星空 (Kingdee)", "企业级 ERP", "Enterprise / Ultimate", "443", "WebAPI 账套认证 (DBId + AppKey)", "支持销售订单、出库单、采购入库单及凭证自动生成；注意金蝶单接口分页上限 2,000 行。"),
    ("用友 BIP / YonSuite", "企业级 ERP", "Enterprise / Ultimate", "443", "OpenAPI OAuth2 + 数字签名", "需注意部分档案接口存在每分钟 120 次限流，建议配合 FlowEngine 节流器排队发送。"),
    ("SAP S/4HANA", "企业级 ERP", "Enterprise(OData) / Ultimate(RFC)", "443 / 3300", "OData v2/v4 或 JCo SAP RFC 驱动", "**`Pro` 不支持此连接器**；`Enterprise` 仅限 OData HTTP 同步，原生 RFC BAPI 必须使用 `Ultimate`（`40302`）。"),
    ("阿里云 OSS / AWS S3", "云对象存储", "Starter(≤100MB) / Pro+(≤5GB)", "443", "RAM/IAM Role 或 AK/SK 最小权限桶授权", "支持事件通知触发工作流，完美替代平台不支持的 FTP/SFTP 轮询触发需求。"),
    ("Shopify / Amazon SP-API", "跨境电商", "Pro / Enterprise / Ultimate", "443", "OAuth + AWS IAM Role + RateLimiter", "建议跨境客户部署在新加坡 `ap-sg-1` 或法兰克福 `eu-de-1` 节点，降低延迟并符合 GDPR。"),
]


def _build_i01_connectors() -> str:
    rows = [
        "| 数据源名称 | 类别 | 版本准入权限 | 默认端口 | 核心认证/同步前置条件 | 工程调优与避坑备注 |",
        "|---|---|---|---|---|---|",
    ]
    for name, cat, tier, port, req, note in _CONNECTORS:
        rows.append(f"| **{name}** | {cat} | {tier} | `{port}` | {req} | {note} |")

    details = []
    for idx, (name, cat, tier, port, req, note) in enumerate(_CONNECTORS, start=1):
        details.append(
            f"### {idx}. {name} 连接器配置详情（{cat}）\n"
            f"- **版本准入要求**：{tier}。若低版本组织尝试新建或降级未清理该连接器，将分别触发 `20105` 或 `20107` 阻断。\n"
            f"- **默认通信端口与认证**：端口 `{port}`；前置要求：{req}。\n"
            f"- **生产调优与防坑提示**：{note}\n"
        )

    return (
        """# 云枢智联 22 类核心官方数据源连接器配置参数与避坑百科

> 文档编号：CN-CONN-REF-I01
> 适用范围：Connector Hub（同步参考《连接器手册》`A04` 与《数据类型映射》`H01`）

## 1. 官方连接器准入与参数总览表

"""
        + "\n".join(rows)
        + "\n\n## 2. 各连接器详尽配置指南与典型报错防范\n\n"
        + "\n".join(details)
    )


_RCAS_2026: list[tuple[str, str, str, str, str, str]] = [
    ("RCA-2026-0119", "2026-01-19", "cn-hz-1 (杭州)", "P1 局部延迟（19 分钟）",
     "某大型客户一次性导入 1.8 亿行历史明细且未设置带宽限速，短时打满单可用区 Redis 队列带宽导致部分 Webhook 派发延迟 3 分钟。",
     "未跌破 Pro 99.9%（43.2 分钟）阈值。后续在 v4.1 强制推行单连接器任务带宽硬限速（Pro 15MB/s、Enterprise 80MB/s）。"),
    ("RCA-2026-0304", "2026-03-04", "cn-sz-1 (深圳)", "P0 部分工作流失败（28 分钟）",
     "底层基础云厂商可用区 B 光纤割接抖动叠加连接池健康检查未及时剔除半开连接，导致深圳区持续 28 分钟部分工作流返回 `504`。",
     "可用性 = `99.935%`：未低于 Pro 99.9% 标准，但低于 Enterprise 99.95%（21.6 分钟容忍上限），故向深圳区受影响 `Enterprise` 客户发放 **10% 当月月费代金券**（有效期 180 天）。"),
    ("RCA-2026-0518", "2026-05-18", "cn-bj-1 (北京)", "P1 AI 知识库入库积压（46 分钟）",
     "上游某大模型 Embedding 供应商突发 HTTP 503 且当时未自动切换至备用路由，致使文档索引队列在 CHUNKING -> EMBEDDING 阶段积压 46 分钟（已有文档查询完全正常，仅新传文档延迟）。",
     "由于在线查询链路 100% 正常，不计入核心不可用时长；但 SRE 团队向受影响客户发送致歉信并于 v4.5 增加了多向量模型候选自动降级与出站告警。"),
    ("RCA-2026-0722", "2026-07-22", "ap-sg-1 (新加坡)", "P1 计费账单展示偏差（已自动修复）",
     "海外节点早期的账单预览界面错误将基础席位费也临时预览叠加了 15% 系数（实际扣费前已发现拦截）。",
     "未造成任何客户多扣款。直接推动研发与财务于 2026-08-15 正式发布具有法律效力的《海外节点计费口径补充修正》（`E07`），彻底白纸黑字豁免基础订阅费与席位费。"),
    ("RCA-2026-0911", "2026-09-11", "eu-de-1 (法兰克福)", "P0 网关接入握手异常（14 分钟）",
     "法兰克福 Edge Gateway TLS 中间证书自动续期脚本因时区字符串解析 Bug 延迟了 14 分钟生效，期间部分网关重连触发暂时掉线告警（断网本地 SSD 缓存完整兜底，业务数据零丢失）。",
     "可用性 `99.968%` 低于 Ultimate 99.99%（4.3 分钟），依 SLA 为受影响的 4 家欧洲 `Ultimate` 客户自动兑付 **10% 月费代金券**。"),
    ("RCA-2026-1003", "2026-10-03", "全网多区", "P2 429 误重试风暴",
     "国庆期间一家电商企业误将 AI 每日熔断线设得过低，触发旧版错误码 `42903` 后，其 `v2.x` SDK 误以为可重试引发每秒数千次空转重试。",
     "促成 2026-10-08 重大改进（`E08`）：彻底拆分出独立不可重试错误码 **`42909`**（`AI_TOKEN_DAILY_CIRCUIT_BREAKER`），并同步把 Enterprise 突发限流永久扩至 2.0x。"),
    ("RCA-2026-1111", "2026-11-11", "cn-hz-1 & cn-sz-1", "双十一零点洪峰平稳度过（0 分钟故障）",
     "双十一期间平台执行 `E03` 临时翻倍限流与 Pro P1 30 分钟快速响应，全网工作流峰值突破 42,000 QPS、同步行 28 亿行，全程无任何 P0/P1 宕机事故。",
     "已按预定计划于 2026-11-16 零时发布 `E04` 正式平稳收回双十一临时配额，同时保留了 10 月永久升级的 Enterprise 2.0x 突发能力。"),
]


def _build_i02_rcas() -> str:
    parts = [
        """# 2026 年度（Q1 ～ Q4）全平台典型故障事件与 RCA 复盘汇编

> 文档编号：CN-SRE-RCA-I02
> 编制单位：云枢可靠性工程团队（SRE）
> 说明：本文档收录 2026 年真实发生的重要线上事故、可用性计算实例与 SLA 赔付判例，帮助客户与技术支持准确核对历史事件与赔付口径。

## 1. 2026 年度代表性 RCA 事件总览表

| 复盘编号 | 发生日期 | 影响地域 | 定级与影响时长 | 直接技术根因 | SLA 赔付结果与架构改造 |
|---|---|---|---|---|---|"""
    ]
    for rca_id, dt, reg, sev, cause, action in _RCAS_2026:
        parts.append(f"| `{rca_id}` | {dt} | {reg} | {sev} | {cause} | {action} |")
    parts.append("\n## 2. 逐起事件详细时间线与改进闭环（CAPA）\n")
    for rca_id, dt, reg, sev, cause, action in _RCAS_2026:
        parts.append(
            f"### {rca_id}（{dt} · {reg} · {sev}）\n"
            f"- **根因分析（Root Cause）**：{cause}\n"
            f"- **SLA 处置与长期整改（CAPA）**：{action}\n"
        )
    return "\n".join(parts)


_CASE_STUDIES: list[tuple[str, str, str, str]] = [
    ("案例一：某新能源动力电池制造企业（华东）", "Enterprise 年框（档位二 85 折）+ 8 台 NB-200Pro",
     "该企业 4 个涂布/叠片车间均处于完全物理断网隔离内网，需采集 6,000+ 西门子 S7 PLC 点位入库 Doris 质检数仓，曾担忧网关反向误控产线。",
     "部署 8 台 `NB-200Pro` 宽温无风扇网关（-10°C～55°C），底层固件物理禁写（`50103`）一次通过工厂 OT 安全审计；在 2026-10 修正后 8 台设备全部自动获享 24 个月整机延保与 30 天 DOA 保障，并配齐备件电源适配应对 6 个月配件期限制。"),
    ("案例二：某跨境快时尚独立站卖家（新加坡 ap-sg-1 + 杭州总部）", "Enterprise（ap-sg-1）+ Pro（cn-hz-1）",
     "业务涵盖东南亚 Shopee/Lazada 与欧洲独立站，需遵守欧盟 GDPR 隐私规定，同时把脱敏汇总订单写入国内金蝶云星空 ERP。",
     "欧洲与东南亚分别部署独立节点，依据 2026-08 修正案（`E07`）基础席位费节省了原以为的 15% 加价；利用 `chunkArray(500)` + `Idempotency-Key` 完美消除黑五秒杀重复记账，并趁 2026-10 突发限流扩容至 1,000 QPS 抗住秒杀峰值。"),
    ("案例三：某城商行信用卡中心智能运维与合规审计项目", "Ultimate 旗舰专有版（纯内网 K8s 离线部署）",
     "监管严禁行内客户数据与流水离开行内金融机房，要求国密加密、职责分离（SoD）、5 年审计留存以及使用行内微调 Qwen 本地大模型。",
     "通过 3 节点计算（8C/32G）+ 2 节点主备库部署 `Ultimate` 离线版，使用 `.lic` 指纹授权（非易丢加密狗），开启 `SM4_GCM` 与行内 KMS BYOK；将行内私有化 vLLM 集群直接接入 AI 路由（绕过共享 SaaS 禁止本地权重限制），审计日志 WORM 存满 1,825 天并实时对接行内 Splunk SIEM。"),
    ("案例四：某连锁餐饮企业门店 POS 实时汇总与对账升级", "Pro 升级至 Enterprise（模式 A 补差价）",
     "初期购买 `Pro` 年付（¥20,196）并购入 20 台旧款 `NB-100` 放置门店。半年后门店翻倍至 180 家，`Pro` 的 100 QPS 频繁触发 `42903` 且 `NB-100` 停售。",
     "在年付剩余 180 天时按模式 A 补差价平滑升配至 `Enterprise`（获得 500 QPS 稳态 / 1,000 QPS 突发及实时 CDC），同时利用 `E10` 以旧换新政策将老旧门店逐步替换为 `NB-200Pro`，每台直接抵扣 ¥600 且无需退回旧机。"),
    ("案例五：某高校计算机学院《企业数据集成》课程实验", "CloudNexus-Education 教学实训版",
     "学院需为 95 名本科生开设一学期的数据管道与知识库 RAG 课程，若按商用版人均席位采购预算严重超标。",
     "采购 1 套 `CloudNexus-Education` 班级学期授权（仅 ¥2,800 / 学期，含 1 名教师 + 100 名学生独立沙盒），学生可练手 Webhook 与基础工作流；课程结束后 15 天只读导出期完成成绩评定并自动归档清空，严格避免混入校外商业项目（规避 `20116`）。"),
]


def _build_i03_cases() -> str:
    parts = [
        """# 2026 年度典型行业客户实施交付与架构避坑案例集

> 文档编号：CN-SOL-CASES-I03
> 适用读者：售前方案架构师、企业技术决策者、交付实施顾问
"""
    ]
    for title, stack, pain, sol in _CASE_STUDIES:
        parts.append(
            f"## {title}\n\n"
            f"- **采用方案配置**：{stack}\n"
            f"- **核心业务痛点**：{pain}\n"
            f"- **落地架构与规则应用**：{sol}\n"
        )
    return "\n".join(parts)


_ANTIPATTERNS: list[tuple[str, str, str]] = [
    ("在 `ForEach` 循环内逐条调用外部 HTTP/DB 写入接口（N+1 请求灾难）", "极易瞬间打爆 100/500 QPS 限流引发 `42903`，且每 50 次循环额外扣 1 次工作流额度。", "先用 `chunkArray(items, 500)` 分批，再配合批量端点 `/v3/records/batch` 一次写 500 条。"),
    ("在 `Pro` 128MB 代码沙箱内直接 `import pandas` 解析几十兆 CSV", "极易触发 `30402` (`SANDBOX_OOM_KILLED`) 被内核强杀。", "改用 Python 标准库 `csv.DictReader` 流式读取，或升级至 512MB 内存的 `Enterprise`。"),
    ("使用 `GET` 查询或异步触发后写死循环 `while True` 每 100ms 轮询状态", "无谓烧光租户 QPS 令牌桶，导致核心业务被误限流。", "使用异步事件 Webhook 回调通知 `workflow.execution.completed`，并在 5 秒内 ACK。"),
    ("在 Webhook 接收端用 `json.loads()` 后再 `json.dumps()` 做 HMAC 验签", "字段排序或空格变化导致签名校验 100% 失败。", "必须读取 HTTP 原始字节流（Raw Body bytes）直接计算 HMAC-SHA256。"),
    ("将未做 `Idempotency-Key` 保护的写财务订单接口开启 5 次自动重试", "下游超时其实已落库，重试导致财务重复入账。", "凡涉及资金、扣库存、建单接口，必须在 Header 传入基于业务单号的 `Idempotency-Key`（24h 有效）。"),
    ("用 `Pro` 版本账号在生产流程里直接配置 `SAP` 或 `Oracle` 写入", "平台功能隔离直接拦截（`20105` / `40301`）。", "Oracle 写入与 SAP RFC 必须上 `Ultimate`；SAP OData 至少需 `Enterprise`。"),
    ("把 10 万条历史流水未脱敏直接塞进 `NexusAI` 知识库", "可能把明文手机号/身份证/API Secret 检索回显给普通员工。", "前置开启 `DROP_FIELD`（屏蔽密钥）与 `MASK_MIDDLE` / `SHA256_SALT` 脱敏策略。"),
    ("遇到 `42909` 错误码仍然沿用 `v2.x` SDK 默认指数重试", "日预算硬熔断在当天内不会自动解除，重试 100 次均失败且浪费客户端线程。", "升级 `v3.x` 官方 SDK（原生识别 `retryable: false`），并让管理员调高日预算或换 BYOK。"),
    ("购买弹性资源包时忘了勾选「延迟激活」，想用不到就退钱", "2026 Q3 修订后已激活资源包严格 100% 不可退款（`20109`）。", "暂不确定何时启用时，下单务必勾选「延迟激活（最长可延后 90 天启用）」。"),
    ("跨地区（如杭州组织与新加坡组织）互相买错资源包以为后台能手动调账", "不同 `tenantId` 与国内外节点资源包底层隔离，严禁划转（`20108`/`20113`）。", "购买前在右上角核对当前切换的工作空间所属组织及地域标签（`cn-hz-1` vs `ap-sg-1`）。"),
]


def _build_i04_antipatterns() -> str:
    parts = [
        """# FlowEngine 工作流与平台集成十大反模式及性能诊断指南

> 文档编号：CN-FLOW-ANTI-I04
> 适用对象：自动化流程开发者与技术架构师
"""
    ]
    for idx, (anti, impact, fix) in enumerate(_ANTIPATTERNS, start=1):
        parts.append(
            f"## 反模式 {idx:02d}：{anti}\n\n"
            f"- **典型线上后果**：{impact}\n"
            f"- **官方推荐根治方案**：{fix}\n"
        )
    return "\n".join(parts)


def _build_i07_webhook_payloads() -> str:
    events = [
        ("workflow.execution.started", '{"executionId":"exec_9912","workflowId":"wf_erp_01","triggerType":"WEBHOOK","startedAt":"2026-12-10T08:00:01Z"}'),
        ("workflow.execution.completed", '{"executionId":"exec_9912","workflowId":"wf_erp_01","durationMs":1420,"billableRuns":1,"status":"SUCCEEDED"}'),
        ("workflow.execution.failed", '{"executionId":"exec_9913","workflowId":"wf_erp_01","failedNodeId":"n_http_3","errorCode":"504","retryCount":5}'),
        ("workflow.approval.pending", '{"executionId":"exec_9914","approvalNodeId":"n_mgr_sign","approverIds":["usr_101"],"expiresAt":"2027-01-09T08:00:00Z"}'),
        ("workflow.approval.decided", '{"executionId":"exec_9914","decision":"APPROVED","operatorId":"usr_101","comment":"预算合规放行"}'),
        ("connector.sync.succeeded", '{"taskId":"sync_pg_ck_01","rowsWritten":482910,"rowsFilteredOut":12030,"durationSec":38,"billableRows":482910}'),
        ("connector.sync.paused_schema", '{"taskId":"sync_pg_ck_01","strategy":"STRICT_FAIL","addedColumns":["vip_tier"],"errorCode":"40201"}'),
        ("connector.cdc.lag_high", '{"taskId":"cdc_mysql_02","lagSeconds":74,"thresholdSeconds":60,"lsn":"0/8A9120F0"}'),
        ("kb.document.indexed", '{"kbId":"kb_204","docId":"doc_981","fileName":"E01-修订公告.pdf","chunkCount":16,"charCount":6420}'),
        ("kb.document.failed", '{"kbId":"kb_204","docId":"doc_982","fileName":"scan_contract.pdf","errorCode":"40602","reason":"No vision OCR configured"}'),
        ("gateway.status.offline", '{"gatewaySn":"NB200P-2026-8812","model":"NB-200Pro","lastHeartbeatAt":"2026-12-10T07:58:00Z","errorCode":"50101"}'),
        ("gateway.status.online", '{"gatewaySn":"NB200P-2026-8812","model":"NB-200Pro","cachedMbPendingUpload":1240,"reconnectedAt":"2026-12-10T08:15:12Z"}'),
        ("gateway.ota.rolled_back", '{"gatewaySn":"NB200P-2026-8812","targetVersion":"3.8.0","rolledBackTo":"3.7.2","reason":"mTLS healthcheck timeout 180s"}'),
        ("billing.quota.warning_80", '{"metric":"AI_TOKENS","used":12000000,"includedLimit":15000000,"percentUsed":80.0}'),
        ("billing.quota.exhausted", '{"metric":"WORKFLOW_RUNS","limit":100000,"overageMode":"PAY_AS_YOU_GO"}'),
        ("billing.grace_period.entered", '{"edition":"Pro","graceDays":7,"graceEndsAt":"2026-12-17T23:59:59Z","coldArchiveAt":"2026-12-18T00:00:00Z"}'),
        ("security.key.rotated", '{"keyPrefix":"cn_live_8a91","rotatedBy":"usr_sec_01","oldKeyExpiresAt":"2026-12-11T08:00:00Z"}'),
        ("security.sso.scim_deprovisioned", '{"userId":"usr_emp_442","email":"li.ming@corp.example","revokedSessions":3,"revokedPats":1}'),
    ]
    parts = [
        """# 开放平台 Webhook 18 种标准事件完整 JSON 载荷参考手册

> 文档编号：CN-API-WH-PAYLOAD-I07
> 说明：配合《Webhook 事件订阅与重试退避机制》（`C04`）使用，展示 18 类官方事件的真实出站 `data` 载荷结构。
"""
    ]
    for idx, (evt, data_json) in enumerate(events, start=1):
        parts.append(
            f"## {idx:02d}. 事件 `{evt}`\n\n"
            f"```json\n"
            f"{{\n"
            f'  "eventId": "evt_20261210_{idx:04d}",\n'
            f'  "eventType": "{evt}",\n'
            f'  "tenantId": "org_982173",\n'
            f'  "occurredAt": "2026-12-10T08:00:05Z",\n'
            f'  "data": {data_json}\n'
            f"}}\n"
            f"```\n"
        )
    return "\n".join(parts)


DOCUMENTS_I: list[dict] = [
    {"filename": "I01-连接器22类核心数据源配置参数与避坑百科.md", "kind": "md", "content": _build_i01_connectors()},
    {"filename": "I02-2026年度全平台典型故障事件与RCA复盘汇编.md", "kind": "md", "content": _build_i02_rcas()},
    {"filename": "I03-2026年度典型行业客户实施交付与架构案例集.md", "kind": "md", "content": _build_i03_cases()},
    {"filename": "I04-工作流十大反模式与性能诊断指南.md", "kind": "md", "content": _build_i04_antipatterns()},
    {
        "filename": "I05-企业采购法务常见红线问题Q&A及补充协议范本.pdf",
        "kind": "pdf",
        "doc_code": "CN-LEG-REDLINE-I05",
        "title": "企业采购法务常见红线问题 Q&A 与 MSA 补充协议范本",
        "content": """# 企业采购法务常见红线问题 Q&A 与 MSA 补充协议范本

> 文档编号：CN-LEG-REDLINE-I05
> 编制单位：云枢智联法务合规部
> 适用范围：年框档位二及以上（ACV ≥ ¥300,000）客户非标合同 Redline 谈判指引

## 1. 常见企业法务 Redline 谈判底线对照表

| 谈判条款焦点 | 客户法务常见修改诉求 | 云枢法务标准回应与底线尺度 |
|---|---|---|
| **赔偿责任总额上限（Liability Cap）** | 要求“无限连带赔偿”或“合同额的 5 倍” | **拒绝无限责任**。标准 MSA 为过去 12 个月已付软件费（100%）；年框 ≥ ¥80 万的大客户可放宽至 **200%（两年已付软件费）**，仅针对知识产权侵权或故意泄露机密可设单独增强上限 |
| **账期（Payment Terms）** | 要求验收后 Net-60 或 Net-90 | 标准仅支持预付；档位二支持 Net-30、档位三支持 Net-45；**最长商业账期红线为 Net-45**，不接受以最终客户回款作为背靠背付款前提 |
| **争议解决与仲裁地** | 要求改为客户所在地法院诉讼 | 标准 MSA 约定**杭州仲裁委员会仲裁**；对于年框 ≥ ¥200 万的央国企或金融机构，可协商改为**北京/上海仲裁委员会或被告所在地有管辖权人民法院** |
| **源码托管（Source Code Escrow）** | 担忧供应商破产导致私有化软件无法维护 | 年框 ≥ **¥2,000,000（档位四）** 的 `Ultimate` 客户可签署三方代码托管补充协议（托管费由客户承担，仅在破产清算触发释放条件时解封） |
| **第三方安全渗透测试权** | 要求随时用扫描器对公有云 SaaS 压测 | **严禁未经授权对多租户公有云集群发起黑盒扫洞或压测**；客户可免费索取年度第三方 SOC2 Type II 与权威渗透测试摘要报告，私有化部署可在客户内网自行扫洞 |

---PAGEBREAK---

## 2. 标准 MSA 补充条款范本（大客户特批版）

### 补充条款 A：老客户历史锁价与多年框延续约定
“鉴于甲方签署本两年期不可撤销框架订购单，乙方承诺在 `2026-07-01` 至 `2028-06-30` 合约期内，即使乙方官网上调标准目录价或按量超额单价，甲方仍锁定按本订购单附件一列明之优惠单价结算，不受周期中途单方涨价公告影响。”

### 补充条款 B：主动注销与数据销毁合规保证
“协议终止或甲方发起加急注销流程后，乙方应在 72 小时内依据 NIST SP 800-88 Rev.1 标准完成全部业务库、向量索引与快照分片之密码学及物理覆盖擦除，并依甲方书面要求向甲方出具加盖乙方公章之《数据销毁证明》（Ultimate 版本免费出证，Pro/Enterprise 版本按 ¥500/份计收工本费）。”
""",
    },
    {
        "filename": "I06-NexusBox硬件网关固件升级ReleaseNotes-v1.0至v3.8.txt",
        "kind": "txt",
        "content": """NexusBox 边缘硬件网关固件升级历史日志（v1.0 ～ v3.8）
文档编号：CN-HW-FW-I06
适用硬件：NB-100 / NB-200Pro / NB-500Rack

========================================================================
[v3.8.0] 2026-11-20（当前推荐生产稳定固件）
========================================================================
- 适用机型：NB-200Pro、NB-500Rack（NB-100 仅同步安全补丁子分支 v3.6.x）
- 新增：增强型 NTP 校时漂移预告警，当本地时钟偏差超过 120 秒即提前向云端报警（避免触达 300 秒硬红线引发 50307）。
- 修复：修复双电源冗余切换瞬间串口（115200 8N1）偶发输出多余换行符的问题。
- 安全：更新 OpenSSL 至 3.2.3，修补高危 TLS 握手内存漏洞。

========================================================================
[v3.6.2] 2026-09-25（NB-100 停售前最后全功能基线，后续仅安全补丁至 2028-09-30）
========================================================================
- 新增：配合云端 E10 以旧换新流程，支持控制台一键生成旧机校验凭证并在新机绑定 30 天后静默注销旧机证书。
- 优化：降低 NB-100 4GB 内存机型在 15 路满载采集时的内存占用约 18%。

========================================================================
[v3.4.0] 2026-07-10（A/B 分区防砖 Watchdog 2.0）
========================================================================
- 优化：将 OTA 重启后健康回执等待时间严格标定为 180 秒，超时未连回云端立即自动切回稳定旧分区。
- 新增：本地管理 API 端口 19443 全面启用 mTLS 强制校验（激活绑定云端后立即禁用出厂 8 位随机 PIN 码）。

========================================================================
[v3.0.0] 2026-03-18（只读安全固件强化版）
========================================================================
- 安全红线：在 Linux 内核 eBPF 与协议栈层彻底裁剪移除 Modbus FC05/06/15/16 及 OPC UA Write 指令（触发写入统一拦截返回 50103）。
- 性能：NB-500Rack 万兆口并发采集能力提升至 300 路 / 120,000 行/秒。
""",
    },
    {"filename": "I07-开放平台Webhook-18种事件完整JSON载荷示例集.md", "kind": "md", "content": _build_i07_webhook_payloads()},
]
