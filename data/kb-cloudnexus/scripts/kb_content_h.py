"""Group H：深度工程集成指南、行业方案、函数参考与字段映射（H01 - H10）。"""

from __future__ import annotations

_EXPR_FUNCTIONS: list[tuple[str, str, str, str]] = [
    ("jsonPath(obj, path)", "JSON/对象", "使用标准 JSONPath 语法提取嵌套数组或字段，如 `jsonPath($nodes.erp.body, '$.orders[*].sku')`。", "若路径无匹配返回空数组 `[]`，不抛出空指针异常。"),
    ("getOrDefault(obj, path, fallback)", "JSON/对象", "安全读取深层嵌套键值，若为 `null` 或缺失则返回默认值 `fallback`。", "常用于防止上游 Webhook 字段偶发缺失导致 `30201` 报错。"),
    ("pickKeys(obj, keysArray)", "JSON/对象", "仅保留对象中指定的白名单字段，剔除多余冗余属性以减小向下游传输体积。", "对缩小沙箱输出体积（防 `30405`）非常有效。"),
    ("omitKeys(obj, keysArray)", "JSON/对象", "剔除敏感字段（如 `password`、`token`、`idCard`）后返回新对象。", "建议在向第三方 Webhook 转发业务事件前强制调用。"),
    ("mergeObjects(obj1, obj2)", "JSON/对象", "浅合并两个对象，同名字段由右侧 `obj2` 覆盖左侧。", "如需深度合并请改用 `deepMerge(obj1, obj2)`。"),
    ("deepMerge(obj1, obj2)", "JSON/对象", "递归合并嵌套字典对象，数组默认采用覆盖而非拼接。", "嵌套最大深度限制 16 层。"),
    ("flattenArray(nestedArray)", "数组/集合", "将二维数组拍平为一维数组，便于送入 `ForEach` 迭代节点。", "超过版本 `ForEach` 上限（Pro 500 / Enterprise 5,000）前请配合 `chunkArray`。"),
    ("chunkArray(arr, size)", "数组/集合", "将大数组按指定条数 `size` 切片为二维分批数组，如 `chunkArray(items, 500)`。", "配合 `/v3/records/batch` 单批 500 条上限使用是最佳实践。"),
    ("uniqueBy(arr, key)", "数组/集合", "依据指定字段对对象数组去重，默认保留首次出现的元素。", "空值键统一归并为一个去重键。"),
    ("groupBy(arr, key)", "数组/集合", "按指定字段将对象数组分组返回键值映射字典。", "适合订单列表按 `warehouseCode` 拆单汇总。"),
    ("sumBy(arr, key)", "数学/统计", "对对象数组中指定数值字段求和，自动跳过 `null` 项并保留原始浮点/十进制精度。", "涉及金额统计推荐后续配合 `roundDecimal(val, 2)`。"),
    ("roundDecimal(num, scale)", "数学/统计", "基于银行家舍入法（HALF_EVEN）或指定精度四舍五入，消除 IEEE-754 浮点误差。", "账务退款与阶梯超额试算核心函数。"),
    ("formatCurrency(num, currency)", "数学/统计", "格式化货币显示，如 `formatCurrency(1980.5, 'CNY')` 输出 `¥1,980.50`。", "仅用于消息展示，切勿把带逗号字符串再送入数值计算。"),
    ("nowTimestamp(unit)", "日期/时间", "获取当前时间，`unit` 可传 `'s'`（10 位 Unix 秒）或 `'ms'`（13 位毫秒）。", "生成 `X-CN-Timestamp` 时必须传 `'s'`，否则会报 `10008`。"),
    ("formatDate(ts, pattern, tz)", "日期/时间", "将时间戳按指定格式与时区格式化，如 `formatDate(ts, 'yyyy-MM-dd HH:mm:ss', 'Asia/Shanghai')`。", "默认时区为组织所在地区时区，中国内地为 `UTC+8`。"),
    ("dateDiffDays(startIso, endIso)", "日期/时间", "计算两个 ISO 日期之间的精确自然日天数差（向上取整或精确浮点可选）。", "常用于判断订单是否处于 7 天退款窗或 30 天 DOA 窗口。"),
    ("addDays(isoDate, days)", "日期/时间", "在指定日期基础上增减天数（传负数表示往前推）。", "用于计算宽限期截止日与冷归档预警日。"),
    ("trimAll(str)", "字符串", "去除首尾空白字符（含全角空格、制表符、换行符）。", "清洗 Excel/CSV 导入脏数据时必用。"),
    ("replaceRegex(str, pattern, repl)", "字符串", "按 RE2 正则引擎执行替换（天然免疫恶意正则回溯攻击 ReDoS）。", "不支持向后引用断言 Lookbehind。"),
    ("splitToArray(str, sep)", "字符串", "按分隔符切分字符串为数组，自动过滤末尾多余空元素可选。", "常见于把逗号分隔的标签串转为数组。"),
    ("urlEncode(str)", "编码/安全", "执行 RFC 3986 标准百分比编码，用于手工构造查询参数串。", "计算 OpenAPI `SORTED_QUERY_STRING` 时可直接使用。"),
    ("base64Encode(str) / base64Decode(str)", "编码/安全", "标准 UTF-8 Base64 编解码。", "不建议对超 2MB 大附件在表达式内直接解码。"),
    ("sha256Hex(str)", "编码/安全", "计算输入字符串的 SHA-256 小写十六进制摘要（64 字符）。", "配合空字符串生成 `e3b0c442...` 哈希。"),
    ("hmacSha256(payload, secret)", "编码/安全", "计算 HMAC-SHA256 签名，密钥请务必引用 `$secrets.XXX` 保险箱变量。", "审计日志与执行快照中自动对第二参数掩码脱敏。"),
    ("maskPhone(phone)", "脱敏合规", "保留手机号前 3 后 4 位，中间替换为 `****`。", "仅对 11 位中国大陆手机或国际带区号号码有效。"),
    ("maskIdCard(idCard)", "脱敏合规", "保留身份证前 4 后 4 位，中间替换为 `**********`。", "遵守等保三级与隐私脱敏要求。"),
    ("maskEmail(email)", "脱敏合规", "保留邮箱前缀首末字符与域名，中间替换为 `***`。", "如 `zhangsan@corp.com` -> `z***n@corp.com`。"),
    ("isValidEmail(str) / isValidPhone(str)", "数据校验", "校验基础格式合法性，返回布尔值 `true/false`。", "可用于条件分支过滤非法客户线索。"),
    ("uuidV4()", "工具函数", "生成密码学安全的随机 UUID v4 字符串。", "适合充当 `X-CN-Nonce` 与 `Idempotency-Key`。"),
    ("coalesce(v1, v2, ...)", "工具函数", "顺序返回第一个非 `null` 且非空字符串的备选参数。", "在多渠道字段归一化映射中极为常用。"),
]

