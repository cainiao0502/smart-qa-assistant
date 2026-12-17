# 官方 SDK 版本兼容与生命周期支持表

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
