# 云枢智联（CloudNexus）标准大型 RAG 测试知识库

> 目录定位：独立于仓库自带 `data/eval/` 的业务级大型 RAG 测试知识库（方向 2：SaaS 产品说明书 + 计费与售后规则 + 新旧政策修正冲突）。
> 核心目的：通过真实大语料体量、多格式文档（`.md` / `.pdf` / `.txt`）、长文档切片挤占、版本修订覆盖与强干扰衍生版，拉出检索召回、重排与防幻觉能力的真实区分度。

## 1. 知识库体量与结构概览

* **文档总数**：**95 份**（`.md` 80 份 + 多页结构化 `.pdf` 9 份共 23 页 + `.txt` 6 份），全部扁平存放在 `data/kb-cloudnexus/documents/` 中，支持前端一次 `Ctrl+A` 多选批量上传。
* **文本总规模**：约 **25.3 万字**，按当前项目默认切分参数（`chunkSize=500`、`chunkOverlap=80`）可切出 **约 750+ 个语义切片**（体量是原 `data/eval/corpus` 37 切片的 **20 倍以上**），同时单文件均严格控制在 200,000 字符与 20 MB 平台限制以内。
* **文件分布模块**：
  * `A01-A10`（10 份，含 `A01` PDF 白皮书）：产品架构、四大版本对比矩阵、工作流/连接器/RBAC/AI/NexusBox 硬件规格及明确不支持边界。
  * `B01-B10`（10 份，含 `B01` 价格册 PDF、`B09` MSA 协议 PDF）：定价与席位计费、按量阶梯价、资源包五级扣费瀑布流、升降配公式、年框折扣与欠费宽限。
  * `C01-C09`（9 份）：包含超长文档 **`C01`（6.1 万字 / 164 切片，110+ 个 API 错误码大全）** 专门制造大文档垄断 TopK 压测场景，以及 HMAC 签名、限流、Webhook 退避与 SDK 生命周期。
  * `D01-D09`（9 份，含 `D01` 售后基线 PDF、`D02` SLA 赔付 PDF）：退款核算公式、硬件保修免责、工单分级、RMA 备件先行、NIST 800-88 数据销毁证明。
  * `E01-E10`（10 份，含 `E01`/`E02`/`E07` 3 份官方红头修订 PDF）：**核心修订冲突与时效压测区**（见第 2 节）。
  * `F01-F06`（6 份）：口语化高频 FAQ、客服高压争议口径、真实工单脱敏集与内部黑话词典（`小黑盒`、`加油包`、`老黄牛价`、`试纸变红` 等）。
  * `G01-G06`（6 份）：v4.0～v4.12 版本发布日志、2025 历史运维月报池，以及强干扰衍生版 **`CloudNexus-Lite`（3 天退款）** 与 **`CloudNexus-Education`（严禁商用/无 SLA）**。
  * `H01-H10`（10 份）：数据类型映射大全、MES/跨境电商/金融私有化实战、FlowEngine 表达式参考、脱敏正则库与 POC 验收模板。
  * `I01-I07`（7 份，含 `I05` 法务红线 PDF）：22 类连接器参数百科、2026 RCA 故障复盘、行业案例、十大反模式、硬件固件日志与 18 种 Webhook 载荷。
  * `J01-J08` & `K01-K10`（18 份）：多租户底层架构、2026 月度实绩表、CDC 诊断 SQL、BYOK 维度警示、Beta 端点 SLA 豁免、机房环境规范与退订风控。

## 2. 刻意埋入的四大政策修正与检索陷阱（重点验证项）

| 冲突/陷阱类型 | 涉及文档对照 | 测试核心能力 |
|---|---|---|
| **整篇废止 vs 新政生效** | `E05`（2025旧版，已废止） vs `E01`（2026-07-01 Q3修订 PDF） | Pro 退款窗 14天→**7天**；AI 超额 ¥0.08→**¥0.12**；已激活资源包 **100% 不可退**；宽限期 30天→**Pro 7天/Ent 15天** |
| **局部二次修正 + 配件例外** | `D01 v2.0` / `D04` vs `E02`（2026-10-01 硬件延保修正 PDF） | Enterprise+ 主机 `NB-200Pro`/`NB-500Rack` 质保 12月→**24月**、DOA 15天→**30天**，但**电源/电池/天线仍维持 6 个月** |
| **老客户锁价（Grandfathering）** | `E01` vs `E06` | 2026-07-01 前签约在期客户仍享 **¥0.08**，但主动升降级/到期续约/冷归档解冻后立即失效 |
| **临时通知到期收回 vs 永久升级** | `E03`（双十一11/01~11/15） vs `E04`（11/16收回） vs `E08`（10月永久修正） | Pro P1 与 QPS 翻倍已收回常态；但 10 月永久提升的 Enterprise **2.0x 突发（1,000 QPS）** 与日预算熔断码 **`42909`** 永久保留 |
| **衍生品与 Beta 强干扰** | `G03 (Lite)`、`G04 (Education)`、`K07 (Beta)` vs 主线版本 | `Lite` 是 3 天退款（非 Pro 7 天）；`Education` 无 SLA；`/v3-beta/graphql` 排除在 SLA 赔付外 |
| **大文档挤占小公告** | `C01`（164 切片） vs `E08` / `E04`（小体积高权重修正公告） | 验证 `diversity.max-per-doc` 与混合检索/Rerank 能否保住小公告不被大文档挤出 TopK |

## 3. 快速使用方式

### 方式一：通过 Web UI 一键上传体验与测试
1. 登录平台管理员账号，在「知识库管理」新建一个知识库（例如命名为 `云枢智联-CloudNexus标准大库`）。
2. 进入「文档管理」，点击上传并定位到 `data/kb-cloudnexus/documents/`，按 `Ctrl + A` 全选 95 份文件（包含 `.md`、`.pdf`、`.txt`）一次性提交入库，观察异步任务解析与切片进度。
3. 待全部文档状态变为 `INDEXED` 后，即可结合 `data/kb-cloudnexus/eval/eval-set.json` 中的 137 条典型问题在聊天界面逐项测试多跳推理、PDF 引用页码跳转、表格回答与冲突条款识别效果。

### 方式二：运行配套离线评估集（Eval Runner）
将 `data/kb-cloudnexus/eval/eval-set.json` 中的 `kbId` 改为您新建知识库对应的真实 `kb_id`，然后通过项目评估入口指定评估集路径运行消融回归：

```powershell
# 示例：以实际 kbId 与数据库配置运行评估
$env:APP_EVAL_ENABLED="true"
$env:APP_EVAL_EXIT_AFTER_RUN="true"
$env:APP_EVAL_SET_PATH="../data/kb-cloudnexus/eval/eval-set.json"
mvn -pl ragent-bootstrap spring-boot:run
```

### 脚本维护与校验命令
```powershell
python data/kb-cloudnexus/scripts/generate_kb.py    # 重新生成全部 95 份文档（含 9 份 PDF）
python data/kb-cloudnexus/scripts/build_eval_set.py # 重新生成 137 条 eval-set.json
python data/kb-cloudnexus/scripts/verify_kb.py      # 校验文件上限、PDF 可提取性、预估切片数与关键词覆盖
```
