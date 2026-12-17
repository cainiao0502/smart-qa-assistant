"""Group J：底层架构、2026月度运维汇总、BYOK路由、财务对账CSV与术语百科（J01 - J08）。"""

from __future__ import annotations

_MONTHLY_2026 = [
    ("2026-01", "99.97%", "13 分钟（华东 1 月 19 日短暂队列拥堵）", "未触发 Pro/Enterprise SLA 赔付；触发流控带宽规范立项。"),
    ("2026-02", "99.99%", "0 分钟", "春节期间全区高可用稳态运行。"),
    ("2026-03", "99.935%", "28 分钟（3 月 4 日深圳可用区 B 割接抖动）", "未低于 Pro 99.9%；低于 Enterprise 99.95%，向深圳 Enterprise 客户发放 10% 代金券。"),
    ("2026-04", "99.99%", "0 分钟", "上线 MicroVM 代码沙箱节点，无计划外中断。"),
    ("2026-05", "99.99%", "0 分钟（仅北京 AI 入库异步队列延迟 46 分钟）", "在线查询与工作流执行 100% 正常，未计入 Downtime。"),
    ("2026-06", "99.98%", "8 分钟（华北节点安全补丁热切换超时）", "全版本可用性达标，完成 Q3 计费修订上线前压测。"),
    ("2026-07", "99.99%", "0 分钟（7 月 22 日新加坡账单预览 UI 显示异常即时拦截）", "零资损、零中断；随后发布 E07 正式澄清海外计费口径。"),
    ("2026-08", "99.99%", "0 分钟", "海外双节点（ap-sg-1 / eu-de-1）全面推行 E07 新账单结构。"),
    ("2026-09", "99.968%", "14 分钟（9 月 11 日法兰克福边缘证书续期延迟）", "低于 Ultimate 99.99%，向 4 家欧洲 Ultimate 客户自动兑付 10% 月费代金券。"),
    ("2026-10", "99.98%", "7 分钟（十月上线 42909 错误码灰度滚动窗口）", "如期发布 E02 硬件延保与 E08 突发限流 2.0x 永久升级。"),
    ("2026-11", "99.99%", "0 分钟（双十一大促峰值 42,000 QPS 零宕机）", "11/16 按时发布 E04 恢复常规标准，平稳收官。"),
    ("2026-12（截至15日）", "99.99%", "0 分钟", "发布 v4.12 稳定主线与年终安全审计升级。"),
]


def _build_j02_2026_ops() -> str:
    rows = [
        "| 月份 | 全网核心可用性 | 计划外不可用时长及事件 | SLA 赔付实况与备注 |",
        "|---|---|---|---|",
    ]
    details = []
    for m, av, down, rem in _MONTHLY_2026:
        rows.append(f"| {m} | **{av}** | {down} | {rem} |")
        details.append(f"### {m} 运维统计详情\n- **可用性实绩**：{av}\n- **事件概要**：{down}\n- **赔付核定**：{rem}\n")
    return (
        """# 2026 年度（1 月 ～ 12 月）全平台月度可用性与运维实绩汇总

> 文档编号：CN-OPS-2026-YEARLY
> 对比提示：本文档为 **2026 年度最新实绩**，请勿与《2025 年度服务可用性与月度运维月报汇编》（`G05`）中的 2025 年数据混淆！

## 1. 2026 全年月度可用性汇总表

"""
        + "\n".join(rows)
        + "\n\n## 2. 分月运维核定细节\n\n"
        + "\n".join(details)
    )