_TYPE_MAPPINGS: list[tuple[str, str, str, str, str, str]] = [
    ("TINYINT(1) / BIT(1)", "BOOLEAN", "BOOL", "UInt8 / Bool", "Boolean", "MySQL `TINYINT(1)` 默认按布尔映射；若实际存状态码 `0/1/2` 需在映射页关闭 `tinyint1AsBool`。"),
    ("INT / INTEGER", "INTEGER / INT4", "NUMBER(10)", "Int32", "Int", "四字节有符号整数，范围 -2^31 ~ 2^31-1。"),
    ("BIGINT UNSIGNED", "NUMERIC(20,0)", "NUMBER(20)", "UInt64", "Long / Decimal", "由于 Java/PG 不原生支持无符号 64 位整型，自动升宽为 `NUMERIC(20)` 防止溢出变负数。"),
    ("DECIMAL(p, s)", "NUMERIC(p, s)", "NUMBER(p, s)", "Decimal(p, s)", "Decimal", "最高支持 38 位有效数字；禁止降级映射为 Double/Float 引起金额精度丢失。"),
    ("FLOAT / DOUBLE", "DOUBLE PRECISION", "BINARY_DOUBLE", "Float64", "Double", "IEEE-754 浮点数；若遇到 `NaN`/`Infinity`，默认转为 `NULL` 或触发告警。"),
    ("VARCHAR(n) / NVARCHAR", "VARCHAR(n) / TEXT", "VARCHAR2 / NVARCHAR2", "String", "String", "达梦 DM8 与 Oracle 字符字节长度注意：中文 UTF-8 占 3 字节，目标建表推荐按原字节 3 倍或字符语义建列。"),
    ("TEXT / LONGTEXT / CLOB", "TEXT", "CLOB", "String", "String", "单字段超过 1 MB 的超大文本建议在连接器开启大字段截断或旁路对象存储引用。"),
    ("JSON / JSONB", "JSONB", "CLOB / JSON (21c+)", "String / JSON", "Map / Object", "支持在中间清洗节点直接用 `jsonPath` 拆解展开为扁平结构化列。"),
    ("DATE", "DATE", "DATE (截断时分秒)", "Date32", "LocalDate", "纯日期类型，不带时区偏移转换。"),
    ("DATETIME / TIMESTAMP", "TIMESTAMPTZ", "TIMESTAMP WITH TIME ZONE", "DateTime64(3)", "Instant (UTC)", "跨地域（如 `ap-sg-1` 与 `cn-hz-1`）同步时统一内部转为 UTC 毫秒戳再按目标库会话时区落盘。"),
    ("BLOB / BYTEA / BINARY", "BYTEA", "BLOB", "String (Base64)", "Bytes / Base64", "CDC 默认禁止同步大二进制 BLOB（> 512KB）以免撑爆 Kafka/内存队列。"),
    ("ARRAY<T> (PG/CK)", "T[]", "JSON Array VARCHAR2", "Array(T)", "List<T>", "目标端若为传统关系型库（如 MySQL），默认序列化为标准 JSON 数组字符串存入 `JSON` 或 `TEXT` 列。"),
    ("ENUM('A','B')", "VARCHAR(64)", "VARCHAR2(64)", "Enum8 / String", "String", "防止源表后续追加 ENUM 枚举值导致目标端插入报错，一律转为字符串存储。"),
    ("UUID", "UUID", "RAW(16) / VARCHAR2(36)", "UUID", "String (UUID)", "统一采用 36 位带连字符小写标准格式。"),
    ("GEOMETRY / POINT", "TEXT (WKT / GeoJSON)", "SDO_GEOMETRY / CLOB", "String (GeoJSON)", "GeoJSON", "空间坐标默认统一转为 RFC 7946 GeoJSON 字符串，便于跨异构数仓消费。"),
]


