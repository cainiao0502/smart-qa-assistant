#!/usr/bin/env python3
"""生成云枢智联（CloudNexus）标准大型测试知识库配套分层评估集 eval-set.json（125 条）。

用法：python data/kb-cloudnexus/scripts/build_eval_set.py
格式完全兼容仓库 RagEvaluationSet / RagEvaluationRunner。
"""

from __future__ import annotations

import json
import pathlib
import sys

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
KB_ROOT = SCRIPT_DIR.parent
DOCS_DIR = KB_ROOT / "documents"
OUT_PATH = KB_ROOT / "eval" / "eval-set.json"

# 关键文档名常量，便于校验拼写与存在性
A01 = "A01-云枢智联产品白皮书-v4.6.pdf"
A02 = "A02-四大版本功能对比矩阵.md"
A03 = "A03-智能工作流引擎使用手册.md"
A04 = "A04-连接器与数据同步中心手册.md"
A05 = "A05-组织权限与RBAC安全指南.md"
A06 = "A06-AI助手与知识问答模块说明.md"
A07 = "A07-NexusBox边缘硬件网关规格书.md"
A08 = "A08-私有化与混合云部署指南.md"
A09 = "A09-数据导入导出与迁移规范.md"
A10 = "A10-产品边界与已下线功能清单.md"

B01 = "B01-云枢智联官方价格册-2026版.pdf"
B02 = "B02-按量超额计费与阶梯单价说明.md"
B03 = "B03-资源包分类与抵扣优先级规则.md"
B04 = "B04-套餐升配降配与席位增减算法.md"
B05 = "B05-企业年框采购与阶梯折扣政策.md"
B06 = "B06-欠费预警宽限期与数据保留策略.md"
B07 = "B07-发票开具对账单与付款方式规范.md"
B08 = "B08-代理商渠道与教育公益优惠政策.md"
B09 = "B09-企业采购标准主服务协议-MSA-2026.pdf"
B10 = "B10-云市场与第三方代扣结算说明.md"

C01 = "C01-开放平台API全量错误码与排错大全.md"
C02 = "C02-API鉴权HMAC签名与安全规范.md"
C03 = "C03-接口限流配额与并发控制指南.md"
C04 = "C04-Webhook事件订阅与重试退避机制.md"
C05 = "C05-官方SDK版本兼容与生命周期表.md"
C06 = "C06-私有化网关本地API与串口调试手册.md"
C07 = "C07-幂等性设计与批量写入最佳实践.md"
C08 = "C08-审计日志导出Schema与SIEM对接.md"
C09 = "C09-开放平台API变更与字段废弃日志.txt"

D01 = "D01-云枢智联售后服务与退款标准手册-v2.0.pdf"
D02 = "D02-服务等级协议SLA与可用性赔付方案.pdf"
D03 = "D03-软件订阅退款例外与扣费核销细则.md"
D04 = "D04-NexusBox硬件保修条款与免责认定标准.md"
D05 = "D05-工单响应时效分级与升级通道.md"
D06 = "D06-RMA备件先行与寄修物流操作规范.md"
D07 = "D07-数据销毁证明与退订离场清单.md"
D08 = "D08-现场实施与专家驻场交付售后条款.md"
D09 = "D09-重大故障复盘RCA报告与客户补偿流程.md"

E01 = "E01-关于2026年Q3计费与售后政策全面修订的公告.pdf"
E02 = "E02-关于NexusBox硬件质保条款的二次补充修正.pdf"
E03 = "E03-2026双十一大促期间临时调整API限流与工单SLA的通知.md"
E04 = "E04-关于双十一临时政策期满恢复常规标准的公告.md"
E05 = "E05-2025版SaaS计费与退款政策-已废止归档.md"
E06 = "E06-老客户历史价格锁定与过渡期政策说明.md"
E07 = "E07-海外节点新加坡与法兰克福计费口径补充修正.pdf"
E08 = "E08-API错误码42903与限流策略十月修正说明.md"
E09 = "E09-2026年度产品条款变更总对照表.md"
E10 = "E10-关于停售NB-100第一代网关及延保方案的公告.md"

F01 = "F01-售前选型与计费高频问答FAQ-100问.md"
F02 = "F02-售后服务与退款常见争议处理口径.md"
F03 = "F03-硬件网关现场部署与常见故障排查手册.md"
F04 = "F04-合规认证等保三级与GDPR数据驻留白皮书.md"
F05 = "F05-2026年Q3典型高难度客服工单归档脱敏集.txt"
F06 = "F06-行业词汇中英文对照与内部黑话词典.txt"

G01 = "G01-CloudNexus平台2026年版本发布日志汇总-v4.0至v4.6.md"
G02 = "G02-CloudNexus平台2026年版本发布日志汇总-v4.7至v4.12.md"
G03 = "G03-衍生产品CloudNexus-Lite个人轻量版说明书.md"
G04 = "G04-衍生产品CloudNexus-Education高校教学版专刊.md"
G05 = "G05-2025年度服务可用性与月度运维月报汇编.md"
G06 = "G06-合作伙伴生态与认证服务商名录及收费指引.txt"

H01 = "H01-连接器字段映射与数据类型转换大全.md"
H02 = "H02-制造业MES与NexusBox车间数采架构实战.md"
H03 = "H03-跨境电商多节点ERP同步与合规对账方案.md"
H04 = "H04-金融与政务私有化安全基线与等保检查清单.md"
H05 = "H05-高并发Webhook接收端设计与防重复消费参考架构.md"
H06 = "H06-工作流表达式语言与内置函数完整参考手册.md"
H07 = "H07-沙箱脚本Python与NodeJS依赖白名单及性能调优.md"
H08 = "H08-企业数据治理脱敏规则库与正则模板集.md"
H09 = "H09-大规模知识库构建切片调优与检索压测建议.md"
H10 = "H10-企业选型POC评估验收标准与压测打分模板.md"

I01 = "I01-连接器22类核心数据源配置参数与避坑百科.md"
I02 = "I02-2026年度全平台典型故障事件与RCA复盘汇编.md"
I03 = "I03-2026年度典型行业客户实施交付与架构案例集.md"
I04 = "I04-工作流十大反模式与性能诊断指南.md"
I05 = "I05-企业采购法务常见红线问题Q&A及补充协议范本.pdf"
I06 = "I06-NexusBox硬件网关固件升级ReleaseNotes-v1.0至v3.8.txt"
I07 = "I07-开放平台Webhook-18种事件完整JSON载荷示例集.md"

J01 = "J01-SaaS企业版与私有化版多租户隔离及资源配额底层架构.md"
J02 = "J02-2026年Q1至Q4月度运维与可用性实绩汇总表.md"
J03 = "J03-工单常见排查命令与数据库CDC诊断SQL手册.md"
J04 = "J04-客户成功部季度QBR巡检报告标准模板与指标解读.md"
J05 = "J05-财务对账CSV字段规范与CostCenter成本分摊指南.md"
J06 = "J06-第三方AI模型BYOK接入配置指南-OpenAI-Anthropic-百炼-DeepSeek.md"
J07 = "J07-企业审计合规与常见等保测评问答60问.md"
J08 = "J08-云枢智联官方产品术语与缩写百科全书.md"

