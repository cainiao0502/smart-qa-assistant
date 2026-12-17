# 高并发 Webhook 接收端设计与防重复消费参考架构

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
