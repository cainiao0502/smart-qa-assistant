"""Group C：API、Webhook、错误码与集成规范（C01 - C09，含超长错误码手册 C01）。"""

from __future__ import annotations

_ERROR_DOMAINS: list[tuple[str, str, list[tuple[str, str, str, str, str, str]]]] = [
    (
        "10xxx",
        "认证鉴权、签名与权限控制（Auth & IAM）",
        [
            ("10001", "401", "KEY_MISSING", "请求头缺少 `X-CN-Key` 字段或值为空字符串。", "否", "在请求 Header 中补充有效的组织应用 Key（形如 `cn_live_...`）。"),
            ("10002", "401", "KEY_NOT_FOUND", "提供的 API Key 不存在或所属组织已物理注销。", "否", "登录控制台「开发者中心 -> API 密钥」核对密钥前缀与启用状态。"),
            ("10003", "401", "KEY_REVOKED", "该 API Key 已被管理员手动吊销或因 SCIM 员工离职自动失效。", "否", "重新签发新凭证；生产核心流水请改用「组织应用凭证」而非个人 PAT。"),
            ("10004", "401", "KEY_EXPIRED", "凭证已超过设定的最长有效期（PAT 最长 365 天）。", "否", "在安全中心执行密钥轮转，并利用 24 小时新旧双活期完成平滑切换。"),
            ("10005", "401", "SIGNATURE_MISSING", "请求头缺少 `X-CN-Signature` HMAC-SHA256 摘要值。", "否", "按《API鉴权HMAC签名与安全规范》拼接规范串并生成 64 位小写 Hex 摘要。"),
            ("10006", "401", "SIGNATURE_MISMATCH", "服务端复算的 HMAC-SHA256 摘要与请求头不一致。", "否", "排查 Method/Path/Query 排序、Body 原始字节（勿格式化 JSON 空格）及密钥是否正确。"),
            ("10007", "401", "TIMESTAMP_EXPIRED", "`X-CN-Timestamp` 与服务端标准时间相差超过允许窗口（300 秒）。", "是（校时后）", "在客户端或 NexusBox 主机开启 NTP 自动同步（建议指向 `ntp.aliyun.com`）。"),
            ("10008", "401", "TIMESTAMP_INVALID", "`X-CN-Timestamp` 格式非法，必须为 10 位 Unix 秒级整数。", "否", "不要传入 13 位毫秒级时间戳或 ISO-8601 字符串。"),
            ("10009", "401", "NONCE_REPLAYED", "同一 `X-CN-Nonce` 在 300 秒去重窗口内被重复提交，疑似重放攻击。", "是（换 Nonce）", "每次 HTTP 请求均需生成全新的 UUID v4 或密码学随机串作为 Nonce。"),
            ("10010", "403", "IP_NOT_IN_ALLOWLIST", "请求出口公网 IP 未命中组织安全中心配置的 OpenAPI CIDR 白名单。", "否", "联系 `SEC_ADMIN` 将当前 NAT 出口 IP 或专线网段加入白名单。"),
            ("10011", "403", "SCOPE_INSUFFICIENT", "当前密钥缺少执行该接口所需的最小权限 Scope（如 `workflow:execute`）。", "否", "在密钥编辑页补充勾选对应 Scope，遵循最小权限原则。"),
            ("10012", "403", "ROLE_FORBIDDEN_AUDITOR", "`AUDITOR` 只读审计员角色严禁调用任何写操作或触发运行端点。", "否", "请使用 `BUILDER` 或 `OPERATOR` 权限的应用凭证发起调用。"),
            ("10013", "403", "MFA_REQUIRED_FOR_EXPORT", "高敏审计或密钥导出接口要求开启组织级强制 MFA 会话校验。", "否", "请先在个人安全设置完成 TOTP 二次验证后再调用导出接口。"),
            ("10014", "403", "SSO_ENFORCED_LOCAL_BLOCKED", "组织已启用「仅允许 SAML/OIDC 单点登录」，禁止密码接口获取会话。", "否", "改走企业 IdP 发起 SSO 登录或使用组织级 API Key。"),
            ("10015", "403", "ACCOUNT_LOCKED_BRUTE_FORCE", "账号连续输错密码 5 次，已被系统自动锁定 15 分钟。", "是（15 分钟后）", "等待自动解锁或联系 `ORG_OWNER`/`SEC_ADMIN` 在用户管理页手动解冻。"),
            ("10016", "403", "TENANT_ISOLATION_DENIED", "目标资源 ID 不属于当前认证凭证所在的 `tenantId` 租户。", "否", "检查环境是否误混用了测试环境与生产环境的 `workflowId` 或 `kbId`。"),
            ("10017", "403", "SOD_CONFLICT_BLOCKED", "合规模式下禁止同一账号兼任 `ORG_OWNER` 与 `SEC_ADMIN` 角色。", "否", "请将安全管理员权限拆分授予独立的专职安全人员账号。"),
            ("10018", "401", "OIDC_ID_TOKEN_INVALID", "外部 IdP 返回的 OIDC ID Token 验签失败或 `aud` 字段不匹配。", "否", "核对 IdP 后台配置的 Client ID、JWKS 端点及云枢回调地址。"),
            ("10019", "403", "WORKSPACE_ACCESS_DENIED", "当前账号未被授予目标工作空间（Workspace）成员身份。", "否", "联系对应 `WS_ADMIN` 将操作员添加至空间成员列表。"),
            ("10020", "401", "DECRYPT_SECRET_FAILED", "KMS BYOK 外部密钥不可访问或已被客户在云厂商 KMS 控制台禁用。", "是（恢复 KMS 后）", "检查客户侧 RAM/IAM 授权策略及 KMS 主密钥是否处于 `Enabled` 状态。"),
        ],
    ),
    (
        "20xxx",
        "账务状态、配额限制与资源包核销（Billing & Quota）",
        [
            ("20101", "402", "TRIAL_EXPIRED", "14 天 Enterprise 全功能试用期已结束且未升级为正式付费版本。", "否", "在费用中心选购 `Pro` 或 `Enterprise` 套餐恢复运行，数据在 30 天内完整保留。"),
            ("20102", "402", "TENANT_SUSPENDED_ARREARS", "组织已超出只读宽限期并进入停服冷归档状态（Pro 7天 / Enterprise 15天）。", "否", "结清历史欠费账单后系统将在 30 分钟～4 小时内自动从冷归档解冻恢复。"),
            ("20103", "403", "READONLY_GRACE_PERIOD", "组织处于欠费只读宽限期内，允许导出数据但禁止新建、修改和触发任务。", "否", "及时完成续费付款，到账后 2 分钟内即可解除只读限制。"),
            ("20104", "402", "QUOTA_EXHAUSTED_HARD_STOP", "当月配额与可用资源包均已耗尽，且组织开启了「用尽硬熔断」或为 Starter 免费版。", "否", "购买对应资源包、关闭硬熔断转入按量后付费，或由 Starter 升级至 Pro。"),
            ("20105", "403", "EDITION_FEATURE_NOT_INCLUDED", "当前订阅版本不包含所请求的高级特性（如 Pro 调用 SAP 连接器或 SAML SSO）。", "否", "评估升级至 `Enterprise` 或 `Ultimate` 版本后再启用对应功能。"),
            ("20106", "400", "DOWNGRADE_BLOCKED_SEATS", "组织活跃成员数超过目标降级版本的席位上限（如 > 5 人试图降级至 Starter）。", "否", "先在成员管理停用多余成员账号，再重新提交降级预约。"),
            ("20107", "400", "DOWNGRADE_BLOCKED_CONNECTORS", "组织内仍存在高于目标版本权限的连接器（如 SAP/Oracle/CDC 任务）或硬件绑定。", "否", "停用/删除高级连接器并解绑关联硬件网关后再试。"),
            ("20108", "400", "PACK_TRANSFER_FORBIDDEN", "禁止在不同企业主体账户（不同 `tenantId`）之间划转或共享资源包额度。", "否", "请直接在新目标组织名下按需下单购买对应资源包。"),
            ("20109", "400", "PACK_REFUND_AFTER_ACTIVATION", "根据 2026 Q3 修订政策，已激活的年度资源包或永久资源包不支持退费。", "否", "仅未激活且在购买 7 个自然日内的资源包可发起全额退款。"),
            ("20110", "403", "OVERAGE_CAP_REACHED", "当月按量超额累计费用已触及管理员预设的「月度按量消费封顶线」。", "否", "在「费用中心 -> 用量保护」调高封顶额度或补充购买优惠资源包。"),
            ("20111", "400", "INVOICE_AMOUNT_TOO_SMALL", "单张线上电子发票申请金额低于最低起开门槛（¥100.00）。", "否", "可合并多个月份的已结账单达到 ¥100 后统一申请开票。"),
            ("20112", "403", "STARTER_PACK_PURCHASE_DENIED", "`Starter` 免费版组织不允许单独购买和核销弹性资源包。", "否", "请先升级为 `Pro` 或 `Enterprise` 付费版本。"),
            ("20113", "402", "REGION_PACK_MISMATCH", "试图使用国内节点的资源包抵扣新加坡（`ap-sg-1`）或法兰克福（`eu-de-1`）用量。", "否", "海外节点用量须购买对应海外地域口径资源包（含 15% 地域算力附加费）。"),
            ("20114", "403", "PRIVATE_LICENSE_EXPIRED", "私有化 `Ultimate` 集群 `.lic` 已超过 30 天宽限保护期，调度已锁定。", "否", "联系商务获取续期 `.lic` 授权文件并在控制台重新上传激活。"),
            ("20115", "400", "CRYPTO_PAYMENT_UNSUPPORTED", "平台不支持任何加密货币（BTC/ETH/USDT）充值或支付订单。", "否", "请使用对公银行转账、支付宝、微信企业支付或国际信用卡结算。"),
            ("20116", "403", "EDU_COMMERCIAL_MISUSE", "检测到教育公益折扣组织存在违规商业转售或对外营利性流水。", "否", "请配合客户成功经理完成合规自查或切换为标准商业计费账套。"),
            ("20117", "400", "REFUND_WINDOW_EXPIRED", "已超过对应版本的无理由退款窗口（2026-07-01 起 Pro 新购调整为 7 个自然日）。", "否", "如属平台重大 SLA 故障或产品缺陷，请走《SLA 赔付》或特殊工单路径。"),
            ("20118", "402", "MARKETPLACE_SUB_SUSPENDED", "云市场平台（阿里云/AWS Marketplace）推送了客户主账号欠费停服状态回调。", "否", "请先前往对应云厂商控制台完成账单充值，状态将在 5 分钟内同步恢复。"),
            ("20119", "400", "INVOICE_REISSUE_LIMIT_EXCEEDED", "同一订单发票免费红冲重开次数（1 次）已用尽，需确认 ¥50 人工协同费。", "否", "在工单确认支付重开协同费后 3 个工作日内完成二次红冲。"),
            ("20120", "403", "CROSS_REGION_MIGRATION_PROHIBITED", "禁止跨合规主权区（如法兰克福至国内）执行后台热迁移操作。", "否", "请导出工作流 DSL 与知识库原件后在目标地域新建组织重新导入。"),
        ],
    ),
    (
        "30xxx",
        "工作流编排、脚本沙箱与运行调度（FlowEngine）",
        [
            ("30001", "400", "WORKFLOW_DAG_CYCLE_DETECTED", "保存或发布工作流时检测到有向图存在环路（Cycle），违反 DAG 无环约束。", "否", "移除回指节点连线，改用官方 `ForEach` 迭代容器处理循环逻辑。"),
            ("30002", "400", "WORKFLOW_DEPTH_EXCEEDED", "子流程或分支嵌套深度超过引擎上限（12 层）。", "否", "将深层嵌套逻辑拆分为多个独立工作流并通过异步事件/Webhook 串联。"),
            ("30003", "400", "WORKFLOW_STEPS_LIMIT_EXCEEDED", "单次运行累计执行步数超出版本配额（Starter 15 / Pro 60 / Enterprise 200）。", "否", "精简冗余赋值节点或缩减大循环分片大小，必要时升级订阅版本。"),
            ("30004", "400", "FOREACH_ARRAY_LIMIT_EXCEEDED", "`ForEach` 输入数组元素数量超出版本上限（Pro 500 / Enterprise 5,000）。", "否", "上游先按 500 条分批（Chunk），再分别触发异步子工作流并发消化。"),
            ("30005", "400", "CRON_INTERVAL_TOO_FREQUENT", "定时触发器 Cron 间隔短于版本允许最小值（Starter 1h / Pro 1m / Enterprise 10s）。", "否", "调大 Cron 触发周期或升级版本；高频实时场景建议改用 Webhook/CDC 事件驱动。"),
            ("30006", "404", "WORKFLOW_NOT_PUBLISHED", "调用执行端点时目标工作流处于草稿状态（`DRAFT`）或已停用。", "否", "在画布右上角点击「发布上线」后再通过 API 触发。"),
            ("30101", "504", "NODE_EXECUTION_TIMEOUT", "单个工作流节点耗时超出版本单步超时硬上限（Pro 120s / Enterprise 300s）。", "是（可重试）", "优化下游慢查询、拆小单批处理条数，或将同步等待改为异步回调挂起。"),
            ("30102", "408", "APPROVAL_SUSPEND_EXPIRED", "人工审批挂起节点等待超过最大保留期限（30 个自然日）仍未审批。", "否", "流程已自动归档关闭，需要重新发起新实例并提醒审批人处理。"),
            ("30201", "400", "EXPRESSION_SYNTAX_ERROR", "节点参数 `{{ ... }}` 模板表达式存在语法错误或引用了不存在的 `$nodes` 键。", "否", "使用画布内置「表达式试算」验证路径，并用 `?.` 处理可空嵌套属性。"),
            ("30202", "422", "PAYLOAD_SIZE_EXCEEDED", "触发器入参 Body 大小超出版本限制（Starter 2MB / Pro & Enterprise 8MB）。", "否", "大文件请先上传至 OSS/S3 并仅在触发参数中传递文件 URL。"),
            ("30401", "403", "SANDBOX_NOT_ENABLED", "`Starter` 免费版禁止在工作流中添加 Python/JS 自定义代码沙箱节点。", "否", "升级至 `Pro` 及以上版本或改用内置无代码数据转换节点。"),
            ("30402", "500", "SANDBOX_OOM_KILLED", "代码沙箱执行期占用内存超出版本上限（Pro 128MB / Enterprise 512MB），被内核强杀。", "否", "避免一次性将大 CSV/JSON 全部读入内存列表，改用流式迭代器或分批处理。"),
            ("30403", "504", "SANDBOX_CPU_TIME_EXCEEDED", "代码沙箱运行时间超出限定阈值（Pro 10s / Enterprise 30s / Ultimate 120s）。", "否", "排查低效双层循环与正则回溯（ReDoS），复杂计算建议外移独立微服务。"),
            ("30404", "403", "SANDBOX_EGRESS_BLOCKED", "沙箱代码试图访问未加入组织外网出站白名单的域名或内网元数据 IP（169.254.169.254）。", "否", "由 `SEC_ADMIN` 审核后将合法三方接口域名加入沙箱出站白名单。"),
            ("30405", "422", "SANDBOX_OUTPUT_TOO_LARGE", "代码沙箱 `return` 返回的 JSON 序列化后超出上限（Pro 1MB / Enterprise 4MB）。", "否", "精简返回结构，仅输出下游节点真正用到的关键字段。"),
            ("30501", "409", "WORKFLOW_CONCURRENT_CONFLICT", "同一工作流 ID 开启了全局单实例串行锁，当前已有运行实例尚未结束。", "是（退避重试）", "等待前序实例完成或关闭「全局互斥锁」改按业务主键分片互斥。"),
            ("30502", "422", "DLQ_REPLAY_EXPIRED", "尝试重放的死信队列记录已超出保留周期（Pro 30 天 / Enterprise 180 天）。", "否", "已过期自动清理的死信无法重放，请从业务源端重新触发补偿。"),
            ("30503", "400", "SECRET_REFERENCE_MISSING", "节点引用的凭证保险箱键 `$secrets.XXX` 已被删除或未授权给当前工作空间。", "否", "前往「空间凭证管理」重新绑定对应 Key 值后保存重试。"),
            ("30504", "502", "DOWNSTREAM_HTTP_BAD_GATEWAY", "HTTP 请求节点调用下游客户业务接口返回 502/503 且已耗尽全部 5 次指数重试。", "是（下游恢复后）", "检查下游服务健康状态，恢复后在运行记录中点击「从失败节点断点恢复」。"),
            ("30505", "400", "FTP_TRIGGER_NOT_SUPPORTED", "平台不支持创建 FTP/SFTP 定时轮询触发器。", "否", "请改用对象存储事件触发或通过内网 NexusBox 采集脚本主动推入 Webhook。"),
        ],
    ),
    (
        "40xxx",
        "连接器、CDC 实时捕获与数据同步（Connector Hub）",
        [
            ("40001", "400", "CONN_DSN_UNREACHABLE", "连接器测试连通性失败，目标数据库 IP/端口不可达或安全组拒绝放行。", "是", "检查目标库防火墙是否放行对应地域公网 NAT 出口 IP，或改用 NexusBox 网关接入。"),
            ("40002", "401", "CONN_DB_AUTH_FAILED", "数据库用户名、密码或 SSL 客户端证书校验失败。", "否", "重新核对数据库账号密码并确认该账号允许从外部客户端主机连接。"),
            ("40101", "400", "CDC_BINLOG_FORMAT_INVALID", "MySQL 源库 `binlog_format` 非 `ROW` 或 `binlog_row_image` 未设为 `FULL`。", "否", "在 MySQL 服务端调整参数为 `ROW` / `FULL` 后重启复制任务。"),
            ("40102", "400", "CDC_BINLOG_PURGED", "源库所需的 binlog 位点已被清理过期，无法继续增量捕获。", "否", "先调大源库 `expire_logs_days` 至 ≥ 7 天，并对该表触发一次全量基线重采。"),
            ("40103", "400", "CDC_PG_WAL_LEVEL_INVALID", "PostgreSQL 源库未配置 `wal_level = logical` 或缺乏 `REPLICATION` 权限。", "否", "修改 `postgresql.conf` 重启 PG 并为同步账号授予复制权限。"),
            ("40104", "400", "CDC_PRIMARY_KEY_REQUIRED", "开启实时 CDC 或 Upsert 写入的目标/源表缺少显式主键（PK）。", "否", "为同步表补充主键或改用仅追加（Append-only）水位线模式。"),
            ("40201", "422", "SCHEMA_STRICT_DRIFT_PAUSED", "源端新增或删除了列，命中 `STRICT_FAIL` 策略导致同步任务自动挂起保护。", "否", "在任务映射页确认变更字段并重新映射后恢复任务，或切换为 `AUTO_ADD_COLUMNS`。"),
            ("40202", "422", "SCHEMA_TYPE_INCOMPATIBLE", "源端字段类型变更（如 `INT` 改为 `TEXT`）与目标端已建列不兼容。", "否", "手动在目标表执行字段类型拓宽或重设列映射规则。"),
            ("40301", "403", "CONN_ORACLE_WRITE_DENIED", "`Enterprise` 版本下 Oracle 连接器仅开放只读抽取，禁止反向写入。", "否", "如需向 Oracle 写入数据，请升级至 `Ultimate` 旗舰专有版。"),
            ("40302", "403", "CONN_SAP_RFC_ULTIMATE_ONLY", "原生 SAP RFC 直连驱动仅向 `Ultimate` 版本客户开放。", "否", "`Enterprise` 客户请改用 SAP OData API 连接器或升级版型。"),
            ("40401", "413", "FILE_CONNECTOR_SIZE_LIMIT", "对象存储拉取的单文件超出版本限制（Starter 100MB / Pro+ 5GB）。", "否", "拆分大文件或切换为 Parquet 分片目录读取。"),
            ("40402", "422", "EXCEL_ROW_LIMIT_EXCEEDED", "导入的 `.xlsx` 工作表超过 50 万行硬限制，导致流式解析拒绝。", "否", "将表格另存为 UTF-8 `.csv` 或 `.parquet` 后重新导入。"),
            ("40403", "422", "CHARSET_DECODE_FAILED", "文件编码既非 UTF-8 亦非 GB18030，存在大量无法解码字节。", "否", "先将源文件统一转码为无 BOM 的 UTF-8 再上传。"),
            ("40501", "429", "CONN_BANDWIDTH_THROTTLED", "单同步任务吞吐触及版本带宽封顶（Pro 15MB/s / Enterprise 80MB/s），引擎自动限速。", "是（自动平稳）", "属于正常的平台流量整形保护；如需更高吞吐请错峰调度或升级版本。"),
            ("40502", "500", "KAFKA_CONSUMER_REBALANCE_TIMEOUT", "Kafka 消费组心跳超时引发频繁 Rebalance，单批消息处理耗时过长。", "是", "调小每次 Poll 拉取条数（`max.poll.records`）或拆分下游慢写入节点。"),
            ("40503", "400", "LEGACY_SOAP_REMOVED", "自 v4.2（2026-03-15）起 `Legacy SOAP 1.1 Bridge` 已彻底下线移除。", "否", "请在客户端前置一层轻量 REST/JSON 网关适配器后再接入云枢连接器。"),
            ("40504", "403", "HEADLESS_CRAWLER_UNSUPPORTED", "平台不提供通用网页无头爬虫连接器。", "否", "请在自有爬取服务抓取完成后调用云枢批量写入 API 推送数据。"),
            ("40601", "422", "KB_PARSE_CHAR_TRUNCATED", "知识库上传的单文档提取有效文本超过 200,000 字符上限，尾部内容已被截断。", "否", "建议按章节将该超大文档拆分为多份 2万～5万字的独立文档重新上传。"),
            ("40602", "422", "KB_PDF_SCANNED_NO_VISION", "上传的 PDF 为纯图片扫描件（单页文本 < 40 字符）且当前组织未开启视觉 OCR 模型路由。", "否", "开启 BYOK 视觉模型配置或先用专业 OCR 工具嵌入文字层后再上传。"),
            ("40603", "413", "KB_UPLOAD_FILE_TOO_LARGE", "上传至知识库的单个文件超过 **20 MB** 平台硬上限。", "否", "压缩文档内高分辨率插图或拆分为多个 ≤ 20 MB 的分册 PDF 上传。"),
        ],
    ),
    (
        "50xxx",
        "NexusBox 边缘网关与私有化硬件（Edge & Hardware）",
        [
            ("50101", "503", "GATEWAY_OFFLINE", "目标 NexusBox 设备已连续超过 90 秒未向云端发送 mTLS 心跳。", "是", "检查车间/机房本地网络出站 443 端口连通性及网关电源指示灯状态。"),
            ("50102", "403", "GATEWAY_SN_UNBOUND", "设备序列号（SN）未绑定至当前组织或已因「以旧换新」在云端解绑作废。", "否", "在「硬件网关管理」重新扫码绑定；若系 `NB-100` 抵扣作废旧机则无法再次上线。"),
            ("50103", "403", "GATEWAY_PLC_WRITE_BLOCKED", "试图向工业设备（Modbus/OPC UA）发送写入寄存器指令，被网关只读安全固件拦截。", "否", "NexusBox 出厂固件物理禁止反向写控 PLC，仅允许只读采集。"),
            ("50201", "507", "GATEWAY_LOCAL_CACHE_FULL", "断网期间网关本地 SSD 缓存已满（如 NB-200Pro 超过 72 小时积累 512GB 极限），停止新采集。", "否", "尽快恢复本地公网出口使积压数据自动续传清空，或调高采集过滤条件。"),
            ("50202", "500", "GATEWAY_OTA_ROLLBACK", "OTA 固件升级后 180 秒内未能连回云端，Watchdog 已自动回滚至上一稳定分区。", "是", "排查新版本是否触发本地防火墙规则拦截，确认网络正常后重新下发 OTA。"),
            ("50307", "401", "GATEWAY_CERT_CLOCK_SKEW", "网关本地系统时钟与云端偏差超过 **300 秒**，导致 mTLS 握手与签名校验失败。", "是（校时后）", "通过串口（115200 8N1）或本地 19443 端口校准网关时间，并放行 UDP 123 NTP 出站。"),
            ("50308", "403", "GATEWAY_MTLS_CERT_EXPIRED", "网关设备内置客户端证书已过期（通常有效期 3 年）且未能自动完成在线续签。", "否", "访问本地管理口 `https://<GW_IP>:19443` 下载离线诊断包并联系售后重签证书。"),
            ("50401", "400", "HW_WARRANTY_VOID_LIQUID", "RMA 检测确认设备内部进液试纸变红或主板存在腐蚀痕迹，不适用免费保修。", "否", "可选择按《硬件保外付费维修价目表》付费更换主板组件或购买新机。"),
            ("50402", "400", "HW_WARRANTY_VOID_TAMPER", "设备外壳防拆封条破损或存在私自刷写第三方固件痕迹，原厂保修终止。", "否", "私拆及非官方刷机属于明确免责情形，仅提供有偿检测维修服务。"),
            ("50403", "400", "HW_NB100_EOS_ORDER_DENIED", "`NB-100` 第一代网关已于 2026-09-30 停售（EOS），不可新建采购订单。", "否", "请改选 `NB-200Pro` 企业标准网关（老客户持 NB-100 SN 可抵扣 ¥600）。"),
            ("50404", "400", "HW_ACCESSORY_OUT_OF_WARRANTY", "电池、外置电源适配器或可拆卸天线已超出 **6 个月** 配件有限质保期。", "否", "即使主机处于 24 个月延保期内，配件仍独立按 6 个月算，需单独付费购买备件。"),
            ("50501", "500", "PRIV_DONGLE_NOT_DETECTED", "私有化加密狗授权集群未检测到 `/dev/cn-dongle0` 设备挂载。", "是", "检查宿主机 USB 接口松动情况及 DaemonSet 特权设备透传配置。"),
            ("50502", "400", "PRIV_UPGRADE_STEP_TOO_LARGE", "私有化离线升级跨越超过 2 个小版本（如 v4.6 直升 v4.12），被 preflight 拦截。", "否", "必须先升级至过渡版本 `v4.9` 完成中间件数据结构迁移，再升 `v4.12`。"),
            ("50503", "507", "PRIV_DISK_SPACE_LOW", "私有化宿主机剩余磁盘低于升级安全阈值（要求 ≥ 30% 可用空间）。", "否", "清理历史旧容器镜像、旧日志快照或扩容数据盘后重试升级。"),
            ("50504", "400", "GATEWAY_LOCAL_API_PORT_CONFLICT", "本地运维口 `19443` 或内部诊断服务端口被宿主机其他软件占用。", "否", "排查本地端口占用或通过网关本地配置文件修改管理监听端口。"),
        ],
    ),
    (
        "60xxx",
        "API 限流、幂等性、Webhook 与 AI 熔断（RateLimit & Webhook）",
        [
            ("42901", "429", "ENDPOINT_IP_RATE_LIMITED", "单客户端源 IP 短时间高频访问公共认证端点触发防护。", "是（按 Retry-After）", "遵守响应头 `Retry-After` 秒数退避等待，避免无间隔死循环重连。"),
            ("42903", "429", "TENANT_API_QPS_EXCEEDED", "租户并发 API 调用超出版本 QPS 及突发桶上限（Pro 150 QPS / Enterprise 1,000 QPS）。", "是（退避重试）", "检查是否存在并发风暴；依据 **2026-10 修正说明 (`E08`)**，Enterprise 突发已放宽至 2.0x，建议业务侧引入令牌桶平滑整形。"),
            ("42909", "429", "AI_TOKEN_DAILY_CIRCUIT_BREAKER", "**2026-10 新增**：租户单日内置 AI Token 消耗触达管理员配置的「日预算熔断红线」。", "否（当日内）", "前往「AI 安全与配额」调高每日熔断阈值，或切换至 BYOK 自备外部密钥路由。"),
            ("60101", "409", "IDEMPOTENCY_KEY_CONFLICT", "相同 `Idempotency-Key`（24 小时窗口内）此次携带的请求 Body 与首次请求不一致。", "否", "幂等重试必须原样重发完全相同的 Payload；若为全新业务请求请更换新 Key。"),
            ("60102", "409", "IDEMPOTENCY_IN_FLIGHT", "相同 `Idempotency-Key` 的前序请求仍在服务端处理中，尚未完成。", "是（2 秒后重试）", "等待 1~3 秒后用同一 Key 重试即可直接获取前序执行的确定性结果。"),
            ("60103", "413", "BATCH_WRITE_LIMIT_EXCEEDED", "批量写入接口单次数组条数超过 **500 条** 或 Body 体积超过 **4 MB**。", "否", "将大批量写入在客户端切分为 ≤ 500 条且 ≤ 4 MB 的微批并发提交。"),
            ("60104", "207", "BATCH_PARTIAL_FAILURE", "批量写入部分条目校验失败（HTTP 207 Multi-Status），成功条目已落库。", "是（仅重试失败项）", "解析响应数组 `errors[]` 中的 `index` 字段，修复脏数据后仅针对失败索引重新提交。"),
            ("60201", "502", "WEBHOOK_TARGET_UNREACHABLE", "Webhook 接收端域名解析失败、TLS 证书过期或连接超时（5 秒阈值）。", "是（引擎自动退避）", "平台将按 `10s/30s/2m/10m/30m/2h` 自动重投 6 次，请确保接收服务在 5s 内返回 2xx。"),
            ("60202", "503", "WEBHOOK_CIRCUIT_OPEN", "目标 Webhook 订阅连续失败达到 **50 次**，已被平台自动熔断暂停投递。", "否", "修复下游接收端点后，进入控制台「Webhook 订阅」点击「重置熔断并恢复推送」。"),
            ("60203", "403", "WEBHOOK_SSRF_BLOCKED", "配置的 Webhook 回调 URL 解析至私网段（10.x/172.16.x/192.168.x）、回环地址或云元数据 IP。", "否", "公有云 Webhook 仅允许回调合法公网 HTTPS 域名；内网回调请使用 NexusBox 隧道。"),
            ("60301", "400", "AI_PROMPT_GUARDRAIL_BLOCKED", "输入提问触发安全护栏（超长截断或检测到 Prompt 注入越权指令）。", "否", "剔除模拟系统指令、要求忽略前置规则等异常措辞后重新提问。"),
            ("60302", "422", "AI_CONTEXT_WINDOW_EXCEEDED", "AI 问答上下文拼接后超出单轮最大上限 **64K tokens**。", "否", "缩减历史对话轮次或调小检索 `topK` 参数后重试。"),
            ("60303", "503", "AI_UPSTREAM_MODEL_UNAVAILABLE", "上游大模型主路由连续 3 次 5xx/超时触发熔断，且未配置备用路由。", "是", "在模型管理页配置第二候选模型作为 Fallback 备用路由。"),
            ("60304", "400", "AI_LOCAL_WEIGHT_FORBIDDEN", "共享 SaaS 集群禁止上传本地权重文件（`.gguf` / `.safetensors`）。", "否", "请使用 BYOK 外部 API 路由或采购 `Ultimate` 私有化版本自行托管推理服务。"),
            ("60401", "429", "EXPORT_COOLDOWN_ACTIVE", "知识库全量 ZIP 打包导出处于 30 分钟冷却期或已达到每日 3 次上限。", "是（冷却结束后）", "请等待 30 分钟冷却期满后再执行下次全量导出。"),
            ("60402", "410", "LEGACY_DASHBOARD_GONE", "访问的旧版 Flash 监控大盘分享链接已于 2025-12-31 永久下线（HTTP 410 Gone）。", "否", "请登录新版控制台重新生成 HTML5 实时监控大盘链接。"),
        ],
    ),
]


