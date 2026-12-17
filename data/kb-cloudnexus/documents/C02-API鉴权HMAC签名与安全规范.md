# 开放平台 API 鉴权、HMAC-SHA256 签名与安全规范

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

服务端与客户端必须按照完全一致的 6 行格式拼接待签名字符串（行尾统一使用 `\n`，最后一行**不加**额外换行符）：

```text
<HTTP_METHOD_UPPER>
<REQUEST_PATH>
<SORTED_QUERY_STRING>
<X-CN-TIMESTAMP>
<X-CN-NONCE>
<SHA256_HEX_OF_RAW_BODY>
```

**易错点警示（导致 `10006` 验签失败的前三大元凶）**：
1. `SORTED_QUERY_STRING` 必须将所有查询参数按参数名 ASCII 升序排列并进行 RFC 3986 URL 编码；若无查询参数，保留一个空行（即连续两个 `\n`）。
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
    canonical = "\n".join([method.upper(), path, sorted_query, ts, nonce, body_hash])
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