_GLOSSARY_ENTRIES: list[tuple[str, str, str]] = [
    ("ACV (Annual Contract Value)", "年度合同额", "企业客户签署年框框架协议时承诺的全年软件订阅与资源包净采购金额（不含买断制硬件和人天交付）。"),
    ("BYOK (Bring Your Own Key)", "自备密钥 / 自带主密钥", "包含两重含义：① AI 模型自备 API Key 路由（`Pro`+ 支持，免扣平台 AI Token）；② 安全加密自持 KMS 主密钥（`Ultimate` 支持，防平台方窥探）。"),
    ("CDC (Change Data Capture)", "实时变更数据捕获", "基于 MySQL binlog (`ROW/FULL`) 或 PostgreSQL `wal_level=logical` 的毫秒级增量同步，仅 `Enterprise` 及以上版本开放。"),
    ("CN-CTS", "云枢统一中间类型系统", "CloudNexus Canonical Type System，用于保证 MySQL/PG/Oracle/DM8/ClickHouse 跨库同步时金额、时间与超大整数精度无损。"),
    ("CoD (Certificate of Destruction)", "数据销毁证明", "组织完全注销或加急擦除后，按 NIST SP 800-88 出具的盖章 PDF 证明；`Ultimate` 免费，`Pro`/`Enterprise` ¥500/份。"),
    ("DLQ (Dead Letter Queue)", "死信队列", "工作流节点耗尽 5 次重试后进入的异常失败队列；`Pro` 留存 30 天支持单条重放，`Enterprise` 留存 180 天支持批量重放。"),
    ("DOA (Dead on Arrival)", "开箱即损", "硬件设备签收后发现的非人为出厂故障；`Pro` 单购及 `NB-100` 为 15 个自然日，`Enterprise`/`Ultimate` 自 2026-10-01 修正后为 **30 个自然日**。"),
    ("DPA (Data Processing Addendum)", "数据处理附录", "面向欧洲节点（`eu-de-1`）客户提供的 GDPR 合规法律文件，含标准合同条款 SCC。"),
    ("EOS / EOL", "停售 / 停止服务支持", "End of Sale / End of Life；例如 `NB-100` 已于 `2026-09-30` EOS，服务支持终止日 EOL 为 `2028-09-30`。"),
    ("FRT (First Response Time)", "首次响应时间", "客户提交工单至工程师首次接单并给出实质排查响应的时间窗口；注意 `Pro` P1 常规为 2 小时，仅双十一期间临时缩短为 30 分钟（已收回）。"),
    ("Grandfathering", "老客户历史锁价机制", "指在 `2026-07-01` 前签约且未到期/未升配降级的付费组织继续保留 AI Token ¥0.08/千次等旧计费标准的过渡政策（`E06`）。"),
    ("HMAC-SHA256", "基于哈希的消息认证码", "OpenAPI v3 与 Webhook 强制采用的防篡改签名算法，结合 `X-CN-Timestamp` 与 `X-CN-Nonce` 在 300 秒内防重放。"),
    ("Idempotency-Key", "幂等性请求键", "写入接口防重复提交的 HTTP Header，服务端 Redis 保留 **24 小时** 结果缓存，同 Key 异 Body 会触发 `60101` 冲突。"),
    ("Lookback Window", "水位线安全回溯窗口", "增量表同步中为防止长事务晚提交漏数而默认向前多回溯 **5 秒** 的保护窗口，配合 Upsert 去重确保零漏数。"),
    ("mTLS (Mutual TLS)", "双向 TLS 证书认证", "NexusBox 边缘网关回连云端及本地管理端口 `19443` 启用的双向客户端证书校验机制。"),
    ("NIST SP 800-88", "美国国家标准与技术研究院介质清理指南", "云枢智联执行数据彻底销毁（加密擦除 + 物理覆盖）所遵循的国际权威安全标准。"),
    ("OOM (Out of Memory)", "内存溢出强杀", "代码沙箱执行超限错误（`30402`）；`Pro` 上限 128 MB，`Enterprise` 上限 512 MB，`Ultimate` 上限 2,048 MB。"),
    ("PAT (Personal Access Token)", "个人访问令牌", "绑定个人员工账号的 API 凭证，最长有效期 **365 天**，员工通过 SCIM 离职停用时会自动被即时吊销。"),
    ("RCA (Root Cause Analysis)", "根因分析报告", "重大 P0/P1 故障恢复后 5 个工作日内向客户发布的正式复盘报告，包含时间线、根因与 CAPA 改进措施。"),
    ("RMA (Return Merchandise Authorization)", "退换货与维修授权", "硬件寄修与备件先行的标准工单审批编号，包裹内必须附带 RMA 编号单据供仓库质检核对。"),
    ("SCIM 2.0", "跨域身份管理系统协议", "用于企业 IdP（如飞书/Okta/Azure AD）向云枢实时推送员工入转调离状态，60 秒内完成停用账号与吊销令牌。"),
    ("SIEM", "安全信息与事件管理", "如 Splunk、阿里云 SLS、QRadar 等日志安全中心，`Enterprise` 与 `Ultimate` 支持实时审计流外发。"),
    ("SLA (Service Level Agreement)", "服务等级协议", "约定月度可用性目标（Pro 99.9% / Enterprise 99.95% / Ultimate 99.99%）及未达标按 10%/25%/50% 代金券赔付规则。"),
    ("SoD (Separation of Duties)", "职责分离原则", "金融合规模式下强制禁止同一账号同时兼任 `ORG_OWNER` 与 `SEC_ADMIN`，防止既做业务又管审计日志。"),
    ("SSRF", "服务端请求伪造", "系统在 Webhook 与代码沙箱中严格封堵对私网段（10.x/172.16.x/192.168.x）、回环与 `169.254.169.254` 元数据的访问（`60203`/`30404`）。"),
    ("TAM (Technical Account Manager)", "专属技术客户经理", "仅向 `Ultimate` 旗舰专有版或高档位年框客户提供的一对一技术顾问。"),
    ("WORM (Write Once Read Many)", "一次写入多次读取", "不可篡改安全归档存储模式，`Ultimate` 版本审计日志默认开启并保留 1,825 天（5 年）。"),
]


