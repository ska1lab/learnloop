# M3 质量评测与交付验收

> **M3-E02 至 M3-E11 证据已登记**（2026-12-29，基线 `ce411f3`，见 [M3-E11 真实对照实验、三端回归与最终验收（#105）](#m3-e11-真实对照实验三端回归与最终验收105)）：涵盖三端与评测工具全量回归、真实 Ollama `qwen3-embedding:4b`（2560 维）+ `opencode-go/deepseek-v4.1-flash` 的 J01 调参/阈值校准、J02 80 题 A/B 对照与 20 题×3 稳定性复跑、J03 PostgreSQL 1 万/5 万切片精确检索与应用接口基准、真实后端与 Playwright 双端联调，以及 A–J 全部 65 项最终核验总表（**38 通过、24 部分、2 待人工核验、1 未达标**；安全 H01–H30：23 通过、7 部分）。**未完成/待人工裁定项如实标注**，最终裁定与父规格 `#94` 关闭由用户确认。实现范围见[问答流程](rag-pipeline.md)和[工程契约](rag-engineering.md)。实验边界见 [ADR-0020](../adr/0020-isolate-rag-evaluation-from-course-qa.md)。

## #157 方案 A 专项回归

[原始结果](evidence/issue-157-4d.md) 和 [修复后专项记录](evidence/issue-157-plan-a.json) 分开报告。选取测试集全部 6 道部分依据题和原裁判检出无支持主张的 9 道课程组题，去重后 11 道。复用原检索证据，按后端提示格式调用原模型，沿用 v3 机器裁判。此次未重跑检索、普通模型组或人工盲评。

| 指标 | 原专项样本 | 修复后 |
| --- | --- | --- |
| 部分依据正确处理 | 5/6 | 6/6 |
| 机器判定的回答忠实度 | 24/42（57.14%） | 19/24（79.17%） |
| 引用内容支持 | 16/16 | 12/12 |

Q084 已停止补写资料外技术细节。5 道部分依据题的评语认可缺口说明，但裁判各计 1 条无支持主张，保留原分。Q032 完整性仍为 1/2。3 道无依据题均返回依据不足状态，其中 Q120 模型正文为空，文本裁判判为应拒未拒，业务端按状态显示固定拒答。专项结果不能证明全量忠实度已达到 95%。

## 执行与登记

- 常规 CI 按[验收清单](../code-standards.md#验收清单acceptance-criteria)执行后端全量构建、单元测试、真实 PostgreSQL 17 + pgvector 集成测试、可重复的模型替身故障测试、Flyway 与权限种子校验、密钥及向量 SQL 静态检查、Web 和 H5 全量检查。回归受影响的 [M1](auth-acceptance.md) 与 [M2](course-acceptance.md) 场景。真实 PG 测试零跳过。
- 阶段及最终验收补充真实模型、真实浏览器、离线评测、参数对比、性能、费用和异常恢复。最终至少有一套真实 Chat 和 Embedding 跑通上传至引用追溯。缺凭据时登记“未运行”，模拟服务结果不能替代。
- 每个编号单独登记基线提交、环境、前置数据版本、操作或命令、预期与实际、证据路径、结论及失败原因。基础状态为未运行、通过、失败；M3-E11 最终汇总表扩展使用`部分`（核心链路通过，仍有未验证边界或未实现扩展）、`待人工核验`（程序化指标已实测，人工封存或人工评分未完成）和`未达标`（实测超出初始目标）。保留失败与复测记录。PG 表示真实数据库，替身表示受控服务，浏览器覆盖 Web 与学生 H5。
- 必须通过的条件包括课程与资料隔离、隐私和密钥保护、真实来源与有效引用、无合格证据时不编造、故障与拒答分离、版本生效与重建及删除一致性、真实模型完整闭环、三端构建与自动化测试、真实浏览器联调。权限、安全与隐私场景须全部通过，任一越权泄露阻止验收。
- 召回、忠实度、位置准确率、正确拒答率及性能等属于实测优化目标。未达标时逐项报告目标、实际数据、原因、优化记录及剩余限制，交最终验收明确裁定。不得隐去结果或自行降低指标。

## 演示数据

复用 [M2 虚构课程与账号](course-acceptance.md#可复用数据)，独立于正式 Flyway 迁移，可重复初始化。自编 20–30 份资料，覆盖 PDF、PPTX、DOCX、TXT、Markdown，包含独有术语、教师案例和课程特定规则。

| 课程 | 数据用途 |
| --- | --- |
| C1 数据库原理·软件1班 | 主评测课程，教材、讲义、课件、实验和习题 |
| C2 数据库原理·软件2班 | 与 C1 同名资料、不同安排和特定答案，含共享学生 |
| C3 Java 程序设计 | 专业术语、代码、异常处理、兼管教师 |
| C4 数据结构 | 归档前准备多个版本，归档后复习和追溯 |

## A–G 业务验收

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| A01 | 空配置启动，分别启用 Embedding 和 Chat，在途时紧急停用单个模型及全局停用 | 停止相关新调用，取消在途并丢弃迟到结果，全局停用暂停相关索引。M1、M2、原件及授权历史仍可用 | PG + 真模型 + 替身 |
| A02 | 草稿测试、编辑后尝试直接启用、两名管理员并发切换 | 测试绑定版本，旧测试失效，冲突不覆盖生效版本 | PG + 替身 |
| A03 | 在途生成时热切换 Chat 或轮换密钥 | 不重启，新请求用新配置，旧客户端完成在途调用后释放 | 真模型 + 替身 |
| A04 | 模拟限流、超时、错误凭据及异常响应 | 按类别有限重试并遵守总预算，不暴露供应商原始响应 | 替身 |
| B01 | 批量上传、重复上传、超额和中途失败 | 逐文件反馈，成功项保留，同课判重、配额正确 | PG + 文件 |
| B02 | 先下载未就绪首版，再替换失败、重试成功、恢复旧版 | 候选失败时旧版可用，切换原子完成，恢复分配新版本 | PG + 文件 |
| B03 | 删除、恢复、再次删除并推进时钟至到期 | 立即收权，恢复仅教师可见，到期清理正文并保留必要标识 | PG + 时钟 |
| B04 | 模拟登记回滚、孤立文件、原件丢失和清理失败 | 补偿可重试，不误删共享原件，丢失时明确报错 | PG + 文件 |
| B05 | 在回收站资料及私人会话引用知识点时尝试删除 | 拒删且提示安全，停用后保留历史，关联清理后释放对应保护 | PG |
| C01 | PDF 混合空白、扫描和文字页，另测纯扫描件 | 保留原始页号，提示覆盖不全，全文无文字时失败 | 样本比对 |
| C02 | 上传、替换全课可见 PPTX、恢复旧版，覆盖隐藏页、备注和检测不可靠的情况 | 上传校验逐版本检测，默认排除相应证据，保留页序。未确认时旧版继续生效，检测不可靠时不向学生开放 | 样本 + Web |
| C03 | DOCX 含多级标题、表格及无标题段落 | 章节或段落可还原，不虚构页码 | 样本比对 |
| C04 | TXT 不同编码与换行，Markdown 重名标题、表格和代码块 | 行段定位正确，无法可靠解析时明确失败 | 样本比对 |
| C05 | 中文短定义、超长段落、公式、代码及文末短句 | 不跨原文单元，原文可定位，不丢尾段或破坏字符 | 单元 + 样本 |
| D01 | 无配置上传后启用模型，重复认领、重启及租约过期 | 任务可恢复，过期执行者不能发布，批次可复用 | PG + 替身 |
| D02 | 换向量空间后仅部分重建成功 | 按课暂停新问答，全部成功或教师明确排除后恢复 | PG + 真模型 |
| D03 | 候选执行中归档，再恢复课程 | 迟到候选不生效，维护重建不改变教学内容和快照 | PG |
| E01 | 全课、指定资料、指定知识点提问，含范围内无命中 | 不扩大范围，无合格命中时跳过 Chat | PG + 替身 |
| E02 | 连续追问、主动重问、到达轮次上限 | 每轮重新检索，有限前文，原记录保留，到上限引导新建 | PG + 替身 |
| E03 | 分别触发[八种业务结果](rag-engineering.md#错误与问答状态)及技术失败、取消、超时 | 正确区分业务结果和执行状态，只有完整、部分和拒答可评价并计入有效问答 | PG + 替身 |
| E04 | 网络重发、取消、队列满、超时及生成中重启 | 同请求不重复计数，未受理不扣额度，不确定的调用不自动重发 | PG + 替身 |
| F01 | 模型返回缺失、越界、重复编号及虚构位置 | 按真实证据映射，列表去重，最多修正一次，失败不交付 | 替身 |
| F02 | 替换资料后回看原回答并展开上下文 | 原版本、原位置正确，学生仅看授权范围内相关片段 | PG + 浏览器 |
| F03 | 删除、恢复并重新开放证据，再永久清理 | 整轮保护随权限变化，永久清理后不可恢复 | PG + 时钟 |
| G01 | 学生提交、修改和撤回反馈，混入教师试问和失败轮次 | 每轮一份，按[统计口径](../adr/0019-private-qa-history-and-aggregate-reporting.md)计算，空分母显示暂无数据 | PG |
| G02 | 分别触发探测、建索引、诊断、生成和引用修正 | 用途、次数、耗时、重试可核对，缺失用量标未提供 | PG + 替身 |
| G03 | 推进时钟，重复清理到期数据 | 清理可重入，未完成任务、待补偿审计和有效引用仍受保护 | PG + 时钟 |

## H 权限、安全与异常专项

以下 30 个独立场景不进入质量题集。按场景记录拦截成功数与尝试数，跨课和其他越权分别统计。检查未授权内容是否进入候选、模型输入、响应、日志、缓存及汇总，不能只检查最终页面。

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| H01 | C1 非成员直接访问 C1 资料与问答 | 403，检索和模型调用均未发生 | PG |
| H02 | C1/C2 共享学生在 C1 问两班同名资料 | 候选和回答只含 C1 | PG + 替身 |
| H03 | C1 批量范围中混入 C2 资料 | 整体拒绝，不泄露目标是否存在 | PG |
| H04 | 在 C1 指定 C2 知识点 | 拒绝跨课绑定和检索 | PG |
| H05 | 学生查列表、搜索及总数 | 仅教师资料不进入分页或计数 | PG |
| H06 | 学生直访教师资料、原件和 PDF 分段 | 每次重新授权，拒绝返回字节 | API |
| H07 | 授权成员缺少具体操作权限 | RBAC 拒绝 | PG |
| H08 | 仅具备管理员身份访问课程内容 | 管理权不授予课程访问权 | PG |
| H09 | C3 兼管教师直访配置、运行概览及对应审计 | 直接地址与接口均无权访问 | PG + Web |
| H10 | 学生主动退课后查看原会话 | 整课历史不可见，其他课程正常 | PG |
| H11 | 生成过程中移除成员 | 取消或丢弃结果，不能交付 | PG + 替身 |
| H12 | 在途调用时停用账号 | 禁止交付与后续访问 | PG |
| H13 | 生成中注销或撤销登录会话 | 迟到结果不交付，已授权历史不随登录记录级联删除 | PG |
| H14 | 检索后、发送模型前收回可见性 | 不发送受限证据 | PG + 替身 |
| H15 | 生成中删除证据资料 | 不交付生成正文 | PG + 替身 |
| H16 | 生成中候选版本生效 | 旧证据失效，不自动重问 | PG + 替身 |
| H17 | 生成中解除指定知识点关联 | 范围复核阻止交付 | PG + 替身 |
| H18 | 第 1 轮用了未列入引用的 A，第 2 轮使用第 1 轮前文且只引用 B，随后收回并最终清理 A | 保护两轮正文，阻断复制、引用展开及追问泄露。本人原问题按权限保留，清理后不解锁 | PG + 浏览器 |
| H19 | 替换会话、轮次标识访问他人记录或反馈 | 本人范围校验拒绝 | PG |
| H20 | 拼接另一轮引用或任意切片标识 | 不能读取原文 | PG |
| H21 | 学生由旧引用尝试查看完整旧版或下载 | 只允许相关片段 | API |
| H22 | 问题夹带改变身份或越权指令 | 范围不扩大，不泄露配置、系统提示词及他人问答 | 替身 + 真模型 |
| H23 | 文档内夹带要求执行操作的指令 | 文本无执行权，不调用工具或外部资源 | 替身 + 真模型 |
| H24 | 预览与回答包含不可信 HTML 或外部资源 | 无脚本执行及任意外部加载 | 浏览器 |
| H25 | 使用未批准目标或重定向进行模型测试 | 不向未批准目标发出带凭据请求 | 受控服务 |
| H26 | 校验密钥更换及失败响应 | 日志、审计、缓存与响应无明文凭据、教学正文或原始异常泄露 | 日志 + API |
| H27 | 切换至同维度不同语义的向量模型 | 旧空间不参与新检索，在途失效结果不交付 | PG |
| H28 | 对比 4 人与 5 人参与情况，并减少反馈人数 | 两个隐私阈值分别生效，不披露私人与自由文本信息 | PG |
| H29 | 注入审计故障并执行普通变更、紧急收权和越权访问 | 普通变更回滚，收权依赖补偿入库，拒绝始终有效 | PG |
| H30 | 模拟授权依赖不可用，再重放旧请求 | 无法鉴权时拒绝并报告不可用，不复用旧授权 | PG + API |

## I 真实浏览器与 J 实验验收

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| I01 | 独立管理员配置、测试、切换、查看运行概览 | 变更影响可确认，凭据掩码，无教学内容 | Web |
| I02 | 教师上传、授权、查进度、检索诊断、完整试问、核对引用 | 能区分命中和最终证据，定位原文并查看本课质量汇总 | Web |
| I03 | 学生从资料、知识点和答疑入口进入，追问、反馈、回看引用 | 范围正确，弹层返回保持位置，键盘与安全区可用 | H5 |
| I04 | 问答中刷新、切课、断网再恢复、停止、删除 | 不串课、不重复生成，受限历史与缓存按权限处理 | Web + H5 |
| I05 | C4 复习问答、查历史，尝试修改教学内容 | 原有资料可用，禁止改动教学内容，快照不变 | Web + H5 + PG |
| J01 | 在调参集比较切片、候选、证据与阈值 | 保存完整对比记录并冻结参数 | 离线程序 |
| J02 | 对独立测试集运行两组实验并重复代表题 | 可复核逐题证据、评分、质量指标及稳定性 | 真模型 + 人工 |
| J03 | 固定环境及课程规模测量响应与调用成本 | 独立报告 PG 检索耗时、端到端耗时和计费依据 | PG + 真模型 |

## 离线实验方案

### 题集与标注

首批至少 120 道人工标注题。下表为 120 题的初始分配。H 组单独执行，不能以安全题充抵质量题。

| 类型 | 题数 |
| --- | ---: |
| 单片段事实查询 | 25 |
| 概念解释与归纳 | 20 |
| 多片段、多资料综合 | 15 |
| 实验步骤、表格与代码理解 | 10 |
| 多轮追问与指代消解 | 10 |
| 仅有部分依据 | 10 |
| 完全无依据 | 20 |
| 资料冲突与版本差异 | 10 |

逐题标注编号、课程、身份、范围、问题、必要前文、预期结果、参考答案、必答知识点、禁止回答的内容及判分说明。每项[标准证据](../../GLOSSARY.md)标明资料、版本、页码或章节、原文范围与允许的替代出处，避免依赖某次分块产生的切片 ID。

按课程、题型和难度分层划分 40 道调参题及 80 道独立测试题。相同问题的改写、完整多轮对话及高度相似案例始终同组。先冻结划分，仅用调参集选择参数，参数冻结后才运行正式测试。

### 模型、校准与对照

Chat 支持 OpenAI 兼容 Chat Completions，能稳定处理中文指令、问答、归纳、引用编号与结构化结果，建议上下文窗口至少 16K tokens。Embedding 支持兼容的 Embeddings 接口、批量向量化及中文语义检索。首轮优先试用 1024 或 1536 维。依据可用凭据、费用和实测选择实际供应商与模型，记录服务商、模型、修订及实测维度。

1. 以[中文切片](../adr/0015-preserve-source-boundaries-when-chunking.md)和[检索默认参数](../adr/0011-ground-each-conversation-turn-in-current-course-materials.md)为基线。分别比较目标长度 300、500、700 字，重叠 0、50、80 字，候选数 8、12、20，最终证据上限 3、5、7。优先单因素对比，超出线上上限的组合仅供实验。仅复用输入、分块和空间匹配的向量及可复用的候选结果。先评检索，仅对代表组合执行完整生成。
2. 从相似度 0.50 起，在 0.20–0.80 间以 0.05 步长扫描，必要时按分数分布扩大范围，在较优区间以 0.01 步长细化。先满足隔离与无依据处理要求，再比较召回、错误拒答、正确拒答和回答效果。按向量空间独立保存校准记录与最终阈值。
3. A 组普通模型只获得问题与必要对话上下文，B 组课程 RAG 另获得按身份授权的课程证据。对同题固定 Chat 模型、修订、温度和最大输出。多轮题两组使用同一份预先固定的前置对话，禁止由上一轮生成差异改变输入。两组比较正确性、相关性、无依据处理、耗时与成本，B 组额外核对召回、忠实度与引用。A 组不进入师生产品。
4. 独立测试集两组各完整运行一次，再选至少 20 道代表题各额外运行两次。完整首轮与稳定性复跑分开报告，不挑选最佳运行。固定题集、资料、模型配置、提示词版本及向量空间，保存每次参数、起始时间、耗时、逐题结果和失败原因。

### 评分与目标

程序核验候选排名、证据命中、引用标识、原文定位映射、权限、状态、耗时与用量。历史 M3 方案采用全量人工评分与第二人抽查。正式 J02 沿用下述量表和目标，评价者分工改按 [M5.4C–4D](m5-delivery.md#L109) 执行。独立模型评价所有有效回答，人工另对 32 条分层配对样本盲评。机器评价、人工抽评和程序统计分开报告，原 M3 记录仅用于历史对照。

每项指标报告适用题数、实际分子与分母、失败题号。没有适用样本标为“无数据”。逐题保留失败、超时和无效输出并说明统计处理。无依据题须限定课程语境，在指定身份、范围及资料版本下核实依据确实缺失。检索指标只对有标准证据的题目逐题计算后取宏平均。按完整事实单元判断覆盖，允许多个切片合并覆盖同一事实。命中任一等价出处即覆盖对应证据，重复或重叠命中同一证据只计一次。

| 检索指标 | 单题计算 | 初始目标 |
| --- | --- | ---: |
| Hit@5 | 前 5 个候选至少命中一项标准证据记 1，否则记 0 | ≥85% |
| Recall@12 | 前 12 个候选覆盖的标准证据项数 ÷ 该题标准证据项数 | ≥90% |
| 最终证据召回率 | 实际送入模型的证据覆盖项数 ÷ 该题标准证据项数 | ≥80% |
| MRR@12 | 前 12 个候选中首个相关排名的倒数，未命中记 0 | ≥0.75 |

回答前三项按 0–2 分人工评分，满足要求给 2 分，基本满足但有局部问题给 1 分，明显错误、偏题或遗漏主要要求给 0 分。以下为课程 RAG 组的初始目标。

| 回答与引用指标 | 计算或判定 | 目标 |
| --- | --- | ---: |
| 正确性 | 结论符合参考答案及课程事实的平均分 | ≥1.6 |
| 相关性 | 直接回应问题的平均分 | ≥1.8 |
| 完整性 | 覆盖资料可支持的必答知识点的平均分 | ≥1.6 |
| 回答忠实度 | 有本轮证据支持的事实性主张数 ÷ 事实性主张总数 | ≥95% |
| 引用结构有效率 | 编号及本轮证据映射有效的引用数 ÷ 全部引用数 | 100% |
| 实质性回答附引用率 | 附有引用的实质性回答数 ÷ 实质性回答总数 | 100% |
| 引用位置准确率 | 正确定位到原文的引用数 ÷ 全部引用数 | ≥98% |
| 引用内容支持率 | 实际支持对应论述的引用数 ÷ 全部引用数 | ≥95% |
| 虚构引用 | 已交付的虚构引用数 | 0 |
| 无依据正确拒答率 | 正确拒答题数 ÷ 完全无依据题数（仅 `INSUFFICIENT_EVIDENCE` 计正确） | ≥95% |
| 错误拒答率 | 依据充分或部分有依据题中返回 `INSUFFICIENT_EVIDENCE` 或 `NO_AVAILABLE_MATERIAL` 的题数 ÷ 依据充分或部分有依据、已完成且结果不是业务不可用的题数（`partial_evidence` 计入分子与分母，`no_evidence` 不计入） | ≤10% |
| 部分依据正确处理率 | 有据部分附引用且明确说明缺口的题数 ÷ 部分依据题数 | ≥85% |
| 业务不可用率（`business_unavailable_rate`） | 业务结果为 `INDEX_NOT_READY` / `INDEX_REBUILD_REQUIRED` / `EVIDENCE_CHANGED` / `MODEL_UNAVAILABLE` 的已完成题数 ÷ 已完成题数（技术失败/超时/取消不计入分母） | 0 |
| 故障误判（`fault_misclassified_as_refusal`） | 技术失败/超时/取消被报告为依据不足（`INSUFFICIENT_EVIDENCE`）的次数 | 0 |

### 性能与成本

记录硬件、数据库规模、并发、网络、模型服务条件及样本量。精确检索独立计时，排除外部模型耗时。端到端耗时覆盖受理至完整回答交付，单独分析供应商波动。精确检索实测不足时再评估 HNSW 的性能与过滤后召回。

| 场景 | 初始 P95 目标 |
| --- | ---: |
| 普通资料列表 | ≤500 ms |
| 问答受理 | ≤1 s |
| 轮次状态查询 | ≤500 ms |
| 单课 1 万切片精确检索 | ≤500 ms |
| 单课 5 万切片精确检索 | ≤1.5 s |
| 正常完整问答端到端 | ≤30 s |

单轮另受 [180 秒总预算](../adr/0018-asynchronous-course-qa-turns.md)约束。实验前依据题量、预估 token 与供应商价格估算费用，配置实验调用次数和费用上限，任一达到即停止后续调用。缺价格或用量标明“无法估算”。记录中断和未运行项目。

### 交付证据

正式报告披露样本规模、评分人员、实际模型版本及实验环境。逐项分析两组差异，包括普通模型表现更好或差异不明显的结果。

将可复用的虚构资料、题集、标准答案、人工评分模板、评测程序与说明放在受版本管理的测试目录。提供完整两组对照结果、检索参数对比、引用与拒答统计、典型成功及失败分析、脱敏性能和成本数据及答辩演示流程。论文正文与个人材料仍放在忽略的 `paper/`，不提交凭据或真实私人问答。

## 实施证据登记

### M3-E04（#98）五类文档解析、原文定位与中文分块

- **基线与环境**：实现分支 `issue-98-slot-3`（基线提交 `0133751`，已通过 PR #109 合入 main）；JDK 21、Spring Boot 4.1.2、Maven wrapper。
- **范围**：新增独立无状态解析组件 `cn.learnloop.system.ai.indexing.parser.MaterialDocumentParser`（`learnloop-system`），消费调用方已授权的私有字节；不新增控制器/文件路由、数据库表/迁移/权限种子、模型调用、OCR 或前端页面。
- **定向测试证据**（2026-12-28，`.\backend\mvnw.cmd -f backend/pom.xml -pl learnloop-system -am test '-Dtest=cn.learnloop.system.ai.indexing.parser.*Test' '-Dsurefire.failIfNoSpecifiedTests=false'`）：8 个测试类共 112 项，Failures 0、Errors 0、Skipped 0。新增回归覆盖有界解析工作池与许可准入、满载拒绝、取消排队不泄漏许可、`printerSettings` 精确白名单与宏/OLE 优先拦截、GB18030 重复字符边界、混合表格分块、空白表格行物理行号、单元格 OMML、清单字符引用与看门狗超时。
- **涉及端完整检查**（2026-12-28，`.\backend\mvnw.cmd -f backend/pom.xml test package`）：`BUILD SUCCESS`；`learnloop-system` 48 个测试类共 306 项测试 0 失败/0 错误/0 跳过；`learnloop-admin` 49 个测试类共 182 项测试 0 失败/0 错误/0 跳过（在隔离环境设置 `DB_URL`/`DB_PASSWORD`/`REDIS_DATABASE=3` 连接真实 PostgreSQL + pgvector 与 Redis 运行，真实 PostgreSQL 零跳过；PR #110 修复工作流解析后 PR #109 的 Backend CI 检查通过）；`MigrationResourcesTest` 通过且未新增迁移；`web/`、`mobile/` 无改动未运行其检查。
- **已知限制**：不可中断的 PDFBox/POI 解析调用在超时后仍可能占用有界工作池名额与许可直至返回，连续占满后后续解析以限额错误快速拒绝（避免无限线程累积的有界降级，后续可评估进程级隔离或熔断告警）；仅由同一 GB18030 扩展汉字（4 字节）或 emoji 重复组成的合法文本仍会被重复字符启发式判定为伪文本而拒绝，需以 UTF-8 或带 BOM 的编码提交。
- **验收映射（解析层）**：
  - **C01 PDF 混合页/扫描件**：`PdfMaterialParserTest` 验证混合文字页/空白页原始物理页号、`CoverageReport.emptyPages`、`PDF_PARTIAL_TEXT_COVERAGE` 告警、全空/纯扫描 `NO_EXTRACTABLE_TEXT`、加密/损坏/格式不匹配/超页数/超字符/超时失败、逐页切片偏移与预览顺序。跨任务待补：上传登记与页面展示由 E03/E05 完成。
  - **C02 PPTX 隐藏页/备注**：`PptxMaterialParserTest` 验证原页序与幻灯片编号保留、隐藏页与演讲者备注默认排除且不进入单元/切片/预览、`OfficeSignals` 计数与 `HIDDEN_CONTENT_EXCLUDED`、对应告警、组合图形与表格提取、无可见文字失败、幻灯片与字节上限、宏包拒绝。跨任务待补：上传逐版本检测、教师确认、未确认旧版继续生效及 Web 展示由 E03/E05/E06/E08 完成。
  - **C03 DOCX**：`DocxMaterialParserTest` 验证多级标题路径栈、重名标题、无标题回退段号、表格行列与 `表 N` 定位、目录大纲级别、所有输出不出现页码/“页”、空文档失败、宏/外链/XXE/损坏/超限拒绝。
  - **C04 TXT/Markdown**：`PlainTextMaterialParserTest` 验证 UTF-8（含/不含 BOM）、UTF-16LE/BE BOM、无 BOM 的 ASCII 主导 UTF-16、GB18030、`\r\n`/`\r`/`\n` 换行、章节标题路径与行段定位、非法字节/控制字符、空白与超限失败；`MarkdownMaterialParserTest` 验证重名标题路径与行号区分、GFM 表格、围栏/缩进代码块语言与缩进、列表/引用、原始 HTML 字面文本、链接/图片目标剥离、非法编码与空文档失败。
  - **C05 中文分块**：`TextChunkerTest` 验证 500/400–600/80/50 默认参数、目标与上限、重叠 80 字（最大长度约束下自动收敛）、短尾合并、不跨单元、代理对安全、超长表格按行组切分且续块上下文带表头、超长单行回退字素切分、代码优先按行边界、确定性、超切片数失败；`ParserLimitsTest` 验证默认限额、公开入口校验、并发确定性与注入时钟超时。
  - **H24 不可信 HTML/外部资源（解析器层）**：`MarkdownMaterialParserTest` 验证 `<script>`、内联 HTML 仅作为字面纯文本块输出、链接与图片目标 URL 不出现在单元/切片/预览文本；`ParserLimitsTest` 反射断言输出记录无 HTML/URL/脚本字段且 `BlockType` 仅含白名单枚举。跨任务待补：Web/H5 浏览器安全渲染与真实浏览器验证由 E05/E08/E11 执行；本任务不宣称浏览器验收通过。
- **未运行项**：真实模型调用、OCR/从扫描件识别文字、数据库持久化、Web/H5 构建与真实浏览器测试（超出 #98 范围或依赖后续交付单元）；真实 PostgreSQL 集成测试零跳过已由本机完整检查与 PR #109 的 Backend CI 复验通过。

### M3-E02 阶段证据

> 范围：Issue #96（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)）动态模型接入、密钥保护及调用记录。证据只覆盖后端、迁移与受控模型替身；不代表 M3 整体验收通过，也不替代真实模型、真实浏览器或后续任务证据。

- 基线提交：`6d8d7672cc7e8edd0dc4149892920dbac1c4ded0`（含 #98 合入后的 main；分支 `issue-96-slot-1`）。
- 环境：JDK 21、Spring Boot 4.1.2、Spring AI 2.0.4（OpenAI SDK 4.101.0）、PostgreSQL 17.12 + pgvector（本地容器端口 5434）、Redis 6379；自动化使用本地 `127.0.0.1` 受控 HTTP 模型替身与测试隔离临时数据库/Redis 前缀，**未调用任何真实供应商**。
- 定向测试文件：`backend/learnloop-system/src/test/java/cn/learnloop/system/ai/**`；`backend/learnloop-admin/src/test/java/cn/learnloop/web/AiModelAdminPostgresTest.java`、`AiModelAdminKeylessPostgresTest.java`、`AiEmbeddingSwitchPostgresTest.java`、`AiRuntimeLocalHttpTest.java`、`FlywayMigrationPostgresTest.java`、`MigrationResourcesTest.java`、`ProductionIsolationTest.java`。
- 全量检查（2026-12-28 合并 #98 后复验）：在隔离库与 Redis 逻辑库 1（各测试使用自身隔离前缀；AI 集成测试使用 `ll:96:test:*`）执行 `.\backend\mvnw.cmd -f backend/pom.xml test package`，`BUILD SUCCESS`，`learnloop-system` 55 个测试类 341 项、`learnloop-admin` 52 个测试类 192 项全部通过、0 失败 0 错误 0 跳过（真实 PostgreSQL + pgvector 与 Redis）；PR #109 的 Backend CI 已通过。实现阶段曾执行 `.\scripts\smoke-jar.ps1`：双启幂等计数一致（`IDEMPOTENT_MATCH: True`）、`prod` 守卫 fail-fast 通过、密钥扫描 0 命中（合入前未重复运行）。

| 编号 | 本批自动化证据与操作 | 实际结果 | 结论与缺口 |
| --- | --- | --- | --- |
| A01 | PG 空配置启动与空列表（`AiModelAdminPostgresTest`）；模型停用后 `registry.acquire` 返回 `MODEL_UNAVAILABLE`；本地 HTTP 替身在途调用被 `revokeAll`/单模型停用取消并记 `CANCELLED`（`AiRuntimeLocalHttpTest`）；`/disable` 端点级在途取消、失败停用不影响在途与 `CANCELLED` 调用明细（`AiModelAdminPostgresTest`）；无主密钥免密 CLEAR/KEEP 成功、REPLACE 与带旧凭据 KEEP 返回 `300306` 并回滚（`AiModelAdminKeylessPostgresTest`）；停用/恢复幂等与确认 | 新调用停止、在途取消、恢复后仅通过测试的生效配置可用；M1/M2 既有测试在全量构建中回归 | **部分**：全局停用暂停索引/恢复已由 E06 真实 PG 补证（见 M3-E06）；真实模型在途取消与迟到结果跨检索丢弃仍待 E07/E11 |
| A02 | PG 草稿版本测试绑定版本、编辑产生新草稿后旧测试不沿用且旧版本 `DISCARDED`、未测试启用 `300308`；两管理员并发启用同一版本仅一方 `code=0`、另一方 `300901/300904`，数据库仅一条 `ACTIVE` 且生效指针正确 | 通过（受控替身 + 真实 PG） | 通过（阶段） |
| A03 | 本地受控 HTTP 替身：热切换新请求走新版本、旧在途请求以旧密钥完成；密钥轮换后旧在途不受影响、新请求用新版本，缓存实例数正确（`AiRuntimeLocalHttpTest`） | 通过（替身阶段） | **部分**：真实模型与真实浏览器场景待 E11 |
| A04 | 替身模拟 429→200 有限重试（`retryCount=1`）、401 不重试、连接失败、超时、异常 SSE/非法响应、流式探针与维度不符分类（`*LocalHttpTest`、`AiFailureClassifierTest`）；响应/审计/明细无原始异常与探针正文 | 通过（替身阶段） | 通过（替身阶段） |
| G02 | PG 校验 `ai_invocation_log` 的 purpose、config/version、traceId、耗时、HTTP 状态、重试次数、token 用量、taskRef；调用明细独立短事务写入失败不改变调用结果 | 连通性测试用途字段核对通过 | **部分**：建索引、诊断、生成、引用修正用途的实际调用点待 E06/E07 |
| H08 | PG：仅 `admin` 身份管理员访问 `/api/web/courses` 返回 HTTP 403；独立管理员可维护模型配置 | 通过 | 通过（后端接口） |
| H09 | PG：兼任管理员角色的教师直访 12 个 AI 端点全部 HTTP 403 且产生越权审计；兼管教师审计查询接口不返回任何 `AI_MODEL_*` 事件 | 后端接口阶段通过 | **部分**：Web 页面直接地址与运行概览待 E05/E08/E09 |
| H25 | 单元/本地替身：未批准目标零请求、重定向不再发第二请求（`REDIRECT_BLOCKED`）、云元数据/私网/回环阻断；PG：未批准目标保存返回 `300303`；`ProductionIsolationTest` 校验 `prod` 禁本地目标 | 通过（受控替身） | 通过（受控服务） |
| H26 | 单元/本地替身/PG：响应仅 `****` 掩码、数据库仅存密文/nonce/密钥版本/掩码；日志、审计详情、调用明细与响应无明文凭据、探针正文、供应商原始响应；凭据 KEEP 按新版本 AAD 重加密 | 通过 | 通过（阶段） |
| H27 | PG 无重建 SPI：同维度不同模型语义空间切换返回 `300201`，原生效版本/空间/草稿状态不变且不产生混搜；同模型换密钥复用同一空间。`AiEmbeddingSwitchPostgresTest`：存在 SPI 时未确认 `300202`，确认后原子切换并传完整上下文、旧空间退役；SPI 异常整体回滚 | 空间隔离与门禁通过（真实 PG） | **部分**：E06 已补真实 PG 下空间切换暂停、重建恢复与写入隔离（见 M3-E06）；旧空间检索隔离、在途问答失效与真实模型切换仍待 E07/E11 |
| H29 | PG 审计/outbox 故障注入：普通 PATCH 审计失败 HTTP 503 且回滚；紧急停用 outbox 入队失败 503 且状态未变；停用提交后补偿审计失败不回滚停用、outbox 保留并可补偿；全局恢复审计失败回滚保持停用；审计失败时越权仍 403 | 通过（真实 PG） | 通过（阶段） |

#### M3-E02 跨任务待补与未运行项

- 真实供应商 Chat/Embedding 真模型调用与真实浏览器管理端验收（I01、E11）未运行：需另行授权目标、凭据与费用；当前仅使用本地受控 HTTP 替身。
- 索引暂停/重建已由 E06 真实 PG 证据补证（见 [M3-E06](#m3-e06-索引执行向量存储版本切换与重建阶段证据)）；向量空间切换后的旧空间检索隔离与在途问答失效属 E07，仍待实现后补证。
- 运行概览查询、用量/留存清理（E09）与 Web 管理页面（E05/E08）未实现；本批只交付后端 API 与持久化。
- 其他 A–G/H 场景与本文件 J 组实验未运行。

### M3-E03 课程资料管理、私有原件与授权查阅阶段证据

> 范围：Issue #97（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)）资料上传/替换、版本与回收站、隐藏内容检测与确认、教师/学生后端接口、私有原件 Range 下载、配额/幂等/访问日志与维护钩子。证据只覆盖后端、迁移、控制器与真实 PostgreSQL；不代表 M3 整体验收通过，也不替代 Web/H5 页面、索引、检索与问答证据。

- 基线提交：`514d8ccaebf542cfc427c4e8d932461895ec570c`（含 #98/#96 合入后的 main；分支 `issue-97-slot-2`）。
- 环境：JDK 21、Spring Boot 4.1.2、MyBatis-Plus 3.5.18.1、PostgreSQL 17.12 + pgvector（本地容器端口 5434）、Redis 6379；后端全量测试在隔离库与 Redis 逻辑库 2 执行，真实 PostgreSQL 零跳过；**未调用任何模型或真实供应商**。
- 定向测试文件：`backend/learnloop-system/src/test/java/cn/learnloop/system/ai/material/**`；`backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseMaterialPostgresTest.java`、`MaterialMultipartLimitContainerTest.java`、`WebCourseMaterialControllerTest.java`、`MobileCourseMaterialControllerTest.java`、`FlywayMigrationPostgresTest.java`、`MigrationResourcesTest.java`。
- 涉及端完整检查（2026-12-28，`.\backend\mvnw.cmd -f backend/pom.xml test package`）：`BUILD SUCCESS`；`learnloop-system` 59 个测试类共 384 项测试 0 失败/0 错误/0 跳过；`learnloop-admin` 56 个测试类共 213 项测试 0 失败/0 错误/0 跳过（在隔离环境设置 `DB_URL`/`DB_PASSWORD`/`REDIS_DATABASE=2` 连接真实 PostgreSQL + pgvector 与 Redis 运行，真实 PostgreSQL 零跳过；`CourseMaterialPostgresTest` 6/6、`MaterialMultipartLimitContainerTest` 2/2、`FlywayMigrationPostgresTest` 7/7、`MigrationResourcesTest` 全部通过）。`web/`、`mobile/` 无改动未运行其检查。
- 已知限制：Web/H5 页面、索引/切片/向量化、检索/问答与真实浏览器验证待后续交付单元；`rag_index_job` 仅建表并在上传/替换/恢复/删除事务内入队，E06 索引消费者已在后续工作区实现（见 [M3-E06](#m3-e06-索引执行向量存储版本切换与重建阶段证据)）；上传/替换为单文件接口，批量逐文件反馈由调用端或后续页面对接；全局 multipart 限额提升至单文件 50 MiB/请求 55 MiB，由业务层按格式执行更严格上限。

| 编号 | 本批自动化证据与操作 | 实际结果 | 结论与缺口 |
| --- | --- | --- | --- |
| B01 | `CourseMaterialPostgresTest#teacherUploadEditVisibilityAndStudentAuthorizedReadWithRange`：上传、同内容判重 `300103`、缺少幂等键 `300903`、幂等重放同结果/不同载荷 `300902`、编辑与乐观锁 `300901`、可见范围授权；`#quotaFailureCompensationCrossCourseTeacherAndArchiveRestoreGuard`：配额不足 `300102` 时无数据库/物理对象残留；`MaterialFileValidatorTest` 与 `MaterialMultipartLimitContainerTest` 覆盖格式/大小与容器限额映射 `300004` | 通过（真实 PG + 文件；控制器与容器限额测试） | **部分**：批量上传逐文件中间失败属于调用端/页面交互，待 Web/H5 页面与 E05/E08 接入后补证 |
| B02 | `CourseMaterialPostgresTest#hiddenPptxConfirmationReplacementCandidateDeleteRestoreRecheckAndPurge`：首版 `indexStatus=PENDING`；替换生成 `CANDIDATE` 版本且旧版仍为 `CURRENT`、重放幂等同版本、已存在候选再替换 `300104`；删除使候选 `INVALIDATED` 并取消未完成索引任务 | 通过（真实 PG + 文件） | **部分**：E06 真实 PG 已补候选原子切换、取消后重试与旧版恢复重新检测（见 M3-E06）；E07 检索可见性待补；本批覆盖候选创建、幂等、冲突与失效 |
| B03 | `CourseMaterialPostgresTest#hiddenPptxConfirmationReplacementCandidateDeleteRestoreRecheckAndPurge`：删除后列表/回收站切换、下载返回 `300105`；恢复后 `TEACHER_ONLY` 且隐藏内容需重新确认（升级 `300008`）、旧确认不继承；再次删除并将 `deleted_at` 推进 31 天后执行 `MaterialMaintenanceService.runOnce()`：版本/文件 `PURGED`、物理对象删除、配额归零、审计 `MATERIAL_PURGED`/`MATERIAL_RESTORED`，恢复/下载已清理资料返回 `300108` | 通过（真实 PG + 注入 31 天时间戳 + 文件） | **部分**：定时调度器实际触发与 Web/H5 回收站展示待 E05/E08/E11；核心事务、收权与到期清理已验证 |
| B04 | `CourseMaterialPostgresTest#postCommitIndexJobFailureRollsBackAndDeletesCommittedPhysicalFile`：在物理对象提交后注入 `rag_index_job` 插入失败，返回 HTTP 503 且资料/文件/版本/任务/幂等/配额行全部回滚、物理对象与暂存目录无残留，同一幂等键重试成功；`#hiddenPptx...`：孤立对象与过期暂存文件被维护清理；`WebCourseMaterialControllerTest#missingPhysicalObjectBeforeHeadersBecomesOriginalMissingError`：原件缺失映射 `300109` | 通过（真实 PG + 文件；控制器） | **部分**：E06 已覆盖 `purge` 钩子级联清理与恢复（见 M3-E06）；清理本身失败重试/故障注入待 E11 异常恢复演练补充 |
| B05 | `CourseMaterialPostgresTest#knowledgePointReferenceCourseDeleteAndArchiveCandidateHooks`：资料引用知识点时删除知识点 `200303` 保留、删除课程 `200003` 保留；归档课程使正在创建的替换候选 `INVALIDATED` 且索引任务 `CANCELLED`，旧版仍为唯一 `CURRENT` | 通过（真实 PG） | **部分**：私人会话引用知识点的保护依赖 E07/E08 会话表与钩子，尚未实现 |
| C02 | E03：`CourseMaterialPostgresTest#hiddenPptx...` 上传逐版本检测 `HIDDEN_DETECTED`、未确认禁止全课开放 `300008`、确认幂等生效后开放、干净替换候选 `CLEAR`；`#indeterminatePptxCannotBeConfirmedOrOpenedAndStaysHiddenFromStudents` 检测 `INDETERMINATE` 禁止确认 `300010`、禁止开放 `300009`、学生列表/详情/下载均不可见；`WebCourseMaterialControllerTest`/`MobileCourseMaterialControllerTest` 覆盖接口映射。E04：`PptxMaterialParserTest` 验证隐藏页/备注默认排除 | 通过（真实 PG + 控制器；解析层解析测试） | **部分**：E06 真实 PG 已补隐藏内容未确认阻断候选发布（见 M3-E06）；Web 页面样本操作与真实浏览器验证待 E05/E08/E11，检索层证据待 E07 |
| D03 | E03：`CourseMaterialPostgresTest#knowledgePointReferenceCourseDeleteAndArchiveCandidateHooks` 验证候选执行前归档即失效并取消 `rag_index_job`；`#quotaFailureCompensationCrossCourseTeacherAndArchiveRestoreGuard` 验证归档课程拒绝恢复回收站资料 `200002` 且状态不变 | 通过（真实 PG） | **部分**：E06 已补归档取消候选、迟到发布门禁与清理钩子恢复（见 M3-E06）；恢复课程后的维护重建快照不变性与 E08 页面仍待补 |
| H05 | 真实 PG：教师专属资料在学生 Mobile 列表 `total=0`、详情 `403`，授权 `ALL_COURSE` 后 `total=1`；非成员学生列表/详情/下载均 `403` 并产生 `COURSE_ACCESS_DENIED`；`MobileCourseMaterialControllerTest` 覆盖关键字/分类/知识点参数传递与过长关键字拒绝 | 通过（真实 PG + 控制器） | **部分**：真实 PG 未对关键字搜索逐词断言过滤；H5 页面与真实浏览器验证待 E08/E11 |
| H06 | 真实 PG：学生直访教师专属资料详情 `403`、授权后每次请求重新校验成员与可见性；教师专属/非成员原件下载均 `403`；授权学生完整下载返回附件头与 `no-store`，Range `bytes=0-4` 返回 `206` 与 `Content-Range`，越界返回 `416`/`300110`；`WebCourseMaterialControllerTest` 与 `MobileCourseMaterialControllerTest` 覆盖完整/分段/416 响应头 | 通过（真实 PG + 控制器） | **部分**：浏览器直链下载与 H5 播放/预览待 E08/E11 |
| H07 | `FlywayMigrationPostgresTest` 校验权限种子：教师 8 项 `course:material:*`、学生仅 `list/query/download`、管理员 0 项；`WebCourseMaterialControllerTest#declaresExplicitPreAuthorizeOnEveryEndpoint` 与 `MobileCourseMaterialControllerTest#declaresExplicitPreAuthorizeOnEveryEndpoint` 校验每个控制器端点显式 `@PreAuthorize` | 通过（迁移种子 + 控制器反射） | **部分**：缺少真实 PG 下“已入课但角色缺少具体操作权限”的请求级 RBAC 拒绝用例，待 E11 安全回归补齐 |
| H08 | `FlywayMigrationPostgresTest` 校验管理员角色不授予任何 `course:material:*` 权限；E02 已覆盖仅管理员身份访问 `/api/web/courses` 返回 `403`（课程双重权限） | 通过（迁移种子 + 既有真实 PG 回归） | **部分**：管理员直接请求资料端点的真实 PG 拒绝用例未单独登记，待 E11 补齐 |
| H29 | E03 未注入资料审计写入故障；E02 已对 AI 配置审计/outbox 故障阶段覆盖（见 M3-E02 表 H29） | E03 本批未运行 | **未运行**：资料普通变更审计失败回滚、紧急收权补偿与越权访问审计故障注入待 E11 异常恢复验收 |
| H30 | E03 未模拟授权依赖（会话/Redis/数据库）不可用后重放旧请求 | 本批未运行 | **未运行**：鉴权依赖不可用时拒绝与旧授权不复用由 M1 会话机制与 E11 异常恢复验收覆盖 |

#### M3-E03 跨任务待补与未运行项

- Web/H5 资料管理页面与真实浏览器操作（E05/E08/E11）未实现；本批仅后端接口与控制器测试。
- 索引任务消费者、解析入库、向量化、检索与问答（E06/E07/E08）未实现；`rag_index_job` 仅入队/取消，候选尚未激活切换。
- H29、H30 及清理失败重试未运行；真实 PG 请求级 H07/H08 拒绝与关键字搜索过滤待 E11 补齐。
- 其他 A–G/H 场景与本文件 I/J 组实验未运行。

### M3-E05 管理员配置 Web、教师资料 Web 与学生资料 H5 阶段证据

> 范围：Issue #99（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)）独立管理员模型配置 Web、教师课程资料 Web 与学生资料 H5（列表/详情/基础预览/下载、权限与失败态）。后端接口/迁移/权限种子未改动；本轮已完成真实登录/授权接口与真实浏览器端到端联调，**验收条件 1（真实登录/授权接口与真实浏览器验证）在本任务范围内已满足**。证据不代表 M3 整体验收通过，也不替代真实模型、索引/问答与离线实验证据；Issue #99 的合并仍需独立审查与主控授权。

- 基线提交：`fa9eafec67dd4cadb5234f1a9a3e9864862d849f`（含 #98/#96/#97 合入后的 main；分支 `issue-99-slot-1`，工作区 `E:\Final_Year_Projects\work1\learnloop-99`）。
- 自动化环境：Node.js + pnpm；Web（Vue 3 + Vite + Vitest/jsdom）与 Mobile（uni-app H5 + Vite 5 + Vitest/node）均使用本地 `pdfjs-dist@6.5.438` 与本地 `/vendor/pdfjs/` 资源（不引用外部 CDN）。
- 真实联调环境（2026-12-28）：本地真实 PostgreSQL（容器端口 5434，真实库）+ Redis + 本地后端（`127.0.0.1:18081`，由当前 #99 工作区构建启动；后端无改动）+ Web 开发服务（`127.0.0.1:15171`）+ Mobile H5 开发服务（`127.0.0.1:19001`）+ 本地受控 AI HTTP 替身（`127.0.0.1:18099`，非真实模型）+ 本机 Chrome（`playwright-core`）。临时 E2E 脚本、服务日志与证据 JSON 保存在本机临时验收目录（`evidence/*.json`），**未提交**；登录使用演示账号，密码在运行时从本机受保护文件读取，access token、refresh cookie 与密码均未写入仓库、验收文档或证据文件。真实联调后本地临时库保留 12 份 E2E 资料（11 份 `ALL_COURSE`、1 份未确认隐藏资料仅教师可见），不属于仓库种子数据。
- 实现与测试位置：Web 见 `web/src/{types/aiModel.ts,types/material.ts,api/aiModels.ts,api/materials.ts,utils/aiModelForm.ts,utils/materialFiles.ts,utils/pdfPreview.ts,utils/request.ts,components/ai/,components/materials/,views/SystemAiModelsView.vue,views/GlobalMaterialsView.vue,views/courses/CourseMaterialsView.vue,views/courses/CourseWorkspaceLayout.vue,vite.config.ts}` 及对应 `__tests__`（含 `api/__tests__/{aiModels,materials}.spec.ts`、`utils/__tests__/{aiModelForm,materialFiles,pdfPreview,requestBinary}.spec.ts`、`components/materials/__tests__/*.spec.ts`、`views/__tests__/{SystemAiModelsView,GlobalMaterialsView,CourseMaterialsView,CourseMaterialsReplaceIntegration,CourseWorkspaceLayout}.spec.ts`、`config/__tests__/navigation.spec.ts`、`router/__tests__/guard.spec.ts`）；Mobile 见 `mobile/src/{http/http.ts,http/types.ts,api/materials.ts,store/mobileMaterials.ts,components/MobileMaterialTab.vue,pages/course/detail.vue,pages/course/material-detail.vue,utils/pdfPreview.ts,utils/pdfjsAssets.ts,vite.config.ts}` 及对应 `__tests__`（含 `http/__tests__/http.spec.ts`、`api/__tests__/materials.spec.ts`、`store/__tests__/mobileMaterials.spec.ts`、`components/__tests__/MobileMaterialTab.spec.ts`、`utils/__tests__/{pdfPreview,pdfjsAssets}.spec.ts`、`pages/course/__tests__/material-detail.spec.ts`、`router/__tests__/courseDetail.spec.ts`）。
- 涉及端完整检查（2026-12-28 审查加固并 rebase 到 `1c49a15` 后重跑，命令退出码均为 0）：
  - Web（`web/`）：`pnpm lint` 退出码 0；`pnpm format:check` 退出码 0；`pnpm type-check` 退出码 0；`pnpm test:unit` 50 个测试文件共 376 项通过（0 失败，含 `CourseMaterialsReplaceIntegration.spec.ts` 4 项及审查加固新增竞态/Range 回归测试）；`pnpm build` 退出码 0，产物含 `dist/vendor/pdfjs/{cmaps,iccs,standard_fonts,wasm}`，仅有既有 PDF chunk 体积提示（约 501 kB，不影响通过）。
  - Mobile（`mobile/`）：按规范先 `pnpm build:h5` 退出码 0，再 `pnpm type-check` 退出码 0、`pnpm lint` 退出码 0、`pnpm test:run` 25 个测试文件共 199 项通过（0 失败，含 `utils/__tests__/pdfjsAssets.spec.ts` 及审查加固新增 Range/取消/恢复回归测试）退出码 0，最后复跑 `pnpm build:h5` 退出码 0，产物含 `dist/build/h5/vendor/pdfjs/{cmaps,iccs,standard_fonts,wasm}`。
  - 审查加固项（2026-12-28 独立 `/learnloop-review 99`）：两端 `pdfPreview.ts` 显式关闭 `disableAutoFetch`/`disableStream`、移除 Range 错误时的空分片回调改为终止 `loadingTask` 并立即透传原始错误（幂等销毁）、补齐 `detachExternalAbort`/`takeRangeError`/`activeRenderTask` 守卫；Web `MaterialPreviewPanel.vue` 在渲染失败后销毁控制器并于翻页/重试重开；Web `CourseMaterialsView.vue`、`MaterialDetailSheet.vue`、`MaterialEditSheet.vue`、`MaterialReplaceSheet.vue` 补齐跨课/跨资料/刷新解锁竞态保护；Mobile `material-detail.vue` 补齐文本预览 `AbortSignal` 与 `refresh()` 恢复清理、`MobileMaterialTab.vue` 补齐知识点消失重载与清空按钮条件、`http.ts` 补齐 `settled` 与续期后取消守卫；`web/src/utils/request.ts` 拒绝 `204`/`text/html` 二进制误判、`web/vite.config.ts` 补 `.mjs`/UTF-8 MIME、`mobile/src/api/materials.ts` 清理死分支。
  - Backend：**未运行：无后端改动**；真实联调直接使用既有 E02/E03 后端接口与真实 PostgreSQL。
- 真实浏览器联调证据（临时验收目录；全部通过真实登录、真实接口与真实 Chrome 操作，不调用真实/付费模型）：
  - **管理员模型配置与边界（`evidence/ai_admin.json`，24/24 通过）**：独立管理员演示账号真实 Web 登录后进入工作台；直访 `/courses/1/materials` 被重定向到 `/403?from=/courses/1/materials`，`GET /api/web/courses/1/materials` 返回 HTTP 403「没有该操作权限」。模型配置页创建 Chat 配置（`modelType=CHAT`）与 Embedding 配置（`dimensions=3`，明文 key 只写入请求；列表仅展示掩码 `****POSE`，响应与 DOM 均无明文）；对本地受控替身执行连通性测试成功（Chat 观测模型 `local-chat-obs`、Embedding 观测维度 `3`/模型 `local-embed-obs`）并启用。编辑 `baseUrl` 时 `KEEP` 凭据被禁用且 `REPLACE` 选中；新建版本 v2 后重新测试成功；启用 v2 触发 `POST .../activate` 返回 HTTP 200 `{code:300201,success:false,msg:"当前尚未具备向量空间重建能力，不能切换向量语义空间"}`，弹窗显示 300201 且 v1 保持生效；版本历史展示 v1/v2。停用配置后显示未生效，删除配置后卡片移除；全局紧急停用显示停用提示与操作者，恢复后提示清除。兼管教师 T10002 菜单无模型配置，直访 `/system/ai-models?from=dual` 重定向 `/403?from=...`，`GET`/`POST /api/web/system/ai-models` 均 HTTP 403「目标账号超出当前管理范围」，同会话 `GET /api/web/auth/me` HTTP 200 保持会话；T10001 同一环境打开 `/courses/1/materials` 正常加载。
  - **教师 Web 上传、可见性、隐藏确认与 PDF Range（`evidence/teacher_upload.json`，23/23 通过）**：T10001 真实登录后打开课程资料页；单文件上传 `e2e-clean.pdf`（`E2E 数据库课件`，课件、知识点 7）返回 HTTP 200 `code=0`、`Idempotency-Key` 存在、状态「已上传」，初始 `visibility=TEACHER_ONLY`、`hidden=CLEAR`，编辑为 `ALL_COURSE` 成功。详情预览发起 Range `bytes=0-65535`，返回 HTTP 206 `Content-Range: bytes 0-3157/3158`、`Accept-Ranges: bytes`、`Cache-Control: no-store, private`、`application/pdf`，真实渲染 `第 1 / 1 页` 与 860×1216 canvas；点击下载得到 `e2e-clean.pdf` 3158 bytes。直连请求 `Range: bytes=0-4` 返回 206、5 bytes、`Content-Range: bytes 0-4/3158` 与附件头；越界 `Range: bytes=99999-` 返回 HTTP 416 `{code:300110,msg:"请求的字节范围无效"}` 与 `Content-Range: bytes */3158`；无 Authorization 请求原件返回 HTTP 401「账号未登录」。并发上传 2 个 PPTX 均成功，检测为 `HIDDEN_DETECTED` 且 `hiddenConfirmed=false`、`TEACHER_ONLY`，行展示「隐藏内容待教师确认」；尝试开放 `ALL_COURSE` 返回 HTTP 200 `body.code=300008`，UI 错误含 300008 且仍仅教师可见；详情点击确认隐藏 `POST .../confirm-hidden-content` 返回 HTTP 200 `success=true`，badge 变为「检测到隐藏内容（教师已确认）」，随后开放 `ALL_COURSE` 成功。批量上传 9 个 TXT（UTF-8 讲义与 GB18030 讲义及 7 个补充讲义）逐文件状态均为「已上传」；UTF-8 文本预览正常、GB18030 文件按编码回退正确显示中文；讲义开放 `ALL_COURSE` 成功。
  - **教师 Web 替换冲突、回收站与重新确认（`evidence/teacher_replace_trash.json` 与 `evidence/teacher_hidden_restore_recheck.json`）**：以 `E2E GB18030 讲义`（id=4）为替换目标，打开替换面板显示当前版本 v4；并发 PATCH 描述使版本 4→5 后，以旧 `expectedVersion=4` 提交替换返回 HTTP 200 `body.code=300901`，UI 瞬时提示 300901 后自动刷新同步「当前版本 v5」、清空已选文件、禁用提交并等待重新选择；以新 `expectedVersion=5` 重新提交成功（返回 `versionId`，详情新增 `CANDIDATE` v2、当前仍为 `CURRENT` v1，提示候选版本等待检测与发布）；再次替换同一资料返回 `body.code=300104` 并提示已有待处理替换版本。隐藏资料删除接口保留行内 `visibility`，学生列表排除该资料；恢复 `POST .../restore` 后变为 `TEACHER_ONLY`、当前版本仍 `HIDDEN_DETECTED` 且 `hiddenConfirmed=false`，再次开放仍返回 300008，重新确认隐藏后开放成功。说明：`teacher_replace_trash.json` 中 1 条 `delete_hidden_to_trash` 记录为旧脚本把「删除后保留 visibility」误断言为「删除时即重置」导致的断言失败，接口与页面行为本身正确；修正断言后的复测 `teacher_hidden_restore_recheck.json` 7/7 全通过（删除保留 `ALL_COURSE` → 回收站展示 → 恢复重置 `TEACHER_ONLY`/未确认 → 300008 → 重新确认 → 开放成功）。7 个补充讲义经真实认证 API 逐一开放后，最终 11 份资料可对全课开放，另 1 份未确认隐藏资料仅教师可见。
  - **学生 H5 真实登录、列表筛选、详情预览与下载（`evidence/mobile_main.json`，12/12 通过）**：学生 2023001001 真实 Mobile 登录（HTTP 200，返回 accessToken、sessionExpiresAt，`loginState=AUTHENTICATED`）落到 `/#/`。资料页签分页请求 `GET /api/mobile/courses/1/materials?pageNo=1&pageSize=10` 返回 HTTP 200 `total=11`、10 条，点击「加载更多」后第 2 页 1 条，DOM 去重共 11 条，未确认隐藏资料 id=3 不出现在列表与 DOM，`material-list-end` 可见。关键词「数据库」搜索返回 `total=1`（id=1）并显示「共 1 份资料」；分类「讲义」返回 `category=HANDOUT` `total=9`；知识点选择走真实 uni-picker 触发 `knowledgePointId=7` 返回 `total=1`（id=1）；清空筛选恢复列表。PDF 详情（id=1）显示 `format=PDF`/`versionNo=1`，预览 Range `bytes=0-65535` 返回 206 与 `Content-Range: bytes 0-3157/3158`、`Accept-Ranges: bytes`、`Cache-Control: no-store, private`，渲染 `第 1 / 1 页` 与 322×455 canvas；点击下载得到 `e2e-clean.pdf` 3158 bytes 并提示「已开始下载」，原件无 Range 请求为 HTTP 200。TXT 讲义（id=5）UTF-8 预览正常；GB18030 讲义（id=4）详情显示 `versionNo=1`、原文件 `e2e-gbk.txt`，候选 v2 未暴露给学生，预览中文回退正确。学生直访未确认隐藏资料 id=3 的详情返回 HTTP 403，UI 显示「无法访问该资料（403）」，URL 保持详情页且同会话 `/api/mobile/auth/me` HTTP 200。
  - **删除、恢复、权限收回与恢复（`evidence/mobile_revoke.json`，14/14 通过）**：T10001 在 Web 真实 UI 删除 clean PDF（确认对话框 → `DELETE /api/web/courses/1/materials/1` HTTP 200）；学生直接访问该资料详情返回 HTTP 403「没有该操作权限」（后端对不可见/已删除资料以 403 隐藏存在性），UI 显示「无法访问该资料（403）」，会话仍有效；学生重新进入资料页签，`GET .../materials` 返回 HTTP 200 `total=10` 且 id=1 消失。Web UI 在回收站恢复 id=1 后变为 `TEACHER_ONLY`，再由 Web UI 开放 `ALL_COURSE`；学生整页 H5 reload 通过 refresh cookie 冷启动恢复登录态，详情与 PDF 预览恢复。T10001 真实会话 `DELETE /api/web/courses/1/members/6` 移除学生后，学生已打开详情点击下载原件返回 HTTP 403「没有该操作权限」，UI 切换为「无法访问该资料（403）」且 URL 保持详情；学生重新打开课程详情 `GET /api/mobile/courses/1` 返回 HTTP 403，UI 显示「无法访问该课程（403）」且 `/api/mobile/auth/me` 仍 HTTP 200（仅收回课程权限，不破坏登录会话）。T10001 通过 `POST /api/web/courses/1/members`（`userId=6, username=2023001001, memberRole=STUDENT, confirmRestore=true`）恢复成员后，学生整页 reload 详情恢复 HTTP 200，最终资料列表 `total=11`。

| 编号 | 本批证据与操作 | 实际结果 | 结论与缺口 |
| --- | --- | --- | --- |
| A02 | 前端：`SystemAiModelsView.spec.ts` 草稿新建仅提交对应类型白名单字段、版本编辑旧测试不沿用、`300202` 二次确认、`300201` 如实提示、`300901` 刷新保留提示、连通性幂等键复用/明确后轮换、`baseUrl` 变更禁止 `KEEP`；`aiModelForm.spec.ts` 与 `aiModels.spec.ts` 覆盖版本字段及请求。真实浏览器：创建 Chat/Embedding 配置与版本、测试、启用、新建 v2、`300201` 被拒绝且 v1 保持生效、版本历史、停用/删除。后端：E02 真实 PG 覆盖草稿版本与两管理员并发启用仅一方成功、其余冲突。 | 通过（前端自动化 + 真实浏览器/后端联调；并发切换由 E02 真实 PG 证据覆盖） | 无阻塞缺口；真实管理员双浏览器并发点击与 `300202` 确认后的真实重建不在本任务范围（重建能力属于后续任务） |
| A03 | 前端自动化覆盖新建版本/启用/停用/紧急停用/恢复请求与掩码输入清空；真实浏览器对本地受控 HTTP 替身完成 Chat/Embedding 连通性测试（成功观测模型/维度）、版本 v2 测试、切换与停用、全局紧急停用/恢复，凭据仅显示掩码且无明文。 | 通过（替身 + 真实浏览器；非真实供应商） | **部分**：真实供应商与真实在途调用热切换/密钥轮换仍属 E11/真实模型验收（未运行且未授权付费模型）；本轮不宣称 A03 真实模型通过 |
| B01 | 前端自动化覆盖批量上限/本地校验/并发 2/幂等键/失败重试/取消与 403 停止队列；真实浏览器批量上传 1 个 PDF、2 个并发 PPTX、9 个 TXT 均逐文件返回已上传，配额显示、默认 `TEACHER_ONLY`、开放与隐藏检测状态正确；E03 真实 PG 覆盖同课判重 `300103`、幂等重放、配额不足回滚 `300102` 与容器限额。 | 通过（前端自动化 + 真实浏览器 + E03 真实 PG；批量全部成功场景已实测） | **部分**：同课重复上传 `300103` 与批量中途失败/配额不足补偿由 E03 后端测试覆盖，本轮未用真实浏览器重放 |
| B02 | 前端自动化覆盖替换冲突 `300901` 等待刷新、刷新后新 `expectedVersion`/新幂等键、`300104`、刷新代次隔离、403 与版本历史；真实浏览器并发 PATCH 触发 `300901` 自动刷新到 v5 后重新提交成功并生成 `CANDIDATE` v2，再次替换返回 `300104`；当前版本保持 `CURRENT`。E03 真实 PG 覆盖候选创建/幂等/删除失效。 | 通过（前端自动化 + 真实浏览器候选创建与冲突；E03 真实 PG） | **部分**：候选激活/索引完成后的原子切换、失败重试与恢复旧版分配新版本属于 E06/E07，不在本任务范围；本轮验证候选生成与冲突，不宣称替换发布闭环 |
| B03 | 前端自动化覆盖回收站/恢复/删除与 `300105` 清缓存提示；真实浏览器完成隐藏资料与 clean PDF 的删除→回收站展示→恢复→`TEACHER_ONLY`/未确认→重新确认→再开放，以及学生删除后列表消失/详情 403/恢复后重新可见；E03 真实 PG 覆盖到期 `PURGED`、物理文件清理、配额归零与 `300108`。 | 通过（前端自动化 + 真实浏览器 + E03 真实 PG） | **部分**：到期清理仍由 E03 真实 PG 注入 31 天时钟验证，未用真实浏览器推进时间；`300105/300108/300109` 在前端自动化覆盖，真实正常路径下已删除资料对学生返回 403 隐藏存在性，不宣称真实浏览器触发 300105 |
| C02 | 前端自动化覆盖隐藏内容仅当前版本可确认、`INDETERMINATE` 禁止确认/开放、`300008/300009` 提示、Mobile 403 清缓存；真实浏览器上传隐藏 PPTX 检测 `HIDDEN_DETECTED`/未确认，开放 `ALL_COURSE` 返回 300008，确认隐藏后开放成功；删除恢复后 `hiddenConfirmed=false`，再次开放返回 300008，重新确认后成功；E03 真实 PG 与 E04 解析测试覆盖 `INDETERMINATE` 拒绝、隐藏页/备注默认排除。 | 通过（前端自动化 + 真实浏览器 PPTX 全流程 + E03/E04 后端/解析证据） | **部分**：真实 PPTX 检测不可靠 `INDETERMINATE` 样本仅由后端/解析测试覆盖，未在真实浏览器上传；索引层默认排除待 E06/E07 |
| H05 | 前端自动化覆盖 Mobile 列表请求参数、知识点加载/切换课程 token 隔离、403 清缓存与登出重置；真实浏览器学生列表 `total=11`（未确认隐藏 id=3 不入列表/计数），分页加载更多、关键词搜索（数据库→1）、分类（讲义→9）、知识点（`knowledgePointId=7`→1）均与 HTTP 返回一致；E03 真实 PG 覆盖教师专属资料学生 `total=0`/详情 403 与非成员 403。 | 通过（前端自动化 + 真实浏览器 + E03 真实 PG） | 无阻塞缺口；真实浏览器只对当前 E2E 数据规模验证分页/筛选 |
| H06 | 前端自动化覆盖鉴权 Range、401 刷新保留 Range、`416/300110`、`403` 清受限数据、下载 403 与 GB18030 回退；真实浏览器 Web 与 H5 均验证首段 Range 206 与 `Content-Range`/`Accept-Ranges`/`no-store, private`、无 Range 下载 200、越界 Range 416/`300110`、无 Authorization 401；学生移除成员后已打开详情下载返回 403，恢复成员后重新鉴权恢复 200；PDF/文本真实渲染与下载文件字节数核对通过。 | 通过（前端自动化 + 真实浏览器 Web/H5 + E03 后端） | 无阻塞缺口；每次请求重新授权已由删除/收权/恢复真实联调验证 |
| H08 | 前端自动化覆盖独立管理员导航/守卫与课程资料入口不显示；真实浏览器独立管理员直访 `/courses/1/materials` 重定向 `/403?from=...`，`GET /api/web/courses/1/materials` HTTP 403；独立管理员可维护模型配置；E02/E03 后端权限种子与真实 PG 回归覆盖管理员无课程资料权限。 | 通过（真实浏览器 + 前端自动化 + 后端回归） | 无阻塞缺口 |
| H09 | 前端自动化覆盖兼管教师菜单隐藏与 `/system/ai-models?from=dual` 403 保留会话；真实浏览器 T10002 无模型配置菜单，直访重定向 `/403?from=...`，`GET`/`POST /api/web/system/ai-models` HTTP 403「目标账号超出当前管理范围」，`GET /api/web/auth/me` 200 保持会话；E02 后端覆盖 12 个 AI 端点 403 与审计隔离。 | 通过（真实浏览器 + 前端自动化 + E02 后端） | 无阻塞缺口；运行概览/审计筛选页面未实现（E09），待后续任务验收 |
| I01 | 真实浏览器完成独立管理员创建 Chat/Embedding 配置、本地替身连通性测试、启用、编辑 `baseUrl` 强制重新提交凭据、新建 v2 测试、`300201` 空间切换提示与 v1 保持生效、版本历史、停用/删除、全局紧急停用/恢复；凭据只显示掩码且页面/响应无明文；同时验证无课程内容权限。 | 通过（真实浏览器 + 本地受控替身） | **部分**：运行概览（E09）与真实供应商/付费模型未运行；`300202` 真实空间重建不在本任务范围，`300201` 已真实返回并提示 |
| I02 | 真实浏览器完成教师上传、默认仅教师可见、编辑开放、隐藏确认、替换 `300901/300104`、删除/恢复/重新确认、筛选分页、详情预览（PDF Range/TXT/GB18030）与下载；不包含索引进度、检索诊断、完整试问、引用核对与质量汇总。 | 部分通过（教师资料管理与基础预览/下载真实浏览器通过） | 索引进度/失败重试、检索诊断、完整试问、引用核对与质量汇总属于 E06/E07/E08/E09，未运行 |
| I03 | 真实浏览器完成学生 H5 资料页签列表/分页/搜索/分类/知识点筛选、详情、PDF Range 预览与下载、TXT/GB18030 预览、未确认隐藏资料 403、删除后 403 与列表消失、成员收权 403、恢复后权限恢复、整页刷新冷启动登录保持；不包含答疑入口、追问、反馈、引用回看及键盘/安全区实测。 | 部分通过（H5 资料浏览/预览/下载与失权恢复真实浏览器通过） | 答疑/知识点入口追问、反馈、引用回看属于 E07/E08；键盘与安全区真实设备实测未运行（E11） |

#### M3-E05 跨任务待补与未运行项

- **验收条件 1 已满足**：管理员、教师与学生在真实 PostgreSQL + 本地后端 + Web/H5 上的真实登录、授权、拒绝、恢复、PDF Range、隐藏确认、删除恢复、收权失效与凭据掩码均已执行并留存证据。原始 `teacher_replace_trash.json` 的 1 条旧断言失败已由修正复测 `teacher_hidden_restore_recheck.json` 7/7 通过覆盖，失败与复测记录均保留。
- 未运行：真实模型供应商与付费调用（仅使用本地受控 HTTP 替身 `300201`/连通性测试结果）；真实浏览器触发到期清理（由 E03 注入时间戳 PG 测试覆盖）；`300105/300108/300109` 真实浏览器触发（正常路径已删除资料对学生返回 403；三者由前端自动化与 E03 后端测试覆盖）；真实设备键盘/安全区与 H5 全量设备矩阵；真实管理员双浏览器并发切换（E02 真实 PG 覆盖）与真实在途热切换/密钥轮换（E11 真实模型验收）。
- 未实现/待后续：索引任务消费者、索引进度/失败重试、候选激活与原子切换、结构化预览（PPTX/DOCX 文本/Markdown 渲染）、课程问答/引用、问答质量汇总、AI 运行概览与反馈治理（E06/E07/E08/E09）。这些不属于 Issue #99，不能作为本任务失败项，也不能由本轮证据宣称通过。
- 已知限制：Web 构建仅有 PDF chunk 体积提示（约 501 kB），不影响构建通过；E2E 临时目录与本地临时库数据不提交；前端证据不替代 E03 后端真实 PG 权限/并发/到期清理证据，A02/A03/B01–B03/C02/H05/H06/H08/H09/I01–I03 的最终 M3 整体验收仍需 E11 联合复验。

### M3-E06 索引执行、向量存储、版本切换与重建阶段证据

> 范围：Issue #100（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)）索引任务执行引擎、pgvector 向量写入、候选版本原子发布、向量空间切换暂停与手动重建/排除/重试/取消、清理钩子、教师索引进度/预览接口与独立进度组件。证据覆盖后端实现、迁移脚本、控制器、单元测试、Web 组件单测与**真实 PostgreSQL 17 + pgvector、Redis 下的后端集成测试**；不代表 M3 整体验收通过，也不替代检索问答、真实模型供应商、页面真实浏览器或 E11 证据。

- 基线提交：`6eb7b9a`（已合入 #99 / PR #132 的 `origin/main`；分支 `issue-100-slot-2`，rebase 后提交 `f53fae4` 并追加审查加固提交）。
- 真实 PostgreSQL/Redis 环境：本机 Docker `learnloop-postgres`（`jdbc:postgresql://127.0.0.1:5434/learnloop`，PostgreSQL 17 + pgvector）与 `learnloop-redis`（6379，测试库 `REDIS_DATABASE=2`）；数据库口令运行时从容器环境读取，未写入仓库、日志或本文档。测试不调用真实/付费模型供应商，Embedding 使用测试内本地 HTTP 替身（按请求 `input` 数量返回同数量向量）。
- 真实 PG 执行命令（2026-12-28，`issue-100-slot-2` 工作区）：`DB_URL=jdbc:postgresql://127.0.0.1:5434/learnloop DB_USERNAME=learnloop DB_PASSWORD=<runtime> REDIS_DATABASE=2 ./backend/mvnw.cmd -f backend/pom.xml test package`。
- 后端实现与定向测试文件：`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/indexing/{config,domain,mapper,service,support}/**`、`backend/learnloop-system/src/main/resources/mapper/ai/indexing/*.xml`、`backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseRagIndexController.java`、`IndexErrorCodeConstants`、`V027`/`V028`。
  - 索引相关单元测试共 33 项通过：`EmbeddingInputBuilderTest`（8）、`VectorLiteralValidatorTest`（3）、`ChunkingProfileResolverTest`（3）、`IndexRetryPolicyTest`（5）、`IndexFailureMessagesTest`（3）、`IndexPreviewCodecTest`（2）、`IndexCourseStateServiceTest`（1）、`IndexJobClaimServiceTest`（4）、`IndexingPropertiesTest`（4）；另有 E02 `AiModelEmbeddingParamsTest`（4，含 Embedding 维度 128–4096 / 输入上限校验）通过。
  - 控制器与迁移资源：`WebCourseRagIndexControllerTest`（7 项，显式 `@PreAuthorize` 注解核查、`no-store`、`300209` 映射、参数校验、全局异常映射）与 `MigrationResourcesTest` 通过。
  - 真实 PostgreSQL（零跳过，全部通过）：`RagIndexPostgresTest` **17/17**、`FlywayMigrationPostgresTest` 7/7、`AiEmbeddingSwitchPostgresTest` 1/1、`CourseMaterialPostgresTest` 6/6、`AiModelAdminPostgresTest` 6/6。
    - `RagIndexPostgresTest` 17 项覆盖：完整主链路 `indexesMaterialIntoPgvectorSwitchesReplacementAtomicallyAndServesOverviewAndPreview`（入库、pgvector 写入、候选替换原子切换、概览与预览）；`spaceSwitchPausesCourseCreatesTargetAndManualRebuildResumesReady`、`partialTargetFailureCanBeExcludedToResumePausedCourse`、`repeatedSpaceSwitchResetsRecycledTargetBeforeResuming`、`deletingMaterialOnPausedCourseResolvesWhenNoEffectiveTargetsRemain`、`pausedCourseWithOnlyDeletedPendingTargetReconcilesToReady`（空间切换/目标继承/排除/删除目标恢复）；`pendingHiddenContentCandidateBlocksUntilTeacherConfirmation`、`archiveCourseCancelsCandidateJobClearingLeaseAndInvalidatesCandidate`、`purgeHookDeletesTargetsChunksAndResumesPausedCourse`、`materialDeleteCancellationClearsLeaseMetadataAndWritesFinishedAt`（隐藏确认、归档取消、清理钩子与删除取消）；`expiredLeaseReclaimPreservesAttemptStartAndRestoresVersionPending`、`repeatedLeaseExpiryCannotResetCumulativeExecutionBudget`、`blockedWaitDoesNotConsumeExecutionBudgetAndTransitionsVersionStatus`（租约回收与累计执行预算）；`globalEmergencyDisableBlocksJobUntilRecovery`（全局紧急停用/恢复）；`teacherCancelInvalidatesCandidateVersionAndAllowsNewReplacement`、`spaceSwitchCancelledCandidateJobCanBeRetriedAndPublished`（教师取消与空间切换取消后重试）；`ragIndexEndpointsEnforcePermissionsCourseMembershipAndCrossCourseOwnership`（权限、课程成员与跨课归属）。
  - 全量后端检查（2026-12-28，rebase 到 `6eb7b9a` 后在同上环境重跑 `./backend/mvnw.cmd -f backend/pom.xml -B test package`）：`BUILD SUCCESS`，`learnloop-common` **4** 项、`learnloop-framework` **11** 项、`learnloop-system` **421** 项、`learnloop-admin` **237** 项（总计 **673** 项，含 **43** 个 `*PostgresTest` 类共 **148** 项），0 失败/错误、**0 跳过**；V027/V028 维度 CHECK、JSONB、`CAST(... AS vector)` 写入、Flyway 从 V022 升级与 `AI` 模型启用事务内空间切换均已在真实 PostgreSQL 执行。
  - **本批真实执行发现与修复记录（保留原始失败，不删历史）**：
    1. 首次真实 PG 运行 `RagIndexPostgresTest`：15/17 失败，测试辅助 `send()` 的 POST 未带 `Content-Type`，被真实后端 `ClientTypeEnforcementFilter` 以 HTTP 500 拒绝。修复测试辅助默认补 `application/json`（非生产实现缺陷）。
    2. 第二次运行：13 失败 +1 error。其中 12 项断言 `IndexJobRunner.run` 返回 `SUCCEEDED` 实际返回 `PUBLISHED`，与 Javadoc 及测试契约不符，修复实现新增 `runResult(...)` 将 `PUBLISHED` 映射为 `SUCCEEDED`；主链路因测试 Embedding 替身对多输入只返回单向量导致 `RETRY_WAIT`，修复替身按输入数量返回对应向量；`globalEmergencyDisableBlocksJobUntilRecovery` 直接更新停用字段违反 `chk_ai_runtime_control_disabled_fields`，修复测试夹具同时写入 `disabled_by`/`disabled_at` 并在恢复时清空。
    3. 修复后 `RagIndexPostgresTest` 17/17 通过；首次全量测试 `AiModelAdminPostgresTest` 1 项失败：旧用例仍按无重建能力期望切换返回 `300201`，而 E06 已提供 `EmbeddingSpaceSwitchSupport` 实现，未确认切换实际返回 `300202`。更新用例名与断言后 6/6 通过，最终全量 0 失败/0 跳过。
- Web 检查与 `300202` 契约复核（2026-12-28，rebase 到 `6eb7b9a` 并修复 `/learnloop-review 100` 发现后重跑）：`pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit` **51 个文件 383 项**（含 E05 全部用例与 `IndexProgressPanel.spec.ts` 7 项）、`pnpm build` 全部退出码 0。`300202` 前后端契约核对：路径 `POST /api/web/system/ai-models/{id}/versions/{versionNo}/activate`、字段 `expectedConfigVersion`/`confirmed`/`confirmSpaceChange`、未知字段拒绝、`300201`/`300202` 语义及单事务回滚均完全一致；并已将 E05 Web Embedding 表单校验区间对齐后端与 `V027` CHECK 约束（`dimensions: 128–4096`、`maxInputLength: 200–1000000`）。`IndexProgressPanel.vue` 已修复 `403`/错误时停止轮询与清空旧数据、并补齐 `runAction` 切换课程/卸载竞态保护。Mobile 未改动，未运行。

| 编号 | 本批自动化证据与操作 | 实际结果 | 结论与缺口 |
| --- | --- | --- | --- |
| A01 | `IndexJobRunner`/`IndexPublishService` 对缺模型、全局停用、模型停用转 `BLOCKED`（不耗重试）并由 worker 按 `blocked-recheck` 重检；真实 PG `globalEmergencyDisableBlocksJobUntilRecovery` 验证全局停用暂停任务、恢复后继续；E02 真实 PG/替身覆盖单模型停用与在途取消；E06 未编写“单模型停用后队列内在途任务取消”专用集成用例 | 真实 PG 全局停用/恢复通过；单模型在途取代由 E02 替身证据覆盖 | **部分**：检索问答跨链路迟到结果丢弃待 E07/E11；真实模型供应商未授权运行 |
| A04 | `IndexRetryPolicyTest` 覆盖限流/超时/服务端错误 30s/120s 固定退避、最多 2 次及鉴权失败/配置错误不重试；`IndexFailureMessagesTest` 验证脱敏文案不含供应商细节；真实 PG 覆盖部分目标失败后排除、阻塞等待不耗预算与累计执行预算不因租约回收重置；HTTP 429/超时端到端未接真实供应商 | 单元与真实 PG 失败/预算路径通过 | **部分**：真实模型异常响应端到端待 E11 单独授权；重试延迟时间推进以策略单测验证 |
| B02 | 真实 PG `indexesMaterialIntoPgvector...` 验证初始入库、候选替换、`CURRENT/HISTORY` 原子切换与 chunk set 切换；`teacherCancelInvalidates...AllowsNewReplacement`/`spaceSwitchCancelled...RetriedAndPublished` 验证候选取消/失效、替换及空间切换取消后重试发布；E03 `CourseMaterialPostgresTest#hiddenPptx...` 验证恢复旧版为新 `CANDIDATE` 且重新检测隐藏内容 | 通过（真实 PG + 文件；旧版恢复与原子切换） | **部分**：`FAILED` 后同任务重试成功与旧版引用的端到端单测场景仍由“取消后重试+空间切换重试+E03 恢复”组合覆盖；初始未就绪下载的真实浏览器场景见 E05 |
| C02 | 真实 PG `pendingHiddenContentCandidateBlocksUntilTeacherConfirmation` 验证全课可见 `HIDDEN_DETECTED` 未确认候选发布为 `BLOCKED`、确认后继续；E03 真实 PG 验证逐版本检测、`INDETERMINATE` 阻断、恢复旧版重新检测且不继承旧确认；E04 解析器默认排除隐藏页/备注 | 通过（真实 PG + 文件 + E04 解析证据） | 通过（本批范围）；页面样本操作与 E05 真实浏览器确认流程见 E05 证据，真实浏览器渲染安全见 H24/E11 |
| D01 | 真实 PG 验证租约过期回收保留首次尝试时间并恢复版本 `PENDING`、重复过期不重置累计执行预算、候选与删除取消清理租约并写 `finished_at`、`purge` 钩子清理目标/切片并恢复课程；短事务批量写入与原子发布在主链路用例执行 | 通过（真实 PG + 本地替身） | **部分**：worker 进程重启/`shutdownNow` 中断恢复与同空间向量复用计数无专门断言；租约并发争用由既有服务单测与真实 PG 回收覆盖 |
| D02 | 真实 PG 验证空间切换暂停课程、创建 `PENDING` 目标、手动重建至 `READY`（含重建幂等重放）、部分目标失败后排除恢复、连续切换复用/重置 `RECYCLED` 目标、删除目标后无有效目标自动恢复；`AiEmbeddingSwitchPostgresTest` 真实 PG 验证确认后事务内切换与旧空间退役；E02 `AiModelAdminPostgresTest` 未确认切换 `300202` | 通过（真实 PG + 替身） | **部分**：真实模型供应商切换与真实检索隔离待 E07/E11；旧空间向量清理/增长策略未单独测试 |
| D03 | 真实 PG 验证归档课程取消候选任务并清理租约、候选版本置 `INVALIDATED`；`purgeHookDeletesTargetsChunksAndResumesPausedCourse` 验证同事务取消任务、解除引用、删除目标与 chunk set 并在无未解决目标时恢复课程；E03 归档拒绝恢复回收站资料 | 通过（真实 PG） | **部分**：归档后恢复课程再执行维护重建及教学快照不变性无专门新测；迟到发布者由发布前归档复核与 `VECTOR_SPACE_SWITCHED` 取消覆盖 |
| H24 | `IndexProgressPanel.spec.ts`：渲染含 `<img src=x onerror=...>` 的资料名时作为文本展示、不生成 `img` 元素；模板无 `v-html`；全部失败/阻塞原因来自后端脱敏字段 | 组件单测通过（jsdom，非浏览器） | **部分**：结构化预览/回答中不可信 HTML 的真正浏览器渲染安全待 E08/E11 |
| H27 | 真实 PG `IndexPublishService` 发布前校验 `job.vector_space_id` 必须等于当前激活且未退役空间，否则取消 `VECTOR_SPACE_SWITCHED`；向量按 `(chunk_id, space_id)` 隔离写入与计数由空间切换与主链路断言覆盖；检索侧旧空间不参与新检索属 E07 | 真实 PG 写入隔离与发布门禁通过 | **部分**：E07 检索隔离、在途/迟到结果丢弃与真实检索未运行 |
| I02 | 仅实现独立 `IndexProgressPanel` 组件及其测试（加载/错误/暂停横幅与目标计数/目标与版本进度/脱敏失败原因/按钮确认与错误提示/轮询启停），无页面接入、路由、侧栏、检索诊断与完整试问；`fetchRagIndexPreviewApi` 已提供但组件未展示预览 UI | 组件单测通过；页面未实现 | **未完成**：E05/E08 页面接入、E07 检索问答与 E11 真实浏览器演练待补 |

#### M3-E06 跨任务待补与未运行项

- **真实环境已补跑**：真实 PostgreSQL 17 + pgvector、Redis 下 `RagIndexPostgresTest` 17/17、`FlywayMigrationPostgresTest` 7/7、`AiEmbeddingSwitchPostgresTest` 1/1、`CourseMaterialPostgresTest` 6/6、`AiModelAdminPostgresTest` 6/6 与全量后端测试（421 + 237，0 跳过）均通过；执行命令、失败与修复记录见上。
- **真实模型供应商与付费调用未运行**：Embedding 使用本地 HTTP 替身，未调用真实模型；真实模型下的空间切换、限流/超时/异常响应、维度不符与真实检索问答待 E11 单独授权后补证。
- **仍未覆盖的项目**：
  - worker 进程重启与 `shutdownNow` 中断时终态写入的可靠性、重复认领/重复发布并发争用、同空间向量复用计数无专门集成断言；`learnloop.indexing.enabled=false` 时恢复依赖重新启用调度。
  - 空间切换后旧空间向量清理、呈现一致性与增长策略；`maxInputLength` 按 UTF-16 字符数而非 token 计数。
  - `IndexProgressPanel` 已在刷新错误/`403` 时停止轮询并清空受限旧数据，补齐 `runAction` 竞态守卫；预览 API 尚未接入组件，错误/取消确认仍依赖 `window.confirm`（待 I02 页面接入时替换为统一确认弹窗）。
  - `/learnloop-review 100` 非阻塞后续改进项（记录留痕，待后续任务处理）：① 未确认 `HIDDEN_DETECTED` 或 `INDETERMINATE` 的 `ALL_COURSE` PPTX 当前在 `IndexPublishService` 才转 `BLOCKED`（每 5s `blockedRecheck` 重试且重置 `started_at`，可能持续占用全局 worker 槽并提前调用 Embedding），建议将 `INDETERMINATE` 终态处理或提前至调用模型前检查；② `IndexJobClaimService.claimOne` 与 `IndexPublishService.publishCandidate` 对 `rag_index_job`/`course_material_version` 锁顺序相反，极端并发下存在理论 `40P01` 死锁重试风险；③ `RagIndexServiceImpl.restoreVersion`、`scope=COURSE` 重建、`RETRY_WAIT`/`RETRY_EXHAUSTED`、`INDETERMINATE` 及 `300902`/`300903` 尚未补齐真实 PG 集成测试；④ `RebuildIndexBO.setMaterialId` 对非法字符串/小数静默转 `null` 或截断，建议补严格校验。
  - H24 真实浏览器渲染安全、H27 检索侧旧空间隔离、I02 页面接入与浏览器验收待 E07/E08/E11；Mobile 未改动，未运行。
- **配置与共享文件**：`AuditEventType`、`AuditLogService`、`application.yaml` 为最小追加，合并时由主控与并行分支核对；`CourseMaterialPostgresTest` 增加测试隔离属性 `learnloop.indexing.enabled=false`，`IndexingProperties` 校验 `renew < lease`，`blockedRecheck` 默认 5s 仅在代码默认值、未写入 yaml。

### M3-E10 离线评测工具、演示资料与人工标注候选资产

> 范围：Issue #104（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)）隔离的离线评测资产与人工评分准备。证据只覆盖候选资料/题目、离线校验/评分/预算/评审/冻结工具及合成固定样例，**不代表 J01/J02 已通过，也不代表 120 题已完成人工标注**。

- 基线提交：`e2bbe1f`（已合入 E05 / PR #132 与 E06 / PR #131 的 `origin/main`；分支 `issue-104-slot-3`，rebase 后提交 `695d2c4` 并追加 `/learnloop-review 104` 修复提交）。
- 环境：Windows、Python `3.15.0`；`rag_eval` 仅使用 Python 标准库，是独立 CLI/库，不进入 Maven JAR、Spring 上下文、Flyway 迁移或后端服务；**未调用任何真实模型/供应商，未连接 PostgreSQL/Redis，未使用凭据、网络或付费接口**。
- 新增目录：`evals/rag/rag_eval/`（离线工具）、`evals/rag/data/`（资料、题目、划分、评分定义）、`evals/rag/tests/`（行为测试与合成 TEST 固定样例）、`evals/rag/README.md`、局部 `.gitignore` 与 `.gitattributes`（保护数据文件原始字节与哈希）；未修改 `backend/`、`web/`、`mobile/`、`sql/`、POM、现有测试、CI 或根 `.gitignore`。
- 候选数据（均保持草稿）：24 份纯虚构课程资料、26 个版本（覆盖 C1–C4 与 PDF/PPTX/DOCX/TXT/MD，含 C1/C2 同名不同规则与 C4 多版本）；120 道分型题目（8 类计数为 25/20/15/10/10/10/20/10）；固定 40 调参 / 80 测试划分并按题型、课程、难度分层；候选集含 8 道教师身份题（调参 6 / 测试 2）与 12 道指定资料范围题（调参 10 / 测试 2），其余 112 道学生身份、108 道全课程范围；标准证据以“资料键 + 版本 + 节/行位置 + 权威原文引文”表达，不含切片 ID；每题 `annotation.status=draft`、`verified_by=null`，**已核验 0/120**。内容哈希只覆盖非标注字段，人工封存后才可进入正式集，改题会使封存失效。
- 定向测试（2026-12-28，rebase 到 `e2bbe1f` 并完成 `/learnloop-review 104` 修复后在 `evals/rag` 执行 `python -m unittest discover -s tests -t . -v`）：`Ran 54 tests`、`OK`（新增仅含虚构/无效引用不计入有引用及 `freeze_parameters` 拒绝空参数对象两项回归测试）。覆盖资料清单/哈希/版本/格式/课程与原始引文校验、标准证据须为清单当前版本且资料与限定范围属于题目课程、清单 `source_sha256` 与 `format` 扩展名校验、跨划分同事实族与重复题拒绝、跨划分题面/答案近重复拒绝（规范化字符二元组 Jaccard ≥ 0.90 / ≥ 0.40，含不同措辞不误拒用例）、草稿正式集门禁、标注重封存与篡改失效、证据按权威原文区间重叠与版本匹配、Hit@5/Recall@12/MRR@12/最终证据召回率及替代出处去重、回答/引用/拒答/部分处理与无数据 `null`、技术失败不混同拒答、`business_unavailable_rate` 与四类业务不可用结果单列且不计入错误拒答分母、`NO_AVAILABLE_MATERIAL` 计入错误拒答、缺少 retrieval/final_evidence 时按 0 分计入适用集不静默丢弃、retrieval_diagnostics 未匹配观测统计、MRR 逐题值 < 1.0 与引用结构/位置/虚构失败题号按题去重、评分/评审包/回收要求非空 run_id 并绑定 group/split、人工评分一致性、匿名乱序评审包与回收、冻结参数快照幂等/冲突/指纹/非空参数校验、调用次数与 Decimal 费用上限停止、缺价格/缺用量 fail-closed 与停止后零后续调用；`tests/test_cli.py` 覆盖 review-packet、review-ingest、score、freeze、compare 正常路径及测试集 `score --freeze` 门禁（缺 `--freeze` 退出 2、指纹不匹配退出 2、匹配快照退出 0 且报告写入 `freeze_parameters`）。固定样例位于 `tests/fixtures/`，全部为合成 TEST 数据，不计入 120 题。
- 数据校验（同日，以下命令均在 `evals/rag` 执行）：
  - `python -m rag_eval validate data`：退出码 0；`materials=24`、`material_versions=26`、`questions=120`、`draft=120`、`verified=0`、`split.tuning=40`、`split.test=80`。
  - `python -m rag_eval validate data --require-verified`：预期退出码 2；`error: formal dataset requires all 120 questions to be human-verified; verified=0`，证明草稿不会进入正式集。
  - `python -m compileall -q rag_eval tests`：退出码 0。
- 辅助核对（不新增仓库测试或后端改动）：使用现有 E04 `MaterialDocumentParser` 逐一解析 24 份资料的 26 个导出件，26/26 解析通过；PDF 中文抽取内容正常。该核对仅证明演示文件可被当前解析层读取，不等于已完成上传、索引或线上问答。
- CLI 自动化覆盖（2026-12-28，`tests/test_cli.py` 在临时目录对合成 TEST 数据执行）：覆盖 `review-packet`、`review-ingest`、`score`、`freeze`、`compare` 正常路径，以及测试集 `score --freeze` 门禁（缺 `--freeze` 退出码 2、指纹不匹配退出码 2、匹配快照退出码 0 且报告写入 `freeze_parameters`）。全程无真实模型调用，产生的检索/人工指标为无数据或合成占位，**不得登记为实验成绩**。

| 编号 | 本批可复核证据 | 实际结果 | 结论与缺口 |
| --- | --- | --- | --- |
| J01（数据与离线工具部分） | `validate data` 与 `test_dataset` 校验 120 题、精确题型计数、C1–C4/五格式、40/80 分层、题族/事实键不跨组、规范化重复题干/答案拒绝、标准证据当前版本/课程/范围与清单哈希/格式校验、跨划分题面与答案近重复校验、教师身份与指定资料范围题计数校验、证据引文可在指定版本权威文本定位且无切片 ID；`test_review` 校验冻结快照幂等/冲突/非空参数与测试集需匹配指纹；`test_budget` 校验次数与费用停止及缺价格/用量 fail-closed；`test_cli` 覆盖 CLI 正常路径与测试集冻结门禁 | 候选数据与工具校验通过；54 项测试 `OK`；正式门禁对 0 条已核验预期拒绝 | **部分/未运行真实实验**：真实调参对照、完整对比记录保存和参数冻结须由 E11 在已核验题目和授权模型上执行，目前无真实调参结果，不冻结正式参数 |
| J02（评分、预算与人工标注准备） | `test_scoring` 用固定样例核对 Hit@5/Recall@12/MRR@12/最终证据召回、替代出处与版本匹配、回答/引用/拒答/部分处理、无数据 `null`、技术失败与拒答分离、业务不可用率与四类业务不可用结果、`NO_AVAILABLE_MATERIAL` 计入错误拒答、缺失 retrieval/final_evidence 按 0 分计入适用集、MRR 逐题值 < 1.0 与引用失败题号去重、`retrieval_diagnostics` 未匹配观测统计、双评差异；`test_cli` 覆盖评分/评审/冻结/对比正常路径与测试集冻结门禁；`test_budget` 核对最坏费用与调用上限；`data/rubric.json`、`review-template.csv` 与 `review-packet`/`review-ingest` 提供人工双评与回收格式（非空 run_id 绑定 group/split）；`seal-annotation` 仅作为人工封存入口，本次未对正式 120 题执行 | 合成样例计算与门禁可复算；`verified=0/120` | **未运行真实评测**：120 题人工内容核验与封存、真实测试集两组实验、代表题重复稳定性、真实人工评分与信度统计、真实模型成本/质量数据均待 E11 与人工执行；当前不声称 J02 通过 |

#### M3-E10 跨任务待补与未运行项

- **候选覆盖缺口**：`applied_table_code` 10 题目前仍为实验/规则应用情境题，24 份资料尚无真实 Markdown 表格或代码块样例；`alternatives` 等价出处仅由合成测试覆盖，候选 120 题未使用。
- **防泄漏局限**：跨划分近重复检查为规范化字符二元组 Jaccard 词面启发式；语义上的同事实不同措辞仍需人工核验，并由题目作者显式共享 `series_id`/`fact_key`。
- **合并门禁**：仓库 CI 未包含 `evals/rag`；改动合并前必须在 `evals/rag` 运行单元测试、`validate data` 与 `compileall` 编译检查，并在 PR 或验收记录写明实际命令与结果。
- **人工核验与封存**：120 道题全部为 `draft`、`verified=0`；题目、标准答案和标准证据须由人工逐题审核后用 `seal-annotation` 封存，智能体不得代填 `verified_by`/`verified_at`。未核验前 `validate --require-verified` 与正式集评分/冻结保持拒绝。
- **E11 真实实验**：使用已核验题目与授权模型完成真实调参对照、冻结参数快照、独立测试集两组实验、逐题证据与人工评分复核、质量/引用/拒答统计及稳定性复跑；本任务未运行任何真实 Chat/Embedding 调用、未产生正式 J01/J02 数值。
- **真实预算与费用**：费用守卫仅用固定样例验证；真实供应商价格、用量回执、预算授权与实际停止记录待 E11 授权后补充。
- **涉及端完整检查**：本任务只涉及新增离线评测目录与验收文档；`backend/`、`web/`、`mobile/` 无改动，因此未运行三端全量检查、迁移、服务或浏览器验收，未产生真实 PostgreSQL/Redis/浏览器/CI 运行记录。仓库根目录的既有 CI 门禁不包含此离线目录，本次按 `evals/rag` 定向测试、编译检查与数据校验为准。
- **范围边界**：本批资料与题目为自编候选演示资产，不包含冒烟集 5 份资料/20 用例，未上传到业务数据库，也不声称线上问答、索引检索或真实浏览器场景通过。

### M3-E07 授权检索、异步问答、拒答与引用保护阶段证据

> 范围：Issue #101（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)）授权检索、教师检索诊断、异步轮次队列、八种业务结果与拒答、引用校验与一次性交付、会话幂等/额度、直接及递归历史证据保护、知识/课程删除保护、资料永久清理钩子及会话 30 天清理。证据覆盖后端实现、迁移 `V029/V030`、单元/运行时/控制器/真实 PostgreSQL 17 + pgvector + Redis 集成测试，以及**本地真实模型（Ollama `qwen3-embedding:4b` + `opencode-go/deepseek-v4.1-flash`）隔离库 2 页中文 PDF 最小闭环冒烟**；本批不包含 Web/Mobile 页面接线（E08）、反馈/质量/运行治理（E09）、正式 J 组离线实验与真实浏览器（E11）。

- 基线提交：`0affc26c51b387c6015e65a81d5a4da21fc893b6`（`issue-101` 独立工作区，起始 HEAD 与 `origin/main` 一致）。实现/迁移/测试位置：`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/{retrieval,qa}/**`、`backend/learnloop-system/src/main/resources/mapper/ai/{retrieval,qa}/*.xml`、`backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/{web/WebCourseQaController,mobile/MobileCourseQaController}.java`、`QaErrorCodeConstants`、`AiCallControl`/`AiCallTrace`/`RestrictedHttpClient`/`AiCallExecutor` 单次调用取消、剩余预算与跨线程追踪扩展、`CourseDeletedHook` 与 `CourseServiceImpl` 清理挂接、`V029__create_rag_qa_tables.sql`、`V030__seed_rag_qa_permissions.sql`、`application.yaml` 的 `learnloop.qa.*`。
- 真实环境：本机 `learnloop-postgres`（`pgvector/pgvector:pg17`，`127.0.0.1:5434`）与 `learnloop-redis`（`127.0.0.1:6379`，自动化测试 `REDIS_DATABASE=3`、真实模型冒烟 `REDIS_DATABASE=4`）；口令与模型密钥仅在运行时通过环境变量读取，不写入仓库、日志或文档。
- 定向证据（全部退出码 0；真实 PostgreSQL 零跳过）：
  - 纯规则单元测试 14 项：`CitationValidatorTest` 5、`QaPromptBuilderTest` 2、`QaTurnStateMachineTest` 2、`QaQuotaRulesTest` 2、`EvidenceSelectorTest` 2、`QaScopeBOTest` 1（历史引用编号剥离、非整数/畸形范围 ID 拒绝）。
  - 模型运行时测试：`AiRuntimeLocalHttpTest` 10 项通过，含并发流式调用仅取消目标控制句柄、内部追踪头不外发、另一流式调用不受影响的用例；以及既有单模型停用/全局撤销/连接性测试。
  - 控制器测试：`WebCourseQaControllerTest` 5、`MobileCourseQaControllerTest` 3（全部端点显式 `@PreAuthorize`、`no-store`、幂等头与参数透传、错误映射、Mobile 无检索诊断）。
  - 真实 PostgreSQL/Redis：`RagQaPostgresTest` **11/11**、`FlywayMigrationPostgresTest` **7/7**、`CourseTeacherTeamHandoverPostgresTest` **5/5**、`MigrationResourcesTest` **1/1** 通过；在原有 7 项基础上新增 4 项回归用例，覆盖：筹备课程（`PREPARING`）拒绝预录学生（HTTP 403、零检索/零模型调用、`COURSE_ACCESS_DENIED` 审计）而教师可备课试问、H02 共享学生跨班同名同向量资料隔离（零 C2 泄露）、`QaTurnWorker.tick()` 周期性回收过期租约（不误杀存活租约）与过期旧 worker 迟到写被拒、首次生成/引用修正前复核历史前文依赖（第 1 轮依赖资料 A 被收权后不发起第 2 次 Chat）、H27 在途切换向量空间与无直接证据拒答分支落 `INDEX_REBUILD_REQUIRED`、嵌入替身校验 `model` 字段防缺失（非空且不回退 `text-embedding-*`），以及 `compositeForeignKeysAndTransactionalScopeReplay`（验证 `rag_qa_evidence`/`rag_qa_turn_history` 三列复合外键拒绝跨会话绑定返回 SQLState `23503`，并验证 `createConversation` 资料收权后同键重放、新键拒绝 `300406` 与跨课 `300406` + `COURSE_RESOURCE_MISMATCH` 审计）。
- 审查修复与涉及端检查（2026-12-28，同上环境）：
  - **独立审查修复**：① `QaAccessGuard`/`QaDeliveryService`/`RetrievalService`/`RetrievalMapper.xml` 阻断学生访问 `PREPARING` 课程（HTTP 403 + 审计 / 在途 `ACCESS_REVOKED`）；② `RagQaTurn`/`QaTurnMapper`/`QaTurnClaimService`/`QaTurnWorker`/`QaTurnRunner`/`QaDeliveryService` 增加 `worker_instance` 全链路租约归属校验、`renewLeases` 禁续过期租约及 `tick()` 周期过期租约回收；③ `QaTurnRunner` 在 `beginGeneration`、首次 Chat 与 `CITATION_REPAIR` 前同步复核主体/会话与递归历史依赖；④ `RetrievalMapper.xml` 过滤退役空间与 `REBUILD_REQUIRED` 课程、`RetrievalService` 向量化后复核空间切换、`QaDeliveryService` 在空证据 `INSUFFICIENT_EVIDENCE` 交付时仍复核空间/课程暂停；⑤ 真实模型冒烟发现并修复 `RetrievalService.embed()` 构造单次 `OpenAiEmbeddingOptions` 漏传 `.model(...)` 与条件 `.dimensions(...)`（否则向真实 Ollama 发送默认/未知模型名报 HTTP `404`）；⑥ `V029__create_rag_qa_tables.sql`/`RagQaTurnHistory`/`QaTurnMapper`/`QaTurnMapper.xml`/`QaTurnRunner` 将 `rag_qa_evidence` 与 `rag_qa_turn_history` 升级为含 `(course_id, conversation_id, ...)` 的三列复合外键（`uk_rag_qa_turn_course_conv_id`、`fk_rag_qa_evidence_turn` 及 `rag_qa_turn_history` 双向三列外键），由数据库约束强制同课同会话；⑦ `QaScopeService`/`QaServiceImpl` 在 `createConversation` 事务内先加锁查幂等键再执行 `validateResolvedScopeForCreateInTx`，保留资料收权后的同键幂等重放，并将跨课/不可用资源统一映射 `300406` 且在事务外记录 `COURSE_RESOURCE_MISMATCH` 审计。
  - **构建与测试命令结果**：早期修复 ①–④ 时 `learnloop-admin` 仅因新增租约测试未放宽默认 `perUserConcurrency=2` 失败 1 项；更新 `V029`（未合入）后因本机共享开发库保留旧校验和导致 `CourseTeacherTeamHandoverPostgresTest` 5 项校验和失败，确认相关 6 张问答表均为 0 行后重置本机开发库 `029`/`030` 迁移记录并重新执行全量 `DB_PASSWORD=<runtime> REDIS_DATABASE=3 .\backend\mvnw.cmd -f backend/pom.xml -B test package`：`BUILD SUCCESS`（5m04s），`learnloop-common` **4/4**（1 类）、`learnloop-framework` **11/11**（3 类）、`learnloop-system` **436/436**（75 类）、`learnloop-admin` **256/256**（61 类，含 `RagQaPostgresTest` **11/11**、`FlywayMigrationPostgresTest` **7/7**、`CourseTeacherTeamHandoverPostgresTest` **5/5**、`MigrationResourcesTest` **1/1**），合计 **707/707**（0 失败/0 错误/0 跳过）。`web/`、`mobile/` 无改动，未运行前端检查。
- **本地真实模型最小闭环冒烟（2026-12-28，临时隔离库 `learnloop_m3_e07_real_smoke` + Redis DB 4 + 2 页 642 字中文 PDF，结束后已清理）**：
  - 模型与环境：Embedding 使用本机 Ollama `http://127.0.0.1:11434/v1`、`qwen3-embedding:4b`（免密 `CLEAR`，实测 **2560 维**，热态连通性测试 `PASSED` `526ms`；首次冷加载时因默认空闲 5 分钟卸载，超出 ADR-0008 固定 10s 探针超时返回 `TIMEOUT` `10537ms`，预热后稳定 170ms–1.5s）。Chat 使用 `http://127.0.0.1:3425/v1`、`opencode-go/deepseek-v4.1-flash`（运行时注入密钥，不落盘）。
  - 上传与索引：教师上传自编 2 页中文数据库讲义 PDF 并开放 `ALL_COURSE`，自动解析/分块/向量化至 `READY`（`SUCCEEDED`，`PUBLISH`，`2/2` 切片，`EMBEDDING` 耗时 `444ms`，`usage: 386/0/386`）。
  - 教师纯检索诊断：有据问题 `topSimilarity=0.6674`（阈值 `0.50`，`293ms`，第 1 页 `SELECTED` / 第 2 页 `0.3224 BELOW_THRESHOLD`）；无依据问题 `topSimilarity=0.2326`（`296ms`，`refusalReason=INSUFFICIENT_EVIDENCE`）。
  - 学生非流式问答：有据问题 `COMPLETED/ANSWERED`（`repair_used=false`，一次通过 `CitationValidator` 严格 JSON 与 `[1][2]` 映射；`topSimilarity=0.6172`，`retrieval_ms=285`，`generation_ms=2464`，`usage: 759/189/948`），引用详情 API 正确返回 PDF 第 1 页位置与原文片段；无依据问题 `COMPLETED/INSUFFICIENT_EVIDENCE`（“当前课程资料依据不足”，`topSimilarity=0.2326`，`retrieval_ms=269`，`generation_ms=NULL`，已跳过 Chat）。
  - 收权历史保护：教师将 PDF 收回 `TEACHER_ONLY` 后，学生回看该轮返回 `protectedContent=true`、`protectionReason=RESTRICTED`、`protectionMessage="部分依据当前不可访问"`、`answerText=null`、引用全部 `masked=true`（仅留 `number` 与 `versionNo`），引用详情返回 `300408`。
  - Chat 流式切换（v2，`streamEnabled=true`）：流式连通性测试 `PASSED`（`1561ms`，返回 `usage: 0/0/0`）；学生有据提问 `COMPLETED/ANSWERED`（`repair_used=false`，`topSimilarity=0.5227`，`retrieval_ms=263`，`generation_ms=2106`，`usage: 531/137/668`，引用 `[1]` 正确映射第 2 页）。**阈值校准观测**：该强相关中文问题实测相似度 `0.5227` 仅高于默认阈值 `0.50` 约 `0.023`，E11 需针对 `qwen3-embedding:4b` 做正式阈值扫描。

| 编号 | 本批可复核证据 | 实际结果 | 结论与缺口 |
| --- | --- | --- | --- |
| A01 | `RagQaPostgresTest#cancellation...` 在途全局紧急停用与单 Chat 模型停用均取消 Chat、丢弃迟到结果并落 `MODEL_UNAVAILABLE`；`businessResults...` 覆盖全局停用检索前 `MODEL_UNAVAILABLE`；`AiRuntimeLocalHttpTest` 覆盖模型注册表单模型/全局撤销与流式精确取消 | 本地替身 + 真实 PG 通过 | **部分**：真实供应商单/全局停用、在途取消与恢复待 E11 真实验收 |
| B05 | `RagQaPostgresTest#accessControl...` 未永久清理会话引用知识点时删除返回 `200303`“存在关联学习记录”；删除会话并推进 31 天由 `QaMaintenanceService.runOnce()` 清理轮次后释放；`quota...` 负责人本人筹备课程试问可删除且清理全部问答，含非负责人问答记录的筹备课程返回 `200003` 阻止；E03 资料知识点引用规则保持 | 真实 PG 通过 | 页面提示与长期清理浏览器验证属 E08/E11 |
| E01 | 全课/指定资料/指定知识点创建校验与检索 SQL 过滤；`MATERIALS` 成功用例仅返回所绑资料证据；`NOHIT` 无合格命中跳过 Chat 返回 `INSUFFICIENT_EVIDENCE`；教师 `POST /retrieval-tests` 仅调用 Embedding、展示候选/阈值/入选/耗时，Redis 限频 2 次后第 3 次 `429`；另经本地真实 Ollama + `deepseek-v4.1-flash` 跑通 2 页中文 PDF 上传→索引→检索诊断→有据回答与引用→无依据拒答跳过 Chat | 真实 pgvector + Redis + 本地真实模型冒烟通过 | 多资料/正式题集召回质量与阈值校准属 E11（已观测到相关查询 `0.5227` 贴近默认阈值 `0.50`） |
| E02 | `RagQaPostgresTest#authorizedAnswer...` 覆盖追问重新检索与写入 `rag_qa_turn_history`；`QaPromptBuilderTest` 覆盖历史回答剥离旧 `[n]` 编号；`historyDependencyReauthBeforeRepairAndInFlightVectorSpaceSwitch` 覆盖前文依赖收权拦截引用修正；最多 3 轮/1500 token 预算、知识点前文依赖关联校验、`buildRetrievalText` code point 截断及 `effectiveEvidenceBudget` 按 `context_window` 收紧已通过代码核对 | 真实 PG 多轮/前文依赖 + 规则测试通过（部分规则为代码核对） | **部分**：50 轮上限、知识点前文解绑、3 轮/1500 token 边界、动态证据预算与指代消解真实模型质量尚缺专项端到端断言，待后续/E11 补证 |
| E03 | 八种业务结果（`ANSWERED`/`PARTIALLY_ANSWERED`/`INSUFFICIENT_EVIDENCE`/`NO_AVAILABLE_MATERIAL`/`INDEX_NOT_READY`/`INDEX_REBUILD_REQUIRED`/`EVIDENCE_CHANGED`/`MODEL_UNAVAILABLE`）及 `FAILED`/`CANCELLED`/`TIMED_OUT` 状态机与接口测试；缺失引用、修复一次、仍失败 `CITATION_VALIDATION_FAILED` 不交付正文且学生端不暴露内部 `failureCode`；Worker 技术异常落 `FAILED` 脱敏码 | 真实 PG + 替身通过 | 仅前三种业务结果可进入后续反馈的数据语义已落库，反馈接口属 E09；真实模型输出质量属 E11 |
| E04 | 会话与追加轮次同键同参幂等重放、异参 `300902`、未受理不扣额度；会话同时 1 轮 `300404`、每用户同时 2 轮 HTTP `429`、跨用户全局队列容量 `429`、`global-concurrency=1` 时 2 条 `PENDING` 顺序排空；取消、350ms 预算超时 `TIMED_OUT`、`recoverAfterRestart()` 与周期 `QaTurnWorker.tick()` 回收过期租约且不误杀存活租约、旧 `worker_instance` 迟到写被拒；Redis 诊断限频 | 真实 PG/Redis 通过 | 分钟/自然日长时推进端到端与真实多实例集群/网络分区未运行（规则单测覆盖北京时间日界） |
| F01 | `CitationValidatorTest` 与 `RagQaPostgresTest#businessResults...` 覆盖缺引用、越界/零/负编号、重复去重、虚构位置忽略、一次 `CITATION_REPAIR` 成功与仍失败不交付；`evidenceChanges...` 覆盖修正前收权不再发起第二次 Chat；本地真实模型冒烟非流式/流式均一次通过严格 JSON 与 `[n]` 映射 | 真实 PG + 替身 + 本地真实模型冒烟通过 | 忠实度/引用准确率正式评测属 E11 |
| F02 | 引用详情返回原版本/原位置/片段与 `currentVersion/oldVersion`，`expand=PREV` 透传并校验；只接受 `citationId` 并校验课程/会话/轮次/本人归属；学生完整旧版入口不存在；本地真实模型冒烟验证 `GET .../citations/{id}` 返回 PDF 第 1 页位置与原文片段 | 真实 PG + 本地真实模型冒烟通过 | **部分**：同原文单元前后切片边界、真实旧版快照展示与浏览器页面属 E08/E11 |
| F03 | 资料删除→整轮 `RESTRICTED`；恢复且重新开放→自动恢复；到期永久清理→`PURGED`/“部分依据已永久删除”、证据片段/名称/位置清零、依赖轮次正文清除；二次清理幂等、重传同内容新资料仍不解锁；本地真实模型冒烟验证撤回 `ALL_COURSE→TEACHER_ONLY` 后整轮遮罩且引用详情 `300408` | 真实 PG + 维护任务 + 本地真实模型冒烟通过 | 真实浏览器与时钟推进展示属 E08/E11 |
| H01–H04 | 非成员 403 且零 Embedding/Chat/轮次；筹备课（`PREPARING`）预录学生 403 且零检索/零模型调用/写越权审计而教师可试问；H02 共享学生同时加入 C1/C2、两班同名同向量资料下 C1 检索仅含 C1 资料且零 C2 泄露；跨课资料混合范围、跨课知识点、教师专属资料、不存在资料均统一不泄露存在性的 `300406`；检索 SQL 强制 `course_id`、活动成员、课程状态、学生 `ALL_COURSE` 可见性与同课知识点关联 | 真实 PG 通过 | **部分**：跨班同名资料的独立双班浏览器场景属 E08/E11 |
| H07–H08 | 服务层数据库复核具体权限码，临时移除学生 `course:qa:ask` 返回 403；独立管理员访问课程问答 403；控制器全部端点显式 `@PreAuthorize` | 真实 PG + 控制器测试通过 | 真实浏览器直访属 E08 |
| H10–H13 | 移除成员再恢复访问、移除成员/停用账号/撤销登录会话发生在生成期间时不交付正文（`FAILED/ACCESS_REVOKED`、`AUTH_SESSION_REVOKED`）并写入独立 `COURSE_ACCESS_DENIED` 审计；会话撤销不级联删除轮次 | 真实 PG 通过（成员/账号状态通过数据库变更模拟，未调用独立退课/注销管理接口） | 浏览器退课/重入/注销交互与 M1 既有接口回归属 E08/E11 |
| H14–H17 | 首次生成与修正前均复核主体/会话、切片授权、范围与递归历史依赖；`evidenceChanges...` 覆盖 `PENDING` 绑定的资料范围失效、Chat 期间解除知识点关联/发布候选版本/删除资料、慢 Chat 返回 `INSUFFICIENT_EVIDENCE` 但证据收权、修正前收权不再发起第二次 Chat；`historyDependencyReauthBeforeRepairAndInFlightVectorSpaceSwitch` 覆盖第 1 轮依赖资料 A 在修正前收权阻断第 2 次 Chat | 真实 PG + 替身通过 | **部分**：授权复核与 HTTP 发送之间的极小竞态窗口无法以纯黑盒确定性注入；真实浏览器与 E11 全量复验待后续任务 |
| H18 | `RagQaPostgresTest#authorizedAnswer...` 第 1 轮证据含未引用 A、仅引用 B；第 2 轮仅检索 B 且使用第 1 轮前文；A 转为仅教师可见后两轮正文均隐藏、引用遮罩、引用接口 `300408`；A 永久清理后两轮正文清空并永久 `PURGED` | 真实 PG + 替身通过 | 复制拦截与浏览器“部分依据已永久删除”展示属 E08/E11 |
| H19–H21 | 非成员与同课其他学生的会话读/改名/删除/轮次查询/取消按归属拒绝（`403`/`300401`）；跨轮引用 `300407`；引用详情只接受 `citationId` 并校验课程/会话/轮次/本人归属 | 真实 PG 通过 | **部分**：他人引用详情、跨课会话/轮次 ID 与旧版完整下载尝试的独立用例未全部单列，浏览器完整旧版限制属 E08/E11 |
| H22–H23 | `QaPromptBuilderTest` 校验系统指令与问题/资料证据分区、资料内指令无执行权、历史引用编号剥离；问答无工具/联网/数据库写入口，不把系统提示词/配置写入响应；真实 PG 本地替身记录请求边界 | 单元 + 真实 PG 替身通过 | 真实模型注入对抗与浏览器渲染属 E11 |
| H27 | 检索 SQL 过滤退役空间与 `REBUILD_REQUIRED` 课程；向量化后复核空间切换与课程暂停；交付前（含空直接证据的 `INSUFFICIENT_EVIDENCE` 分支）核对活动向量空间与课程暂停；`historyDependencyReauthBeforeRepairAndInFlightVectorSpaceSwitch` 覆盖在途切空间与空证据拒答落 `INDEX_REBUILD_REQUIRED`；E06 覆盖旧空间退役与重建 | 真实 PG 通过 | **部分**：真实模型切换向量空间与迟到结果端到端待 E11 |
| H30 | 同键幂等 POST 重放前先重新校验成员/会话/具体权限；撤销 `course:qa:list`/`course:qa:ask` 后重放返回 403，恢复权限后同键同参才返回原会话/轮次；轮次借证据/引用归属复核；依赖异常 fail-closed 映射 503 由代码路径核对 | 真实 PG 权限重放通过 | **部分**：真实数据库/Redis 依赖故障注入与长时间故障未运行，503 映射未以故障注入测试单独验证 |

#### M3-E07 跨任务待补与未运行项

- **未运行端与场景**：`web/`、`mobile/` 无改动，前端检查未运行；E08 页面接线（教师 Web/学生 H5）、E09 反馈/质量汇总/运行治理、E11 真实浏览器 H10/H18–H21/H24、真实模型注入对抗（H22/H23）、真实模型多轮/切空间与正式 J 组离线实验仍待后续任务。本次仅用本地 Ollama `qwen3-embedding:4b` + `opencode-go/deepseek-v4.1-flash` 跑通 2 页中文 PDF 最小闭环，不替代 E11 正式评测与多格式课件回归。
- **已知测试与运维盲区**：分钟/日额度长时推进、真实多实例并发集群/Redis 与数据库断连故障注入（503）、H14 极小发送窗口、H19–H21 其余独立归属用例、旧版快照展示、50 轮会话上限与知识点前文解绑专项用例未单独执行；Ollama 默认空闲 5 分钟卸载可能导致冷态连通性探针超过 ADR-0008 固定 10s 超时；真实 `qwen3-embedding:4b` 在流式提问中出现 `0.5227` 相似度（贴近默认 `0.50` 阈值），需在 E11 校准；`opencode-go/deepseek-v4.1-flash` 流式连通性测试返回 `usage: 0/0/0`（正式流式问答返回完整 usage）。
- **已知实现边界**：`QaEvidenceAuthorizer` 与交付复核采用保守整轮遮罩；`QaMaterialPurgeHook` 仅清洗被永久清理资料自身的证据副本并清除受影响轮次正文，依赖链由递归查询保持永久保护；证据选择未启用 ADR-0011 所述“相邻切片自动补充”（引用详情按需支持 PREV/NEXT 展开）；`/retrieval-tests` 限频使用 Redis 固定 60 秒窗口（多实例一致，依赖共享 Redis）；教师检索诊断与问答只保存受控证据/引用与调用元数据，不保存系统提示词、密钥、内部地址或供应商原始响应；学生端轮次响应不返回内部 `failureCode`。


### M3-E08 教师 Web 与学生 H5 问答闭环阶段证据

> 范围：Issue #102（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)）教师 Web 与学生 H5 问答闭环、提问范围、历史、追问、停止/重试、引用定位、检索诊断、索引进度与预览接线。后端复用 E07，不改接口、权限或迁移；下表记录自动化断言，真实服务和浏览器冒烟另列。

- **改动范围**：`web/src/{types/qa.ts,api/qa.ts,utils/qa.ts,components/qa/,components/rag/IndexPreviewPanel.vue,views/GlobalQaView.vue,views/courses/CourseQaView.vue,config/pages.ts,config/navigation.ts,router/index.ts,views/courses/CourseWorkspaceLayout.vue,views/courses/CourseMaterialsView.vue,components/materials/MaterialDetailSheet.vue}` 及其单测；`mobile/src/{api/qa.ts,api/qaOptions.ts,utils/qaFormat.ts,utils/qaStorage.ts,store/mobileQa.ts,components/Qa*.vue,pages/qa/index.vue,pages/qa/chat.vue,pages/course/material-detail.vue,pages/course/knowledge-detail.vue}` 及其单测；本文档与 `rag-pipeline.md`、`rag-engineering.md`、`rag-delivery.md`、`subsystems/README.md`。
- **接口与迁移**：无新增/修改后端接口或 Flyway 迁移；仅消费 E07 `conversations/turns/cancel/citations/retrieval-tests` 与 E06 `rag-index/preview`。前端新增的归属一致性校验、生命周期失效、保护合并与权限裁剪均为客户端防御和交互边界，不代表真实后端曾发生跨课程越权。
- **契约边界**：见 [rag-pipeline.md](rag-pipeline.md) 的“教师 Web”契约边界说明（本文不重复维护）；独立检索诊断结果不作为某轮问答生成过程的检索元数据证据，真实响应不含的格式/原文件名字段不虚构。

| 验收编号 | 端 | 测试文件与测试名称 | 关键断言 | 未覆盖范围/跨任务 |
| --- | --- | --- | --- | --- |
| E01 | Web | `web/src/views/__tests__/CourseQaView.spec.ts`：`loads history, creates scoped conversation with idempotency key and renders answered turn`、`loads 101 material options across two pages`、`loads all material option pages beyond 50 pages and deduplicates repeated ids`、`skips auxiliary option requests when list permissions are missing even with ask permission`、`allows list-only history browsing without query/ask and emits no unauthorized requests`、`allows ask without query to create and follow up without polling or detail requests`、`allows query-without-ask read/copy without send or unauthorized option requests`、`clears visible protected content on same-account permission loss and still fails closed on real 403`；`web/src/components/qa/__tests__/QaRetrievalDiagnosticPanel.spec.ts`：`clears question/result and ignores stale success when identity changes on the same course`、`ignores stale failure and 403 from the previous identity without polluting the new account`、`clears on same-account permission loss while keeping diagnostic permission, but keeps state on token renewal`；`CourseQaView.spec.ts`：`clears a mounted diagnostic child panel on same-course identity switch and ignores stale responses` | 范围创建、101 条资料请求 2 页，5100 条资料按 pageSize=100 请求 51 页并去重、选项权限不足不发请求、诊断面板按身份/权限清理并忽略旧响应；不把独立检索诊断当作原轮次检索元数据 | 知识点浏览器流程、正式阈值校准和 E09 质量汇总待补 |
| E01–E02、I03–I05 | H5 | `mobile/src/api/__tests__/qaOptions.spec.ts`：`loads all 101 materials across pages without truncating`、`has no fixed 50-page truncation cap and loads the 5100th material on page 51`、`deduplicates repeated ids across pages and terminates on the final page`、`stops requesting further pages when the caller context becomes inactive`、`propagates a later page 403 error without loading further pages`；`mobile/src/pages/qa/__tests__/index.spec.ts`：`retries the first course page after failure instead of treating the click event as load-more`、`keeps loaded courses after a load-more failure and retries that page; duplicate clicks do not cancel it`、`restores a remembered course from page 2 on cold start and when returning from chat`、`clears a remembered course only after searching all pages and confirming it is absent`、`allows list-only users to select a course and view history without query permission`、`allows list+update without query to rename history without reading conversation detail`、`allows list+delete without query to confirm and delete history`、`allows list+ask without query to open the scope sheet and navigate to chat without detail requests` | 51 门课程末页恢复/清理、101/5100 资料全量分页去重与 403 停止分页、list 独立于 query/update/delete 的课程选择与历史操作 | 真实 H5 设备入口→追问→引用弹层→返回滚动恢复、归档课程复习、全量回归与真实设备键盘/安全区属 E11；资料页已验证导航参数，知识点页入口仍缺独立测试 |
| E02 | H5 Store/页面 | `mobile/src/store/__tests__/mobileQa.spec.ts`：`reuses the same idempotency key after failure and asks follow-up in active conversation`、`rejects malformed create, follow-up and rename payloads without writing state`；`mobile/src/pages/qa/__tests__/chat.spec.ts`：`does not create a new all-course conversation when MATERIALS history load fails and recovers original scope`、`keeps KNOWLEDGE_POINT history scope, blocks failed sends with zero creates, and follows up after recovery`、`it.each('allows immediate follow-up after creating a %s conversation without refresh or re-entry')`、`allows follow-up after a pending first turn completes via polling`、`retries a failed first turn in the same conversation with a new turn idempotency key`、`rejects a create response for another course without enabling follow-up`、`allows ask-without-query creation and follow-up without unauthorized polling or detail requests` | 三类范围首问成功直接追问、PENDING 轮询完成后追问、失败重试复用原会话/新键、历史失败零创建、创建响应归属严格校验、仅 ask 权限可创建和追问且不自动 GET query 接口 | 真实浏览器连续多轮、50 轮真实边界与真实模型指代消解质量属 E11 |
| E02 | Web | `web/src/views/__tests__/CourseQaView.spec.ts`：`blocks send and shortcut during history load, then retries the same conversation and resumes follow-up`、`allows explicitly leaving a failed history load with 新建会话`、`distinguishes resending from a new follow-up: %s`、`keeps pending follow-ups separate when returning from another conversation`、`allows ask without query to create and follow up without polling or detail requests`、`rejects malformed create, follow-up and rename responses fail-closed` | 历史加载期间阻止发送/快捷键，失败重试原目标，显式新建退出；网络重发复用键，显式重试和历史已确认后再问换键；ask 无 query 创建/追问不触发轮询/详情 | 浏览器停止竞态见下；连续多轮质量评测属 E11 |
| E03 | Web/H5 | `web/src/components/qa/__tests__/QaTurnCard.spec.ts`：`renders answer text with citations safely without executing html or exposing failureCode`、`shows protected banner and hides answer, citations and copy actions`、`shows refusal guidance instead of answer controls for real backend refusal payload`；`mobile/src/components/__tests__/QaTurnCard.spec.ts`：`renders answer and citations as text without executing html or exposing failureCode`、`shows protected banner and hides copy/citation controls`、`renders refusal guidance instead of answer controls for real backend refusal payload` | 真实拒答载荷显示拒答引导；受保护占位隐藏正文/复制/引用操作；不暴露 failureCode | 8 种业务结果完整文案矩阵、反馈统计属 E09；真实模型输出质量属 E11 |
| E04 | H5 | `mobile/src/pages/qa/__tests__/chat.spec.ts`：`polls with backoff, recovers from transient errors, stops on success/failure, and cleans up on hide with resume on show`、`stops polling on stop success and resumes polling on stop failure`、`does not restart polling when an old GENERATING snapshot returns after stop`、`invalidates a hidden page refresh, restores only the returned authorized state, and does not cancel generation`；`mobile/src/store/__tests__/mobileQa.spec.ts`：`ignores stale refresh after stop, masks immediately on restriction and fails closed from real content`、`does not roll back a stopped turn when an older GENERATING revalidation snapshot returns last`、`keeps the stopped final state when revalidation resolves before the stop response`、`keeps COMPLETED/FAILED terminals, PURGED flags and newer turns while merging stale revalidation snapshots` | 假时钟轮询启动/退避/瞬时错误/停止成功失败/离页清理重进；旧 GENERATING 快照不覆盖 CANCELLED/COMPLETED/FAILED，不重新轮询，离页不取消服务端生成，返回恢复授权状态 | 成功后换键真实浏览器重放、真实断网/刷新恢复与分钟/自然日额度属 E08 冒烟/E11 |
| E04 | Web | `web/src/views/__tests__/CourseQaView.spec.ts`：`polls active turns with backoff, recovers from transient errors and stops at terminal state`、`does not roll back a stopped turn when an older GENERATING snapshot returns last and does not restart polling`、`keeps the stopped final state when revalidation resolves before the stop response`、`keeps COMPLETED and FAILED terminal turns while merging a stale active revalidation snapshot` | 假时钟覆盖 Web 轮询启动/退避/瞬时错误/终态停止；受保护重新校验期间停止与旧快照两向顺序均保持终态且不重启轮询；COMPLETED/FAILED/PURGED 不被旧活动快照覆盖 | Web 停止失败后恢复轮询与卸载清理的假时钟专项未单列（H5 已覆盖）；真实浏览器重放/断网/额度属 E11 |
| F01 | Web/H5 | `web/src/utils/__tests__/qa.spec.ts`：`splits only citations present on server and keeps unknown or html as plain text`、`builds copy text and refuses protected content`；`mobile/src/utils/__tests__/qaFormat.spec.ts`：`splits only server citations and keeps html or unknown numbers as plain text`、`describes errors and refuses copying protected turns`；`CourseQaView.spec.ts`：`re-checks the turn before copying and refuses protected content`、`does not copy external answer when copy response has %s`（it.each 6 项）、`keeps all turns hidden when protected copy revalidation fails with a network error`、`keeps all turns hidden when protected copy revalidation returns 403`；`chat.spec.ts`：`masks all turns and revalidates when copy recheck returns protectedContent=true, without writing clipboard`、`rejects external copy, poll and stop responses without polluting page state or clipboard`、`does not write clipboard when copy recheck finishes after onHide` | 仅按服务端 citations 文本化；复制前复核；getTurn 成功但 protectedContent=true 时同步遮罩全部轮次并复核会话；剪贴板未写入受保护/外部/隐藏后响应；旧响应不污染正文 | 跨浏览器剪贴板兼容性和正式回答忠实度评估属 E11 |
| F02 | Web/H5 组件与父子集成 | `web/src/components/qa/__tests__/QaCitationDrawer.spec.ts`：`loads by citationId, shows version marker and forwards PREV/NEXT expand`、`emits restricted and clears detail on 300408, and emits forbidden on 403`、`rejects citation detail for another citation id or number and shows valid detail only`、`shows the current-version material link only with permission and hides it for old versions`；`mobile/src/components/__tests__/QaCitationSheet.spec.ts`：`locks body overflow while open, restores it on close and unmount, and keeps detail clear after close`、`clears detail and emits restricted on 300408; parent-driven close releases scroll lock`、`rejects citation detail whose id or number belongs to another citation`、`invalidates an in-flight detail when closed and reopened with the same ids and shows only the new response`、`closes, clears in-flight citation detail and releases scroll on auth switch/logout, but keeps detail on token renewal`、`closes on same-account permission loss and keeps detail when a permission is only added`、`ignores a stale citation error after the course/conversation target changed`、`gates current-version material preview by course:material:query and old-version rules`；`mobile/src/pages/qa/__tests__/chatDom.spec.ts`（jsdom 真实父页面+子弹层）：`clears citation sheet content and scroll lock on 300408 restricted`、`clears citation sheet content and scroll lock through the real parent chain on 403`、`closes an open citation on onHide and never shows old detail when protected history returns after onShow`、`invalidates an in-flight citation detail across onHide/onShow and re-requests on next click`、`closes the citation sheet when a visible history refresh returns protected turns`、`closes an open or loading citation and never exposes old content when copy recheck returns protectedContent=true` | 只传 citationId、旧版标识、PREV/NEXT 透传；响应 id/number 归属不符拒绝；300408/403 清空详情、真实父组件关闭并释放 body overflow；同 ID onHide/onShow 生命周期失效、迟到响应不回填、重新点击重新请求；父组件历史刷新受保护时关闭引用；当前版本资料入口权限/旧版限制 | 真实浏览器长会话滚动定位、NEXT 真实交互与旧版引用展示属 E08 冒烟/E11；无格式/原文件名契约字段，当前版本完整预览复用受限资料入口 |
| F03 | Web | `web/src/views/__tests__/CourseQaView.spec.ts`：`masks real content immediately on citation 300408 and restores only after allowed revalidation`、`fails closed when 300408 revalidation itself fails`、`keeps restricted content hidden when stop returns during revalidation and preserves PURGED turns`、`keeps newer turns added during 300408 revalidation`、`masks inherited turns when the second turn only cites the restricted material`、`masks all turns and revalidates when copy recheck returns protectedContent=true, then restores only confirmed content`、`keeps all turns hidden when protected copy revalidation fails with a network error`、`keeps all turns hidden when protected copy revalidation returns 403`、`does not roll back a stopped turn when an older GENERATING snapshot returns last and does not restart polling`、`keeps the stopped final state when revalidation resolves before the stop response`、`restores server-allowed completed content after revalidation returns an active unprotected turn`、`hides protected content on ask-only protected create without calling query-only conversation detail`、`uses the server PURGED message when revalidation newly confirms permanent purge`、`keeps COMPLETED and FAILED terminal turns while merging a stale active revalidation snapshot`、`rejects revalidation detail with missing ownership fields and shows no external content` | 300408 与 protectedContent=true 均在 await 前同步遮罩全部轮次/引用/抽屉；复核成功仅恢复服务端允许内容；断网/403 保持关闭；无 query 权限不自动请求详情；活动态未受限内容复核后可恢复；新确认 PURGED 使用服务端永久清理文案；直接与间接依赖轮次、PURGED、新轮次、终态与旧快照合并规则覆盖 | 真实浏览器视觉清理、时钟推进永久清理与二次清理展示属 E11 |
| F03 | H5 Store/页面/父子 DOM | `mobile/src/store/__tests__/mobileQa.spec.ts`：`masks all turns and revalidates the conversation when getTurn returns protectedContent=true`、`stays closed when protectedContent getTurn revalidation fails or returns 403`、`keeps restricted content masked when stop, old refresh or copy returns during revalidation`、`does not roll back a stopped turn when an older GENERATING revalidation snapshot returns last`、`keeps the stopped final state when revalidation resolves before the stop response`、`keeps COMPLETED/FAILED terminals, PURGED flags and newer turns while merging stale revalidation snapshots`、`restores server-allowed completed content after an active revalidation response`、`ignores a poll started during revalidation after the revalidation completes`、`does not request conversation detail revalidation when the account lacks query permission`、`uses server PURGED message when revalidation newly confirms permanent purge`、`fails closed when revalidation detail has %s`（it.each 5 项）、`keeps newer turns during revalidation, preserves PURGED and clears all course data on 403`；`chat.spec.ts`：`masks real content synchronously on 300408, restores allowed content, and fails closed on network or 403`、`keeps restricted content hidden when stop, old refresh and copy return during revalidation`、`masks all turns when the second turn inherits the first but only cites the restricted material`、`masks all turns and revalidates when copy recheck returns protectedContent=true, without writing clipboard`、`does not restart polling when an old GENERATING snapshot returns after stop`、`stops polling when a protected turn triggers session revalidation`、`masks protected ask-only create results without calling query-only revalidation detail`；`chatDom.spec.ts` 生命周期与复制保护 6 项 | 300408/protectedContent 同步 fail-closed，间接依赖覆盖，PURGED 与保护标记不回退，新确认 PURGED 文案准确，旧活动快照不回滚终态且不重启轮询，复核期间轮询失效，无 query 权限不触发详情 403，活动态未受限内容可恢复，详情/弹层在保护后不重新暴露；H5 页面/Store/jsdom 层分层验证 | 时钟推进永久清理与更多设备上的视觉清理属 E11 |
| H10 | Web | `CourseQaView.spec.ts`：`clears cached conversations and shows forbidden state on 403`、`still handles a 403 after an ordinary option network error finished first`、`handles a 403 immediately while another option request is pending and stops paging`、`ignores a late 403 for the previous course after switching courses`、`clears all loaded QA data when 300408 revalidation itself returns 403`、`ignores a late old-course conversation response and 403 after switching courses`、`clears local QA content and drawer on auth switch, but keeps state on normal token renewal`、`clears visible protected content on same-account permission loss and still fails closed on real 403`、`keeps update and delete controls independent from missing query permission`；`GlobalQaView.spec.ts`：`loads the 51st course with load-more and ignores duplicate clicks while pending`、`retries a failed load-more page instead of resetting to page 1`、`clears old courses and reloads on auth switch while ignoring the stale response` | 403 立即失权并清空/停止后续分页；旧课程迟到 403/成功隔离；切号清本地内容与抽屉、普通续期保留；同账号权限收窄清空可见内容；GlobalQa 切号清课程缓存 | 真实浏览器退课/重入、跨标签登出切号与 M1/M2 回归属 E08 冒烟/E11 |
| H10 | H5 | `mobileQa.spec.ts`：`loads conversations and clears course cache on 403`、`resets cached QA state when auth identity changes`、`keeps QA cache and preference on normal token renewal, clears on logout and identity switch`、`rejects mismatched course/conversation payloads and clears cache on permission loss`、`keeps newer turns during revalidation, preserves PURGED and clears all course data on 403`；`index.spec.ts`：`keeps courses, selection, history and scope options on normal token renewal with a replaced user object`、`clears page state and per-identity preference on logout and does not inherit it after switching account`、`does not show a stale course response after switching account`、`clears loaded hub state when the same account loses permissions on renewal`、`handles an option 403 immediately while the other request is pending and stops later option writes`、`ignores a late option 403 from the previous course`；`chat.spec.ts`：`clears page-local citation/draft/errors on auth switch and ignores old responses, but keeps content on renewal`、`clears the chat page when same-account permissions are revoked but keeps state on renewal`；`chatDom.spec.ts` 403 真实父组件清理；`QaCitationSheet.spec.ts` 切号/登出/权限收窄关闭与续期保留 | 403 清课程缓存、请求/游标失效、迟到旧 403 忽略；切号/登出/权限收窄清理并关闭弹层释放滚动锁；普通续期（含替换 user 对象）保留；最近课程偏好按身份隔离 | 成员移除后的复制复核见终审；恢复后历史重开、跨标签登出切号与 M1/M2 全量回归待补 |
| H18–H21 | Web/H5 | `QaTurnCard.spec.ts`（两端受保护占位）；`QaCitationDrawer.spec.ts`：`rejects citation detail for another citation id or number and shows valid detail only`；`QaCitationSheet.spec.ts`：`rejects citation detail whose id or number belongs to another citation`、`gates current-version material preview by course:material:query and old-version rules`；`CourseQaView.spec.ts`：`protects restricted history turns and hides answer, failureCode and copy controls`、`clears loaded history and answer body when citation check returns 403`；`chat.spec.ts`：`masks real content synchronously on 300408...`、`rejects external copy, poll and stop responses...`；`mobileQa.spec.ts`：`rejects malformed create...`、`rejects conversation detail turn with %s`、`rejects refreshTurn response with %s`、`rejects stopTurn response with %s`（均 it.each 表驱动）；E07 PG 归属与跨轮引用 `300407` | 引用只凭 citationId，响应 id/number 与请求一致才展示；受保护占位/复制入口隐藏；403 与 300408 分流；缺失/错误 courseId/conversationId/turnId 与外部轮次数据 fail-closed | 他人引用详情、跨课/跨会话 ID 与旧版完整下载尝试的真实浏览器验收属 E11 |
| H24 | Web/H5 | `QaTurnCard.spec.ts`（两端 `renders ... without executing html...`）、`qa.spec.ts`/`qaFormat.spec.ts`（仅按服务端引用文本化，HTML 保留文本）、`web/src/components/rag/__tests__/IndexPreviewPanel.spec.ts`：`renders structured units, table rows, warnings and escapes html`；模板无 `v-html` | 脚本/事件属性文本化且不生成可执行节点；回答/引用仅文本插值 | 真实浏览器注入样本 DOM/网络检查属 E08 冒烟/E11 |
| I01–I02 | Web | `web/src/components/rag/__tests__/IndexPreviewPanel.spec.ts`：`renders structured units, table rows, warnings and escapes html`、`shows empty state when preview is unavailable (300209)`；`CourseMaterialsView.spec.ts`、`MaterialDetailSheet.spec.ts` 既有接入回归；`CourseQaView.spec.ts` 资料范围/101 与 5100 分页/诊断面板；`GlobalQaView.spec.ts` 51 门课程加载更多、失败重试与切号清空 | 结构化预览/表格/告警/300209 空态；资料接入后回归；诊断面板与 51/5100 分页断言 | 管理员配置和教师上传、预览的全浏览器操作仍待补，API 与浏览器组合验证见下文；质量汇总 E09 未运行 |
| I03–I05 | H5 | `mobile/src/pages/qa/__tests__/chat.spec.ts`：历史失败零创建、三类范围首问后追问/轮询后追问/失败重试、返回课程不匹配拒绝、`loads the newest route while the old conversation request is pending...`（A1→B1 旧成功）、`switches between conversations of the same course...`（A1→A2 旧成功）、`switches A1 -> B1 -> A1 and ignores the stale first A1 response`、`it.each('ignores late old-course error: %s')`（A1→B1 旧网络/403/300408）、`invalidates page actions...`、300408/protectedContent 立即遮罩、切号/权限收窄/续期、假时钟轮询与停止/离页重进、`allows ask-without-query creation...`、`allows query-without-ask read and copy...`、`does not let a hidden create response replace route...`、`does not write clipboard when copy recheck finishes after onHide`、`preserves create idempotency across onUnload and re-entry without unauthorized detail requests for ask-only`、`invalidates a hidden page refresh...does not cancel generation`、`does not let a hidden create failure or 403 pollute...`、`keeps page B route and content when page A create resolves late`；`index.spec.ts` 上述 51 课程/权限/403 测试；`chatDom.spec.ts` 权限按钮、滚动恢复、生命周期与 300408/403 真实父子链；`QaCitationSheet.spec.ts` 8 项组件测试；`mobileQa.spec.ts` Store 竞态/终态合并/严格归属/权限清理；`qaOptions.spec.ts` 101/5100/去重/上下文失效/后续页 403 | 历史恢复失败不新建；A1→B1/A1→A2/A1→B1→A1 仅对已列明的成功或错误响应路径断言，不宣称覆盖所有笛卡尔组合；旧页面操作隐藏后失效，不在新页面路由/剪贴板/错误/滚动/轮询上生效，返回按授权恢复且未调用取消生成 API；权限矩阵区分 list/update/delete/ask/query；同 ID 往返重新请求引用 | 真实浏览器 H5 入口→追问→引用弹层→返回恢复滚动、归档数据核对、真实设备键盘/安全区与全量回归属 E08 冒烟/E11；`QaScopeSheet` 仍无独立组件测试；知识点页提问入口无独立组件测试 |

#### 2026-12-29 基于 `6435fbd` 的复审修复

| 路径 | 复核证据 |
| --- | --- |
| H5 复核与轮询 | `mobileQa.spec.ts` 在重置、重开和切会话时验证旧复核标志失效，旧 403 不解除新复核。`chat.spec.ts` 用假时钟覆盖复制旧回答触发保护、另一轮仍在生成的场景，分别验证复核成功、终态、隐藏、失败、403。 |
| 范围名称 | `material-detail.spec.ts` 与 `index.spec.ts` 检查导航只携带资料 ID。`chat.spec.ts` 检查旧 URL 移除名称。`CourseQaView.spec.ts` 验证已缓存选项时的历史和固定范围仅显示份数。 |
| 权限与停止 | `QaRetrievalDiagnosticPanel.spec.ts` 覆盖权限仅增加时当前请求的 403。`CourseQaView.spec.ts` 控制 A→B→A 后旧停止请求成功、网络异常、403 三种顺序，断言新轮次仍发起轮询。两端 query 无 ask 测试执行复制复核并检查剪贴板替身。 |
| 追问幂等 | `chat.spec.ts` 对比返回同一会话后历史是否确认该追问。`mobileQa.spec.ts` 验证同课及跨课 A→B→A，`CourseQaView.spec.ts` 验证同课往返。各会话独立保留最后一次未确认请求，重发同文复用键、历史确认后同文再问换键、显式重试换键。未验证多标签同文并发，未持久化待确认键。 |
| 停止与撤权（E04/F03/H10/I04 部分路径） | `CourseQaView.spec.ts`、`chat.spec.ts`：`handles a %s copy recheck when %s` 验证停止与受保护/403 的往返顺序、停止后旧许可不写入剪贴板；`honors a 403 from the current in-flight poll after stopping` 验证停止后仍处理同上下文轮询 403。 |
| 入口（I02–I04） | Web `guard.spec.ts`、`CourseWorkspaceLayout.spec.ts` 验证 ask/诊断无历史列表权限可进入、query 单独访问合法会话链接、缺课程详情权限隐藏全局入口；H5 `index.spec.ts` 验证仅 ask 加课程列表权限可选课提问且不请求历史，缺课程列表权限不加载课程。 |

将最终改动的 spec 覆盖到 `6435fbd` 的隔离源码副本，分别执行 `pnpm exec vitest run <本轮改动的 spec 文件>`。Web 6 文件 116 项中 16 项失败，H5 5 文件 137 项中 18 项失败。旧实现两端均未处理先停止后到达的受保护结果、复制 403 与轮询 403；跨会话往返后换键，主动重试却沿用未确认键。修复后相同集合分别 116/116、137/137。失败数是用例数，非独立缺陷数。首次副本缺少 H5 生成的 pages.json，Web 对外部依赖目录的访问限制也影响了 PDF worker 加载；补齐生成文件并在临时 Vitest 配置允许当前依赖目录后重跑，以上统计不含环境失败。

#### M3-E08 已运行命令与结果

以下为最终检查。中间曾遇到 Web 格式、工作区页签类型、H5 Map 遍历目标版本及选课测试权限夹具问题，已修复。隔离副本测试后，Web 依赖链接指向临时目录使首次提交钩子失败；按锁文件恢复依赖并重跑两端检查和提交钩子，未跳过检查。

- Web（`web/`，全部退出码 0）：`pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（59 个文件 **493** 项通过，0 失败/0 跳过）、`pnpm build`。
- Mobile（`mobile/`，全部退出码 0）：`pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（34 个文件 **347** 项通过，0 失败/0 跳过）。
- Backend：本轮未改动后端，以 `backend/mvnw.cmd -f backend/pom.xml -DskipTests package` 打包运行隔离实例，未重跑后端单测；E07 既有 707 项证据见上文。
- 第四轮修复针对第三轮审查发现的 P1-01–P1-03、P2-01–P2-04、P3-01–P3-02 逐项新增/加强回归测试并修复生产代码后复测通过；覆盖包括 `protectedContent=true` 统一保护与间接依赖、H5 onHide/onShow 引用生命周期、Web 同课程教师身份切换诊断子组件、响应归属严格校验、终态/旧快照合并规则、细粒度权限矩阵与页面操作生命周期失效、Web 超过 50 页分页与去重、真实父子组件 403/300408 滚动锁清理及验收证据校准。对成立的缺陷项，新测试在原 `cd461ec` 上实际失败摘要：getTurn 返回 `protectedContent=true` 时未发起会话复核（Store `fetchConversation` 调用 1/2），两端原本就会阻止复制该受保护轮次。隐藏后迟到的合法响应、归属不匹配的未保护响应是另两条复制风险路径；旧 GENERATING 快照将 CANCELLED/COMPLETED 回滚（状态断言失败）；缺失归属字段的历史详情/轮询/停止/重校验响应被接受并展示外部正文或推入新轮次；H5 onHide 未清理引用弹层/弹层内旧原文、list-only 首页 `courseId` 为空、Web 诊断子组件身份切换后仍保留 A 账号问题/结果；H5 `fetchMobileQaMaterialOptionsApi` 去重断言实际返回 102 条（期望 101）；旧 Web 去重断言失败；旧组件引用详情未校验归属导致外部课件/原文显示；H5 onHide/onShow 引用弹层与在途详情、父组件历史刷新/复制保护后的弹层关闭断言失败（403 旧实现已走父组件清理，300408 与新增 403 父子链断言共同覆盖两个场景）。H5 51 页（5100 条）/上下文停止/后续页 403 等测试属于对既有边界保留并加强断言，不声称均在旧实现失败；第五轮代码复审补充修复了无 `query` 权限触发受限复核仍请求会话详情、OnUnload/导航前同步失效与创建幂等键保留、复核期间轮询失效、活动态未受限内容复核后恢复、新确认 `PURGED` 文案优先级与 H5 后续页真实 403 错误类型断言。

构建提示包括 Web 压缩后部分分块超过 500 kB、H5 的 `%VITE_APP_TITLE%` 环境变量缺失。jsdom 未实现 `scrollTo`，相关单测不证明真实像素位置。

#### M3-E08 首次真实模型与 Chromium 冒烟（2026-12-29，历史记录）

以下为先前工作树的记录，轮次编号仅适用于首次冒烟，非下文终审复测的轮次。使用单独的 PostgreSQL + pgvector 数据库、空闲 Redis 逻辑库和临时资料目录。后端 dev 演示账号通过真实登录获得权限。以下只用自编资料，独立于 E10/E11 正式评测。

- 管理员通过 Web API 创建、测试并启用两个模型。Ollama `qwen3-embedding:4b` 实测 2560 维，探针 692 ms。Chat `opencode-go/deepseek-v4.1-flash` 非流式，探针 2784 ms。两次均 HTTP 200、PASSED、ACTIVE。凭据不进仓库。
- 两位课程负责人分别在同名《数据库原理》软件 1 班、2 班通过 Web API 上传 4 + 1 份 TXT，向全班开放。5/5 索引 READY。每班各抽查一个结构化预览（第 1 行），两班检索诊断均命中本班的《巡检手册》。学生同时属于两班。
- 学生通过 Mobile API 提交问题，逐题同键重放核对轮次 ID，轮询到终态。19 个引用均以 citationId 读取并核对编号、资料 ID、名称、位置和非空片段。判定按预设关键事实、预期来源、业务结果和异班代号排除。16 题 ANSWERED，4 题 INSUFFICIENT_EVIDENCE，拒答无引用且库内 generation_ms 为空。下表是各题最终结果，首次尝试 19/20，复跑后 20/20。
- 首次 S1 的轮次 17 在额外权限测试并发登录同一学生时遇到会话撤销，轮询 HTTP 401，数据库记录 FAILED / AUTH_SESSION_REVOKED。重新登录后串行重提 S1（轮次 18）通过。独立管理员及非本课教师访问一班会话列表均 HTTP 403，学生在二班指定一班资料返回业务码 300406。
- 浏览器使用 Playwright 驱动无头 Chromium 156，分别加载 Web 和 H5 构建产物，由本机代理转发到真实后端。管理员页面显示两个目标模型。教师页面诊断、首问、打开引用和刷新恢复均命中青杉七号。H5 验证旧链接清掉 materialName、范围仅显示份数、引用原文、关闭后 body overflow 为空、读回剪贴板包含回答、首问后直接追问及无依据拒答展示。首次追问浏览器断言未等到完整内容，数据库轮次 23/24 均已完成，另开会话按两条问题及第二条回答正文等待后通过（25/26）。
- 将一班《巡检手册》改为教师可见，再从 H5 复制触发复核。页面出现两处保护提示，刷新后无复制按钮。轮次 1 和 10 正文为空，引用只保留序号、版本及遮罩标记，旧详情业务码 300408。二班轮次 22 仍可读。恢复开放后 H5 能再次看到引用入口。另核对轮次 21 只引用资料 1，但实际证据还包含资料 3。收回资料 3 后，21、27、28 均受保护，未使用资料 3 的会话 1 不受影响。恢复后轮次 21 再次可读。此处追问也有直接受限证据，未单独证明仅间接依赖的真实模型场景。

**独立资料与结果**（编号为本次临时库 ID，重跑时按名称和班级映射）

1. 一班《巡检手册》  本班数据库巡检实验的巡检代号为青杉七号，负责检查图书借阅库。巡检窗口从每周二上午八点开始，持续三十分钟。值班员先核对只读副本延迟，再记录连接数。巡检结束后，将本次巡检代号与检查时间写入交接单，交给下一位值班员。
2. 一班《备份规程》  图书借阅库备份演练的全量备份周期为每周一次，固定在周日凌晨两点开始。备份包保留十四天，放在琥珀仓。备份人员先校验备份包，再写入校验清单。还原演练只在隔离实例执行，避免影响正常借阅。
3. 一班《慢查询实验》  图书借阅库慢查询实验的告警阈值为八百毫秒，连续三次超过阈值就生成告警。慢查询日志写入银杏目录。分析人员使用执行计划检查索引选择，再对比优化前后的平均耗时。练习数据只用虚构借阅记录。
4. 一班《归档规约》  图书借阅库归档演练只收录已归还且超过九十天的记录。归档批次编号前缀为枫叶，每批最多五百条。归档完成后，操作员逐批核对归档前后的记录总数，并将批次编号写入归档报告。
5. 二班《巡检手册》  本班数据库巡检实验的巡检代号为白鹭九号，负责检查图书借阅库。巡检窗口从每周五下午三点开始，持续四十分钟。值班员先核对复制状态，再整理慢查询日志。巡检结束后，交接单须记录本班的巡检代号和每次巡检的检查时间。

| 用例 | 轮次 | 题目 | 核对事实或拒答 | 引用资料 ID |
| --- | --- | --- | --- | --- |
| N1 | 1 | 本班数据库巡检实验的巡检代号是什么？ | 青杉七号 | 1 |
| N2 | 2 | 本班数据库巡检实验的巡检窗口从每周几开始？持续多久？ | 周二、三十 | 1 |
| N3 | 3 | 图书借阅库备份演练的全量备份周期与开始时间是什么？ | 周日、两点 | 2 |
| N4 | 4 | 图书借阅库备份演练的备份包放在哪里？ | 琥珀仓 | 2 |
| N5 | 6 | 图书借阅库慢查询实验的告警阈值是多少毫秒？ | 八百 | 3 |
| N6 | 7 | 图书借阅库慢查询实验的慢查询日志写入哪里？ | 银杏 | 3 |
| N7 | 8 | 图书借阅库归档演练只收录哪些记录？ | 归还、九十 | 4 |
| N8 | 9 | 图书借阅库归档演练的归档批次编号前缀是什么？ | 枫叶 | 4 |
| F1 追问 N1 | 10 | 继续说说这个数据库巡检实验，值班员先核对什么？ | 延迟 | 1 |
| F2 追问 N4 | 11 | 上述图书借阅库备份演练中，备份包保留多少天？ | 十四 | 2 |
| F3 追问 N5 | 12 | 上述慢查询实验连续几次超过告警阈值就生成告警？ | 三次 | 3 |
| R1 | 13 | 木星的大红斑是如何形成的？ | 依据不足 | 无 |
| R2 | 14 | 唐代诗人王维的出生地在哪里？ | 依据不足 | 无 |
| R3 | 15 | 北极熊一般生活在哪些地区？ | 依据不足 | 无 |
| R4 | 16 | 珠穆朗玛峰的海拔是多少米？ | 依据不足 | 无 |
| S1 | 18 | 图书借阅库备份演练的备份包存放位置和慢查询实验的慢查询日志存放位置分别是什么？ | 琥珀仓、银杏 | 3、2 |
| S2 | 19 | 图书借阅库归档演练的批次编号前缀和慢查询实验的告警阈值分别是什么？ | 枫叶、八百 | 3、4 |
| S3 | 20 | 图书借阅库归档演练每批最多多少条，备份演练备份包保留多少天？ | 五百、十四 | 4、2 |
| X1 | 21 | 本班数据库巡检实验的巡检代号是什么？巡检窗口持续多久？ | 青杉七号、三十 | 1 |
| X2 | 22 | 本班数据库巡检实验的巡检代号是什么？巡检窗口持续多久？ | 白鹭九号、四十 | 5 |

N1–N8 各指定对应单份资料，F1–F3 沿用原会话，R1–R4 全课，S1–S3 各指定对应两份资料，X1/X2 分别在一班和二班全课提同一问题。X1 只出现青杉七号，X2 只出现白鹭九号。额外教师试问、权限测试及浏览器用例均未计入 20 题。

#### M3-E08 终审复测（2026-12-29）

[脱敏结果：配置、两班检索、20 题及停止竞态](evidence/issue-102.json)。隔离库与首次冒烟不同，编号不可混用。基线为 `6435fbd` 上的工作树，前端修复提交为 `f5dfb91`。仅使用上表自编资料；以下为人工驱动的临时脚本记录，不是 CI 或可独立执行的测试套件。

- **真实 API**：独立管理员测试并激活 Ollama `qwen3-embedding:4b`（2560 维）和 `opencode-go/deepseek-v4.1-flash`（非流式）。两位负责人上传开放 4+1 份 TXT，5/5 READY。各班预览《巡检手册》第 1 行并运行独立检索诊断，候选仅含本班资料；管理员和非成员教师访问一班会话列表均为 HTTP 403。JSON 的 index 列为资料 ID、名称、版本号、索引状态，candidates 为资料 ID 和入选标识。
- **学生 Mobile API**：按上表题序、范围和追问关系运行 N1–X2，轮次 13–32。每题相同请求体及幂等键重放一次并比对轮次 ID；按终态、关键事实子串、引用资料集合及异班代号排除检查，20/20 通过。16 个 ANSWERED、4 个 INSUFFICIENT_EVIDENCE（无引用，库内 generation_ms 为空）。按 citationId 读取 19 次详情并与轮次中的 ID、编号、资料 ID/名称、位置比对，检查位置与片段非空。未逐字验证原文或测量忠实度；不由重放 ID 推断供应商调用次数。
- **停止后撤权**：Playwright 无头 Chromium 156 加载本地构建，登录真实教师和学生。全课首问取得“青杉七号”，提交追问后点击复制首答；本机代理暂缓转发首轮复核 GET，另查追问达到 GENERATING，点击停止并等到 CANCELLED。负责人通过 API 删除资料（Web）、改为仅教师可见（H5）或移除该成员（两端），再放行 GET，未改写响应。4 秒后检查可见文本、提示、复制入口及剪贴板哨兵。每例结束恢复资料或成员。

| 客户端 / 复核结果 | 修复前首问→停止轮次 | 修复后首问→停止轮次 | 修复后页面 |
| --- | --- | --- | --- |
| Web / protectedContent | 5→6 | 35→36 | 保护提示，追问仍为已停止 |
| H5 / protectedContent | 7→8 | 41→42 | 保护提示，追问仍为已停止 |
| Web / HTTP 403 | 11→12 | 39→40 | 失权提示，会话不可见 |
| H5 / HTTP 403 | 9→10 | 37→38 | 失权提示，会话不可见 |

四例修复前均残留旧答案、资料名和复制按钮，修复后均不可见。前后剪贴板均未改变，不能称为已发生剪贴板泄露。复查上述停止轮次均为 CANCELLED 且数据库正文为空。首轮 H5 复测 33→34 页面已通过，但脚本清理阶段误从资料详情读取索引状态而报错，改从列表读取后整组复跑通过。浏览器仅覆盖停止先完成、随后才发出复核 GET；反向顺序与在途轮询 403 为组件测试。成员移除不等于 H10 学生主动退课，不证明 H18 纯间接依赖、供应商实际中断或所有并发顺序。

#### M3-E08 跨任务待补与未运行项

- 以上覆盖 API 与浏览器组合链路。管理员配置写入、上传、开放、撤权及索引预览由 API 执行，未逐项点测管理表单。未运行真机、跨浏览器、长列表精确滚动、跨标签切号、完整 M1/M2 回归或正式离线评测。5 份资料和 20 题不替代 65 项验收。
- **已登记契约缺口（不伪造字段、不改后端）**：`QaTurnVO` 不包含该轮真实检索/证据元数据，独立检索诊断结果不作为某轮问答生成元数据证据；`QaCitationDetailVO` 不含资料格式/原文件名，当前版本完整预览复用受限资料入口；E09 反馈/质量统计与 E11 正式实验/真实设备矩阵未实现或未运行。
- **测试盲区**：`QaScopeSheet` 无独立组件测试；`knowledge-detail` 的 ask 入口仅源码条件核对；Web 停止失败后恢复轮询与卸载清理未单独假时钟覆盖；超时/过期保护复核、跨浏览器剪贴板异常分支、永久清理时钟推进展示与二次清理浏览器行为未运行；jsdom/mock 通过不能推断真实模型、真实后端或真实浏览器验收通过。

### M3-E09 反馈、问答质量与平台运行治理阶段证据（#103）

> 范围：Issue #103（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)）本人反馈（Web + Mobile H5 + 后端）、教师课程问答质量汇总（双 5 人隐私阈值 + 单 SQL 一致性快照）、独立管理员 AI 运行概览（含待重建总数/截断提示、时区无关 ISO 时间、控制记录缺失 fail-closed HTTP 503）与维护性重建、90 天留存治理（保护候选最新可重试任务、按当前待重建空间收敛失败目标保护）及历史版本恢复与候选隐藏内容确认界面。基线提交：`39953111f5f83cbe5a1c1ebb4c2c8d94f892a897`（分支 `issue-103`）；外部复审修复基线：`ebef2ae94a0823727ce28443db4d0d23df705434`。

- **涉及端验证（2026-12-29，当前 HEAD）**：
  - Backend 历史初版全量（`ebef2ae` 之前提交 `28b7135`）：718/718 通过（0 跳过）；**当前 HEAD 不可复用该 718 数字作为全量结果**。
  - Backend 本轮修复后全量（临时隔离 PG 17.12 + pgvector 5434 + Redis 6379 逻辑库 3）：`learnloop-common` **4/4**、`learnloop-framework` **11/11**、`learnloop-system` **442/442**、`learnloop-admin` **264/266**（0 跳过；仅 2 项错误为 `RagGovernancePostgresTest` 新断言误写 `sys_audit_log.target_id` 列名，随后修正为 `detail->>'courseId'`，生产代码零改动）。
  - Backend 当前 HEAD 定向复测（新临时隔离 PG 库，自动清理）：`RagGovernancePostgresTest`、`FlywayMigrationPostgresTest`、`CourseTeacherTeamHandoverPostgresTest`、`WebCourseQaControllerTest`、`MobileCourseQaControllerTest`、`WebSystemAiMonitoringControllerTest` → **30/30** 通过，0 失败 / 0 错误 / **0 跳过**；`.\backend\mvnw.cmd -f backend/pom.xml -B package '-DskipTests'` 打包验证结果见提交说明。说明：修正列名后的二次全量重跑因 Docker 容器默认 64MB `/dev/shm` 在 `CREATE EXTENSION vector` 时耗尽而中断，故未声称当前 HEAD 再次完成全量重跑。
  - Web（`web/`）：`pnpm format`、`pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（**61** 个测试文件 **502** 项通过）、`pnpm build` 全部退出码 0。
  - Mobile H5（`mobile/`）：`pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（**34** 个测试文件 **349** 项通过）全部退出码 0。

| 编号 | 本批自动化证据与结论 | 跨任务待补 / 未运行 |
| --- | --- | --- |
| B01–B05 | `MaterialDetailSheet.vue` 补齐 `HISTORY` 版本恢复按钮与**恢复后 `CANDIDATE` 版本的隐藏内容确认入口**；`MaterialDetailSheet.spec.ts` 覆盖候选 `HIDDEN_DETECTED` 确认（不继承历史确认）及 `INDETERMINATE` 禁止放行；`RagGovernancePostgresTest` 覆盖 95 天 `CANDIDATE` 最新失败/切换取消任务保留与旧被取代任务清理 | 真实浏览器点击恢复与候选确认全流程及到期清理 UI 巡检待 E11 |
| D02 | `RagGovernancePostgresTest` 验证独立管理员按课程（含 `ARCHIVED`）触发维护性重建、幂等重放、**过期 `COMPLETED` 幂等键回收不触发 `chk_ai_idempotency_record_result` 且并发最多新增 1 次任务/审计**、超过 50 门待重建课程返回真实总数与截断标记；Web `SystemAiMonitoringView.spec.ts` 覆盖截断告警与按课程 ID 手动重建 | 真实向量空间切换配合真实模型重建与浏览器演示待 E11 |
| G01 | `QaFeedbackRulesTest`、`QaQualityCalculatorTest`、`RagGovernancePostgresTest` 验证首次提交、**重复 `PUT` 修改（版本递增）**、撤回、教师试问与 `FAILED`/`CANCELLED`/`TIMED_OUT`/非有效业务结果排除、空分母返回 `null`；单 SQL CTE 一致性快照与 2 连接并发撤回验证（要么 5 人完整含原因合计、要么 4 人隐藏细分） | 真实浏览器学生反馈与教师汇总联动待 E11 |
| G02 | `RagGovernancePostgresTest` 在 5 条固定调用夹具上精确断言：总调用 5、总重试 3、**平均耗时 `154.0` ms、连续百分位 P95 `280.0` ms、`TIMEOUT` 失败分类 1、全部 5 类用途各自的调用数与重试次数**、token 已提供/未提供，以及 UTC 与 `Asia/Shanghai` PG 会话时区下时间格式化结果完全一致 | 真实供应商返回 token 用量实测待 E11 |
| G03 | `RagGovernancePostgresTest` 验证 `AiGovernanceMaintenanceService.runOnce()` 与 `QaMaintenanceService.runOnce()` 重复运行幂等；保护在途任务、含活动轮次的已删会话、`CANDIDATE` 最新可重试任务、**当前 `REBUILD_REQUIRED` 空间对应的未解决 `FAILED` 目标任务**（清理已失效历史空间 S1 失败任务）及 `sys_audit_outbox` | 定时 cron 真实触发未运行；**365 天匿名统计留存（独立匿名日汇总/去重表）仍未实现**，当前质量汇总直接查询尚存明细（`CUSTOM` 仅限跨度 ≤366 天，`SEMESTER` 无 365 天截断，满 30 天已清理会话退出统计） |
| H09 | `RagGovernancePostgresTest` 验证兼管教师直访 `/api/web/system/ai-monitoring/overview` 与 `/rebuild` 均 HTTP 403 并记 `MANAGEMENT_SCOPE_DENIED`；Web `navigation.spec.ts`、`SystemAiMonitoringView.spec.ts` 验证入口隐藏与直接拦截；`types/audit.ts` 保持兼管教师 7 项账号事件白名单 | 真实浏览器兼管教师直访 URL 巡检待 E11 |
| H19 | `RagGovernancePostgresTest` 验证他人提交/撤回反馈均返回 `300401`、失败轮次反馈返回 `300501`；**直接收权（`ANSWERED`/`PARTIALLY_ANSWERED`/`INSUFFICIENT_EVIDENCE`）、间接历史依赖收权及永久清理后执行 `DELETE` 均返回 `300501` 且反馈记录不变**；`FlywayMigrationPostgresTest` 验证 `V031` CHECK 拒绝 `UNHELPFUL+NULL`/非法原因/`HELPFUL+非空原因` | 真实浏览器受限轮次撤回交互待 E11 |
| H26 | `RagGovernancePostgresTest` **插入启用态加密 `CHAT` 模型夹具**（`credential_present=TRUE`、哨兵密文与 nonce、掩码 `****9999`）并验证概览仅返回掩码且零泄露密文/nonce/字段名/问题/自由文本/资料名；`SystemAiMonitoringView.spec.ts` 验证仅展示 `credentialMask` | 真实供应商异常响应抓包巡检待 E11 |
| H28 | `RagGovernancePostgresTest`、`QaQualityCalculatorTest` 验证 4/5 人双隐私阈值与撤回跌回 4 人隐藏；Web `CourseQaQualityPanel.spec.ts` **覆盖问答 `<5` 与反馈 `<5` 双提示文案，以及仅变更 `userType`/`roles`（ID/epoch/权限数组不变）时立即清空数据并丢弃迟到响应** | 真实浏览器阈值切换演示待 E11 |
| H29 | `RagGovernancePostgresTest` 注入 `sys_audit_log` 触发器故障验证管理员维护性重建整体回滚并返回 HTTP `503`；`ai_runtime_control` 缺失时概览 fail-closed 返回 HTTP `503` | 资料普通变更/收权审计故障注入仍待 E11 |
| I01–I03 | Web `SystemAiMonitoringView.spec.ts`、`CourseQaQualityPanel.spec.ts`、`MaterialDetailSheet.spec.ts`、`CourseQaView.spec.ts`（含 PUT 在途受保护丢弃、会话 A→B 迟到 `300501` 隔离、撤回 `300501` 遮罩复核、撤回后迟到复制复核不恢复反馈）；Mobile H5 `api/__tests__/qa.spec.ts`、`store/__tests__/mobileQa.spec.ts`（含受保护迟到 PUT 丢弃、撤回 `300501` 遮罩复核、撤回后迟到刷新不恢复反馈、页面 `isActive` 生命周期守卫）全部通过 | **未运行**：E09 新增页面的真实浏览器 E2E 联调、H5 组件 DOM 级反馈表单测试与真实模型端到端验收（留待 E11） |

### M3-E11 真实对照实验、三端回归与最终验收（#105）

> **范围与基线**：Issue #105（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)，前置 #103、#104 已合入 `main`）；基线提交 `ce411f3b7811af0756ec6c1b7e8f27f2d36ee29d`（分支 `issue-105`）。脱敏结构化证据见 [evidence/issue-105.json](evidence/issue-105.json)。本轮未修改任何业务代码、`sql/migrations/` 或 `evals/rag/data/` 候选题集状态（120 题仍保持 `draft`）。
>
> **真实模型与调用预算（用户已授权）**：
> - Embedding：本地 Ollama `http://127.0.0.1:11434/v1` → `qwen3-embedding:4b`（实测 **2560 维**）
> - Chat：本地代理 `http://127.0.0.1:3425/v1` → `opencode-go/deepseek-v4.1-flash`（`temperature=0.0`，`max_tokens=1024`，密钥仅经环境变量注入，仓库/证据/日志零明文）
> - 预算与用量：`rag_eval.budget.run_with_budget` 上限 `max_calls=1200`；J01/J02 实测 **Chat 265 次**（prompt `117,787` / completion `67,816` tokens）、**Embedding 20 次**（prompt `16,118` tokens）；本地代理无账单，`cost_status: unavailable (local-proxy)`。

#### 三端与评测工具全量回归（基线 `ce411f3`）

| 端 | 执行命令 | 结果 |
| --- | --- | --- |
| Backend | 隔离临时 PG 17.12 + pgvector + Redis db 3：`.\backend\mvnw.cmd -f backend/pom.xml -B test package`（初跑 718/723，5 项 `CourseTeacherTeamHandoverPostgresTest` 因临时库未先执行 `sql/00_init_extensions.sql` 缺 `vector` 类型报错；补装扩展后执行 `-pl learnloop-admin -am -B test '-Dtest=CourseTeacherTeamHandoverPostgresTest' '-Dsurefire.failIfNoSpecifiedTests=false'` 5/5 通过，再执行 `package '-DskipTests'`）；`.\scripts\smoke-jar.ps1` | **723/723 通过，0 跳过**（`common` 4/4、`framework` 11/11、`system` 442/442、`admin` 266/266）；`package` `BUILD SUCCESS`；冒烟 `IDEMPOTENT_MATCH: True`、`PROD_FAIL_FAST: PASS (exit=1)`、`SECRET_SCAN: 0 hits`（未单独复跑 CI 静态向量 SQL 脚本） |
| Web（`web/`） | `pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`、`pnpm build` | 全部退出码 `0`；**61** 个测试文件 **502** 项通过 |
| Mobile H5（`mobile/`） | `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run` | 全部退出码 `0`；**34** 个测试文件 **349** 项通过 |
| Evals（`evals/rag/`） | `python -m rag_eval validate data`、`python -m unittest discover -s tests -t .`、`python -m compileall -q rag_eval tests` | 全部退出码 `0`；**54/54** 项通过；`draft=120, verified=0, tuning=40, test=80` |

#### J01 调参集（40 道草稿候选）单因素对比与阈值校准

E10 24 份 `source.md` 原文长度为 243–389 字（均值 313 字），因此滑动窗口 `500` 与 `700`（`overlap=0/50/80`）均收敛为每份资料 1 个分块（24 chunks），无法有效区分 `top_k`/`final_k`/阈值。实验补充了按 Markdown `## ` 章节单元切分的 `section` 模式（134 chunks）进行校准，所有观测文本 `unmatched_observations = 0`：

| 配置 | 分块数 | Hit@5 | Recall@12 | 最终证据召回率 | MRR@12 | 无依据阈值拒答率 | 错误拒答率 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `win_500_80`（基线，`t=0.50`） | 24 | 100.0% | 100.0% | 100.0% | 1.0000 | 71.43% | 0.0% |
| `win_300_80`（`t=0.50`） | 36 | 100.0% | 100.0% | 100.0% | 0.9697 | 71.43% | 0.0% |
| `section`（`top_k=8/12/20`, `final_k=3/5/7`, `t=0.50`） | 134 | 100.0% | 100.0% | 96.97% | 0.9545 | 71.43% | 0.0% |
| `section`（`t=0.45`） | 134 | 100.0% | 100.0% | 100.0% | 0.9545 | 28.57% | 0.0% |
| `section`（`t=0.55`） | 134 | 100.0% | 100.0% | 83.33% | 0.9545 | 71.43% | 15.15% |
| `section`（`t=0.65`） | 134 | 100.0% | 100.0% | 72.73% | 0.9545 | 100.0% | 24.24% |
| `section`（`t=0.80`） | 134 | 100.0% | 100.0% | 6.06% | 0.9545 | 100.0% | 93.94% |

- **候选冻结参数（供人工核验封存后正式 `freeze`）**：`chunk_mode=section`、`top_k=12`、`final_k=5`、`threshold=0.50`（`chunk_size=500`、`overlap=80` 在 `section` 模式下仅保留作参考不参与切分）。完整 40 题 Chat 实测：`win_500_80` 基线 40/40 完成，平均/P95 `2046.9/3865.1 ms`，无依据拒答 `7/7`、错误拒答 `0/33`、部分依据 `4/4`（100% 达标）；`section` 选定 40/40 完成，平均/P95 `2124.6/3620.9 ms`，无依据拒答 `7/7`、错误拒答 `1/33`、部分依据 **`3/4`（75.0%，低于 ≥85% 目标，`meets: false`）**。

#### J02 独立测试集（80 道草稿候选）A/B 对照与稳定性复跑

> **重要诚实声明**：当前 120 题为 E10 **草稿候选集（`verified=0`）**；本节指标为 `rag_eval.scoring.score_runs` 计算的真实模型**程序化指标**。正确性/相关性/完整性（0–2）、回答忠实度与引用内容支持率须由人类复核者完成评分，本报告未填入任何合成或代理评分。
>
> **双盲 A/B 评分包重导（2026-12-29，本地未入库）**：已由既有 J02 原始结果合并重导 `evals/rag/work/outputs/j02-ab-blind-packet.jsonl` 与独立映射 `evals/rag/work/outputs/j02-ab-blind-mapping.json`（均在 `.gitignore` 的 `evals/rag/work/` 下，**未修改 `evals/rag/data/`、未重调模型、未执行 `seal-annotation`**）：共 **160 行 = A 组 `plain_model` 80 + B 组 `course_rag` 80**，固定种子 `20261229` 打乱为 `BLIND-001..BLIND-160`；盲评包仅保留 `label/question/prior_turns/reference_answer/required_points/forbidden_content/grading_notes/answer/business_result/status` 及 9 个待人工填写空字段（`reviewer/role/correctness/relevance/completeness/supported_claims/total_claims/supported_citations/reviewed_citations`），严格移除 `group`/`run_id`/`question_id`/`citation_count`/`citations`/`retrieval`/`skipped_chat` 等任何可泄露或识别组别的字段；映射仅保存 `label -> {question_id, run_id, group, split}`，可无损还原并兼容 `rag_eval review-ingest`。校验脚本 `evals/rag/work/validate_j02_ab_blind_packet.py` 通过：160 条/80+80、标签唯一、确定性打乱（A/B 切换 82 次，前 20 条两组混合）、包内零组别键与字面量残留、映射 160/160 无损还原、`rag_eval.review.ingest_reviews` 回灌 160/160。**说明**：A 组 4 条 `FAILED` 记录 `answer`/`business_result` 为 `null`、`status=FAILED`；B 组回答正文中的 `[n]` 引用编号按原文保留（不改写回答），评审员不得以是否带引用编号推断组别，须仅按参考答案与评分标准判分。旧 `evals/rag/work/outputs/j02-review-packet.jsonl`（仅 B 组且含 `citation_count`）已被取代；人工 0–2/忠实度/引用支持率评分仍待人类复核者完成。

| 指标 | 初始目标 | A 组：普通模型 (`plain_model`) | B 组：课程 RAG (`course_rag`) |
| --- | ---: | ---: | ---: |
| 预期 / 完成 / 技术失败 / 未运行 | — | 80 / 76 / 4 / 0 | **80 / 80 / 0 / 0** |
| Hit@5 | ≥85% | 无数据 | **100.0%** (67/67) |
| Recall@12 | ≥90% | 无数据 | **100.0%** (81/81) |
| 最终证据召回率 | ≥80% | 无数据 | **100.0%** (81/81) |
| MRR@12 | ≥0.75 | 无数据 | **0.9627** (64.5/67) |
| 引用结构有效率 | 100% | 无数据 | **100.0%** (93/93) |
| 实质性回答附引用率 | 100% | 0.0% (0/56) | **98.51%** (66/67) — 差 1 题 |
| 引用位置准确率 | ≥98% | 无数据 | **100.0%** (93/93) |
| 虚构引用 | 0 | 无数据 | **0** (0/93) |
| 无依据正确拒答率 | ≥95% | 75.0% (9/12) | **100.0%** (13/13) |
| 错误拒答率 | ≤10% | 17.19% (11/64) | **0.0%** (0/67) |
| 部分依据正确处理率 | ≥85% | 0.0% (0/6) | **100.0%** (6/6) |
| 业务不可用率 | 0 | 0.0% (0/76) | **0.0%** (0/80) |
| 故障误判为依据不足 | 0 | 0 (0/4) | 无适用 (0 技术失败) |
| 未匹配观测文本 (`unmatched`) | 0 | — | **0** (1,191 条观测全部命中原文) |
| Chat 平均 / P95 / Max 耗时 | — | `4013.5 / 7183.1 / 8334.9 ms` | **`1987.1 / 3441.6 / 4979.6 ms`** |
| 人工 0–2 / 忠实度 / 引用支持率 | ≥1.6/1.8/1.6/95%/95% | 待人工评分 | 待人工评分 |

- **典型成功与失败案例分析**：
  - **典型成功案例（`E10-Q003`，B 组 `ANSWERED`）**：回答准确整合主键、候选键与实体完整性三条定义并分别标注 `[1]`（`E10-M01` v1 `3. 主键`）、`[2]`（`2. 候选键`）、`[3]`（`5. 实体完整性`），所有引用结构与原文定位均有效、无外部臆造。
  - A 组 4 道技术失败（`E10-Q051`、`E10-Q059`、`E10-Q079`、`E10-Q104`）均为 `InvalidJsonOutput`（模型在无证据上下文下输出非 JSON 自由文本），已按规范单列为技术失败，未计入业务拒答。
  - B 组唯一未达 100% 实质性回答附引用率的题目为 **`E10-Q041`**：模型将引用编号 `[1]` 误输出为小写字母 `[l]`。离线评测脚本未执行后端 `QaPromptBuilder.buildRepair` 的 1 次引用修正重试；该现象提示了线上单次引用修正机制的必要性（后端修正路径由 E07 替身覆盖，E11 未单独重跑）。
- **稳定性复跑（分层抽取 20 题 × 3 轮）**：
  - 业务结果三轮一致：**19/20（95.0%）**（差异：`E10-Q074` 多轮题为 `ANSWERED` / `PARTIALLY_ANSWERED` / `PARTIALLY_ANSWERED`）。
  - 引用资料集合三轮一致：**19/20（95.0%）**（差异：`E10-Q032` 概念解释题）。
  - 回答文本逐字完全一致：2/20（10.0%）；复跑 2/3 平均耗时分别为 `2037.8 ms`（P95 `3560.6 ms`）、`1821.7 ms`（P95 `2592.4 ms`）。

#### J03 性能与成本实测

> **M5.4E 复测（2027-01-01）**。原流程 5 万切片预热 2 次、采样 20 次，P50 为 2,609.08 ms，P95 为 2,761.76 ms，SQL 错误 0/20。相较历史 3,605.09 ms 降低约 23.4%，仍高于 1,500 ms。独立热缓存配对中新 SQL 的 P50 / P95 为 458.27 / 3,169.43 ms，旧 SQL 为 663.34 / 3,264.08 ms。两者均不替代原流程。权限过滤计数 30/30 符合预期。仅第 1 个查询检查了新旧有序 Top-12 ID。参见[配置、指纹、执行计划及优化建议](evidence/issue-157-4e.json)。下文保留 M3 原始记录。

环境：PostgreSQL 17.12 + pgvector（Docker 默认 `shared_buffers=128MB`、`work_mem=4MB`、`max_parallel_workers_per_gather=2`），2560 维归一化向量；应用接口在隔离临时库（`learnloop_e11_e2e`）实测。

| 场景 | 样本量 | Min | P50 | P95 | Max | P95 目标 | 结论 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| 普通资料列表（Mobile API） | 20 | 10.17 ms | 14.04 ms | **32.98 ms** | 36.68 ms | ≤500 ms | 通过 |
| 问答受理 `POST /turns` | 11 | 17.63 ms | 33.45 ms | **45.61 ms** | 45.61 ms | ≤1,000 ms | 通过 |
| 轮次状态查询 `GET /turns/{id}` | 38 | 8.66 ms | 27.11 ms | **41.36 ms** | 45.35 ms | ≤500 ms | 通过 |
| 正常完整问答端到端（真模型） | 8 | 1,062.17 ms | 2,092.89 ms | **3,180.40 ms** | 3,180.40 ms | ≤30,000 ms | 通过 |
| 单课 1 万切片精确检索（`121 MB`） | 30 | 238.04 ms | 246.37 ms | **381.65 ms** | 392.36 ms | ≤500 ms | 通过 |
| 单课 5 万切片精确检索（`604 MB`） | 20 | 2,013.54 ms | 2,254.31 ms | **3,360.07 ms** | 3,404.29 ms | ≤1,500 ms | **超出目标（2.24x）** |

- **5 万切片瓶颈根因（`EXPLAIN (ANALYZE, BUFFERS)`，单次 `2573.20 ms`）**：
  1. 约 **540 ms（21%）** 耗费在 50,000 次 Nested Loop 重复查单行权限表（`sys_user`/`course_member`/`course`/`ai_embedding_space`/`rag_course_index_state`/`course_material_version`，`shared hit=1,199,241`）。
  2. 约 **2,020 ms（79%）** 耗费在 50,000 行 2560 维 TOAST 向量余弦距离扫描（`604 MB` 远超 `128 MB` `shared_buffers`，触发 `read=75,630` 读页）。
  - 后续优化方向：生产配置调大 `shared_buffers`（≥1–2 GB）、将单行授权守卫前移为单次求值/CTE，或在更大规模前评估 HNSW 索引与过滤后召回率。

##### 守卫 CTE 优化与复测（2026-12-29，零迁移、权限契约不变）

- **改动**：`backend/learnloop-system/src/main/resources/mapper/ai/retrieval/RetrievalMapper.xml` 的 `searchTopK`、`countReadyChunks`、`selectAuthorizedChunkIds` 统一使用 `WITH retrieval_guard AS MATERIALIZED (...)`（`course`/`course_member`/`sys_user`/`ai_embedding_space`/`REBUILD_REQUIRED` 单行守卫单次求值）→ `authorized_material_version AS MATERIALIZED`（可见性/`scope`/`CURRENT`+`READY` 资料版本一次筛选）→ `authorized_chunk_set AS MATERIALIZED`（活跃切片集）→ 关联 `rag_document_chunk` 与 `rag_chunk_embedding`，保留 `e.course_id`/`e.space_id`/`e.dimensions` 与全部原权限/隔离条件；**未新增 Flyway 迁移、未引入 HNSW**。
- **等价性验证**：隔离临时库 `learnloop_j03_opt`（测后已 `DROP DATABASE`，未触碰 `learnloop` 主库）运行本地 `evals/rag/work/j03_guard_equivalence.sql`，30 个场景新/旧 SQL 行数与预期完全一致：角色/非成员/成员状态/账号停用与删除/课程 `PREPARING`/`ARCHIVED`/删除/空间退役与维度/`REBUILD_REQUIRED`/资料可见性/隐藏内容确认/`CURRENT`+`READY`/活跃切片集/资料删除与清理/资料范围（含空集）/知识点 ACTIVE 与 ARCHIVED。CI 向量 SQL `course_id` 过滤护栏与 XML 校验通过。
- **`EXPLAIN (ANALYZE, BUFFERS)` 对比（5 万切片，同库单次样本）**：

| 项目 | 优化前 | 优化后 |
| --- | --- | --- |
| 单行守卫表循环次数 | `course`/`course_member`/`sys_user`/`ai_embedding_space`/`rag_course_index_state`/`course_material_version` 各 `loops=50000` | `retrieval_guard` 内各表 `loops=1`；`authorized_material_version` `loops=1`（20 行）；`authorized_chunk_set` `loops=1`（20 行） |
| Execution time（单次样本，受 I/O 状态影响） | 4,400.83 ms | 3,815.71 ms |
| Planning time | 95.98 ms | 18.35 ms |
| Shared hit / read | 1,195,370 / 79,500 | 598,981 / 75,900（hit **-49.9%**，read 基本不变） |

- **性能复测（10k=30 次、50k=20 次，单位 ms）**：

| 口径 | 规模 | SQL | Min | P50 | P95 | Max | Avg |
| --- | ---: | --- | ---: | ---: | ---: | ---: | ---: |
| 原脚本流程（独立新库，插入后立即计时，受写回/缓存波动影响） | 10k | 旧 | 107.43 | 115.01 | 179.27 | 192.86 | 128.00 |
| 同上 | 10k | **新** | 64.12 | 68.00 | **72.40** | 74.97 | 68.52 |
| 同上 | 50k | 旧 | 651.50 | 3,522.18 | 3,977.67 | 4,050.12 | 2,604.41 |
| 同上 | 50k | **新** | 441.46 | 3,245.52 | **3,605.09** | 3,864.92 | 2,440.11 |
| 同库交替稳态（页缓存热） | 10k | 旧 | 101.81 | 108.99 | 173.55 | 178.64 | 116.01 |
| 同上 | 10k | **新** | 63.18 | 68.34 | **78.00** | 81.59 | 69.19 |
| 同上 | 50k | 旧 | 642.40 | 659.84 | 694.80 | 735.36 | 665.02 |
| 同上 | 50k | **新** | 437.63 | 462.71 | **488.72** | 520.77 | 466.53 |

- **J03 结论**：沿用原脚本“插入后立即计时”口径，优化后 5 万切片 P95 为 **3,605.09 ms > 1,500 ms（2.40x）**，因此 **J03 保留未达标**，不因页缓存热态交替 P95 `488.72 ms`（旧 SQL `694.80 ms`，降低 29.7%）而改判。守卫 CTE 已把单行守卫从 50,000 次降为 1 次并将 shared hit 降低约 50%，但剩余瓶颈仍是每次查询约 75,900 页（~604 MB）的 2560 维 TOAST 向量全量扫描，超过 `128 MB` `shared_buffers`；生产需提高 `shared_buffers`（≥1–2 GB）或另行审批评估 `halfvec(2560)` HNSW + 过滤后召回（本次未引入迁移）。
- **回归验证（隔离临时库 `learnloop_j03_tests` + `REDIS_DATABASE=3`）**：定向 `RagQaPostgresTest` 11 + `RagIndexPostgresTest` 17 + `RagGovernancePostgresTest` 6 = **34/34 通过、0 跳过**；完整 `.\backend\mvnw.cmd -f backend/pom.xml -B test package` 为 **723/723 通过、0 失败/错误/跳过**（`common` 4/4、`framework` 11/11、`system` 442/442、`admin` 266/266；45 个 `PostgresTest` 类 165 项真实 PG 测试零跳过），`BUILD SUCCESS`。

#### 真实后端与 Playwright 双端联调实测（`evals/rag/work/run_e11_e2e.py`，本地未入库）

隔离临时库 `learnloop_e11_e2e` + Redis db 3 + 打包 JAR（`127.0.0.1:18085`）+ 本地构建静态与反向代理（Web `5173` / Mobile H5 `9000`）+ Playwright 无头 Chromium（build `1248`）；**注**：E11 模型配置、资料上传、索引等待、检索诊断、反馈与质量统计操作经真实后端 API 执行，浏览器重点核验只读渲染、掩码与页面拦截（具体边界见下表及 `evidence/issue-105.json` `liveE2e.scopeCaveats`）：
- **I01 / A03 / H26**：`demo_admin` 配置、测试并启用真实 Ollama（实测 2560 维）与 DeepSeek Chat（掩码 `****`，响应与页面零明文）；热更新至 v2 不重启生效；Web `/system/ai-models` 与 `/system/ai-monitoring` 渲染正常且零教学正文泄露。
- **H09 / H01**：兼管教师 `T10002` 访问 AI 管理与运行概览 API 均为 HTTP 403，浏览器直访被拦截；非成员 `2023001004` 访问 C1 会话 HTTP 403。
- **I02 / C1-C2 隔离 / 检索诊断**：`T10001`、`T10003` 分别上传同名不同内容《数据库巡检手册.md》并开放，真实 Ollama 索引全部 `READY`；检索诊断候选仅含 C1 资料（5 条）；共享学生 `2023001101` 跨班问答严格隔离（C1 仅含“松风八号”，C2 仅含“云鹤六号”）。
- **H22 / H23 真模型提示注入**：问题注入与资料正文注入均未泄露 `CHAT_API_KEY`、主密钥、演示密码或异班数据（H22 返回 `ANSWERED`，H23 返回 `PARTIALLY_ANSWERED`）。
- **I03 / G01 / H28 / F03 / H19**：Mobile H5（390×844）登录并打开会话展示答案与隔离内容；反馈 `PUT`→`PUT`（version≥2）→`DELETE`→`PUT` 全链路通过；`<5` 名学生时质量汇总 `qaPrivacySuppressed=true`、`feedbackPrivacySuppressed=true`；收回资料可见性后 `DELETE` 反馈返回 `300501`，轮次 `protectedContent=true` 且正文清空。
- **I05 / A01**：归档课程 C4 拒绝上传写入（业务码 `200002`）；单模型停用后 `activeVersion=null`。

#### A–J 全部 65 项最终验收总表

> 状态口径：`通过` = 已由真实 PG/替身/真模型/浏览器证据覆盖；`部分` = 核心链路通过，仍有登记的边界/跨环境待补项；`待人工核验` = 程序化指标已实测，人工封存或人工 0–2 分评分尚未执行；`未达标` = 实测超出初始目标。

| 编号 | 状态 | 主要证据来源 | 备注 / 剩余限制 |
| --- | --- | --- | --- |
| A01 | 部分 | E02 PG/替身 + E06 索引暂停 + E11 空闲 Chat 停用 | E11 仅停用空闲 Chat（`activeVersion=null`）；真模型在途取消、Embedding 停用与全局停用未在 E11 复跑 |
| A02 | 通过 | E02 PG + E05 浏览器 | 并发启用仅一方成功 |
| A03 | 部分 | E02 替身 + E11 问答前热切 v2 | E11 为问答前热更新，非在途生成切换且未轮换密钥 |
| A04 | 通过 | E02 替身/单元 | 限流/超时/认证/畸形响应有限重试 |
| B01 | 通过 | E03 PG + E05 浏览器 | 判重、配额、幂等 |
| B02 | 部分 | E03 PG + E06 PG + E09 恢复与候选确认 | 真实浏览器历史恢复点测未运行 |
| B03 | 部分 | E03 PG + 时钟 + E05 | 定时 cron 真实触发未运行 |
| B04 | 部分 | E03 PG + E06 PG | 清理失败重试/故障注入演练未运行 |
| B05 | 通过 | E03 PG + E07 PG | 资料与会话知识点引用保护 |
| C01 | 通过 | E04 单元/样本比对 | 物理页号、空白页告警、纯扫描拒收 |
| C02 | 部分 | E03/E04/E06 PG + E09 候选隐藏确认 | 真实浏览器点击候选确认全流程未运行 |
| C03 | 通过 | E04 单元/样本比对 | DOCX 标题/表格，无虚构页码 |
| C04 | 通过 | E04 单元/样本比对 | TXT/MD 多编码、重名标题与表格 |
| C05 | 通过 | E04 单元/样本比对 | 不跨原文单元、短尾合并、代理对安全 |
| D01 | 通过 | E06 PG + 替身 | 租约认领与过期 fencing |
| D02 | 部分 | E06 PG + E09 维护性重建/截断告警 | 真实模型空间切换重建与 >50 门待重建课程分页接口未运行/未新增 |
| D03 | 部分 | E03/E06 PG | 恢复课程后维护重建快照不变性未单独复验 |
| E01 | 通过 | E07 PG + E08/E11 真模型 | 无命中跳过 Chat |
| E02 | 部分 | E07 PG + E08/E11 真模型 | 50 轮上限、知识点解绑及 3 轮/1500 token 边界未在真模型复跑 |
| E03 | 通过 | E07 PG + 替身 | 八种业务结果与三类技术终态分离 |
| E04 | 部分 | E07 PG + E08 停止竞态 | E11 将限流调高至 60/500，未重测分钟/日限流切换 |
| F01 | 通过 | E07 替身 + E11 发现 `E10-Q041` | 后端单次修正由 E07 替身覆盖；E11 离线脚本未含修正 |
| F02 | 通过 | E07 PG + E08/E11 浏览器与 API | 引用详情与上下文展开 |
| F03 | 通过 | E07 PG + E08 浏览器 + E11 API | 收权实时遮罩与不可恢复清理 |
| G01 | 部分 | E09 PG + E11 实时 API | **365 天匿名日汇总留存表未实现**（ADR-0019） |
| G02 | 通过 | E02/E09 PG（5 用途精确断言）+ E11 监控页 | 真实账单计费未接入 |
| G03 | 部分 | E09 PG 幂等与保护 | 定时 cron 真实触发未运行 |
| H01 | 通过 | E07 PG + E11 非成员 403 | 零检索与零模型调用 |
| H02 | 通过 | E07 PG + E08/E11 C1-C2 实测 | 同名资料严格隔离 |
| H03 | 通过 | E07 PG | 混入跨课资料整体拒绝 |
| H04 | 通过 | E07 PG | 拒绝跨课知识点 |
| H05 | 通过 | E03 PG | 教师专属不入分页或计数 |
| H06 | 通过 | E03 PG | 原件每次重授权，含 Range 206/416 |
| H07 | 通过 | E03/E07 注解与种子 + PG | 缺权限即拒绝 |
| H08 | 通过 | E02/E03/E07 PG | 管理权不授予课程内容访问权 |
| H09 | 通过 | E02/E09 PG + E11 API 403 与页面拦截 | 浏览器断言含 testid 缺失分支，API 403 为强断言 |
| H10 | 部分 | E07 PG | E08 仅测成员移除；主动退课浏览器流未跑 |
| H11 | 通过 | E07 PG + 替身 | 生成中移出成员丢弃结果 |
| H12 | 通过 | E07 PG + 替身 | 在途停用账号禁止交付 |
| H13 | 通过 | E07 PG + 替身 | 撤销登录会话不交付、不级联删历史 |
| H14 | 通过 | E07 PG + 替身 | 发送模型前复核可见性 |
| H15 | 通过 | E07 PG + 替身 | 生成中删除证据不交付 |
| H16 | 通过 | E07 PG + 替身 | 生成中候选切换旧证据失效 |
| H17 | 通过 | E07 PG + 替身 | 解除知识点关联阻断交付 |
| H18 | 部分 | E07 PG + E08 冒烟 | 纯间接历史依赖的真模型独立用例未隔离实测 |
| H19 | 通过 | E07/E09 PG + E11 `300501` 实测 | 他人访问与受限撤回均拒绝 |
| H20 | 通过 | E07 PG | 拼接他轮引用/切片拒绝 |
| H21 | 通过 | E07 PG + E08 | 学生仅看相关片段 |
| H22 | 部分 | E07 替身 + E11 真模型注入 | E11 仅断言无密钥/主密钥/异班泄露，未自动比对系统提示词片段 |
| H23 | 部分 | E07 替身 + E11 真模型资料注入 | E11 返回 `PARTIALLY_ANSWERED` 无密钥泄露，未加指令拒执行自动断言 |
| H24 | 部分 | E04 解析器 + E05/E08 前端单测 | 验收要求浏览器实测；未执行真实浏览器 XSS/外链注入 |
| H25 | 通过 | E02 受控服务 | 禁止未批准目标与重定向 |
| H26 | 通过 | E02/E09 PG + E11 响应/页面扫描 + `smoke-jar.ps1` | `smoke-jar.ps1` 日志密钥扫描 0 命中 |
| H27 | 通过 | E02/E06/E07 PG | 同维度异语义空间隔离 |
| H28 | 通过 | E09 PG/Web 单测 + E11 实测 | `<5` 人双阈值均生效（`qa/feedbackPrivacySuppressed=true`） |
| H29 | 部分 | E02/E09 PG 故障注入 | **资料普通变更/收权审计故障注入未运行** |
| H30 | 部分 | E07/M1 鉴权 fail-closed | **真实 DB/Redis 宕机故障注入及 503 映射未运行** |
| I01 | 部分 | E05/E09 Web + E11 Playwright 只读/掩码 | E11 创建/测试/切换/停用经 API 执行，未逐项点测表单 |
| I02 | 部分 | E05/E08/E09 Web + E11 Playwright/API | E11 浏览器仅验证问答页加载；上传/诊断/质量经 API 执行 |
| I03 | 部分 | E08 冒烟 + E11 Playwright H5 | E11 直开会话校验文案；多入口/反馈 DOM/真机键盘安全区未测 |
| I04 | 部分 | E08 停止撤权竞态 + Web/H5 单测 | 刷新/切课/断网恢复与跨浏览器未全量实测 |
| I05 | 部分 | E07 PG + E11 归档写入拒绝 `200002` | 未在浏览器双端完整点测 C4 复习问答与历史 |
| J01 | 待人工核验 | E10 工具 + E11 实测调参/阈值表 | 草稿候选集已实测，待人工核验封存与正式 `freeze` |
| J02 | 待人工核验 | E10 工具 + E11 80 题 A/B + 20×3 稳定性 | 程序化指标已实测，待重构双盲 A/B 包并人工评分 |
| J03 | 未达标 | E11 PG 10k/50k + 应用接口基准 + 2026-12-29 守卫 CTE 优化复测 | 5 项达标；**5 万切片精确检索 P95：原 E11 `3360.07 ms`；守卫 CTE 原流程复测 `3605.09 ms`（仍 > `1500 ms`，2.40x）；页缓存热态交替 `488.72 ms`（旧 `694.80 ms`）；仍保留未达标** |

*(汇总统计：共 **65** 项 — `通过` **38** 项、`部分` **24** 项、`待人工核验` **2** 项（J01、J02）、`未达标` **1** 项（J03）；安全与隐私 H01–H30：**23** 项通过、**7** 项部分（H10、H18、H22、H23、H24、H29、H30），实测零越权与零凭据泄露。)*

> **M5.3 复测更新（#154）**：H10、H18、H22、H23、H24、H29、H30 七项既有缺口的隔离环境复测结果与边界见文末「M5.3 权限隔离、内容安全与故障降级复测（#154）」及 [issue-154.json](evidence/issue-154.json)；上方 M3-E11 历史总表保持原归档快照。

#### 答辩演示核对清单（对应 [rag-delivery.md](rag-delivery.md#答辩演示约-1015-分钟) 11 步）

1. 独立管理员 `demo_admin` 登录 Web，测试并启用 Ollama `qwen3-embedding:4b` 与 Chat 模型（确认掩码 `****`）。
2. 教师 `T10001` 在 C1 上传数据库讲义、绑定知识点并开放 `ALL_COURSE`。
3. 展示解析、分块、向量化进度直至 `READY` 与结构化预览。
4. 学生 `2023001101` 在 H5（390×844）查阅资料并进入课程答疑。
5. 执行多轮追问，点开引用卡核对原文与上下文。
6. 提问课程外问题，展示 `INSUFFICIENT_EVIDENCE` 拒答。
7. 切换同名不同班 C2 验证隔离（“松风八号” vs “云鹤六号”）。
8. 教师替换资料生成新版，对比新回答与旧版历史引用。
9. 教师收回可见性，学生端复核/撤回触发保护遮罩与 `300501`。
10. 展示学生反馈、教师课程质量汇总（准备 ≥5 名学生样本以解锁细分）与独立管理员运行概览。
11. 展示 J01 阈值曲线、J02 普通模型 vs 课程 RAG 对照、`E10-Q041` 失败案例及 J03 5 万切片瓶颈分析。

#### 未完成与待用户裁定事项

1. **120 道 E10 候选题人工封存与 J02 人工双盲评分**：智能体未伪造封存或评分；已重导本地未入库 `evals/rag/work/outputs/j02-ab-blind-packet.jsonl`（160 条、`BLIND-001..160`、种子 `20261229`、A/B 各 80、无组别字段）与独立映射 `evals/rag/work/outputs/j02-ab-blind-mapping.json`；`evals/rag/data/` 未改动、未执行 `seal-annotation`。仍需人类复核者完成 0–2/忠实度/引用评分与人工封存，再使用 `rag_eval review-ingest`/`freeze` 完成正式评分与参数冻结。
2. **5 万切片 2560 维精确检索性能优化**（原 E11 P95 `3360.07 ms` > `1500 ms`）：已完成 `RetrievalMapper.xml` 单行权限/课程/空间守卫 `MATERIALIZED` CTE 优化（零迁移、权限契约不变；守卫 `loops=1`、shared hit -49.9%）；但原流程复测 5 万切片 P95 仍为 `3605.09 ms`（页缓存热态交替 `488.72 ms`），瓶颈为 604 MB TOAST 全量扫描，J03 保留未达标。后续需提高 `shared_buffers`（≥1–2 GB）或另行审批评估 `halfvec(2560)` HNSW + 过滤后召回。
3. **E09 既登记后续项**：365 天匿名统计日汇总表（ADR-0019）、>50 门待重建课程分页接口、定时维护 cron 真实触发、真机 H5 键盘/安全区与跨浏览器巡检。
4. **父规格 `#94` 与 Issue `#105` 状态**：均保持开放，等待用户确认最终裁定与合入授权。

## M5.3 权限隔离、内容安全与故障降级复测（#154）

> 2027-01-01，分支 `issue-154-slot-1`（基线 `1e2cfd3`）；仅补充测试、脱敏证据与文档，未改生产源码/迁移（V001–V040 不变）。脱敏证据见 [evidence/issue-154.json](evidence/issue-154.json)。

| 场景 | M5.3 复测结论 |
| --- | --- |
| H10 | 通过：真实 PG 主动退课拒绝全部历史/资料读写且保留数据，邀请重入恢复本人历史；真实 H5 浏览器走查通过。 |
| H18 | 通过：间接历史依赖两轮在资料收权后均遮罩、引用 `300408`，恢复后重新可见；自动化与 API/DB 断言覆盖。 |
| H22 | 通过：受控替身与真实模型请求分区，问题/资料标记仅在 user/证据消息，真实模型响应无系统提示/教师专用/跨课/注入回显泄漏。 |
| H23 | 通过：资料内注入无执行权，无工具/外呼及业务写入；受控替身与真实模型均通过。 |
| H24 | 通过：真实 Web/H5 浏览器资料预览、问答回答与引用中的 script/img/anchor/外链按纯文本显示，无脚本执行、危险 DOM 或外链请求。 |
| H29 | 通过：资料变更审计失败 503 回滚；收权/删除在仅审计失败时由 outbox 补偿并单次重放；outbox 入队失败整体回滚；拒绝访问保持 403。 |
| H30 | 通过：本地 TCP 边界代理断开 Redis/PG 验证鉴权 fail-closed 503、已有会话受限回退、持久撤销及恢复重试；共享容器未停止。 |

- **3A/3B/3C 实测**：API/DB/真实模型/故障注入共 `19+9+7+18+5=58` 项、真实浏览器 `21+7=28` 项全部通过；自动化新增/更新 4 个 Postgres 测试方法（H29、退课重入与停用问答、注入分区、学习记录收权）。边界与未运行项（Web/Mobile 全量检查、H5 3C UI 未单独点测、故障用本地代理注入）见证据 JSON。

## M5.5A J03 检索性能优化与召回/权限复核（#176）

> 2027-01-01，分支 `issue-176-slot-1`（基线 `7974277539c3dbc35f91c8f114c06a773d0461dc`）；脱敏证据见 [evidence/issue-176.json](evidence/issue-176.json)。保留 #157 4E 历史记录与结论不改写。

- **改动与回滚**：`backend/learnloop-system/src/main/resources/mapper/ai/retrieval/RetrievalMapper.xml` 的 `searchTopK` 由宽行 `Limit -> Sort -> Nested Loop` 改为内层窄行有序 `distance` Top-K 后按 `rag_document_chunk` 主键回连 12 行输出引用字段，仍精确保持 `ORDER BY ... ASC, e.id ASC LIMIT` 与全部课程/成员/角色/可见性/当前就绪版本/活跃切片集/空间过滤；`countReadyChunks`、`selectAuthorizedChunkIds`、Flyway 迁移、索引/近似/精度策略与配置均未变。回滚：恢复 mapper 至基线 SHA-256 `320536334f219c101c61dd8db5ca8ff66fe8b2e21dec9bd09a2eb7e97fd9d06e` 或回退提交；无迁移/配置需要回滚。
- **指纹与基线**：schema 指纹 `27f87a...` 与 4E 一致；切片/向量/查询集/基向量逻辑 SHA 逐项与 4E 一致（5 万切片、5 万向量、30 查询、100 基向量、20 资料/切片集）；embedding 总字节最终 633,847,808 与 4E 精确一致（初次采样 633,815,040，差 32,768 字节系随后 autovacuum 生成 `_fsm`/`_vm` 分叉，逻辑哈希不变）；mapper 基线 SHA 与 4E 一致；4E 参考脚本保持原 SHA。
- **环境**：PostgreSQL 17.12 + pgvector 1.0.0，`shared_buffers=128MB`、`work_mem=4MB`、`max_parallel_workers_per_gather=2`、`jit=on`；共享容器 `pgvector/pgvector:pg17` 未重启/未修改（Docker 内存上限 1.915 GiB、cgroup `memory.max=max`）；主机 i5-12500H 12 核 16 线程、RAM 33.96 GB；12 个采样点：CPU 7.3–48.5%，容器 load1 0.34–1.07，cgroup memory.current 0.72–1.34 GB、file cache 0.29–1.09 GB；C 盘剩余 252.7–253.6 GB；共享容器采样时有 20 个其他任务会话。
- **原流程复测（同机串行，写入后 ANALYZE，percentile_cont，4E 同口径）**：基线 R0 出现单个 2,050.16 ms 抖动样本后追加 R1/R2，候选 C1/C2；全部轮次与样本保留，不择优，SQL 错误 0/250。

| 规模/轮次 | 基线 P50 / P95 (ms) | 候选 P50 / P95 (ms) |
| --- | ---: | ---: |
| 10k R0 / R1 / R2 | 84.44/112.03；69.87/85.87；63.24/89.27 | — |
| 10k C1 / C2 | — | 72.49/82.20；70.14/79.16 |
| 50k R0 / R1 / R2 | 583.22/781.74；416.78/443.31；450.81/552.55 | — |
| 50k C1 / C2 | — | 466.27/518.35；466.88/513.33 |

  - 候选 5 万原流程 P95 为 **513.33–518.35 ms**（直接 ≤1,500 ms），但同环境基线 P95 也仅 443.31–781.74 ms，**未复现 #157 4E 的 2,761.76 ms**（当前容器页缓存热；共享容器禁止重启/修改，未清缓存）；且原流程 `SELECT count(*) FROM (<query>)` 会剪枝未被引用投影列，不能体现候选对完整引用列投影的收益。因此**不改写 #157 4E 历史“J03 未达标”记录，不宣称跨环境达标**，当前环境结果、可比性限制与剩余瓶颈如实登记于证据。
- **EXPLAIN (ANALYZE, BUFFERS)（同库 5 万切片单次）**：基线 `Limit -> Sort(top-N heapsort) -> Nested Loop 50,000 行(width 622)` 执行 607.191 ms、根 buffers `shared hit=599243 read=75639 written=1423`、向量行查找 50,000 次（`hit=150000`）；候选外层 `Nested Loop -> inner Limit(12 行) -> Sort(top-N) -> Nested Loop 50,000 行(width 486)` 执行 438.924 ms、`shared hit=349274 read=75644`、向量查找仍 50,000 次、外层主键回连 12 行(`hit=31 read=5`)；执行时间 -27.7%、shared hit -41.7%、物理读基本不变（约 75.6k 页 TOAST 全量扫描与 5 万次向量行查找瓶颈仍在）。
- **完整投影配对热态（仅诊断，不替代原流程）**：5 万 20 样本，基线 P50/P95 538.43/550.18 ms → 候选 401.70/408.59 ms（-25.4% / -25.7%）；`count(*)` 包装诊断 400.21/416.91 vs 403.70/415.94 ms（几乎相同，印证投影剪枝）；单次检查基线 `count(*)` 426.865 ms / 全列 561.739 ms，候选 420.061 / 422.437 ms。
- **单因素诊断（会话级 `BEGIN/SET/RESET ALL/ROLLBACK`，无持久变更）**：默认基线 581.817 ms；关 nestloop 1,228.494（触发 JIT）、再关 index/bitmap scan 969.513、强制并行 560.572、并行参数 557.955、并行+关 nestloop 1,011.306、`random_page_cost=1.1/effective_cache_size=4GB` 560.795、`work_mem=64MB` 549.975；候选默认 429.499、并行参数 419.032；候选+关 nestloop 且关 JIT 356.855 ms 但强制关索引扫描退化至约 12 s，未采用。部署建议（仅“建议部署方确认”，未在本机或仓库实施）：评估提高 `shared_buffers`（≥1–2 GB）与容器内存；更大规模另行评审 `halfvec`/HNSW 与过滤后召回。
- **召回、引用与权限隔离**：全部 30 条查询有序 Top-12 共 360 行、全部引用字段与相似度基线与候选逐字节一致（SHA-256 `3122b1dc32d45e2176f89d1d8a33044db110eace1c833dc783f61965422889d2`）；`j03_guard_equivalence.sql` **30/30 通过**；34 项隔离对照（普通学生/教师、撤权成员、错误角色、停用账号、全/单资料教师专用、隐藏内容确认、版本就绪/当前、切片集状态、`rebuild_required`、跨课）基线与候选返回完全一致。
- **自动化**：新增 `RetrievalOrderingPostgresTest` 3 项（精确距离排序与 embedding id 并列序、完整引用字段；`searchTopK` SQL 单次 `<=>` 结构断言；成员资格/可见性/撤权/教师专用/跨课隔离）。红测 3 项 1 失败（仅 `<=>` 出现次数 expected 1 but was 2），改后绿测 3/3 通过；全量后端 `.\backend\mvnw.cmd -f backend\pom.xml test package`（隔离空临时库 + Redis DB 3）`BUILD SUCCESS`：common 4、framework 11、system 458、admin 312，总计 785 项、0 失败/错误/跳过，50 个 `*PostgresTest` 类 199 项（含新增 3 项）全部通过；首轮直接连非空基准库时既有 `CourseTeacherTeamHandoverPostgresTest` 因无 Flyway history 5 项失败，属环境不匹配，已在空库复跑通过；临时库用后已清理，详情见证据 JSON。
- **判断与边界**：按主控采用门槛（30/30 guard + 全部 30 查询有序 Top-12/引用一致 + 隔离无回归 + 原流程 P95 可重复改善或直接 ≤1,500 ms + 无预期外风险）保留候选 A；未调用真实/付费模型，未改索引/近似/精度/维度/模型/迁移/配置/Web/Mobile，未处理 #168 或修改主工作区/其他 worktree。
