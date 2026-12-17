# NexusBox 边缘网关本地 API 与串口调试手册

> 文档编号：CN-API-EDGE-06
> 适用设备：`NB-100`（已停售存量设备）、`NB-200Pro`、`NB-500Rack`

## 1. 本地维护端口与网络拓扑

在现场弱网、断网或尚未打通企业外网白名单的初始化安装阶段，现场实施工程师可以通过局域网直连网关管理网口（`ETH0 / MGMT`）的本地管理服务完成初始化配置与故障诊断：

* **本地管理端口与协议**：`HTTPS` 监听 **`19443` 端口**（如 `https://192.168.10.250:19443`），出厂自带自签名初始维护证书；正式绑定云端后强制切换为 **mTLS 客户端证书双向校验**。
* **本地管理页面默认口令**：首次上电激活前需使用设备底部铭牌贴纸印制的 `8 位随机出厂 PIN 码` 登录，激活绑定云枢组织后该出厂 PIN 码立即作废，后续本地运维需从云端控制台下载临时一次性授权票据（有效期 2 小时）。

## 2. 串口（Console / UART）硬件调试规范

当网关因错误配置静态 IP、网关地址填错或断网导致局域网也无法 Ping 通时，可使用随机附带的 RJ45-to-USB 串口线（`NB-100` 为 Type-C 串口）接入现场笔记本电脑进入救援终端（Rescue CLI）：

| 参数项 | 标准配置值 | 说明 |
|---|---|---|
| 波特率（Baud Rate） | **115200** | 必须严格匹配，否则终端显示乱码 |
| 数据位 / 校验位 / 停止位 | **8N1**（8 数据位，无校验，1 停止位） | 流控（Flow Control）设为 `None` |
| 常用救援命令 | `cn-gw status` / `cn-gw net reset` / `cn-gw ntp sync` | 仅提供受限 CLI 菜单，不开放底层 Root Shell |

## 3. 本地只读诊断 API 与日志打包命令

本地 API 仅开放状态查看、时钟校准与诊断包导出，**严禁通过本地 API 修改业务采集规则或导出已加密缓存数据明文**：

```bash
# 导出最近 24 小时脱敏诊断包（含 mTLS 握手日志、磁盘缓存水位、采集线程栈）
curl -k --cert client.crt --key client.key \
  "https://192.168.10.250:19443/local/v1/diagnostics/bundle?hours=24" \
  -o nexusbox-diag-bundle.tar.gz

# 查看当前时钟偏移量（解决错误码 50307 的关键指标）
curl -k --cert client.crt --key client.key \
  "https://192.168.10.250:19443/local/v1/system/clock-status"
```

若 `clock-status` 返回 `skewSeconds` 绝对值大于 `300`，云端接入必然抛出 **`50307` (`GATEWAY_CERT_CLOCK_SKEW`)** 错误码。此时请在防火墙放行网关到企业内网 NTP 服务器或公网 `UDP 123` 端口，并在救援 CLI 执行 `cn-gw ntp sync --server ntp.aliyun.com` 强制校时。
