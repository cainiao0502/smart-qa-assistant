# Webhook 事件订阅与重试退避机制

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
