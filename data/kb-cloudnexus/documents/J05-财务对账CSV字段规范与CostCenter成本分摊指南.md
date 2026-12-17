# 财务月度消费明细对账 CSV 字段规范与部门成本分摊指南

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