def _build_j08_glossary() -> str:
    rows = ["| 英文缩写 / 术语 | 中文名称 | 标准定义与平台关键参数 |", "|---|---|---|"]
    for term, cn, desc in _GLOSSARY_ENTRIES:
        rows.append(f"| **{term}** | {cn} | {desc} |")
    return (
        "# 云枢智联（CloudNexus）官方产品术语与缩写百科全书\n\n"
        "> 文档编号：CN-DOC-GLOSS-J08\n"
        "> 说明：汇总平台文档中高频出现的架构、计费、安全、法律与硬件标准术语。\n\n"
        + "\n".join(rows)
    )


DOCUMENTS_J: list[dict] = [
    {
        "filename": "J01-SaaS企业版与私有化版多租户隔离及资源配额底层架构.md",
        "kind": "md",
        "content": """# SaaS 多租户隔离与资源配额底层架构白皮书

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
""",
    },
    {"filename": "J02-2026年Q1至Q4月度运维与可用性实绩汇总表.md", "kind": "md", "content": _build_j02_2026_ops()},
    {
        "filename": "J03-工单常见排查命令与数据库CDC诊断SQL手册.md",
        "kind": "md",
        "content": """# 工单常见排查命令与数据库 CDC 诊断 SQL 手册

> 文档编号：CN-OPS-CDC-J03
> 适用对象：客户 DBA、数据平台运维工程师、云枢二线技术支持

## 1. MySQL 源端 CDC 常见前置检查 SQL（防 `40101`/`40102`）

当开启 MySQL 实时 CDC 同步任务失败时，客户 DBA 可直接登录源库执行以下只读诊断语句核对参数：

```sql
-- 1. 必须返回 ROW 与 FULL，否则会触发错误码 40101
SHOW VARIABLES LIKE 'binlog_format';
SHOW VARIABLES LIKE 'binlog_row_image';

-- 2. 检查 binlog 保留时长（MySQL 8.0 默认 2592000 秒=30天，建议不少于 7 天防 40102）
SHOW VARIABLES LIKE 'binlog_expire_logs_seconds';
SHOW BINARY LOGS;

-- 3. 验证同步专用账号是否具备 REPLICATION SLAVE 与 REPLICATION CLIENT 权限
SHOW GRANTS FOR 'cloudnexus_cdc'@'%';
```

## 2. PostgreSQL 逻辑复制槽位健康检查 SQL（防 `40103`）

```sql
-- 1. 确认 wal_level 必须为 logical
SHOW wal_level;

-- 2. 查看云枢创建的逻辑复制槽活跃状态及 WAL 积压量（重点关注 active 与 lag）
SELECT slot_name, plugin, slot_type, active,
       pg_size_pretty(pg_wal_lsn_diff(pg_current_wal_lsn(), restart_lsn)) AS wal_lag
FROM pg_replication_slots
WHERE slot_name LIKE 'cloudnexus_%';
```

*告警阈值建议*：如果发现某条槽位 `active = false` 且 `wal_lag` 持续增长超过 **10 GB**，说明该 CDC 任务已被客户手动暂停多日但未清理槽位，可能撑满源库磁盘！此时要么尽快恢复任务，要么在确认不再增量续传后由 DBA 执行 `SELECT pg_drop_replication_slot('cloudnexus_xxx');` 释放槽位。

## 3. OpenAPI 签名与时钟偏移快速排查脚本

```bash
# 确认目标 API 域名 TLS 证书有效性与服务端标准 UTC 时间
openssl s_client -connect api.cloudnexus.example.cn:443 -servername api.cloudnexus.example.cn </dev/null 2>/dev/null | openssl x509 -noout -dates

# 校验出口公网 IP（排查 10010 白名单拦截时核对用）
curl -s https://ifconfig.me
```
""",
    },
    {
        "filename": "J04-客户成功部季度QBR巡检报告标准模板与指标解读.md",
        "kind": "md",
        "content": """# 客户成功部季度巡检报告（QBR）指标体系与优化建议指南

> 文档编号：CN-CS-QBR-J04
> 适用范围：年框档位二（ACV ≥ ¥30 万）及以上客户季度架构健康巡检

## 1. QBR 季度巡检五大核心健康度指标

1. **资源包利用率（Pack Utilization Rate）**：衡量已购 12 个月资源包消耗进度与到期前清零风险。若 Q3 结束时年度资源包消耗低于 50%，CSM 将预警客户调整工作流接入范围或改用「延迟激活」策略，避免到期作废浪费。
2. **按量超额成本占比（Overage Cost Ratio）**：若某组织连续两个月按量超额费用高于套餐基础订阅费的 **40%**，系统会自动生成升配或加购资源包 ROI 测算建议（例如买 5,000 万 AI 包比 0.12 按量单价直接省 25%）。
3. **死信队列积压与未处理率（DLQ Backlog）**：统计过去 90 天失败工作流死信未重放比例；`Pro` 死信仅保留 30 天，`Enterprise` 保留 180 天，巡检会提示清理或批量重放临期重要任务。
4. **Webhook 熔断健康度**：核对名下所有出站 Webhook 是否存在因连续 50 次失败处于 `CIRCUIT_OPEN`（`60202`）状态而长期未察觉的事件漏推。
5. **网关固件与老旧设备替换率**：检查名下是否仍有即将进入维保尾声的 `NB-100` 设备（2026-09-30 已停售），主动测算 ¥600/台以旧换新迁往 `NB-200Pro` 的成本与 24 个月延保覆盖率。

## 2. QBR 常见推荐优化动作清单

* 将分散在循环里的单条写入改造为 `/v3/records/batch`（每次 ≤ 500 条），通常可直接削减 **80% 以上** API QPS 消耗并免于触发 `42903`。
* 针对高频但固定格式的文本抽取任务，从代码沙箱（`30402` 风险）迁移为内置无代码表达式 `jsonPath` / `replaceRegex`，执行耗时可由秒级降至毫秒级且不占沙箱并发槽位。
""",
    },
    {
        "filename": "J05-财务对账CSV字段规范与CostCenter成本分摊指南.md",
        "kind": "md",
        "content": """# 财务月度消费明细对账 CSV 字段规范与部门成本分摊指南

> 文档编号：CN-BILL-CSV-J05
> 适用角色：`ORG_OWNER`、`BILLING_ADMIN`、企业财务共享中心（FSSC）

## 1. 每日流水明细导出 CSV 全字段字典

| 列名（CSV Header） | 数据类型 | 示例值 | 业务含义与分摊口径说明 |
|---|---|---|---|
| `bill_date` | Date | `2026-10-15` | 消费归属日期（统一 UTC+8 北京时间） |
| `tenant_id` | String | `org_982173` | 唯一组织主体 ID |
| `workspace_id` | String | `ws_supply_chain` | 产生该笔消费的具体工作空间 ID（**企业内部分摊核心主键**） |
| `cost_center_tag` | String | `CC-LOGISTICS-02` | 管理员在空间设置页绑定的内部财务成本中心编码 |
| `region_code` | String | `ap-sg-1` | 运行节点地域（`cn-hz-1`/`ap-sg-1`/`eu-de-1` 等） |
| `charge_category` | Enum | `AI_TOKEN_OVERAGE` | 消费类别：`SUBSCRIPTION`、`SEAT_ADDON`、`FLOW_OVERAGE`、`SYNC_OVERAGE`、`AI_TOKEN_OVERAGE`、`STORAGE` |
| `usage_quantity` | Decimal | `1500000` | 当日实际发生用量（如 Token 个数、同步行数） |
| `deducted_by_pack_id` | String | `pack_ai_50m_01` | 若优先抵扣了套餐免费额度或资源包，此处记录对应资源包 ID（未抵扣为空） |
| `unit_price_cny` | Decimal | `0.1200` | 适用基础单价（按千次/百万行等对应计价单位）；锁定老客户显示 `0.0800` |
| `region_surcharge_rate` | Decimal | `0.15` | 地域算力附加费率（海外节点按量行显示 `0.15`；基础订阅和席位行恒为 `0.00`） |
| `net_payable_cny` | Decimal | `207.00` | 经过资源包抵扣、阶梯折扣与地域附加费计算后的当日净应付人民币金额 |
| `grandfathered_flag` | Boolean | `false` | 标记该行是否享受了 2026-07-01 前老客户锁价保护（`E06`） |

## 2. 按部门成本中心（Cost Center）分摊实践

* `Pro` 支持最多 10 个工作空间、`Enterprise` 支持最多 100 个工作空间。建议企业为研发部、跨境电商部、财务部、智能制造部各自设立独立工作空间并打上内部 `cost_center_tag`。
* 月底出账后，财务人员直接用 Excel 透视表或导入 SAP 按 `cost_center_tag` 对 `net_payable_cny` 求和，即可精确拆分各事业部的真实云资源账单；而基础版本订阅费可按各部门活跃席位比例分摊。
""",
    },
    {
        "filename": "J06-第三方AI模型BYOK接入配置指南-OpenAI-Anthropic-百炼-DeepSeek.md",
        "kind": "md",
        "content": """# 第三方 AI 模型 BYOK 接入配置与多候选容灾路由指南

> 文档编号：CN-AI-BYOK-J06
> 适用版本：`Pro`（限 1 个主对话 + 1 个向量路由）、`Enterprise`（最多 10 个路由策略）、`Ultimate`（无限制）

## 1. 支持的模型接入协议与主流供应商示例

云枢智联 `NexusAI` 路由引擎原生兼容两大主流国际推理协议：**OpenAI Chat Completions / Embeddings 协议** 与 **Anthropic Messages 协议**。客户凭外部供应商官方 API Key 即可配置：

| 供应商名称 | 推荐接入协议 | 标准 Base URL 示例 | 常见模型标识示例 |
|---|---|---|---|
| OpenAI 官方 | `OPENAI` | `https://api.openai.com/v1` | `gpt-4.1`, `text-embedding-3-small` |
| Anthropic 官方 | `ANTHROPIC` | `https://api.anthropic.com` | `claude-sonnet-4-5`, `claude-haiku-4-5` |
| 阿里云百炼（DashScope） | `OPENAI`（兼容模式） | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen3-max`, `qwen3-embedding-0.6b` |
| DeepSeek 深度求索 | `OPENAI` | `https://api.deepseek.com/v1` | `deepseek-chat`, `deepseek-reasoner` |
| 私有化内网 vLLM / SGLang | `OPENAI` | `http://10.20.1.50:8000/v1`（仅 `Ultimate` 内网可达） | 客户自部署合规开源模型 |

## 2. 向量模型维度（Embedding Dimension）锁定警告！

**高危操作警示**：每个知识库一旦完成初始化并存入第一条切片向量，其底层 PostgreSQL pgvector 向量列维度即被绑定（平台默认为 **1024 维**，适配 `qwen3-embedding-0.6b` 等主流中文模型）。
* 切勿在已存有上千条切片的知识库中途把 BYOK Embedding 模型随意更换成维度不匹配的模型（例如把 1024 维换成 OpenAI `text-embedding-3-large` 的 3072 维或 1536 维），否则会立刻报错并导致新旧向量无法在同一 HNSW 索引中检索！
* 确需更换不同向量模型或不同维度时，必须先配置新模型候选，再在知识库管理页点击「**全量重建索引**」（Re-index All Documents）。

## 3. 主备熔断与健康检查（仅 Enterprise / Ultimate）

在配置多个对话模型候选时，系统支持配置优先级（Priority）与自动故障转移：
* 若首选模型连续 **3 次** 返回 HTTP 5xx、429 或单次首字响应超时，路由器将在 30 秒内临时将该候选置为半开熔断态，并自动把后续请求无缝切换至次高优先级的备用供应商（如百炼主路由故障时自动切往 DeepSeek 备用路由），保障核心业务问答零中断。
""",
    },
    {
        "filename": "J07-企业审计合规与常见等保测评问答60问.md",
        "kind": "md",
        "content": """# 企业信息安全审计与等保三级现场测评高频问答手册

> 文档编号：CN-SEC-AUDIT-QA-J07
> 适用对象：客户信息安全部（CISO）、第三方等保测评机构、内审合规团队

## 1. 身份认证与访问控制类测评问答

1. **问：测评机构要求核验“三权分立/职责分离（SoD）”，云枢智联支持吗？**
   **答**：支持。在 `Enterprise` 及 `Ultimate` 版安全中心开启合规模式后，系统硬编码校验禁止同一个用户同时拥有 `ORG_OWNER`（业务与账单最高管理）与 `SEC_ADMIN`（安全规则与审计日志查看）角色（越权绑定直接报错 `10017`）。同时还有完全只读的 `AUDITOR` 审计员角色专供内审人员抽查。
2. **问：测评要求“口令复杂度与连续登录失败锁定”，默认策略是什么？**
   **答**：强制密码长度 ≥ 10 位且包含大小写字母、数字与特殊符号；**连续输错密码 5 次自动锁定账号 15 分钟**（错误码 `10015`）；默认 Web 会话空闲 **120 分钟** 自动失效（安全中心最低可调严至 15 分钟）。
3. **问：如何证明管理员无法偷偷删掉自己的违规操作审计日志？**
   **答**：系统在控制台及 OpenAPI 层面根本不提供任何 `DELETE` 或 `UPDATE` 审计日志的接口。所有操作日志写入采用追加写与 WORM（`Ultimate`）保护，支持实时流式外发至客户自建的独立 SIEM（Splunk / SLS / Syslog），实现日志异地独立留存与防抵赖验证。

## 2. 数据安全与退场销毁测评问答

4. **问：知识库文档上传后原文存在哪里？检索日志里会不会明文打印员工身份证？**
   **答**：原文档存储在所属地域隔离的加密对象存储桶内（AES-256-GCM 或 SM4），切片入库前可通过 `H08` 脱敏模板在内存中拦截脱敏；审计日志仅记录载荷摘要 `digestSha256`，绝不保存 API Secret、数据库密码或上传文档全文内容。
5. **问：合同结束后，如何向我们监管部门证明云端残留数据已经彻底删干净？**
   **答**：可通过 `ORG_OWNER` MFA 验证触发「加急主动注销擦除」（72 小时内完成 NIST SP 800-88 擦除），并申请加盖公章的《数据销毁证明（CoD）》（`Ultimate` 免费，`Pro`/`Enterprise` ¥500/份）。
""",
    },
    {"filename": "J08-云枢智联官方产品术语与缩写百科全书.md", "kind": "md", "content": _build_j08_glossary()},
]