def _build_h01_mapping() -> str:
    rows = [
        "| 源端 MySQL/通用类型 | PostgreSQL 目标类型 | Oracle / 达梦 DM8 类型 | ClickHouse / StarRocks 类型 | 引擎内部中间类型 | 精度防坑与跨库映射说明 |",
        "|---|---|---|---|---|---|",
    ]
    for m, p, o, c, mid, note in _TYPE_MAPPINGS:
        rows.append(f"| `{m}` | `{p}` | `{o}` | `{c}` | `{mid}` | {note} |")

    detail_blocks = []
    for idx, (m, p, o, c, mid, note) in enumerate(_TYPE_MAPPINGS, start=1):
        detail_blocks.append(
            f"### {idx}. `{m}` 跨库映射细则\n"
            f"- **标准目标链路**：`{m}` → 内部标准化 `{mid}` → PG `{p}` / Oracle `{o}` / 数仓 `{c}`。\n"
            f"- **工程注意事项**：{note}\n"
        )

    return (
        """# 连接器全平台字段类型映射与精度无损转换规范

> 文档编号：CN-DATA-MAP-H01
> 适用范围：Connector Hub 全量抽取、水位线增量与实时 CDC 任务（`Pro` / `Enterprise` / `Ultimate`）

## 1. 跨异构数据库统一数据类型映射矩阵

云枢智联连接器引擎内部采用强类型中间表示（CloudNexus Canonical Type System, CN-CTS），确保源端从 MySQL、PostgreSQL、Oracle、达梦 DM8 流向 ClickHouse、StarRocks 或目标业务库时，金额精度不丢失、时区不漂移、无符号大整数不溢出。

"""
        + "\n".join(rows)
        + """

## 2. 四大高频数据转换事故与治理方案

1. **MySQL 零值日期（`0000-00-00 00:00:00`）写入 PostgreSQL 报错**：
   * MySQL 历史旧表允许非法全零日期，但 PostgreSQL 与 ClickHouse 会直接拒绝写入导致整个微批失败。
   * **内置开关**：在连接器高级参数勾选 `convertZeroDateTimeToNull=true`（默认已开启），引擎自动将全零日期清洗为 `NULL` 落盘。
2. **金额字段被上游定义成 `DOUBLE` 后出现 `19.999999999998`**：
   * 在字段映射页可将源端浮点数列显式标记为 `CAST_TO_DECIMAL(18, 4)`，引擎在进入中间层前先按四舍五入截断后再按定点数传输。
3. **达梦 DM8 与 Oracle 字符集长度截断**：
   * 当源库 MySQL `VARCHAR(100)` 使用 `utf8mb4` 存储 100 个汉字时，实际需要 300～400 字节。若目标 Oracle 建表沿用 `VARCHAR2(100 BYTE)` 必然报 `ORA-12899` 长度超限。开启连接器「自动按字符语义建表（`CHAR` 语义或 3 倍字节扩容）」即可彻底根治。
4. **时区隐式偏移 8 小时**：
   * 常见于源库为 `DATETIME`（无时区概念）但业务实际按北京时间写入、而同步任务运行节点位于新加坡或法兰克福。连接器要求显式指定 `sourceTimezone`（如 `Asia/Shanghai`），不可留空由系统猜本地时区。

## 3. 各类型详尽转换规则附录

"""
        + "\n".join(detail_blocks)
    )


def _build_h06_expr_ref() -> str:
    rows = [
        "| 函数签名 | 所属分类 | 核心功能与典型示例 | 边界与空值行为 |",
        "|---|---|---|---|",
    ]
    for sig, cat, desc, edge in _EXPR_FUNCTIONS:
        rows.append(f"| `{sig}` | {cat} | {desc} | {edge} |")

    details = []
    for idx, (sig, cat, desc, edge) in enumerate(_EXPR_FUNCTIONS, start=1):
        details.append(
            f"#### {idx}. `{sig}`（分类：{cat}）\n"
            f"- **作用描述**：{desc}\n"
            f"- **异常与边界行为**：{edge}\n"
        )

    return (
        """# FlowEngine 工作流表达式语言与内置函数完整参考手册

> 文档编号：CN-FLOW-EXPR-H06
> 适用版本：v4.6 ～ v4.12（全版本表达式引擎通用，无需消耗代码沙箱配额）

## 1. 表达式引擎概述与执行上限

FlowEngine 内置轻量级纯内存表达式求值器（基于沙箱安全子集编译），**在节点参数映射中直接求值，不占用 Python/JS 代码沙箱执行时间与 128MB/512MB 沙箱内存**，因此哪怕是 `Starter` 免费版也可无限制使用内置表达式完成大部分字段转换、条件分支与 HMAC 签名拼装。

* 单条表达式长度上限：**4,096 字符**
* 单次求值超时熔断：**100 ms**（防止恶意嵌套计算卡死调度线程）
* 空安全链式访问：支持 `?.` 安全导航符与 `??` 空合并操作符（如 `$nodes.http_1.body?.customer?.vipLevel ?? 'NORMAL'`）。

## 2. 内置 30 个核心标准函数速查表

"""
        + "\n".join(rows)
        + "\n\n## 3. 函数逐条详细说明书\n\n"
        + "\n".join(details)
    )


