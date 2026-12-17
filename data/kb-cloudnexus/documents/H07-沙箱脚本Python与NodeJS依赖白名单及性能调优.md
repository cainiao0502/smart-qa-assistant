# 代码沙箱（Python / Node.js）预置依赖白名单与性能调优

> 文档编号：CN-FLOW-SBX-H07
> 适用版本：`Pro`、`Enterprise`、`Ultimate`（`Starter` 不支持代码沙箱节点，报错 `30401`）

## 1. 运行时版本与硬性资源边界回顾

| 版本 | Python 3.12 内存上限 | Node.js 20 内存上限 | 单次最大耗时 | 单次返回值大小上限 |
|---|---|---|---|---|
| `Pro` 专业版 | **128 MB** | **128 MB** | **10 秒** | **1 MB** |
| `Enterprise` 企业版 | **512 MB** | **512 MB** | **30 秒** | **4 MB** |
| `Ultimate` 旗舰版 | **2,048 MB** | **2,048 MB** | **120 秒** | **16 MB** |

## 2. 官方预装第三方库白名单（免 pip/npm 即可直接 `import`）

出于 MicroVM 冷启动速度（< 80ms）与供应链安全审计考量，沙箱**禁止在运行时在线执行 `pip install` 或 `npm install`**，仅内置下列经过安全漏洞扫描的常用库：

* **Python 3.12 预装包**：`requests`（受限于外网出站白名单）、`httpx`、`pydantic`、`numpy`、`pandas`（轻量数据处理）、`openpyxl`、`pyyaml`、`cryptography`、`pyjwt`、`lxml`、`jmespath`、`python-dateutil`。
* **Node.js 20 预装包**：`lodash`、`dayjs`、`axios`、`zod`、`uuid`、`crypto-js`、`fast-xml-parser`、`xlsx`。

## 3. 避开 `30402`（内存爆表）与 `30403`（超时）的五大调优技巧

1. **严禁在 `Pro` 128MB 沙箱加载大型 `pandas.DataFrame`**：仅 `import pandas` 本身就会占用约 45~55 MB 常驻 RSS 内存！如果在 `Pro` 版处理 50MB 的 CSV 数据，极易瞬间突破 128MB 触发 OOM Kill（`30402`）。此时应改用 Python 原生标准库 `csv.DictReader` 流式逐行读取处理，内存占用可控制在 15MB 以内。
2. **精简 `return` 返回字典字段**：沙箱执行完把结果交给下一个节点前会做全量 JSON 序列化。曾有客户把上游 10MB 原始列表原封不动塞进沙箱返回值，立即报 `30405`（超出 Pro 1MB / Enterprise 4MB 限制）。务必在沙箱末尾只返回精简后的聚合结果或目标字段数组。
3. **警惕外网出站未加白名单导致 `30404`**：在沙箱内调用第三方接口时，必须先请 `SEC_ADMIN` 在「安全中心 -> 沙箱出站域名白名单」添加目标域名；且沙箱内核层彻底封死任何指向内网段或 `169.254.169.254` 的流量。
