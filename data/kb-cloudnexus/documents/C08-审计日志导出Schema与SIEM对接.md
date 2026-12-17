# 审计日志导出 Schema 与 SIEM 安全对接指南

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
