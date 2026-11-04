# 混沌实验清单

所有命令默认只针对本地 compose / stub 环境。涉及停库、停 Redis 的步骤会中断本机服务，
执行前确认没有未保存的本地数据；不要在生产环境照抄。

## 1. 供应商 429 / 500 / timeout / reset

```bash
BASE_URL=http://127.0.0.1:8080 API_KEY=sk-rag-... \
  ./provider-chaos.sh
```

预期：

- `429/500` 被 `ModelRouter` 计为供应商失败并切换下一候选；如果只有一个候选，最终请求失败但
  不会把健康候选误熔断（长度错误不在此列）。
- `timeout` 在 stub 侧返回 504，客户端按供应商失败处理。
- `reset` 直接断连，客户端抛出传输异常并进入 failover。
- 两次失败后 provider 熔断 30s；`/actuator/prometheus` 的
  `ragent_model_circuit_open` 变为 1，`ragent_model_failover_total` 增长。

恢复：`curl -X POST http://127.0.0.1:19090/control -d '{"mode":"ok","failEvery":0}'`。

## 2. 半截流 / 非法 SSE

```bash
curl -X POST http://127.0.0.1:19090/control \
  -H 'Content-Type: application/json' -d '{"mode":"half-stream"}'
# 再发一次流式聊天，客户端应收到部分内容后结束，不得把 A 的半截与 B 的完整内容拼接
```

`malformed` 模式发送非法 JSON chunk，验证客户端解析容错；两种模式用完都要恢复 `ok`。

## 3. DB 延迟 / 断连

> 会中断本机数据库，确保没有其他任务在跑。

```bash
docker pause ragent-eval-pg     # 模拟连接挂起 / 超时
# 观察：聊天热路径仍可使用缓存/default；管理端写操作报错；健康检查变红
docker unpause ragent-eval-pg
```

预期：Prompt/KB 配置回退 lastGood/default；日志出现
`Failed to load ... from DB, using cached/default`；DB 恢复后最多一个配置 TTL 回到正常。

## 4. Redis 停机

```bash
# 本地 Redis（按实际启动方式二选一）
docker stop <redis-container>    # 或 systemctl stop redis
```

预期：`SessionExecutionGuard` / `RateLimitInterceptor` 打 WARN 并回退本地；
`ragent_lock_redis_fallback_total`、`ragent_ratelimit_redis_fallback_total` 增长；
聊天不被阻断，但跨实例串行/限流在故障窗口内退化为单实例。

恢复 Redis 后指标停止增长；不需要重启应用。

## 5. 压测中 reload 模型

```bash
# 终端 A：跑 chat-load.js
# 终端 B：反复 reload，确认在途流式请求不被换到一半
curl -X POST localhost:8080/api/admin/models/reload -H "Authorization: Bearer $ADMIN_TOKEN"
```

预期：reload 原子换入新候选；已开始的流式请求继续用旧候选结束；新请求使用新候选。
`ragent_model_failover_total` 不应因 reload 本身增长。

## 6. 坏 Prompt 模板

```bash
curl -X POST localhost:8080/api/admin/prompts/chat.rag_user/versions \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"content":"no placeholders"}'
```

预期：400 `BAD_REQUEST`，聊天继续使用当前生效模板；手工写坏 DB 行时运行期回退
lastGood/default 并打 ERROR。

## 7. 密文篡改

```bash
psql "$DATABASE_URL" -c "UPDATE model_candidate SET api_key_cipher='v1:AAAA' WHERE id=1"
curl -X POST localhost:8080/api/admin/models/reload -H "Authorization: Bearer $ADMIN_TOKEN"
```

预期：reload 返回 400（解密失败），不会部分应用；修正密文或删除该行后 reload 恢复。