def _build_c01_error_catalog() -> str:
    sections: list[str] = [
        """# 云枢智联（CloudNexus）开放平台 API 全量错误码与排错大全

> 文档编号：CN-API-ERR-C01
> 适用版本：OpenAPI v3（同步兼容平台 v4.6 ～ v4.12，已含 2026-10 限流与熔断修正 `42909`）
> 阅读说明：所有 OpenAPI 异常响应均遵循统一 JSON 错误信封格式；文档前部按领域完整罗列 **110+ 个标准错误码速查表**，后部针对高频疑难报错提供逐条根因剖析与 CLI/cURL 排错实战指令。

## 1. 统一错误响应信封（Error Envelope）

无论请求在网关鉴权层、限流层、配额计费层还是工作流执行引擎层失败，云枢智联 OpenAPI v3 均返回标准 UTF-8 JSON 结构（`Content-Type: application/json; charset=utf-8`）：

```json
{
  "code": "42903",
  "errorType": "TENANT_API_QPS_EXCEEDED",
  "message": "Tenant API burst QPS exceeded limit (1000 req/s for Enterprise).",
  "requestId": "req_20261215_9f8a21bc04",
  "retryable": true,
  "retryAfterSeconds": 2,
  "docUrl": "https://docs.cloudnexus.example.cn/errors/42903"
}
```

**字段排查要点**：
* `code`：5 位数字业务错误码，前两位代表故障归属模块（`10` 鉴权、`20` 计费、`30` 工作流、`40` 连接器与知识库、`50` 边缘网关与硬件、`60/429` 限流幂等与 AI）。
* `requestId`：全局全链路追踪 ID，向技术支持提交工单时请务必附带该字段以便在 Tempo/日志中心秒级定位。
* `retryable`：仅当该字段为 `true` 时才允许自动化代码执行指数退避重试；若为 `false`，盲目重试只会加剧限流惩罚。
"""
    ]

    for idx, (prefix, title, rows) in enumerate(_ERROR_DOMAINS, start=2):
        lines = [f"## {idx}. {prefix} 域：{title}\n"]
        lines.append("| 错误码 | HTTP 状态 | 错误标识 | 触发原因精确说明 | 可否自动重试 | 标准处置与排查建议 |")
        lines.append("|---|---|---|---|---|---|")
        for code, http_st, ident, desc, retryable, fix in rows:
            lines.append(f"| `{code}` | `{http_st}` | `{ident}` | {desc} | {retryable} | {fix} |")
        lines.append("")
        lines.append(f"### {idx}.1 {prefix} 域高频故障深度排错指引\n")
        for code, http_st, ident, desc, retryable, fix in rows:
            lines.append(
                f"#### 错误码 `{code}` (`{ident}` / HTTP {http_st})\n\n"
                f"- **精确触发条件**：{desc}\n"
                f"- **重试判定与退避建议**：可否重试 = **{retryable}**。若为确定性配置错误或权限/配额阻断，调用方应立刻中止并发提交并触发告警通知管理员，切勿持续高频轮询相同参数；若属临时流控或上游网络抖动，推荐采用 `2s -> 4s -> 8s` 带随机抖动的退避策略。\n"
                f"- **标准排查与修复步骤**：{fix} 如需人工介入排查，请在工单中附上完整 `requestId`、对应 `tenantId` 以及最近 1 分钟的脱敏请求头快照（严禁附带完整 `X-CN-Signature` 私钥明文）。\n"
            )
        sections.append("\n".join(lines))

    sections.append(
        """## 8. 综合排错诊断脚手架与 curl 验证模板

当开发或运维人员在 CI/CD 环境或生产服务器上批量遭遇 `10006`、`10007` 或 `42903` 时，可直接运行下列自检脚本核对本机时间漂移、签名原串拼接以及限流响应头：

```bash
# 1. 检查本机与标准时间差（必须控制在 ±300 秒以内）
curl -sI https://api.cloudnexus.example.cn/v3/health | grep -i '^date:'
date -u

# 2. 携带调试追踪头验证连通性与配额头回显
curl -i -X GET "https://api.cloudnexus.example.cn/v3/quotas/summary" \\
  -H "X-CN-Key: cn_live_demo_key_001" \\
  -H "X-CN-Timestamp: $(date +%s)" \\
  -H "X-CN-Nonce: $(uuidgen)" \\
  -H "X-CN-Signature: <calculated_hmac_sha256_hex>"
```

关注响应头中的 `X-RateLimit-Remaining` 与 `X-RateLimit-Reset` 字段，可在触及 `42903` 之前主动降速排队。若同时使用 `NexusBox` 硬件网关遇到 `50307`，请务必优先核对工业内网防火墙是否拦截了 NTP（UDP 123）校时流量。
"""
    )
    return "\n".join(sections)