DOCUMENTS_H: list[dict] = [
    {
        "filename": "H01-连接器字段映射与数据类型转换大全.md",
        "kind": "md",
        "content": _build_h01_mapping(),
    },
    {
        "filename": "H02-制造业MES与NexusBox车间数采架构实战.md",
        "kind": "md",
        "content": """# 制造业车间 MES 与 NexusBox 边缘网关数采架构实战指南

> 文档编号：CN-SOL-MFG-H02
> 适用行业：汽车零部件、新能源电池产线、精密加工与电子装配工厂

## 1. 典型车间网络隔离痛点与云枢方案拓扑

现代制造车间普遍将 OT（运营技术）生产网与企业办公 IT 网物理或防火墙严格隔离：PLC 控制器（西门子 S7、三菱 MC、Modbus TCP、OPC UA 网关）严禁暴露至互联网，且不允许外网服务反向推送控制命令。
云枢智联推荐的标准三层拓扑如下：
1. **现场 OT 层**：PLC / CNC 机床 / 贴片机通过车间二层交换机接入 `NexusBox` 南向业务网口（`ETH1/ETH2`）。
2. **边缘网关层**：推荐产线核心工段部署 `NB-200Pro`（支持 **-10°C ～ 55°C** 无风扇工业宽温铝壳，适配无空调机柜环境），大型总装车间或百台设备汇聚机房部署 `NB-500Rack`。网关通过**只读采集协议**以 100ms～1s 间隔采集设备节拍、良率、温度与报警码。
3. **云端协同层**：网关通过管理口（`ETH0`）仅出站建立 `TCP 443 TLS 1.3` mTLS 加密隧道至云端，经 FlowEngine 清洗聚合后实时写入集团 ERP / 飞书异常告警群 / ClickHouse 质量追溯数仓。

## 2. 网关选型与断网缓存容量测算公式

现场断网（例如厂区施工挖断光缆或运营商专线割接）时，网关本地 SSD 必须完整兜底缓存待传数据：

```text
每日缓存占用空间 (GB) = 点位数 × 采集频率(Hz) × 单条JSON压缩后字节数(约 45B) × 86,400 / 1024^3
```

**实战测算案例**：某电池极片涂布车间共接入 40 台设备（合计 2,400 个传感器点位），按 `1 Hz`（每秒 1 次）频率采集：
* 每日原始增量压缩落盘体积 = `2400 × 1 × 45 × 86400 ≈ 9.33 GB / 天`。
* 选用 `NB-200Pro`（配备 **512 GB NVMe SSD**，扣除系统与预留空间约 420 GB 可用缓存）：理论上可极端支撑长达 **45 天** 断网不丢数（在更高并发 80 路满载场景下保底标称 **72 小时** 断网缓冲）。
* **反例警示**：若老厂仍在使用已停售的 `NB-100`（仅 64 GB eMMC 且受限于 15 路并发），一旦发生全天 24 小时断网且采集频率较高，极易瞬间写满触发 `50201` 停写！此类产线强烈建议利用官方 **¥600/台以旧换新补贴**（`E10`）升级至 `NB-200Pro`。

## 3. 车间部署常见防踩坑清单

1. **防误触 PLC 停机红线**：向工厂 IT 与设备科出示《产品边界与安全规格》（`A10` / `C01` 码 `50103`），证明 `NexusBox` 在硬件内核级仅保留只读功能码，绝不存在误写入 PLC 寄存器导致产线飞车的安全隐患，可大大加速安全评审过会。
2. **车间内网断网无法连公网 NTP 怎么办？**：提前向车间网管申请放通内网核心交换机或域控服务器的 `UDP 123` 校时源（或向防火墙申请唯一外网白名单放通 `ntp.aliyun.com:123`），杜绝网关漂移超 300 秒报 `50307` 掉线。
3. **质保采购搭配建议**：如果工厂采购 `Enterprise` 企业版年框（随赠 1 台 `NB-200Pro`）并加购 5 台 `NB-200Pro`，在 2026-10-01 修正案（`E02`）下全部 6 台主机均享 **24 个月质保 + 30 天 DOA 换新 + 免押金 48h 备件先行**，彻底免除工厂停线等修烦恼；只需自己备 1～2 只 ¥260 的备用电源适配器应对 6 个月配件期满损耗即可。
""",
    },
    {
        "filename": "H03-跨境电商多节点ERP同步与合规对账方案.md",
        "kind": "md",
        "content": """# 跨境电商多地域节点 ERP 同步与合规对账解决方案

> 文档编号：CN-SOL-ECOM-H03
> 适用场景：独立站（Shopify / WooCommerce）+ 亚马逊/TikTok Shop + 国内金蝶/用友 ERP 业财一体化

## 1. 架构痛点与地域选型策略

跨境卖家通常面临三大挑战：① 欧美消费者个人收货地址受 **GDPR** 严格保护，不可无脱敏直接长期落盘中国内地库；② 黑五/网一与双十一订单峰值波峰波谷相差 20 倍；③ 跨境调用北美/欧洲接口延迟高且容易超时丢单。

**推荐多组织协同拓扑**：
* **欧洲站点组织（`eu-de-1` 法兰克福）**：承接欧盟店铺订单 Webhook 与客户邮箱手机号，启用 `Enterprise` 内置字段脱敏（`MASK_MIDDLE` 或 `SHA256_SALT`）并在线签署 GDPR 数据处理附录（DPA）。仅将脱敏后的 SKU 数量、实付汇率汇总金额同步回国内 ERP。
* **东南亚与亚太站点组织（`ap-sg-1` 新加坡）**：紧邻 Lazada / Shopee 机房，端到端 HTTP 延迟降至 15ms 以内。
* **重要合规提醒**：依据平台数据主权边界（`A09`），不同地域组织相互独立，`ap-sg-1` 与 `eu-de-1` 之间的资源包及内部历史运行流水**不可互相划转或后台合并**。

## 2. 跨境部署成本精细化测算（已同步 E07 修正）

依据 **2026-08-15 生效的《海外节点计费口径补充修正》（`E07`）**，海外企业算力账单结构已经大幅简化透明：
* 固定开支（席位与订阅）：在 `ap-sg-1` 开通 `Enterprise` 年付，基础费仍为 **¥69,360 / 年**（含 80 席位，**0% 地域加价**），增购席位仍为 ¥68/席位/月（0% 加价）。
* 浮动开支（超额与海外资源包）：仅针对按量超额执行、同步行、AI Token 与对象存储加收 **15% 地域算力附加费**。例如大促月同步超额 1,000 万行（Enterprise 基准 ¥10/百万行），在新加坡节点核算为 `10 × 10 × 1.15 = ¥115.00`。
* 若需要由新加坡子公司（CloudNexus SG）以 USD 付款，注意如使用国内双币信用卡可能产生发卡行 **1.5% 货币转换费**，大额建议走对公电汇或 AWS Marketplace 统一账单。

## 3. 大促高并发防限流工程实践

1. 尽量升级至 `Enterprise` 版本：自 **2026-10-08 修正（`E08`）** 后，常规稳态 500 QPS、突发可达 **1,000 QPS（持续 ≤ 10s）**，足以消化绝大多数店铺秒杀瞬时 Webhook 脉冲。
2. 切勿把订单逐条单次写入 ERP！在 FlowEngine 中使用 `chunkArray` 攒批至 **每批 500 条以内（≤ 4 MB）** 再调用 `/v3/records/batch` 写入，并务必传入基于平台订单号生成的 `Idempotency-Key`（24 小时防重），防止网络超时重试导致财务双倍记账。
""",
    },
    {
        "filename": "H04-金融与政务私有化安全基线与等保检查清单.md",
        "kind": "md",
        "content": """# 金融与政务私有化（Ultimate）安全基线与等保检查清单

> 文档编号：CN-SEC-GOV-H04
> 适用版本：`Ultimate` 旗舰专有版（纯内网 Kubernetes 离线交付）

## 1. 上线前 18 项强制安全加固检查项（Go-Live Security Gate）

| 检查编号 | 安全域 | 基线要求与验证标准 | 对应参考文档 |
|---|---|---|---|
| `SEC-01` | 物理与网络隔离 | 确认集群处于完全断外网或严格防火墙出站白名单受控环境 | `A08` |
| `SEC-02` | 节点硬件最低水位 | 3 台 Control/Worker（≥ 8C/32G）+ 2 台 PG/Redis（≥ 8C/32G），磁盘留余 ≥ 30% | `A08` |
| `SEC-03` | 国密存储加密 | 在 Helm `values.yaml` 开启 `crypto.algorithm=SM4_GCM` 并绑定本地 HSM 或 KMS BYOK | `F04` |
| `SEC-04` | 职责分离（SoD） | 强制开启 `iam.enforceSeparationOfDuties=true`，严禁同一人兼任 `ORG_OWNER` 与 `SEC_ADMIN` | `A05` |
| `SEC-05` | 单点登录与禁本地密码 | 配置 SAML 2.0 / OIDC 对接行内/委办局统一认证中心，关闭本地密码登录（错误码 `10014` 防护） | `A05` |
| `SEC-06` | 账户爆破锁定 | 保持默认连续 5 次输错锁定 15 分钟策略，开启会话空闲 30 分钟强制超时登出 | `A05` |
| `SEC-07` | 审计日志防篡改 | 开启 WORM 不可篡改存储并配置留存 1,825 天（5 年），同时实时同步双份至行内 Syslog/SIEM | `C08` |
| `SEC-08` | 敏感信息脱敏 | 对身份证、银行卡、手机号配置全局字段掩码或 `SHA256_SALT` 规则 | `A05` / `H08` |
| `SEC-09` | 沙箱出站白名单 | 代码沙箱禁止默认访问内网任意 IP（严防 SSRF 访问 `169.254.169.254` 或内网管理段） | `C01 (30404)` |
| `SEC-10` | Webhook SSRF 防护 | 限制仅允许回调已备案的内部业务总线网关 VIP 地址 | `C04` |
| `SEC-11` | OpenAPI 签名与校时 | 强制客户端使用 HMAC-SHA256 + `X-CN-Nonce` + 内部 NTP 校时（误差 < 300s） | `C02` |
| `SEC-12` | 离线授权冗余 | 若采用 `.lic` 文件需设置到期前 30 天内控告警；如用加密狗务必保留热备采购通道（补办 ¥2,000） | `A08` |
| `SEC-13` | 容灾备份验证 | 配置每日全量 `pg_dump` 与 pgvector 向量索引冷备，每季度开展一次 2 小时 RTO 恢复演练 | `A08` |
| `SEC-14` | 漏洞扫描与基线升级 | 遵循不跨 2 个小版本滚动升级原则（如 `v4.6 -> v4.9 -> v4.12`），保留前版回滚快照 | `A08` |

## 2. 政务/金融信创国产化适配矩阵

* **CPU 架构**：原生发布 `linux/amd64` 与 `linux/arm64`（鲲鹏 920、飞腾 S2500/S5000C）双架构多平台容器镜像。
* **操作系统**：已完成麒麟 V10 SP3、统信 UOS 1060 企业版与欧拉 openEuler 22.03 LTS 兼容性互认证。
* **数据库**：内置支持达梦 DM8（替代 PostgreSQL 业务元库；向量检索仍推荐搭配独立 pgvector 16 容器或兼容向量引擎）。
""",
    },
    {
        "filename": "H05-高并发Webhook接收端设计与防重复消费参考架构.md",
        "kind": "md",
        "content": """# 高并发 Webhook 接收端设计与防重复消费参考架构

> 文档编号：CN-DEV-WH-H05
> 目标：确保接收端在 **5 秒硬超时** 内稳定 ACK、验签防伪造，并在重投或并发场景下实现严格幂等消费。

## 1. 接收端四大黄金工程法则

1. **先入队后处理（Ack within 500ms）**：云枢投递器等待响应的最大硬超时是 **5 秒**。绝对不要在 Webhook HTTP 控制器里同步执行写 ERP、发邮件或调大模型等慢操作！正确做法是「验签 → 写入 Redis/Kafka/RabbitMQ 队列 → 立即返回 `200 OK`」。
2. **必须用原始报文 Byte 字节流验签**：验证 `X-CN-Webhook-Sig` 时，必须读取 HTTP 请求原始字节流（Raw Body），绝不可先反序列化为 JSON 对象再重新序列化，否则键序变化会导致验签失败。
3. **利用 `eventId` 做消费级幂等去重**：由于网络抖动或 6 次退避重试（`10s / 30s / 2m / 10m / 30m / 2h`），同一事件可能被推送超过一次。消费端务必在 Redis 使用 `SETNX wh:evt:{eventId} 1 EX 86400` 做 24 小时去重。
4. **监控连续失败数防触发 50 次熔断**：哪怕下游维护停机，也不要超过 50 次连续拒收（会触发 `60202 CIRCUIT_OPEN`）；计划内大停机维护前，建议保留一台轻量 Nginx/Cloudflare Worker 临时占位接收端先把事件收下再重放，或者维护结束后第一时间进控制台点「重置熔断」。

## 2. Python FastAPI 生产级参考接收模板

```python
import hashlib
import hmac
from fastapi import FastAPI, Header, HTTPException, Request

app = FastAPI()
WEBHOOK_SECRET = "whsec_replace_with_your_secret"

@app.post("/hooks/cloudnexus")
async def receive_cloudnexus_event(
    request: Request,
    x_cn_webhook_sig: str | None = Header(default=None),
):
    raw_body = await request.body()
    expected = hmac.new(WEBHOOK_SECRET.encode("utf-8"), raw_body, hashlib.sha256).hexdigest()
    if not x_cn_webhook_sig or not hmac.compare_digest(expected, x_cn_webhook_sig):
        raise HTTPException(status_code=401, detail="Invalid webhook signature")

    payload = await request.json()
    event_id = payload.get("eventId")
    # 1. Check Redis SETNX(event_id, ex=86400); if duplicate, return 200 directly.
    # 2. Push raw payload to Kafka / Celery / RabbitMQ async queue.
    return {"received": True, "eventId": event_id}
```
""",
    },
    {
        "filename": "H06-工作流表达式语言与内置函数完整参考手册.md",
        "kind": "md",
        "content": _build_h06_expr_ref(),
    },
    {
        "filename": "H07-沙箱脚本Python与NodeJS依赖白名单及性能调优.md",
        "kind": "md",
        "content": """# 代码沙箱（Python / Node.js）预置依赖白名单与性能调优

> 文档编号：CN-FLOW-SBX-H07
> 适用版本：`Pro`、`Enterprise`、`Ultimate`（`Starter` 不支持代码沙箱节点，报错 `30401`）

## 1. 运行时版本与硬性资源边界回顾

| 版本 | Python 3.12 内存上限 | Node.js 20 内存上限 | 单次最大耗时 | 单次返回值大小上限 |
|---|---|---|---|---|
| `Pro` 专业版 | **128 MB** | **128 MB** | **10 秒** | **1 MB** |
| `Enterprise` 企业版 | **512 MB** | **512 MB** | **30 秒** | **4 MB** |
| `Ultimate` 旗舰版 | **2,048 MB** | **2,048 MB** | **120 秒** | **16 MB** |

## 2. 官方预装第三方库白名单（免 pip/npm 即可直接 `import`）

出于 MicroVM 冷启动速度（< 80ms）与供应链安全审计考量，沙箱**禁止在运行时在线执行 `pip install` 或 `npm install`**，仅内置下列经过安全漏洞扫描的常用库：

* **Python 3.12 预装包**：`requests`（受限于外网出站白名单）、`httpx`、`pydantic`、`numpy`、`pandas`（轻量数据处理）、`openpyxl`、`pyyaml`、`cryptography`、`pyjwt`、`lxml`、`jmespath`、`python-dateutil`。
* **Node.js 20 预装包**：`lodash`、`dayjs`、`axios`、`zod`、`uuid`、`crypto-js`、`fast-xml-parser`、`xlsx`。

## 3. 避开 `30402`（内存爆表）与 `30403`（超时）的五大调优技巧

1. **严禁在 `Pro` 128MB 沙箱加载大型 `pandas.DataFrame`**：仅 `import pandas` 本身就会占用约 45~55 MB 常驻 RSS 内存！如果在 `Pro` 版处理 50MB 的 CSV 数据，极易瞬间突破 128MB 触发 OOM Kill（`30402`）。此时应改用 Python 原生标准库 `csv.DictReader` 流式逐行读取处理，内存占用可控制在 15MB 以内。
2. **精简 `return` 返回字典字段**：沙箱执行完把结果交给下一个节点前会做全量 JSON 序列化。曾有客户把上游 10MB 原始列表原封不动塞进沙箱返回值，立即报 `30405`（超出 Pro 1MB / Enterprise 4MB 限制）。务必在沙箱末尾只返回精简后的聚合结果或目标字段数组。
3. **警惕外网出站未加白名单导致 `30404`**：在沙箱内调用第三方接口时，必须先请 `SEC_ADMIN` 在「安全中心 -> 沙箱出站域名白名单」添加目标域名；且沙箱内核层彻底封死任何指向内网段或 `169.254.169.254` 的流量。
""",
    },
    {
        "filename": "H08-企业数据治理脱敏规则库与正则模板集.md",
        "kind": "md",
        "content": r"""# 企业数据治理脱敏规则库与标准正则模板集

> 文档编号：CN-SEC-MASK-H08
> 适用版本：`Pro`（基础正则脱敏）、`Enterprise`（自定义字段掩码 + 哈希）、`Ultimate`（国密 SM4 + KMS BYOK）

## 1. 三种脱敏算子的安全等级与适用场景选择

1. **`MASK_MIDDLE`（局部掩码保留格式）**：如将 `13812345678` 替换为 `138****5678`。适合客服工单检索、运营核对后四位尾号，但不具备绝对防枚举碰撞能力。
2. **`SHA256_SALT`（组织专属加盐单向哈希）**：使用只有平台 KMS 持有的组织专属盐值对身份证或邮箱做 `SHA-256(value + tenant_salt)` 计算，生成固定 64 位摘要。优点是**完全不可逆还原，同时同一客户在不同表里的哈希值相同，仍可用于跨表精准 Join 统计去重（UV/复购率计算）**。
3. **`DROP_FIELD`（彻底剪枝丢弃）**：入库、建向量索引及日志落盘前在内存中直接删掉该键，最安全但下游无法基于该列做关联查询。

## 2. 平台预置 12 条中国内地及国际 PII/PCI 识别正则

| 敏感数据类型 | 字段名自动嗅探关键字 | RE2 标准识别正则摘要 | 默认推荐脱敏动作 |
|---|---|---|---|
| 中国内地手机号 | `mobile, phone, tel` | `\\b1[3-9]\\d{9}\\b` | `MASK_MIDDLE`（前 3 后 4） |
| 18 位身份证号 | `id_card, idcard, sfz` | `\\b[1-9]\\d{5}(19\\|20)\\d{2}(0[1-9]\\|1[0-2])(0[1-9]\\|[12]\\d\\|3[01])\\d{3}[0-9Xx]\\b` | `SHA256_SALT` 或 `MASK_MIDDLE` |
| 银行借记/信用卡号 | `bank_acct, card_no, pan` | `\\b(?:4\\d{12}(?:\\d{3})?\\|5[1-5]\\d{14}\\|62\\d{14,17})\\b` | `MASK_MIDDLE`（仅留末 4 位） |
| 个人电子邮箱 | `email, mail` | `[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}` | `MASK_MIDDLE` |
| 统一社会信用代码 | `credit_code, tax_id` | `\\b[0-9A-HJ-NPQRTUWXY]{2}\\d{6}[0-9A-HJ-NPQRTUWXY]{10}\\b` | 保留原值（企业公开标识） |
| API 私钥 / Bearer 凭证 | `secret, token, auth` | `(?:sk-\|cn_live_\|Bearer\\s+)[A-Za-z0-9._-]{16,}` | **`DROP_FIELD`**（强制抹除） |
| 内网私有 IPv4 | `ip, source_ip` | `\\b(?:10\\.\\d{1,3}\\|172\\.(?:1[6-9]\\|2\\d\\|3[01])\\|192\\.168)\\.\\d{1,3}\\.\\d{1,3}\\b` | 审计保留，对外日志脱敏 |
| 车牌号（含新能源） | `plate_no, car_num` | `[京津沪渝冀豫云辽黑湘皖鲁新苏浙赣鄂桂甘晋蒙陕吉闽贵粤青藏川宁琼][A-Z][A-HJ-NP-Z0-9]{4,5}[A-HJ-NP-Z0-9挂学警港澳]` | `MASK_MIDDLE` |

*合规提示*：所有正则均强制运行在 Google RE2 线性时间确定性自动机上，即使传入上万字符恶意构造文本也不会引发 CPU 100% 正则回溯阻塞。
""",
    },
    {
        "filename": "H09-大规模知识库构建切片调优与检索压测建议.md",
        "kind": "md",
        "content": """# NexusAI 大规模知识库构建、切片调优与检索压测建议

> 文档编号：CN-AI-TUNING-H09
> 适用模块：`NexusAI` 企业知识问答与混合检索管线

## 1. 生产级知识库规模与区分度指南

很多客户在验证企业知识库效果时，往往只上传 3～5 份总计几千字的小文档，结果在默认 `topK = 4`、`candidateMultiplier = 3`（每次双通道拉取 12 条候选切片）下，每次检索几乎把整个知识库全表扫描捞了一遍，召回率虚高达 100%，却在真正上线导入 500+ 份手册后准确率骤降。

**官方推荐压测与调优基线**：
1. **最低压测规模门槛**：验证 RAG 质量至少应构建 **50 份以上文档、30 万字以上语料（约 750 ～ 1,500+ 个语义切片）**，并混入强干扰文档（例如已废止历史版本、临时活动通知、相似衍生版产品说明）。
2. **避免单文档超 20 万字符上限**：当前平台单份上传文件硬上限为 **20 MB**，单文档提取文本上限为 **200,000 字符**（超出尾部被截断并触发 `40601` 警告）。特大手册（如 500 页产品全书）建议按一级模块拆分为 2 万～5 万字的分册上传。
3. **PDF 排版规范**：包含跨页长表格的 PDF 务必保留每页表头或改用 Markdown 管道表格上传。纯扫描件图片型 PDF 若单页提取有效文字低于 **40 字符**，必须确保组织已启用视觉 OCR 模型，否则该页文本将为空（`40602`）。

## 2. 检索参数调优实操对照

| 常见业务症状 | 根因诊断 | 推荐调优动作 |
|---|---|---|
| 几万字的《API 错误码大全》老是占满 4 个引用席位，把单页《十月限流修正公告》挤出去了 | 大文档相似切片过多导致 TopK 被单一文档垄断 | 开启每文档席位多样性上限 `diversity.max-per-doc = 2` |
| 问“小黑盒时差挂了怎么办”召回不到《串口手册》的 `50307` | 用户口语“小黑盒/挂了”与原文“NexusBox/时钟漂移”词面不重合 | 上传内部术语黑话词典（如 `F06`）+ 开启 `query-rewrite` + 确保关键词与向量融合开启 |
| 命中了长表格某一行，但模型不知道这一列是什么单位或属于哪个版本 | 切片只截出了中间两行数据 | 使用 Markdown 表格（切分器会自动重复表头）并开启 `parent-section` 父章节上下文扩展 |
| 开启 Cross-Encoder 重排后，反而把大量正确答案被阈值滤掉了 | 沿用了 Cosine 距离量纲的 `0.4/0.6` 阈值 | Cross-Encoder 分数分布不同，必须下调 CE 专用下限阈值（通常标定为 `0.1` 左右） |
""",
    },
    {
        "filename": "H10-企业选型POC评估验收标准与压测打分模板.md",
        "kind": "md",
        "content": """# 企业选型 POC（概念验证）评估验收标准与打分模板

> 文档编号：CN-SOL-POC-H10
> 适用阶段：14 天 `Enterprise` 全功能免费试用期间联合技术评估

## 1. 14 天 Enterprise 免费试用资源说明

新注册企业主体均可由客户成功团队开通一次 **14 天 `Enterprise` 全功能 POC 试用环境**：
* 内含试用资源：**500,000 次工作流执行**、**2,000,000 AI tokens**、全套连接器（含 CDC 与 SAP OData）及 SAML 2.0 单点登录调试权限。
* **不包含项**：14 天免费试用期间**不提前寄送赠送 `NB-200Pro` 实物硬件网关**（若确需现场测试物理车间数采，可签署《样机借测协议》缴纳 ¥4,800 押金借用样机 14 天，正式签约年框后押金转货款或原样退回）。
* **试用超额转正抵扣政策**：试用到期后 **30 天内** 正式签署年框或 `Pro`/`Enterprise` 年约，前期试用期间因压测意外产生的少量按量超额费用可申请 **100% 转正抵扣** 进首年合同款。

## 2. 标准 POC 技术验收六大维度打分表

| 验收维度 | 核心验证项 | 建议通过阈值（Gate） |
|---|---|---|
| 1. 异构连接与 CDC 准确性 | MySQL/PG 百万行初始同步 + 模拟断网重连校验零漏数零重复 | 数据行一致率 **100%**，CDC 端到端延迟 < 5 秒 |
| 2. 限流与高并发稳定性 | 模拟突发 800～1,000 QPS 持续 5 秒写入 `/execute` 与 `/records/batch` | 成功率 **≥ 99.9%**（符合 2026-10 修正后 `Enterprise` 2.0x 突发能力） |
| 3. 知识库检索召回质量 | 导入 ≥ 50 份带新旧修订冲突与表格的 PDF/MD，跑百条评测集 | 文档级 **Recall@4 ≥ 0.95**，**MRR@4 ≥ 0.85**，冲突版本答对率 ≥ 90% |
| 4. 边界拒答与防幻觉 | 提问明确不支持的功能（FTP 触发、本地 GGUF 上传、加密货币结算） | **100% 明确告知不支持**，严禁编造虚构操作步骤 |
| 5. 安全审计与脱敏 | 测试 `AUDITOR` 越权调用写接口、触发 5 次密码锁、导出 SIEM 审计流 | 越权拦截率 **100%**，SIEM 日志到达延迟 < 5 秒，明文密钥全屏蔽 |
| 6. 故障可观测与工单响应 | 模拟 `42909` / `50307` / `60101` 故障排错与 P1 工单演练 | `Enterprise` P1 首次响应 **≤ 30 分钟**，追踪 `requestId` 精准定位 |
""",
    },
]
