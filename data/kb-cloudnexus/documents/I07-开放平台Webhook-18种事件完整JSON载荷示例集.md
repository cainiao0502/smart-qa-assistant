# 开放平台 Webhook 18 种标准事件完整 JSON 载荷参考手册

> 文档编号：CN-API-WH-PAYLOAD-I07
> 说明：配合《Webhook 事件订阅与重试退避机制》（`C04`）使用，展示 18 类官方事件的真实出站 `data` 载荷结构。

## 01. 事件 `workflow.execution.started`

```json
{
  "eventId": "evt_20261210_0001",
  "eventType": "workflow.execution.started",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"executionId":"exec_9912","workflowId":"wf_erp_01","triggerType":"WEBHOOK","startedAt":"2026-12-10T08:00:01Z"}
}
```

## 02. 事件 `workflow.execution.completed`

```json
{
  "eventId": "evt_20261210_0002",
  "eventType": "workflow.execution.completed",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"executionId":"exec_9912","workflowId":"wf_erp_01","durationMs":1420,"billableRuns":1,"status":"SUCCEEDED"}
}
```

## 03. 事件 `workflow.execution.failed`

```json
{
  "eventId": "evt_20261210_0003",
  "eventType": "workflow.execution.failed",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"executionId":"exec_9913","workflowId":"wf_erp_01","failedNodeId":"n_http_3","errorCode":"504","retryCount":5}
}
```

## 04. 事件 `workflow.approval.pending`

```json
{
  "eventId": "evt_20261210_0004",
  "eventType": "workflow.approval.pending",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"executionId":"exec_9914","approvalNodeId":"n_mgr_sign","approverIds":["usr_101"],"expiresAt":"2027-01-09T08:00:00Z"}
}
```

## 05. 事件 `workflow.approval.decided`

```json
{
  "eventId": "evt_20261210_0005",
  "eventType": "workflow.approval.decided",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"executionId":"exec_9914","decision":"APPROVED","operatorId":"usr_101","comment":"预算合规放行"}
}
```

## 06. 事件 `connector.sync.succeeded`

```json
{
  "eventId": "evt_20261210_0006",
  "eventType": "connector.sync.succeeded",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"taskId":"sync_pg_ck_01","rowsWritten":482910,"rowsFilteredOut":12030,"durationSec":38,"billableRows":482910}
}
```

## 07. 事件 `connector.sync.paused_schema`

```json
{
  "eventId": "evt_20261210_0007",
  "eventType": "connector.sync.paused_schema",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"taskId":"sync_pg_ck_01","strategy":"STRICT_FAIL","addedColumns":["vip_tier"],"errorCode":"40201"}
}
```

## 08. 事件 `connector.cdc.lag_high`

```json
{
  "eventId": "evt_20261210_0008",
  "eventType": "connector.cdc.lag_high",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"taskId":"cdc_mysql_02","lagSeconds":74,"thresholdSeconds":60,"lsn":"0/8A9120F0"}
}
```

## 09. 事件 `kb.document.indexed`

```json
{
  "eventId": "evt_20261210_0009",
  "eventType": "kb.document.indexed",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"kbId":"kb_204","docId":"doc_981","fileName":"E01-修订公告.pdf","chunkCount":16,"charCount":6420}
}
```

## 10. 事件 `kb.document.failed`

```json
{
  "eventId": "evt_20261210_0010",
  "eventType": "kb.document.failed",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"kbId":"kb_204","docId":"doc_982","fileName":"scan_contract.pdf","errorCode":"40602","reason":"No vision OCR configured"}
}
```

## 11. 事件 `gateway.status.offline`

```json
{
  "eventId": "evt_20261210_0011",
  "eventType": "gateway.status.offline",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"gatewaySn":"NB200P-2026-8812","model":"NB-200Pro","lastHeartbeatAt":"2026-12-10T07:58:00Z","errorCode":"50101"}
}
```

## 12. 事件 `gateway.status.online`

```json
{
  "eventId": "evt_20261210_0012",
  "eventType": "gateway.status.online",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"gatewaySn":"NB200P-2026-8812","model":"NB-200Pro","cachedMbPendingUpload":1240,"reconnectedAt":"2026-12-10T08:15:12Z"}
}
```

## 13. 事件 `gateway.ota.rolled_back`

```json
{
  "eventId": "evt_20261210_0013",
  "eventType": "gateway.ota.rolled_back",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"gatewaySn":"NB200P-2026-8812","targetVersion":"3.8.0","rolledBackTo":"3.7.2","reason":"mTLS healthcheck timeout 180s"}
}
```

## 14. 事件 `billing.quota.warning_80`

```json
{
  "eventId": "evt_20261210_0014",
  "eventType": "billing.quota.warning_80",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"metric":"AI_TOKENS","used":12000000,"includedLimit":15000000,"percentUsed":80.0}
}
```

## 15. 事件 `billing.quota.exhausted`

```json
{
  "eventId": "evt_20261210_0015",
  "eventType": "billing.quota.exhausted",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"metric":"WORKFLOW_RUNS","limit":100000,"overageMode":"PAY_AS_YOU_GO"}
}
```

## 16. 事件 `billing.grace_period.entered`

```json
{
  "eventId": "evt_20261210_0016",
  "eventType": "billing.grace_period.entered",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"edition":"Pro","graceDays":7,"graceEndsAt":"2026-12-17T23:59:59Z","coldArchiveAt":"2026-12-18T00:00:00Z"}
}
```

## 17. 事件 `security.key.rotated`

```json
{
  "eventId": "evt_20261210_0017",
  "eventType": "security.key.rotated",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"keyPrefix":"cn_live_8a91","rotatedBy":"usr_sec_01","oldKeyExpiresAt":"2026-12-11T08:00:00Z"}
}
```

## 18. 事件 `security.sso.scim_deprovisioned`

```json
{
  "eventId": "evt_20261210_0018",
  "eventType": "security.sso.scim_deprovisioned",
  "tenantId": "org_982173",
  "occurredAt": "2026-12-10T08:00:05Z",
  "data": {"userId":"usr_emp_442","email":"li.ming@corp.example","revokedSessions":3,"revokedPats":1}
}
```