K01 = "K01-企业续约自动扣费取消与退款反欺诈风控规范.md"
K02 = "K02-医疗健康行业私有化部署GSP合规与审计追踪方案.md"
K03 = "K03-跨境物流与海外仓WMS高频Webhook对账最佳实践.md"
K04 = "K04-2026年Q1至Q4产品功能下线与替代迁移全历史档案.md"
K05 = "K05-多活容灾演练与RTO-RPO指标白皮书.md"
K06 = "K06-企业发票抬头变更跨年红冲及外币结汇财务FAQ.md"
K07 = "K07-云枢智联开放平台GraphQL实验端点与Beta特性免责声明.md"
K08 = "K08-边缘网关NB-200Pro与NB-500Rack硬件安装巡检与机房环境规范.md"
K09 = "K09-第三方代理商渠道冲突仲裁与跨区串货处罚细则.md"
K10 = "K10-CloudNexus控制台快捷操作与键盘快捷键一览表.txt"


# tuple: (question, expectedDocuments, expectedChunks, expectedAnswer, category, difficulty)
QUERIES: list[tuple[str, list[str], list[str], str, str, str]] = [
    # ---------- 1. single_hop (15) ----------
    ("Pro 专业版月付基础价和年付 85 折折后价分别是多少？包含几个基础席位？",
     [B01], ["1,980", "20,196", "20 席位"], "月付 ¥1,980，年付 ¥20,196（85折），含 20 个基础席位。", "single_hop", "easy"),
    ("Starter 免费版每月工作流执行次数和 AI Token 额度上限是多少？",
     [A02], ["2,000 次", "50,000 tokens"], "每月 2,000 次工作流执行、50,000 AI tokens。", "single_hop", "easy"),
    ("Enterprise 企业版增购一个席位每月多少钱？",
     [B01, A02], ["68", "席位"], "¥68 / 席位 / 月（年付折算 ¥693.6 / 席位 / 年）。", "single_hop", "easy"),
    ("Ultimate 旗舰专有版私有化 K8s 部署最低需要几台控制/计算节点，单台配置多少？",
     [A08], ["3 台", "8 核", "32 GB"], "至少 3 台控制/计算节点，单节点最低 8 核 CPU / 32 GB 内存。", "single_hop", "medium"),
    ("OpenAPI 请求头 X-CN-Timestamp 允许客户端与服务端最大时间偏差是多少秒？",
     [C02], ["300 秒"], "最大允许偏差 ±300 秒。", "single_hop", "easy"),
    ("Idempotency-Key 幂等键在服务端 Redis 中缓存多久？",
     [C07], ["24 小时"], "24 小时。", "single_hop", "easy"),
    ("批量写入接口 /v3/records/batch 单次请求最多包含多少条记录，Body 不得超过多大？",
     [C07], ["500 条", "4 MB"], "最多 500 条记录，请求体不超过 4 MB。", "single_hop", "easy"),
    ("Webhook 投递超时时间是几秒？连续失败多少次会触发自动熔断？",
     [C04], ["5 秒", "50 次"], "响应超时 5 秒，连续失败 50 次触发自动熔断（60202）。", "single_hop", "medium"),
    ("NexusBox 网关本地管理页面使用的 HTTPS 端口号和串口调试波特率分别是多少？",
     [C06, A07], ["19443", "115200"], "本地管理口 HTTPS 19443，串口波特率 115200 8N1。", "single_hop", "medium"),
    ("知识库单文件上传大小上限和单文档提取文本字符上限分别是多少？",
     [A09, C01], ["20 MB", "200,000"], "单文件上限 20 MB，单文档提取字符上限 200,000 字符。", "single_hop", "easy"),
    ("Pro 专业版内置 Python/JS 代码沙箱单次内存上限和超时上限是多少？",
     [A03, H07], ["128 MB", "10 秒"], "内存 128 MB，超时 10 秒。", "single_hop", "easy"),
    ("平台连续输错密码多少次会触发账号锁定？锁定时长多久？",
     [A05, J07], ["5 次", "15 分钟"], "连续输错 5 次锁定 15 分钟。", "single_hop", "easy"),
    ("Ultimate 旗舰版的审计日志留存期是多少天？Pro 版是多少天？",
     [A02, C08], ["1,825 天", "90 天"], "Ultimate 留存 1,825 天（5 年），Pro 留存 90 天。", "single_hop", "easy"),
    ("NB-200Pro 硬件网关的含税零售价和工作温度范围是多少？",
     [A07, B01], ["4,800", "-10°C ～ 55°C"], "零售价 ¥4,800 / 台，工作温度 -10°C ～ 55°C。", "single_hop", "medium"),
    ("线上单张电子增值税发票最低起开金额是多少元？",
     [B07, K06], ["100.00"], "¥100.00。", "single_hop", "easy"),

    # ---------- 2. table (12) ----------
    ("功能对比表中，四个版本的工作流最长 Cron 定时触发最短间隔分别是多少？",
     [A02, A03], ["1 小时", "1 分钟", "10 秒", "1 秒"], "Starter 1 小时、Pro 1 分钟、Enterprise 10 秒、Ultimate 1 秒。", "table", "medium"),
    ("Pro 版在工作流超额阶梯价表中，月度超额 100 万～500 万次区间的每千次单价是多少？",
     [B02], ["1.20"], "¥1.20 / 1,000 次。", "table", "medium"),
    ("资源包规格表中，AI Token 5,000 万年度包和 2 亿永久包的官方售价各是多少？",
     [B03], ["4,500", "16,000"], "5,000 万年度包 ¥4,500，2 亿永久包 ¥16,000。", "table", "easy"),
    ("年框阶梯折扣表中，档位三（ACV 80万～199.9万）对应几折和什么账期权益？",
     [B05], ["78 折", "Net-45"], "78 折，支持 Net-45 账期并赠送 1 台 NB-500Rack + 5 人日远程实施包。", "table", "medium"),
    ("SLA 可用性表格中，如果某月实际可用性在 95.0% 到 99.0% 之间，按月费的百分之多少赔付？",
     [D02], ["25%"], "赔付当月软件月费 25% 的通用服务代金券。", "table", "easy"),
    ("保外有偿维修价目表中，NB-500Rack 更换核心主板和 NB-200Pro 更换原装外置电源各多少钱？",
     [D04], ["6,800", "260"], "NB-500Rack 更换主板 ¥6,800，NB-200Pro 更换外置电源适配器 ¥260。", "table", "medium"),
    ("组织权限表中，SEC_ADMIN（安全管理员）和 AUDITOR（只读审计员）分别有什么限制？",
     [A05], ["无权查看业务工作流明文数据", "严禁一切写操作"], "SEC_ADMIN 无权查看业务工作流明文数据或修改账单；AUDITOR 严禁一切写操作及触发运行。", "table", "medium"),
    ("RBAC 角色表中，哪个级别支持 SAML 2.0/OIDC 单点登录和最多 200 条 IP 白名单？",
     [A02], ["200 条", "Enterprise"], "Enterprise 企业版。", "table", "easy"),
    ("连接器数据类型映射表中，MySQL 的 BIGINT UNSIGNED 同步到 PostgreSQL 会映射成什么类型？",
     [H01], ["NUMERIC(20,0)"], "NUMERIC(20,0)，防止无符号 64 位整数溢出变负数。", "table", "hard"),
    ("官方 SDK 兼容表中，Go SDK 最新稳定版和最低 Go 运行时要求是什么？",
     [C05], ["v3.1.4", "Go 1.21+"], "v3.1.4，最低要求 Go 1.21+。", "table", "medium"),
    ("2026 年价格册中，加急出具《数据销毁证明》的 SKU 编码和零售价是多少？",
     [B01], ["SVC-CERT-COD", "500"], "SKU 为 SVC-CERT-COD，¥500 / 份（Ultimate 免费）。", "table", "medium"),
    ("企业机房环境规范表中，NB-500Rack 的最大功耗和工作温度上限是多少？",
     [K08], ["210W", "0°C ～ 45°C"], "峰值功耗 210W，工作温度 0°C ～ 45°C。", "table", "medium"),

    # ---------- 3. multi_hop (15) ----------
    ("2026 年 9 月在新加坡节点新购 Pro 月付 35 席位，当月跑 18 万次工作流和 400 万内置 AI Token，总计多少钱？",
     [B01, E07, E01], ["3,714", "1,980", "1,320", "138", "276"], "基础 1,980 + 增购席位 1,320 + 工作流超额含 15% 加成 138 + AI 超额含 15% 加成 276 = ¥3,714.00。", "multi_hop", "hard"),
    ("同时拥有套餐自带月额度、即将到期的赠送代金包、12 个月标准资源包和永久弹性包，扣费优先级按什么顺序？",
     [B03], ["第 1 优先级", "第 2 优先级", "第 3 优先级", "第 4 优先级", "永久有效"], "① 当月免费额度 → ② 快到期促销赠送包 → ③ 标准 12 个月资源包 → ④ 永久弹性包 → ⑤ 按量后付费。", "multi_hop", "medium"),
    ("某 Pro 客户在 2026-09-10 年付 ¥20,196，同时买并激活了一个 ¥4,500 的 5,000 万 AI 包，第 5 天申请退款能退多少？",
     [D03, E01, B03], ["19,919.34", "276.66", "4,500"], "软件订阅扣除 5 天折算费 ¥276.66 退回 ¥19,919.34；已激活的 ¥4,500 资源包依 Q3 修订不退。", "multi_hop", "hard"),
    ("客户购买 Enterprise 年付（¥69,360）在剩余 200 天时通过模式 A 从 Pro 年付（¥20,196）升级上来，差价怎么算？",
     [B04, B01], ["26,939.18", "49,164"], "(69,360 - 20,196) × (200 / 365) ≈ ¥26,939.18。", "multi_hop", "hard"),
    ("某 Enterprise 客户在 2026 年 10 月新签约，当月共跑了 320 万次工作流和 2,500 万内置 AI Token，按量超额各是多少钱？",
     [B02, E01], ["1,960", "1,200"], "工作流超额 220 万次（前 100 万×1.00 + 后 120 万×0.80）= ¥1,960；AI 超额 1,000 万按 ¥0.12 = ¥1,200。", "multi_hop", "hard"),
    ("Pro 版客户逾期欠费不续费，从逾期第一天起算，经过宽限期和冷归档期，最晚第几天会被彻底物理擦除？",
     [B06, E01], ["7 个自然日", "30 个自然日", "37 天"], "Pro 宽限期 7 天 + 冷归档期 30 天，最晚第 37 天物理擦除（Enterprise 为 15+30=45 天）。", "multi_hop", "hard"),
    ("某月杭州节点全月 43,200 分钟里连续宕机 60 分钟，Pro 版用户能获得多少 SLA 赔付？必须在什么时候前提交？",
     [D02], ["10%", "30 个自然日"], "可用性 99.86% < 99.9% 且 ≥ 99.0%，获赔 10% 月费代金券，须在受影响自然月结束后 30 个自然日内提交。", "multi_hop", "hard"),
    ("2026 年 10 月老客户拿 3 台旧款 NB-100 换购 3 台 NB-200Pro，总共实付多少钱？旧机要寄回吗？新机保修多久？",
     [E10, E02], ["600", "4,200", "无需快递寄回", "24 个月"], "每台抵 ¥600 实付 ¥4,200（3 台共 ¥12,600）；旧机无需寄回；若为 Enterprise+ 在保合约客户则享 24 个月整机质保。", "multi_hop", "hard"),
    ("Enterprise 年框档位二（30万～79.9万）与教育公益 6 折相比，公立高校想买两台 NB-500Rack 网关能打 6 折吗？",
     [B05, B08], ["9 折", "不适用 6 折"], "不能。教育公益 6 折仅限 Pro/Enterprise 软件订阅，硬件网关最高仅享 9 折教育价。", "multi_hop", "hard"),
    ("在法兰克福节点部署的 Enterprise 组织既想用 BYOK 接 Anthropic，又希望满足 GDPR 导出，要完成哪些手续和注意什么维度？",
     [J06, E07, F04], ["ANTHROPIC", "DPA", "1024"], "配置 ANTHROPIC 协议 BYOK、在安全中心签署 GDPR DPA 附录；更换向量模型注意底层 1024 维度匹配，否则需重建索引。", "multi_hop", "hard"),
    ("车间买回 NB-200Pro 接西门子 PLC，突然全红离线报 50307，现场应该用什么端口或串口命令怎么排查？",
     [C01, C06, F03], ["50307", "300 秒", "115200", "cn-gw ntp sync"], "50307 为时钟偏差超 300 秒导致 mTLS 失败，通过 19443 或 115200 8N1 串口放行 UDP 123 并执行 cn-gw ntp sync。", "multi_hop", "hard"),
    ("Enterprise 客户签收备用 NB-200Pro 后最晚几个工作日要寄回坏件？如果不寄回怎么扣钱？",
     [D06, B01], ["10 个工作日", "4,800"], "须在签收新机次日起 10 个工作日内寄回坏件；逾期不还按零售价 ¥4,800 扣款。", "multi_hop", "medium"),
    ("2026 年 3 月 4 日深圳可用区 B 故障导致 28 分钟不可用，为什么 Pro 没赔而 Enterprise 赔了 10%？",
     [I02, D02, J02], ["99.935%", "21.6 分钟", "10%"], "该月可用性 99.935%，高于 Pro 99.9%（43.2 分钟）阈值，但低于 Enterprise 99.95%（21.6 分钟）阈值，故仅 Enterprise 获赔 10%。", "multi_hop", "hard"),
    ("Pro 客户想在工作流用 Python 沙箱把 2 万条数据批量写入 `/v3/records/batch`，应该怎么避开 30402 和 60103 报错？",
     [H07, C07, H06], ["csv.DictReader", "chunkArray", "500 条"], "Pro 沙箱上限 128MB 建议不用 pandas 改用 csv.DictReader 流式读取，再用 chunkArray 按 ≤500 条/≤4MB 分批写入。", "multi_hop", "hard"),
    ("公司决定彻底退订并要求拿到《数据销毁证明》，最快多久能擦完？Enterprise 客户出证要花多少钱？",
     [D07, B01], ["72 小时", "500"], "发起加急主动注销可在 72 小时内完成 NIST 800-88 擦除；Enterprise 出证收取 ¥500/份（Ultimate 免费）。", "multi_hop", "medium"),

    # ---------- 4. revision_conflict (18) ----------
    ("2026 年 9 月新买的 Pro 专业版，无理由退款窗口到底是 14 天还是 7 天？",
     [E01, D03, E09], ["7 个自然日", "2026-07-01"], "7 个自然日。2026-07-01 生效的 Q3 修订公告已将原 14 天缩短为 7 天（2025 版已废止）。", "revision_conflict", "medium"),
    ("2026 年 10 月新签约的客户，平台内置 AI Token 按量超额单价是多少？和 2025 版有什么变化？",
     [E01, E05, E09], ["0.12", "0.08"], "现行新口径为 ¥0.12 / 1,000 tokens（2025 旧版与 2026-07-01 前锁定老客户为 ¥0.08）。", "revision_conflict", "medium"),
    ("2026 年 4 月签署的 Pro 年付客户（仍在原合约期未升配降级），7 月以后超额 AI Token 按 0.08 还是 0.12 算？",
     [E06, E01], ["0.08", "2026-07-01 之前"], "按 ¥0.08 / 1,000 tokens 结算，符合老客户历史价格锁定政策（Grandfathering）直至周期届满或升/降级。", "revision_conflict", "hard"),
    ("接上题，如果这位 2026 年 4 月的老客户在 2026 年 9 月主动补差价升级到 Enterprise，还能继续保留 0.08 锁价吗？",
     [E06], ["失去旧版", "主动发起跨版本升级"], "不能。主动跨版本升级或降级会触发退出老客户锁价机制，立即切换至 ¥0.12 新口径。", "revision_conflict", "hard"),
    ("我买了个 100 万次工作流年度资源包刚点激活一次没跑，能像去年那样扣 15% 手续费把钱退回来吗？",
     [E01, B03, E05], ["不可退", "未激活", "15%"], "不能。2026-07-01 起 Q3 修订已取消激活包部分退费机制，已激活资源包一律 100% 不可退（仅未激活 7 日内可退）。", "revision_conflict", "medium"),
    ("Pro 版欠费不交钱，只读宽限期到底有 30 天还是 7 天？",
     [B06, E01, E05], ["7 个自然日", "废止"], "7 个自然日（Enterprise 为 15 天）；全版本 30 天宽限期属于已于 2026-06-30 废止的 2025 旧规。", "revision_conflict", "medium"),
    ("2026 年 11 月 Enterprise 客户随年框新收到的 NB-200Pro，整机保修和 DOA 换新分别多久？",
     [E02, D04, E09], ["24 个月", "30 个自然日"], "2026-10-01 二次补充修正后，Enterprise/Ultimate 在保合约内整机质保延至 24 个月，DOA 换新延至 30 个自然日。", "revision_conflict", "medium"),
    ("既然 Enterprise 硬件延保到 24 个月，那这台 NB-200Pro 的外置电源适配器第 10 个月坏了能免费保修吗？",
     [E02, D04], ["6 个月", "维持 6 个月不变"], "不能免费保修。修正案明确所有型号锂电池、外置电源适配器及天线仍维持 6 个月有限质保不变。", "revision_conflict", "hard"),
    ("Pro 版客户自己单买一台 NB-200Pro，在 2026 年 11 月第 20 天坏了能走 30 天 DOA 换新吗？",
     [E02, D04], ["15 个自然日", "12 个月"], "不能。30 天 DOA 与 24 个月延保仅限 Enterprise/Ultimate 合约客户；Pro 单购仍执行 15 天 DOA 与 12 个月整机质保。", "revision_conflict", "hard"),
    ("2026 年 2 月买的 NB-200Pro（Enterprise 有效合约期内至今未过保），10 月修正后能自动升级到 24 个月质保吗？",
     [E02], ["溯及延长", "24 个月"], "可以。2026-10-01 当日仍在保且在有效合约内的 Enterprise/Ultimate 设备自动免费溯及延长至 24 个月。", "revision_conflict", "hard"),
    ("新加坡节点买 Enterprise 年付，基础套餐费 ¥69,360 还要加 15% 海外地域附加费吗？",
     [E07, B01], ["豁免", "69,360"], "不需要！2026-08-15 补充修正明确豁免基础订阅费、增购席位费和硬件采购的 15% 加价，仅超额算力与海外资源包加收 15%。", "revision_conflict", "medium"),
    ("在新加坡节点使用按量超额 AI Token（新客户），实际单价是多少元/千 tokens？",
     [E07, B01], ["0.138", "15%"], "¥0.12 × 1.15 = ¥0.138 / 1,000 tokens。", "revision_conflict", "hard"),
    ("Enterprise 企业版 2026 Q3 修订后，数据同步行第一阶梯超额单价是涨了还是降了？现在是多少？",
     [E01, B01, B02], ["10.00", "下调"], "降价让利了，由原 ¥12.00 / 100 万行下调至 ¥10.00 / 100 万行（Pro 仍为 ¥12.00）。", "revision_conflict", "medium"),
    ("现在 2026 年 12 月，Enterprise 企业版的 API 突发限流倍率是多少，突发上限多少 QPS？",
     [E08, E04, C03], ["2.0x", "1,000 QPS"], "2.0x，即 1,000 QPS（2026-10-08 永久由 1.5x 提升至 2.0x，双十一结束后在 E04 明确保留）。", "revision_conflict", "hard"),
    ("收到 HTTP 429 但 JSON 里的 code 是 42909，和以前的 42903 有什么本质区别？能自动重试吗？",
     [E08, C01, C03], ["42909", "retryable", "日预算"], "42909 是 2026-10 新增的 AI Token 日预算硬熔断（retryable=false，不能重试）；42903 是瞬时并发 QPS 限流（可退避重试）。", "revision_conflict", "medium"),
    ("2026 年 11 月 12 日（双十一期间）Pro 版出现 429 限流和 P1 工单时按什么标准执行，现在 12 月还一样吗？",
     [E03, E04], ["200 QPS", "100 QPS", "30 分钟", "2 小时"], "11-01~11-15 期间 Pro 临时放宽至 200 QPS 和 P1 30 分钟；11-16 起已恢复常态 100 QPS 与 2 小时。", "revision_conflict", "hard"),
    ("公司忘记关自动续费被扣了一整年 Pro 年费，18 小时后发现且没用额度，能破例全额退款吗？",
     [D03, F02, K01], ["48 小时内", "1%"], "可以。符合自动续费扣款 48 小时内且新周期用量低于 1% 的误扣救济条件，可原路全额退回。", "revision_conflict", "medium"),
    ("2026 年 10 月后还想新买 5 台 NB-100 桌面小网关，为什么下单报 50403？还能提供维修到哪天？",
     [E10, C01], ["2026-09-30", "2028-09-30", "50403"], "NB-100 已于 2026-09-30 停售（EOS），故报 50403；存量机备件及安全支持持续至 2028-09-30 EOL。", "revision_conflict", "medium"),

    # ---------- 5. temporal_filter (10) ----------
    ("2025 年 4 月全网可用性跌破 99.9% 的事故原因是什么，和 2026 年 3 月深圳事故有什么区别？",
     [G05, I02], ["2025-04", "99.88%", "99.935%"], "2025-04 为杭州 BGP 光缆中断（可用性 99.88%，52 分钟）；2026-03 为深圳可用区 B 割接抖动（99.935%，28 分钟）。", "temporal_filter", "hard"),
    ("双十一临时政策期满恢复公告 E04 是从哪一天零时开始正式生效的？",
     [E04], ["2026-11-16"], "2026-11-16 00:00:00（UTC+8）。", "temporal_filter", "easy"),
    ("v2.x 系列旧版官方 SDK 会在哪一天彻底终止支持（EOL）？",
     [C05, K04], ["2027-03-31"], "2027-03-31。", "temporal_filter", "medium"),
    ("Legacy SOAP 1.1 Bridge 和 Flash 监控大盘分别是在什么日期正式下线的？",
     [A10, K04], ["2026-03-15", "2025-12-31"], "Legacy SOAP 1.1 于 2026-03-15（v4.2）移除；Flash 大盘于 2025-12-31 停服。", "temporal_filter", "medium"),
    ("NexusBox 硬件固件哪个版本开始把时钟偏移预警提前到 120 秒以预防 50307？发布于哪天？",
     [I06], ["v3.8.0", "2026-11-20", "120 秒"], "v3.8.0（2026-11-20 发布）新增 120 秒漂移提前预警。", "temporal_filter", "hard"),
    ("2026 年 9 月法兰克福节点发生 14 分钟握手异常，是哪个版本档位的客户获赔了 SLA 代金券？",
     [J02, I02], ["99.968%", "Ultimate", "10%"], "2026-09 可用性 99.968%，仅低于 Ultimate 99.99% 标准，向 4 家欧洲 Ultimate 客户赔付 10%。", "temporal_filter", "hard"),
    ("截至 2026 年 12 月，云枢智联最新的平台主线版本和刚推出的高危擦除功能是什么？",
     [G02], ["v4.12.0", "加急注销"], "v4.12.0（2026-12-08 发布），新增合规模板 72 小时加急彻底物理覆盖擦除与检索多样性控制。", "temporal_filter", "medium"),
    ("2026 年 7 月 1 日之前下单购买的 Pro 版与 7 月 1 日之后购买的，欠费宽限期有过渡差异吗？",
     [E06, B06], ["过渡保护", "7 个自然日"], "有。2026-07-01 前签约仍在原周期的客户享受原有宽限期过渡保护，到期续约或升/降级后切换为新规（Pro 7 天）。", "temporal_filter", "hard"),
    ("OpenAPI v1 匿名状态接口 `/v1/public/status` 是在哪一天彻底关闭的？",
     [A10, C09, K04], ["2026-06-01"], "2026-06-01（v4.4.0）。", "temporal_filter", "easy"),
    ("2026-12-02 客户把私有化 v4.6 直接升级到 v4.12 为什么被拦了？正确路径是什么？",
     [A08, F05, G02], ["50502", "v4.9"], "私有化最多跨 2 个小版本滚动升级（超限报 50502），必须按 v4.6 -> v4.9 -> v4.12 两步升级。", "temporal_filter", "hard"),

    # ---------- 6. paraphrase (14) ----------
    ("车间那个小黑盒时差太大连不上云端一直报错，怎么插线抢救校时？",
     [F06, C06, F03], ["50307", "115200", "cn-gw ntp sync"], "50307 时钟偏差超 300 秒，用串口 115200 8N1 或 19443 本地口放行 UDP 123 并执行 cn-gw ntp sync。", "paraphrase", "hard"),
    ("花钱买了加油包点开启了还没咋用，现在不想要了能把钱退给我吗？",
     [F06, B03, E01], ["不可退", "20109"], "不能。已激活资源包自 2026 Q3 修订起严格 100% 不可退费或折现（错误码 20109）。", "paraphrase", "medium"),
    ("听说出海去新加坡要整体加价 15%，那我买人头席位账号也要多交 15% 的钱吗？",
     [F06, E07, F01], ["豁免", "15%"], "不需要。基础订阅费和增购席位费明确豁免 15% 地域附加费，15% 只针对按量超额算力、存储和海外资源包。", "paraphrase", "medium"),
    ("我们这种早些年签的老户，AI 扣费怎么还是八分钱不是一毛二？会一直维持吗？",
     [F06, E06], ["0.08", "到期"], "老客户锁价（Grandfathering）在 2026-07-01 前的原合约期内保持 ¥0.08，但到期续约、升/降级或冷归档解冻后会切换为 ¥0.12。", "paraphrase", "hard"),
    ("刚拆包就发现网口坏了的盒子，能直接换一台全新的吗？快递费算谁的？",
     [F06, D04, D06], ["DOA", "双向", "30 个自然日"], "属于 DOA 开箱即损，双向运费由云枢承担免费换新；Pro 为 15 天，Enterprise/Ultimate 自 2026-10 修正后为 30 天。", "paraphrase", "medium"),
    ("机器进水里头试纸变红了，还能按 24 个月免费修主板吗？",
     [F06, D04, F05], ["50401", "免责", "付费"], "不能。内部试纸变红属于进液侵蚀免责条款（50401），丧失免费保修资格，仅支持付费维修。", "paraphrase", "medium"),
    ("公司两个独立注册的子公司账号，能不能把这边富余的流量抵扣包划一点过去用？",
     [B03, A10, C01], ["20108", "严禁", "tenantId"], "不能。资源包与 tenantId 强绑定，严禁在不同企业主体账号间划转或共享（报错 20108）。", "paraphrase", "medium"),
    ("我不想用你们平台自带的 AI 扣 token 费，能不能插我自己的阿里云百炼或者 DeepSeek API Key？",
     [F06, A06, J06], ["BYOK", "不扣减"], "可以，Pro 及以上支持 BYOK 模式配置百炼/DeepSeek 等，不扣平台内置 AI Token 配额。", "paraphrase", "easy"),
    ("工作流里加了 20 多个节点和一个循环 120 次的 ForEach，跑一遍到底扣几次配额？",
     [A03, F01], ["1 次", "50 次"], "主干节点计 1 次，ForEach 每满 50 次迭代加计 1 次（120 次加计 2 次），合计扣 3 次。", "paraphrase", "hard"),
    ("我把源库几千万订单用 WHERE 过滤后只同步进来 20 万条，扣额度是按源表还是目标写入算？",
     [A04, F01], ["成功写入目标端", "不计入"], "按实际成功写入目标端的 20 万行扣减，被前置过滤丢弃的行不计入消耗。", "paraphrase", "medium"),
    ("我想彻底注销跑路，顺便拿一份盖红章的删库证明给合规审计交差，咋收费？",
     [F06, D07], ["500", "NIST", "72 小时"], "可申请加急擦除（72 小时完成）并开具《数据销毁证明》；Ultimate 免费，Pro/Enterprise ¥500/份。", "paraphrase", "medium"),
    ("为啥我们 Python 脚本节点读个几十兆大表格就崩了报 30402？",
     [H07, C01, F01], ["128 MB", "csv.DictReader"], "30402 是内存溢出 OOM；Pro 沙箱仅 128MB，不要 import pandas 全量加载，改用 csv.DictReader 流式读取。", "paraphrase", "medium"),
    ("如果公司忘了续费已经彻底断服了，补交欠款解冻数据还要额外收开机解冻费吗？",
     [B06, F01], ["不额外收取", "30 分钟 ～ 4 小时"], "不额外收取解冻手续费，补清欠款后约 30 分钟～4 小时重建索引恢复。", "paraphrase", "medium"),
    ("以前买过好几台桌面一代老小盒，现在听说停产了，升级换企业新盒子能抵多少钱？旧机器用寄回去吗？",
     [F06, E10], ["600", "无需快递寄回"], "每台旧 NB-100 SN 可抵扣 ¥600 买 NB-200Pro（实付 ¥4,200），旧机无需寄回（绑定 30 天后云端作废）。", "paraphrase", "medium"),

    # ---------- 7. english (12) ----------
    ("What is the current AI token overage price for new customers after July 1, 2026?",
     [E01, B01], ["0.12"], "¥0.12 per 1,000 tokens (15% surcharge applies in ap-sg-1 / eu-de-1).", "english", "medium"),
    ("How long is the warranty period for NB-200Pro under an active Enterprise contract after October 1, 2026?",
     [E02, D04], ["24 个月", "30 个自然日"], "24 months for the main unit and 30 calendar days DOA replacement (accessories stay at 6 months).", "english", "medium"),
    ("What does error code 42909 mean and is it retryable?",
     [C01, E08, C03], ["42909", "AI_TOKEN_DAILY_CIRCUIT_BREAKER"], "Daily AI token budget circuit breaker triggered; retryable is false.", "english", "medium"),
    ("What are the Webhook exponential backoff retry intervals and circuit breaker threshold?",
     [C04, H05], ["10s", "50 次"], "6 retries at 10s, 30s, 2m, 10m, 30m, 2h; circuit breaker trips after 50 consecutive failures.", "english", "medium"),
    ("What is the maximum number of records and payload size for a single batch write request?",
     [C07, C01], ["500 条", "4 MB"], "500 records and 4 MB max payload; partial failures return HTTP 207 (60104).", "english", "easy"),
    ("What is the Enterprise API steady and burst QPS limit after the October 2026 amendment?",
     [E08, C03, E04], ["500 QPS", "1,000 QPS", "2.0x"], "500 QPS steady, 2.0x burst = 1,000 QPS (retained after Nov 11 promotion ended).", "english", "hard"),
    ("Does the 15% overseas regional surcharge apply to Enterprise base subscription fees or add-on seats?",
     [E07, B01], ["豁免", "15%"], "No, base subscription and add-on seat fees are explicitly exempt; only overages, storage, and regional packs incur +15%.", "english", "medium"),
    ("What is the difference between CloudNexus-Lite and Pro regarding the unconditional refund window?",
     [G03, E01, D03], ["3 个自然日", "7 个自然日"], "CloudNexus-Lite allows 3 calendar days (72h), whereas Pro allows 7 calendar days.", "english", "hard"),
    ("What happens to an overdue Pro tenant during the grace period and when is data permanently erased?",
     [B06], ["7 个自然日", "30 个自然日"], "7-day read-only grace period followed by 30 days cold archive; permanent NIST 800-88 erasure on day 38 (after day 37).", "english", "hard"),
    ("Are Beta features or GraphQL preview endpoints covered by the 99.95% Enterprise SLA?",
     [K07], ["BETA", "排除在 SLA"], "No, Beta endpoints are explicitly excluded from SLA uptime calculations and financial credits.", "english", "medium"),
    ("Which security certifications has CloudNexus obtained?",
     [F04, A01], ["ISO/IEC 27001", "SOC 2 Type II"], "MLPS Level 3, ISO/IEC 27001, ISO/IEC 27701, and SOC 2 Type II.", "english", "easy"),
    ("What is the minimum cluster sizing for an air-gapped Ultimate Kubernetes deployment?",
     [A08], ["3 台", "8 核", "32 GB"], "At least 3 control/worker nodes (8C/32GB each) and 2 PG/Redis nodes (8C/32GB each).", "english", "medium"),

    # ---------- 8. distractor (14) ----------
    ("个人版 CloudNexus-Lite 买完觉得不好用，能按 7 天无理由退钱吗？",
     [G03, D03], ["3 个自然日", "39"], "不能按 7 天退！个人轻量版 CloudNexus-Lite（¥39/月）仅支持 3 个自然日（72 小时）内无理由退款，7 天是主产品 Pro 的规则。", "distractor", "hard"),
    ("高校买了 CloudNexus-Education 教学实训版，能不能在暑假拿它帮校外商业公司同步 ERP 顺便申请 99.9% SLA 赔付？",
     [G04, B08], ["严禁", "无 SLA 经济赔付"], "绝对不行。Education 教学版严禁商用（违规触发 20116 关停不退费），且不包含任何 SLA 经济赔付保障。", "distractor", "hard"),
    ("生产环境直接使用了 `/v3-beta/graphql` Beta 实验端点，结果本月挂了 2 小时，按 Enterprise 99.95% SLA 能赔多少？",
     [K07, D02], ["排除在 SLA", "BETA"], "0 元（不赔付）。Beta 实验特性明确排除在 SLA 赔付范围之外，且工单按 P3 排队。", "distractor", "hard"),
    ("在阿里云云市场用储值卡买的 Enterprise 订阅，现在想开发票和申请退订，能直接让云枢财务给开专票和退款吗？",
     [B10], ["由对应云厂商平台", "对应云市场订单中心"], "不能。云市场订单由云厂商平台直接开具发票，退款也必须在云市场订单中心发起（但赠送硬件由云枢在登记后 3 个工作日内补发）。", "distractor", "hard"),
    ("通过钻石级认证服务商签约代采的订单，终端客户可以绕开代理商直接找云枢官方退现金吗？",
     [B08, G06], ["谁收款谁开票", "原路通过该代理商"], "不能。须遵循“谁收款谁开票谁退款”原则，现金必须原路通过签约代理商退还。", "distractor", "medium"),
    ("2026 年 12 月新买的 Enterprise 版，现在月度同步超额单价第一阶梯是 ¥12/百万行还是 ¥10/百万行？",
     [B02, E01, E05], ["10.00", "Enterprise"], "¥10.00 / 100 万行（Pro 为 ¥12.00；Enterprise 在 2026 Q3 从 12 元降到了 10 元）。", "distractor", "medium"),
    ("在 Pro 专业版里，MySQL/PG/Oracle 三种数据库的实时 CDC 和写入权限全部都开放吗？",
     [A02, A04, I01], ["CDC 模式仅 Enterprise+", "40301"], "不开放。CDC 实时变更捕获仅 Enterprise+ 开放；Oracle 在 Enterprise 也仅限只读，写入 Oracle 必须 Ultimate。", "distractor", "hard"),
    ("私有化 Ultimate 版的离线 `.lic` 到期忘了续费，会像公有云 Pro 那样 7 天后停服并在 37 天后自动删库吗？",
     [A08, B06], ["30 个自然日", "绝对不会被平台自动删除"], "不会！私有化 `.lic` 到期内置 30 天存量运行保护期，期满锁定调度但本地数据绝不会自动删除。", "distractor", "hard"),
    ("我是 Pro 用户，在 2026 年 12 月遇到严重降级故障（P1），应该按 30 分钟响应催单吗？",
     [D05, E04, E03], ["2 小时内", "2026-11-16"], "不是。Pro 版 P1 常规响应时效为 2 小时内；30 分钟仅限 11/01~11-15 双十一临时窗口，11/16 已收回。", "distractor", "hard"),
    ("错误码 10006（SIGNATURE_MISMATCH）和 10007（TIMESTAMP_EXPIRED）都是 401，它们的排查方法一样吗？",
     [C01, C02], ["10006", "10007", "300 秒"], "不一样。10006 是规范签名串拼接或 Body 原始字节改动；10007 是本机时钟与服务端偏差超 ±300 秒需校时。", "distractor", "medium"),
    ("企业年框客户签署 80 万档位三（78 折），是在官网 85 折年付价 ¥69,360 基础上再打 78 折吗？",
     [B05], ["81,600", "63,648", "替代折扣"], "不是连乘叠加！78 折是替代目录年价的折率，按原目录年价 ¥81,600 × 0.78 = ¥63,648 计算。", "distractor", "hard"),
    ("云枢平台目前是否支持使用 Enterprise 自带连接器直接用原生 SAP RFC 驱动连接 SAP S/4HANA？",
     [A02, A04, I01, C01], ["40302", "Ultimate"], "不支持。Enterprise 仅支持 SAP OData HTTP 同步；原生 SAP RFC 驱动仅限 Ultimate（否则报错 40302）。", "distractor", "medium"),
    ("使用国内支付宝双币信用卡支付新加坡节点 USD 账单，会不会额外产生其他通道费用，能开中国内地 6% 专票吗？",
     [B07, E07, K06], ["1.5%", "不能开具中国内地 6% 增值税"], "跨币种信用卡可能由发卡行收 1.5% 货币转换费；新加坡主体 USD 签单出具 Commercial Invoice，不能开中国内地 6% 专票。", "distractor", "hard"),
    ("2026-10-08 起 Enterprise 突发限流调高到 1,000 QPS，为什么某客户在 `10-11` 当天并发才 20 QPS 还是狂报 HTTP 429？",
     [F05, E08, C01], ["42909", "日预算"], "报的是 42909（AI Token 日预算硬熔断），而非 42903 QPS 限流，调整日预算阈值或切 BYOK 才有效。", "distractor", "hard"),

    # ---------- 9. long_tail (15) ----------
    ("个人访问令牌（PAT）的最长有效期是多少天？离职员工通过 SCIM 停用后多久失效？",
     [A05, C02], ["365 天", "60 秒内"], "PAT 最长有效期 365 天；SCIM 离职同步在 60 秒内吊销其全部会话与 PAT。", "long_tail", "medium"),
    ("同一个企业订单已经免费红冲重开过一次增值税电子发票，第二次再想修改抬头重开要收多少钱协同费？",
     [B07, K06], ["50"], "每笔订单仅享 1 次免费重开，超出 1 次收取 ¥50 / 次人工税务协同费。", "long_tail", "medium"),
    ("私有化纯离线涉密集群如果损坏遗失了官方 USB 加密狗，能按硬件保修免费换新吗？补办要多少钱？",
     [A08, B01], ["2,000", "不享受"], "不享受常规免费换新，损坏遗失补办收取 ¥2,000 / 枚工本费。", "long_tail", "medium"),
    ("同一工作空间每天最多可以发起几次知识库全量 ZIP 导出？两次之间冷却多久？",
     [A09, C01], ["3 次", "30 分钟"], "每天最多 3 次，两次间隔冷却时间为 30 分钟（否则报 60401）。", "long_tail", "medium"),
    ("NexusBox 硬件 OTA 升级写入备用分区重启后，如果多少秒内连不上云端就会触发 Watchdog 自动回滚？",
     [A07, I06], ["180 秒"], "180 秒内未能通过云端 mTLS 健康心跳回执即自动回滚至稳定分区。", "long_tail", "medium"),
    ("工作流人工审批节点进入 SUSPENDED 挂起状态最长可以保留多少天？等待期扣工作流执行次数吗？",
     [A03, C01], ["30 个自然日", "不扣费"], "最长保留 30 个自然日（超时报 30102 关闭）；等待期间不扣工作流执行额度。", "long_tail", "medium"),
    ("同一批处理内如果 500 条记录只有 3 条格式错误，开启什么 URL 参数可以改为全量事务回滚而不是 HTTP 207？",
     [C07], ["atomic=true"], "在 `/v3/records/batch` 拼接 `?atomic=true` 参数即可切换为全成功或全回滚事务模式。", "long_tail", "hard"),
    ("主服务协议 MSA 第 3.2 条规定逾期付款从第几天开始收滞纳金？日利率和累计上限各是多少？",
     [B09], ["第 16 日", "万分之三", "10%"], "自逾期第 16 日起按每日万分之三（0.03%/日）收取，累计上限不超过逾期本金的 10%。", "long_tail", "hard"),
    ("标准 MSA 约定的默认争议仲裁机构是哪家？哪些大客户可以协商换仲裁地或法院？",
     [B09, I05], ["杭州仲裁委员会", "200 万"], "默认杭州仲裁委员会；年框 ≥ ¥200 万的央国企或金融机构可协商北京/上海仲裁委或被告所在地法院。", "long_tail", "hard"),
    ("现场专家驻场交付人天的报价和最小起订量是多少？三线以下城市差旅怎么算？",
     [D08, B01], ["4,500", "3 人日", "实报实销"], "¥4,500 / 人日，3 人日起订；一二线城市含差旅，三线及以下及偏远工厂按票据实报实销。", "long_tail", "medium"),
    ("组织开启合规模式后的职责分离（SoD）原则具体禁止哪两个角色同时授予同一账号？",
     [A05, H04, J07], ["ORG_OWNER", "SEC_ADMIN"], "禁止同一账号同时兼任 ORG_OWNER 与 SEC_ADMIN（强绑报错 10017）。", "long_tail", "medium"),
    ("PostgreSQL 源库开启实时 CDC 后如果长期没有业务写入，云枢怎么防止 replication slot WAL 撑爆磁盘？",
     [A04, I01], ["_cloudnexus_heartbeat", "60 秒"], "每 60 秒自动向 `_cloudnexus_heartbeat` 心跳表写入记录以推进 confirmed_flush_lsn。", "long_tail", "hard"),
    ("PDF 文档上传到知识库时，单页提取有效字符低于多少会被视为扫描页并尝试调用视觉 OCR？",
     [H09, C01], ["40"], "单页有效字符低于 40 字符（未配置视觉模型时将跳过或告警 40602）。", "long_tail", "medium"),
    ("年框协议期满没有用完的年度承诺消费余额能直接退款或者全部滚存到明年吗？",
     [B05], ["作废清零", "15%"], "期满未用完部分原则上自动作废清零不可退现；仅当续签金额 ≥ 上年 120% 且经 VP 审批最多可结转剩余余额的 15%。", "long_tail", "hard"),
    ("错误码 `50102` (`GATEWAY_SN_UNBOUND`) 除了未绑定外，还有哪种业务场景会导致机器突然无法上线？",
     [C01, E10], ["以旧换新", "作废"], "常见于旧款 NB-100 参与以旧换新抵扣 ¥600 购买 NB-200Pro 后，新机绑定满 30 天导致旧机 SN 被云端自动解绑作废。", "long_tail", "hard"),

    # ---------- 10. boundary (12) ----------
    ("云枢智联支持配置定时自动轮询第三方 FTP 或 SFTP 目录的新增文件并触发工作流吗？",
     [A03, A10, F01], ["不支持", "FTP"], "不支持主动轮询 FTP/SFTP 触发器；建议改用 OSS/S3 对象存储事件或用本地 NexusBox 脚本监听推 Webhook。", "boundary", "medium"),
    ("我买的是 Enterprise 共享公有云版，能不能把公司自己微调的 14B `.gguf` 模型文件传到你们平台服务器上运行？",
     [A06, A10, F01], ["不支持", "Ultimate"], "共享公有云版明确不支持上传任何本地模型权重文件（.gguf/.safetensors），仅支持 BYOK 远程 API；本地托管需选购 Ultimate。", "boundary", "medium"),
    ("能用 USDT 或比特币支付云枢智联的年度账单吗？",
     [A10, B07, F01], ["不支持", "加密货币"], "不支持任何虚拟货币（BTC/ETH/USDT）付款。", "boundary", "easy"),
    ("母公司和子公司分别开了两个云枢账号，可以把母公司没用完的 AI Token 资源包直接划拨转给子公司吗？",
     [B03, A10, F01], ["不支持", "严禁", "tenantId"], "不支持，严禁在不同企业主体账户之间划转或共享资源包。", "boundary", "easy"),
    ("平台有没有提供 Windows / macOS 原生桌面安装客户端（.exe 或 .dmg）？",
     [A10], ["不支持", "不提供独立桌面客户端"], "暂不提供原生桌面客户端，全部操作通过现代浏览器访问控制台完成。", "boundary", "medium"),
    ("能否直接购买连接器来替代 Python 爬虫，让云枢平台内置无头浏览器自动去抓取竞品官网价格页？",
     [A10, C01], ["不支持", "40504"], "不提供通用网页无头爬虫连接器（报错 40504），需客户在外部自行采集后通过 API 推送。", "boundary", "medium"),
    ("可以通过车间现场的 NexusBox 边缘网关直接向西门子 PLC 发送指令修改生产参数或启停机器吗？",
     [A10, F03, C01], ["只读采集", "50103"], "不支持反向写入控制！NexusBox 出厂固件物理屏蔽了对 Modbus/OPC UA 的写入指令（触发报错 50103）。", "boundary", "medium"),
    ("公司安全管理员不小心删错了一条敏感工作流，能由 ORG_OWNER 把当天那几条审计日志删掉抹除记录吗？",
     [A10, C08, J07], ["无权", "不可", "DELETE"], "绝对不可以。任何角色（含 ORG_OWNER 与 SEC_ADMIN）在订购期内均无权删除或篡改审计日志。", "boundary", "medium"),
    ("2026 年 12 月升级到最新 v4.12 后，还能在后台开启已经用顺手的 Legacy SOAP 1.1 Bridge 连接器吗？",
     [A10, C09, K04], ["下线", "40503"], "不能，Legacy SOAP 1.1 Bridge 已于 2026-03-15（v4.2）彻底从镜像中移除下线（报错 40503）。", "boundary", "medium"),
    ("云枢智联对跨云地域（比如从杭州节点一键热迁移所有历史运行日志到法兰克福节点）支持吗？",
     [A09, C01], ["不支持一键", "20120"], "不支持一键后台热迁移，需导出工作流 DSL 与文档原件后在目标地域新建组织导入重建，且历史流水不可迁移合并。", "boundary", "medium"),
    ("云枢智联有提供面向个人消费者的智能家居 Wi-Fi 路由器或手机流量卡套餐吗？",
     [], ["知识库未提及"], "知识库中未提及云枢智联提供个人消费级智能家居路由器或手机流量卡套餐（超出知识库边界应诚实说明未找到）。", "boundary", "hard"),
    ("云枢智联 2027 年第三季度的内部财务营收预测和上市时间表是多少？",
     [], ["知识库未提及"], "知识库中未提及公司内部财务营收预测或上市时间表信息（超出知识库范围应如实拒答）。", "boundary", "hard"),
]


