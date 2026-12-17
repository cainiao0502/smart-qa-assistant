# 工单常见排查命令与数据库 CDC 诊断 SQL 手册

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