DOCUMENTS_C: list[dict] = [
    {
        "filename": "C01-开放平台API全量错误码与排错大全.md",
        "kind": "md",
        "content": _build_c01_error_catalog(),
    },
    {
        "filename": "C02-API鉴权HMAC签名与安全规范.md",
        "kind": "md",
        "content": """# 开放平台 API 鉴权、HMAC-SHA256 签名与安全规范

> 文档编号：CN-API-AUTH-02
> 适用接口版本：OpenAPI v3（v1 匿名接口已于 2026-06-01 全面下线）

## 1. 认证模型与请求头定义

云枢智联 OpenAPI v3 全面启用基于非明文传输私钥的 **HMAC-SHA256 请求签名机制**，禁止在 URL Query 参数或 Authorization 明文里直接透传 API Secret。每个有效请求必须携带以下 4 个核心请求头：

| Header 名称 | 必填 | 格式示例 | 约束与防重放说明 |
|---|---|---|---|
| `X-CN-Key` | 是 | `cn_live_8a91f0c2e411` | 组织应用公钥 ID（对应唯一 Secret） |
| `X-CN-Timestamp` | 是 | `1797321600` | 10 位 Unix 秒级时间戳；服务端校验偏差不超过 **±300 秒** |
| `X-CN-Nonce` | 是 | `7f49c8c2-11a0-4e22-91f0` | 本次请求唯一随机串，服务端 Redis 在 300 秒内防重放去重 |
| `X-CN-Signature` | 是 | `a3f9...`（64 位小写 Hex） | 使用 `API Secret` 对规范签名串计算的 HMAC-SHA256 摘要 |

## 2. 规范签名串（Canonical String）拼接算法

服务端与客户端必须按照完全一致的 6 行格式拼接待签名字符串（行尾统一使用 `\\n`，最后一行**不加**额外换行符）：

```text
<HTTP_METHOD_UPPER>
<REQUEST_PATH>
<SORTED_QUERY_STRING>
<X-CN-TIMESTAMP>
<X-CN-NONCE>
<SHA256_HEX_OF_RAW_BODY>
```

**易错点警示（导致 `10006` 验签失败的前三大元凶）**：
1. `SORTED_QUERY_STRING` 必须将所有查询参数按参数名 ASCII 升序排列并进行 RFC 3986 URL 编码；若无查询参数，保留一个空行（即连续两个 `\\n`）。
2. `SHA256_HEX_OF_RAW_BODY` 必须对实际发送的原始 HTTP Body 字节流求 SHA-256 小写十六进制；GET 请求或无 Body 请求固定填入空串的 SHA-256 值：`e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855`。
3. 切勿在签完名后由 HTTP 客户端框架二次序列化 JSON（例如改变字段顺序或自动增删空格），否则 Body 哈希必不匹配。

## 3. Python 3 参考签名实现

```python
import hashlib
import hmac
import time
import uuid
from urllib.parse import urlencode

def sign_cloudnexus_request(
    method: str,
    path: str,
    query_params: dict[str, str],
    raw_body: bytes,
    api_key: str,
    api_secret: str,
) -> dict[str, str]:
    ts = str(int(time.time()))
    nonce = str(uuid.uuid4())
    sorted_query = urlencode(sorted(query_params.items())) if query_params else ""
    body_hash = hashlib.sha256(raw_body).hexdigest()
    canonical = "\\n".join([method.upper(), path, sorted_query, ts, nonce, body_hash])
    sig = hmac.new(api_secret.encode("utf-8"), canonical.encode("utf-8"), hashlib.sha256).hexdigest()
    return {
        "X-CN-Key": api_key,
        "X-CN-Timestamp": ts,
        "X-CN-Nonce": nonce,
        "X-CN-Signature": sig,
    }
```

## 4. 密钥轮转（Key Rotation）与 24 小时平滑过渡期

为避免线上服务在更换密钥时出现瞬间 `401` 断流，控制台支持「无感轮转」模式：
1. 点击「轮转 Secret」后，系统会生成新 Secret，同时默认保留旧 Secret 继续有效 **24 小时**（可手动缩短至 1 小时或立即作废）。
2. 新旧双活期间，两套密钥均可正常通过验签，待全部微服务实例重启加载新配置后，再点击「提前废止旧密钥」完成闭环。
3. 个人访问令牌（PAT）强制最长有效期为 **365 天**，而组织级应用凭证（App Key）可设置为永久有效但建议每 180 天轮转一次，并绑定出口 CIDR IP 白名单。
""",
    },
    {
        "filename": "C03-接口限流配额与并发控制指南.md",
        "kind": "md",
        "content": """# 开放平台接口限流配额与并发控制指南

> 文档编号：CN-API-RATE-03
> 生效基线：2026-10 修正生效版（已同步 `E08` 对 Enterprise 突发倍率的提升及 `42909` 日预算熔断码）

## 1. 全版本 API 限流与并发配额矩阵

云枢智联采用基于 Redis 分布式令牌桶（Token Bucket）的多维限流架构，按「组织租户全局 QPS」、「单接口类型速率」及「Webhook 并发线程数」三层同时保护平台稳定性。

| 限流维度 | Starter | Pro | Enterprise | Ultimate |
|---|---|---|---|---|
| 租户全局稳态限流 | **10 QPS** | **100 QPS** | **500 QPS** | **2,000 QPS**（可按需扩容） |
| 突发峰值倍率与上限 | 无突发（1.0x = 10 QPS） | 1.5x = **150 QPS** | **2.0x = 1,000 QPS**（2026-10 修正提升） | 2.0x = **4,000 QPS** |
| 突发窗口最长持续时间 | — | ≤ 5 秒 | ≤ 10 秒 | ≤ 15 秒 |
| 工作流异步触发端点 `/execute` | 5 req/s | 80 req/s | 400 req/s | 1,500 req/s |
| 批量写入端点 `/records/batch` | 2 req/s | 20 req/s | 100 req/s | 400 req/s |
| 知识库在线检索 `/rag/search` | 2 req/s | 30 req/s | 150 req/s | 500 req/s |
| 工作流同时运行中并发实例数 | 5 个 | 100 个 | 1,000 个 | 10,000 个 |

*特别说明*：历史早期的 `Enterprise` 突发倍率为 1.5x（750 QPS）；根据 2026 年 10 月发布的《API 错误码 42903 与限流策略十月修正说明》（`E08`），`Enterprise` 的突发倍率已正式提升至 **2.0x（1,000 QPS）**，无需客户加钱即可自动生效。此外，2026 年双十一期间曾短暂放宽至双倍（见 `E03`），但已于 2026-11-16 恢复至上述常规数值（见 `E04`）。

## 2. 限流响应头（RateLimit Headers）与 `429` 区分

每次 OpenAPI 请求响应均会附带标准流控头，方便调用方动态调整并发度：

```http
HTTP/1.1 429 Too Many Requests
X-RateLimit-Limit: 1000
X-RateLimit-Remaining: 0
X-RateLimit-Reset: 1797321602
Retry-After: 2
Content-Type: application/json
```

**重要区分**：遇到 HTTP `429` 时务必解析 JSON 中的 `code`：
* **`42903`（`TENANT_API_QPS_EXCEEDED`）**：瞬时速率过快，属于可重试错误，按 `Retry-After` 等待 1～3 秒再退避重试即可。
* **`42909`（`AI_TOKEN_DAILY_CIRCUIT_BREAKER`）**：**2026-10 新增**的日预算硬熔断错误，表明今日租户内置 AI Token 消耗已触及管理员设定的单日上限！此时重试 100 次也会继续失败，必须由管理员调高日限额或切换 BYOK 外部密钥。

## 3. 客户端流量整形（Client-Side Shaping）最佳实践

1. **优先使用批量端点**：向数据表同步 5,000 条记录时，请使用 `/records/batch`（每次最多 500 条）分 10 次写入，而非循环调用 5,000 次单条创建接口。
2. **异步化触发替代同步长轮询**：工作流触发接口默认返回 `202 Accepted` 及 `executionId`，下游结果建议通过 **Webhook 事件回调** 接收，避免客户端每秒轮询 `/executions/{id}` 挤占宝贵的 QPS 配额。
""",
    },
    {
        "filename": "C04-Webhook事件订阅与重试退避机制.md",
        "kind": "md",
        "content": """# Webhook 事件订阅与重试退避机制

> 文档编号：CN-API-WH-04
> 适用版本：v4.6 ～ v4.12（全版本支持 Webhook 接收；出站订阅需 `Pro` 及以上）

## 1. 支持的事件类型清单（18 种核心事件）

云枢智联通过标准 HTTPS POST 向客户预设接收端点实时推送平台内重要状态变更。所有出站 Webhook 均携带 `X-CN-Webhook-Sig`（HMAC-SHA256 签名）及唯一事件 ID `eventId`，便于接收端验签和幂等去重。

| 事件分类 | 事件名称（Event Type） | 触发时机与业务含义 |
|---|---|---|
| 工作流运行 | `workflow.execution.started` | 工作流实例开始调度执行 |
| 工作流运行 | `workflow.execution.completed` | 工作流全部节点成功执行完毕（含输出摘要） |
| 工作流运行 | `workflow.execution.failed` | 节点耗尽重试后整体失败，附带 `errorCode` 与失败节点 ID |
| 工作流运行 | `workflow.approval.pending` | 流程进入 `SUSPENDED` 挂起态等待人工审批 |
| 工作流运行 | `workflow.approval.decided` | 审批人提交通过/驳回决策 |
| 连接器同步 | `connector.sync.succeeded` | 定时全量/增量任务完成并汇报本次写入行数 |
| 连接器同步 | `connector.sync.paused_schema` | 因源端字段结构变化命中 `STRICT_FAIL` 自动暂停 |
| 连接器同步 | `connector.cdc.lag_high` | 实时 CDC 复制延迟超过 60 秒触发告警事件 |
| 知识库索引 | `kb.document.indexed` | 文档完成解析、切片、向量化与全文建索引，已可被检索 |
| 知识库索引 | `kb.document.failed` | 文档解析失败（如加密 PDF、文件损坏） |
| 硬件网关 | `gateway.status.offline` | NexusBox 超过 90 秒未发送心跳进入离线状态 |
| 硬件网关 | `gateway.status.online` | NexusBox 断网重连恢复在线并开始续传本地缓存 |
| 硬件网关 | `gateway.ota.rolled_back` | OTA 升级健康检查失败已触发自动回滚 |
| 账务与配额 | `billing.quota.warning_80` | 当月免费额度或资源包余量消耗达到 80% 预警线 |
| 账务与配额 | `billing.quota.exhausted` | 当月配额用尽（触发按量超额或硬熔断） |
| 账务与配额 | `billing.grace_period.entered` | 组织逾期未续费进入只读宽限期 |
| 安全审计 | `security.key.rotated` | API 密钥执行轮转或被管理员提前吊销 |
| 安全审计 | `security.sso.scim_deprovisioned` | 通过 SCIM 同步吊销了离职员工账号 |

## 2. 投递超时、指数退避与 50 次熔断机制

1. **严格 5 秒响应超时**：云枢投递引擎等待客户服务端返回 HTTP `2xx`（推荐 `200` 或 `204`）的最长超时时间为 **5 秒**。请务必在接收端收到并验签入队后立刻返回 `200 OK`，再异步消费处理业务逻辑。
2. **6 次指数退避重试序列**：若投递超时、连接失败或返回非 `2xx` 状态码，系统按固定时间间隔自动重投 **最多 6 次**：
   * 第 1 次重试：**10 秒后**
   * 第 2 次重试：**30 秒后**
   * 第 3 次重试：**2 分钟后**
   * 第 4 次重试：**10 分钟后**
   * 第 5 次重试：**30 分钟后**
   * 第 6 次重试：**2 小时后**（6 次全部失败后该单条事件转入 Webhook 失败日志，可手动补发）
3. **自动熔断保护（Circuit Breaker）**：当同一个 Webhook 订阅地址 **连续 50 次投递全部失败**（跨越不同事件），平台将自动把该订阅置为 `CIRCUIT_OPEN`（熔断挂起，错误码 `60202`）并向管理员发送告警邮件，防止长期失效的外部地址拖垮出站投递队列。修复接收端服务后，管理员在控制台点击「重置熔断」即可恢复投递。

## 3. 安全防护与载荷示例

为防范服务端请求伪造（SSRF），公有云 Webhook URL **严禁填写**回环地址（`127.0.0.1`、`localhost`）、内网保留 IP（`10.0.0.0/8`、`172.16.0.0/12`、`192.168.0.0/16`）以及云厂商元数据地址（`169.254.169.254`），配置校验阶段直接拒绝并抛出 `60203`。

```json
{
  "eventId": "evt_20261215_a91d2201",
  "eventType": "workflow.execution.failed",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-15T09:42:11Z",
  "data": {
    "workflowId": "wf_order_sync_01",
    "executionId": "exec_8812031",
    "failedNodeId": "node_sap_push",
    "errorCode": "504",
    "retryCount": 5
  }
}
```
""",
    },
    {
        "filename": "C05-官方SDK版本兼容与生命周期表.md",
        "kind": "md",
        "content": """# 官方 SDK 版本兼容与生命周期支持表

> 文档编号：CN-API-SDK-05
> 维护责任方：云枢智联开放平台生态组

## 1. 四大官方语言 SDK 支持矩阵

官方 SDK 已内置 `HMAC-SHA256` 自动签名、`Idempotency-Key` 注入、`42903` 智能退避重试以及 `Webhook` 验签工具函数，强烈建议生产集成优先选用官方维护包。

| 语言 | 官方包名称 | 当前最新稳定版 | 最低运行时要求 | 对应 OpenAPI 协议 | 生命周期状态 |
|---|---|---|---|---|---|
| Java | `com.cloudnexus:cloudnexus-sdk-java` | `v3.4.2` | **JDK 17+**（完全兼容 JDK 21 虚拟线程） | OpenAPI v3 | Active（推荐生产使用） |
| Python | `cloudnexus-sdk` (PyPI) | `v3.3.0` | **Python 3.10+**（含 `asyncio` 异步客户端） | OpenAPI v3 | Active（推荐生产使用） |
| Node.js / TS | `@cloudnexus/sdk` (npm) | `v3.2.5` | **Node.js 18 LTS+**（原生 `fetch`，含完整 `.d.ts`） | OpenAPI v3 | Active（推荐生产使用） |
| Go | `github.com/cloudnexus/cloudnexus-go` | `v3.1.4` | **Go 1.21+** | OpenAPI v3 | Active（推荐生产使用） |

## 2. 历史旧版 SDK（v2.x 系列）停止维护通知

* **`v2.x` 系列 SDK（对应 OpenAPI v2）** 已于 **2026-06-30** 进入仅安全修复期（Maintenance Mode），不再适配 2026-10 新增的错误码 `42909` 与新流控头格式。
* **`v2.x` 系列彻底终止支持日期（EOL）为 2027-03-31**，届时 OpenAPI v2 部分兼容路由也将逐步下线，请仍在使用 `v2.x` 的项目尽早按照《API 变更日志》（`C09`）完成迁移升级。
* **`v1.x` 系列 SDK** 已随 OpenAPI v1 匿名接口于 **2026-06-01** 正式彻底退市，不可继续使用。

## 3. SDK 内置重试与超时默认参数

所有 `v3.x` 官方 SDK 默认配置如下（支持初始化客户端时覆写）：
* 连接超时（`connectTimeout`）：`5,000 ms`
* 读取超时（`readTimeout`）：`30,000 ms`（流式知识问答与大批量导入接口自动放宽至 `120,000 ms`）
* 自动重试策略：仅对连接超时、HTTP `429`（排除 `42909`）及 `502`/`503`/`504` 自动重试最多 **3 次**，自动读取服务端 `Retry-After` 响应头控制间隔。
""",
    },
    {
        "filename": "C06-私有化网关本地API与串口调试手册.md",
        "kind": "md",
        "content": """# NexusBox 边缘网关本地 API 与串口调试手册

> 文档编号：CN-API-EDGE-06
> 适用设备：`NB-100`（已停售存量设备）、`NB-200Pro`、`NB-500Rack`

## 1. 本地维护端口与网络拓扑

在现场弱网、断网或尚未打通企业外网白名单的初始化安装阶段，现场实施工程师可以通过局域网直连网关管理网口（`ETH0 / MGMT`）的本地管理服务完成初始化配置与故障诊断：

* **本地管理端口与协议**：`HTTPS` 监听 **`19443` 端口**（如 `https://192.168.10.250:19443`），出厂自带自签名初始维护证书；正式绑定云端后强制切换为 **mTLS 客户端证书双向校验**。
* **本地管理页面默认口令**：首次上电激活前需使用设备底部铭牌贴纸印制的 `8 位随机出厂 PIN 码` 登录，激活绑定云枢组织后该出厂 PIN 码立即作废，后续本地运维需从云端控制台下载临时一次性授权票据（有效期 2 小时）。

## 2. 串口（Console / UART）硬件调试规范

当网关因错误配置静态 IP、网关地址填错或断网导致局域网也无法 Ping 通时，可使用随机附带的 RJ45-to-USB 串口线（`NB-100` 为 Type-C 串口）接入现场笔记本电脑进入救援终端（Rescue CLI）：

| 参数项 | 标准配置值 | 说明 |
|---|---|---|
| 波特率（Baud Rate） | **115200** | 必须严格匹配，否则终端显示乱码 |
| 数据位 / 校验位 / 停止位 | **8N1**（8 数据位，无校验，1 停止位） | 流控（Flow Control）设为 `None` |
| 常用救援命令 | `cn-gw status` / `cn-gw net reset` / `cn-gw ntp sync` | 仅提供受限 CLI 菜单，不开放底层 Root Shell |

## 3. 本地只读诊断 API 与日志打包命令

本地 API 仅开放状态查看、时钟校准与诊断包导出，**严禁通过本地 API 修改业务采集规则或导出已加密缓存数据明文**：

```bash
# 导出最近 24 小时脱敏诊断包（含 mTLS 握手日志、磁盘缓存水位、采集线程栈）
curl -k --cert client.crt --key client.key \\
  "https://192.168.10.250:19443/local/v1/diagnostics/bundle?hours=24" \\
  -o nexusbox-diag-bundle.tar.gz

# 查看当前时钟偏移量（解决错误码 50307 的关键指标）
curl -k --cert client.crt --key client.key \\
  "https://192.168.10.250:19443/local/v1/system/clock-status"
```

若 `clock-status` 返回 `skewSeconds` 绝对值大于 `300`，云端接入必然抛出 **`50307` (`GATEWAY_CERT_CLOCK_SKEW`)** 错误码。此时请在防火墙放行网关到企业内网 NTP 服务器或公网 `UDP 123` 端口，并在救援 CLI 执行 `cn-gw ntp sync --server ntp.aliyun.com` 强制校时。
""",
    },
    {
        "filename": "C07-幂等性设计与批量写入最佳实践.md",
        "kind": "md",
        "content": """# 幂等性设计与批量写入最佳实践

> 文档编号：CN-API-IDEM-07
> 适用端点：所有 `POST` / `PUT` / `PATCH` 写操作与 `/v3/records/batch`

## 1. `Idempotency-Key` 幂等保障协议

在金融对账、ERP 订单同步或移动网络不稳定场景下，客户端极易因超时触发重复提交。云枢智联支持在写请求 Header 中传入 `Idempotency-Key`（建议使用业务单据唯一号 + 动作类型组合或 UUID v4，长度不超过 128 字符）：

1. **缓存有效期**：服务端将首个请求的执行状态码、完整响应 Body 及请求参数 SHA-256 指纹缓存在 Redis 集群中，**TTL 固定为 24 小时**。
2. **命中同参数重放**：在 24 小时内使用相同 `Idempotency-Key` 且请求体完全一致再次发送时，服务端**不会重复触发工作流或重复扣减工作流配额**，直接返回首次的确定性结果，并在响应头补充 `X-Idempotent-Replayed: true`。
3. **参数冲突拦截（`60101`）**：若同一 `Idempotency-Key` 携带了不同内容的 Body（例如把订单金额从 100 改成了 200），网关将立刻拦截并返回 **`409 Conflict`（错误码 `60101`）**，防止业务数据静默错乱。
4. **并发在飞拦截（`60102`）**：如果首次请求仍在服务端执行尚未落库，第二个同 Key 请求到达时会直接返回 **`409`（错误码 `60102`）**，提示客户端等待 1～3 秒后重试获取结果。

## 2. 批量写入接口（`/v3/records/batch`）规范

为提高吞吐并节省 QPS 配额，向云枢内置数据表或连接器缓冲队列推数时应使用批量端点：

* **单批次硬上限**：单次 HTTP 请求数组内最多包含 **500 条记录**，且整体请求 Body 不得超过 **4 MB**（超出直接拦截并抛出 `60103`）。
* **部分成功处理（HTTP `207 Multi-Status`）**：批量写入默认采用「非全量回滚、逐条原子校验（Best-Effort Batch）」模式（可通过 `?atomic=true` 切换为全成功或全回滚事务模式）。默认模式下如果 500 条里有 497 条合法、3 条字段类型错误，接口返回 HTTP **`207`** 及错误码 `60104`：

```json
{
  "code": "60104",
  "total": 500,
  "succeeded": 497,
  "failed": 3,
  "errors": [
    { "index": 14, "recordId": "ORD-1015", "reason": "field 'amount' must be positive decimal" },
    { "index": 208, "recordId": "ORD-1209", "reason": "missing required field 'currency'" },
    { "index": 491, "recordId": "ORD-1492", "reason": "invalid ISO timestamp" }
  ]
}
```

客户端只需根据 `errors[].index` 挑出这 3 条记录修正后补传即可，切忌把 500 条整包全部重发。
""",
    },
    {
        "filename": "C08-审计日志导出Schema与SIEM对接.md",
        "kind": "md",
        "content": """# 审计日志导出 Schema 与 SIEM 安全对接指南

> 文档编号：CN-API-AUDIT-08
> 适用版本：全版本提供 Web 查看；`Pro` 支持 CSV 导出（90 天）；`Enterprise`（365 天）与 `Ultimate`（1,825 天）支持实时外发 SIEM。

## 1. 审计日志核心 JSON Schema 定义

云枢智联所有管理控制面变更（登录、权限调整、密钥轮转、工作流发布、知识库文档增删、账单支付与模型路由切换）均生成不可篡改的结构化审计事件：

| 字段名 | 类型 | 说明与示例 |
|---|---|---|
| `auditId` | String | 全局唯一审计流水号，如 `aud_20261215_901827` |
| `timestamp` | String (ISO-8601) | 精确到毫秒的 UTC 时间戳 |
| `tenantId` | String | 所属组织 ID |
| `actor` | Object | 包含 `userId`、`email`、`role`、`authType`（`SSO` / `API_KEY` / `PASSWORD`） |
| `sourceIp` | String | 真实客户端出口 IP（含经可信代理透传校验后的 IP） |
| `action` | String | 标准化操作动词，如 `kb.document.delete`、`billing.pack.purchase`、`iam.role.grant` |
| `resource` | Object | 受影响对象类型与 ID（如 `{"type": "workflow", "id": "wf_0192"}`） |
| `result` | String | `SUCCESS` / `DENIED` / `ERROR` |
| `digestSha256` | String | 请求载荷摘要哈希，**绝不记录密码、API Secret 明文与上传文件全文内容** |

## 2. 支持对接的企业级 SIEM 与日志中心

`Enterprise` 及 `Ultimate` 组织内的 `SEC_ADMIN` 可在「安全中心 -> 审计流投递」配置免代码实时推送，平台支持以下 4 种传输通道（出站延迟 < 5 秒）：
1. **阿里云日志服务（SLS）**：通过跨账号 RAM Role 授权直接写入指定 Project/Logstore。
2. **Splunk HEC（HTTP Event Collector）**：支持配置主备双 HEC 节点与自签 TLS CA 证书校验。
3. **标准 Syslog（RFC 5424 over TLS）**：面向企业内部自建 ELK、QRadar 或绿盟日志审计平台。
4. **AWS S3 / 阿里云 OSS 归档转储**：每小时按 `YYYY/MM/DD/HH/` 分区生成一份 `.jsonl.gz` 加密归档文件，并附带 `.sha256` 校验清单，便于合规外审抽查。

## 3. 合规留存周期与不可删除承诺

* 审计日志留存上限随版本严格区分：`Starter` **7 天**、`Pro` **90 天**、`Enterprise` **365 天**、`Ultimate` **1,825 天（5 年）**。
* 为满足等保三级与 SOC2 审计独立性要求，**任何组织角色（包括 `ORG_OWNER` 与 `SEC_ADMIN`）在订购期内均无权手动删除或局部修改已生成的审计记录**。仅在组织整体退订并完整走完宽限期及 30 天冷归档后，才随租户整体物理擦除销毁。
""",
    },
    {
        "filename": "C09-开放平台API变更与字段废弃日志.txt",
        "kind": "txt",
        "content": """云枢智联（CloudNexus）开放平台 API 变更与字段废弃日志
文档编号：CN-API-CHANGELOG-09
更新至：2026-12-10（平台主版本 v4.12）

================================================================
[2026-10-08] v4.10 API 变更与限流策略修正同步
================================================================
1. 新增错误码 42909 (AI_TOKEN_DAILY_CIRCUIT_BREAKER)：
   - 触发条件：组织单日消耗内置 AI Token 达到管理员设置的每日预算上限。
   - HTTP 状态码：429；JSON 字段 retryable 固定为 false。
2. 调整 Enterprise 企业版 API 突发限流倍率：
   - 变更前：稳态 500 QPS，突发 1.5x（750 QPS）。
   - 变更后：稳态 500 QPS，突发提升至 2.0x（1,000 QPS），突发窗口最长 10 秒。
   - 参考公告：E08-API错误码42903与限流策略十月修正说明.md。
3. 响应头新增 X-RateLimit-Burst-Remaining 字段，用于指示突发令牌桶剩余额度。

================================================================
[2026-08-15] v4.8 海外地域计费字段与结算接口调整
================================================================
1. 账单查询接口 GET /v3/billing/invoices/{month} 返回字段变更：
   - 新增 regionSurchargeAmount（地域算力附加费总额，仅 ap-sg-1 与 eu-de-1 非零）。
   - 新增 currency 字段（CNY / USD）。
   - 明确基础席位费行项目 surchargeRate 恒为 0.00，仅按量超额行项目为 0.15。

================================================================
[2026-07-01] v4.6 Q3 计费口径变更与旧版字段废弃
================================================================
1. 计费预览接口 /v3/billing/estimate 中 AI Token 超额计算基数调整：
   - 新签约及到期续费组织按 0.12 元 / 1,000 tokens 估算。
   - 2026-07-01 前签署且仍在合约期内的锁定老客户，响应对象新增 grandfatheredRate: 0.08 标识字段。
2. 正式废弃 OpenAPI v2 以下旧字段（将于 2027-03-31 随 v2.x SDK 一并彻底移除）：
   - 废弃 workflow.run_count_total -> 请改用 workflow.monthly_billable_runs
   - 废弃 tenant.grace_days (旧值恒返回 30) -> 请改用 tenant.effective_grace_days (Pro=7, Enterprise=15)
   - 废弃 auth.api_secret_header (旧明文传参方式) -> 必须全面迁移至 HMAC-SHA256 签名请求头 X-CN-Signature

================================================================
[2026-06-01] v4.4 接口下线通告
================================================================
1. 彻底关闭匿名状态接口 GET /v1/public/status，未携带 X-CN-Key 的调用统一返回 HTTP 401 (10001)。
2. 批量写入接口 POST /v3/records/batch 收紧校验：单次最大 500 条记录且 Body <= 4MB，部分失败返回 HTTP 207 (60104)。

================================================================
[2026-03-15] v4.2 历史组件移除通告
================================================================
1. Legacy SOAP 1.1 Bridge 连接器驱动已从官方运行时镜像中彻底删除，涉及调用会返回错误码 40503 (LEGACY_SOAP_REMOVED)。
2. 已于 2025-12-31 下线的 Flash 监控大盘旧分享链接统一返回 HTTP 410 Gone (60402)。
""",
    },
]