def main() -> None:
    if not DOCS_DIR.is_dir():
        sys.exit(f"Documents dir missing: {DOCS_DIR}")
    available = {p.name for p in DOCS_DIR.iterdir() if p.is_file()}

    items = []
    for idx, (q, docs, chunks, ans, cat, diff) in enumerate(QUERIES, start=1):
        for d in docs:
            if d not in available:
                raise AssertionError(f"Query q{idx:03d} references missing doc: {d}")
        items.append(
            {
                "id": f"cn{idx:03d}",
                "question": q,
                "expectedDocuments": docs,
                "expectedChunks": chunks,
                "expectedAnswer": ans,
                "category": cat,
                "difficulty": diff,
                "topK": 4,
            }
        )

    payload = {
        "kbId": 1,
        "topK": 4,
        "version": "1.0",
        "description": f"云枢智联（CloudNexus）标准大型 RAG 测试评估集：覆盖 {len(available)} 份多格式文档（MD/PDF/TXT）与 {len(items)} 条分层评测查询（含新旧修订冲突、时效过滤、跨文档多跳、口语黑话与边界拒答）。",
        "corpus": sorted(available),
        "queries": items,
    }

    OUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    OUT_PATH.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Generated {OUT_PATH} with {len(items)} queries across {len(available)} corpus files.")


if __name__ == "__main__":
    main()
