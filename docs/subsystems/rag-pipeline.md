# 课程级 RAG 问答与引用追溯

> 状态：**需求与设计基线已冻结**。M3-E02–M3-E10 已合入 `main`；M3-E11（#105）真实对照实验、三端回归及双端联调证据已归档（见 [rag-acceptance.md](rag-acceptance.md#m3-e11-真实对照实验三端回归与最终验收105)），待用户最终裁定与关闭 `#94`。

## 职责与边界

面向课程资料构建可隔离、可追溯的检索增强生成链路。存储使用 **PostgreSQL + `pgvector`**，按[技术调研](../research/m3-spring-ai-rag.md)接入官方 Spring AI，独立管理员[动态配置模型](../adr/0008-runtime-openai-client-registry-and-embedding-isolation.md)。

## 离线索引流程（资料入库）

1. 教师上传课程资料并绑定 `course_id` 和可见范围，可按[教学要素关联规则](course-knowledge.md#教学要素关联)关联本课程的多个知识点。E03 已实现该步后端的文件格式与大小校验、课程配额、同课判重、幂等上传/替换、私有原件分片存储与原子切换、PPTX 隐藏页/备注检测（`CLEAR`/`HIDDEN_DETECTED`/`INDETERMINATE`，仅全课开放前须教师逐版本确认）、删除/恢复与到期永久清理；E06 已实现 `rag_index_job` 消费者：`IndexJobWorker` 有界线程池认领任务，`IndexJobRunner` 在事务外调用 E04 解析器、按原文单元分块并调用激活的 Embedding 模型写入 `rag_chunk_embedding`；教师可通过 `/api/web/courses/{courseId}/rag-index` 查看索引进度、预览与维护任务。
2. [索引任务](../adr/0016-persistent-index-jobs-with-leases.md)异步解析 PDF、PPTX、DOCX、TXT 或 Markdown，按[原文单元分块](../adr/0015-preserve-source-boundaries-when-chunking.md)。E06 实现 `SAFETY_CHECK → PARSING → EMBEDDING → PUBLISH` 阶段、租约续租与过期回收、`BLOCKED` 重检（模型恢复/隐藏确认/空间切换）、30s/120s 退避最多 2 次重试、候选版本原子切换（旧版转 `HISTORY`）与维护性重建；向量空间切换时受影响课程暂停为 `REBUILD_REQUIRED`，须教师手动逐资料或整课重建，全部完成或显式排除后恢复 `READY`。
3. 每条切片须能定位到 `course_id`、`material_id`、`material_name`、`visibility`、`page_or_section`、`version` 和 `chunk_index`。检索时关联资料取得当前名称、可见性和知识点，引用位置取自原文，知识点路径不能替代原文位置。
4. 生成 Embedding 向量写入 `pgvector` 表，并更新资料索引状态（`PENDING` / `INDEXING` / `READY` / `FAILED`）。
5. 资料版本更新后，旧版本切片应退出当前有效检索范围；资料删除或权限撤销时，不得继续检索或泄露受限原文。

## 在线问答流程

1. **检索前授权**。校验操作权限和目标课程的有效成员资格，计算当前可见范围。
2. **受控检索**。按[精确检索规则](../adr/0007-custom-pgvector-table-over-spring-ai-vectorstore.md)在 SQL 中强制限定课程、成员、资料、可见性、当前就绪版本、切片集合与向量空间；内层仅投影标识与一次余弦距离取有序 Top-K，再按切片主键回连输出引用字段（#176，等价性与隔离证据见 [issue-176.json](evidence/issue-176.json)）。
3. **检索后复核**。再次校验命中切片对应资料仍有效且当前用户有权访问。使用前文时同时复核[历史证据依赖](../adr/0009-atomic-material-version-switch-and-masked-historical-citations.md)。
4. **拒答判定**。检索正常但无合格命中时直接返回“当前课程资料依据不足”，跳过对话模型。无可用资料、索引待重建及调用异常分别提示。
5. **生成与引用映射**。按本轮编号生成回答，[校验引用并复核全部证据](../adr/0017-validate-citations-before-answer-delivery.md)后一次性交付。服务端映射引用序号、资料标识、资料名、版本、原文位置和片段。
6. **留痕**。问题、命中切片和引用结果按[本人历史与汇总边界](../adr/0019-private-qa-history-and-aggregate-reporting.md)保存。审计和运行日志不记录问答正文。质量评测使用[独立题集与验收矩阵](rag-acceptance.md)。

## 关键约束

- **严禁**无 `course_id` 过滤的全局向量检索。
- 按知识点提问时仍须在检索前校验成员关系，并按课程和资料权限过滤。知识点关联不授予资料访问权。
- 解析失败或向量化失败不得标记为 `READY`。
- 检索系统异常（如数据库、向量查询或服务故障）不得被简单解释为“没有找到相关资料”，须明确返回错误/不可用状态并留痕。
- 问答回答中展示的引用必须能回溯到真实切片 ID。
- **版本更新与历史引用追溯原则**：
  - 资料版本更新后，旧版本应退出当前有效检索范围，避免过期知识污染新问答。
  - 历史引用应能够识别对应的资料版本及原始片段。
  - 历史引用展示仍须遵守当前访问权限；资料删除或权限撤销后，不得继续泄露受限原文。

## 师生共用交互（E05 基础资料页面、E07 问答后端与 E08 问答页面闭环已实现）

- **会话历史**。首问受理后取问题前 30 字作标题，手动改名最多 50 字，不调用模型拟题，也不从回答或受限资料取名。本人可按课程筛选、搜标题、按最近活动倒序分页（每页 20 条）、继续提问和确认删除单个会话。首版不提供置顶、收藏、分组、公开分享或导出。
- **异步问答**。按[轮次执行规则](../adr/0018-asynchronous-course-qa-turns.md)提交，初始每 1.5 秒轮询一次，随后逐步降低频率，不接 SSE 或 WebSocket。离页或结束时停止轮询，返回时重新鉴权并恢复进度。只向匹配当前课程、会话和轮次的页面展示结果，丢弃迟到的旧页面响应。
- **引用与复制**。点击正文中的 `[1]` 等编号定位到本轮去重后的引用卡，展示回答时的资料名、版本、原文位置与命中片段。打开时重新授权并高亮原文，可在同一原文单元内向前、向后各展开一片。当前版本可按权限完整预览，学生查阅历史版本仅限相关原文，标注旧版。受限时执行[整轮保护与引用占位](../adr/0009-atomic-material-version-switch-and-masked-historical-citations.md)。服务端从本人轮次与引用关系定位，不接受任意切片标识取文。复制回答或连同资料名、版本和位置一起复制前复核权限，禁止复制受保护内容或生成公开链接。已合法复制到站外的内容无法追回。
- **反馈**。完整回答、部分回答和依据不足拒答均可由本人评价“有帮助”或“无帮助”，每轮一份，可修改或撤回，可附最多 300 字说明。负面原因包括回答不准确、回答不完整、引用与答案不符、引用位置不准确、没有理解问题、本应可以回答却拒答、其他。

### 教师 Web

E05 已把[分组入口](../../web/src/config/pages.ts)更名为“课程资源与答疑”并提供全局“课程资料”与工作区“教学资料”页签；E08 移除原 `/api/web/rag/*` 假占位，提供全局“课程问答”（`GlobalQaView.vue`，选课后进入工作区）与工作区“课程问答”（`CourseQaView.vue`）页签，支持历史会话搜索/重命名/删除、新建会话（全课/1–5 份资料/单知识点范围）、追问、停止、重试、复制前复核、引用抽屉（旧版标识/原文位置/前后片段展开）与教师检索诊断（`POST /api/web/courses/{courseId}/retrieval-tests`）。回答与片段仅按服务端引用做安全文本插值，不使用 `v-html`，不展示 `failureCode`、内部 ID 或向量距离；问答质量汇总已由 E09 实现（`CourseQaQualityPanel.vue` + `course:qa:quality`，365 天匿名统计留存尚未实现）。全局选课要求课程列表和课程详情权限，工作区要求课程详情权限；在此基础上，具备问答列表、提问或检索诊断任一权限（或具备 `course:qa:quality` 的教师）可进入。仅有问答查询权限的教师可通过携带合法会话编号的工作区链接回看本人会话。前端按 `course:qa:list/query/ask/update/delete/cancel/feedback/quality`、`course:rag:test`、`course:material:list/query` 与 `course:knowledge:list` 独立裁剪入口/操作；仅具备 `course:qa:ask` 时创建/追问后不自动调用需 `course:qa:query` 的轮询或会话详情接口；缺少辅助资料或知识点权限时跳过对应选项接口，不误判为整课失权；真实账号切换、登出或权限收窄清空本地问答、引用与诊断子组件状态及其在途请求，正常同账号续期保留合法状态。诊断组件按身份变化、权限收窄和切课清除旧状态。仅新增权限时，仍处理同一身份和课程收到的 403。停止操作绑定本次打开会话的代次，离开再返回同一会话时，旧请求不能干扰新轮次。两端固定资料范围和 Web 历史范围标签仅显示资料份数。停止只使旧状态更新失效；同一打开上下文中的在途轮询或复制复核若返回 403 仍须清课，返回受保护轮次仍须遮罩并重新复核。所有创建、追问、历史详情、轮询、停止、复制复核与撤权重校验响应均严格校验 `courseId`、`conversationId`、`turnId/id` 归属；引用详情按实际 `id/number` 与请求 citation 比对；该防御性校验不代表真实后端曾发生跨课程越权。撤回受限响应（`300408` 或权威响应明确 `protectedContent=true`）统一进入同步 fail-closed 遮罩与会话重新校验流程，旧活动快照不得回滚已更新终态、不得解除保护或重启轮询，`PURGED` 与保护标记不回退。

已实现资料页：配额与可筛选表格，设全部资料、处理中、索引失败、回收站四个视图；详情抽屉展示基本信息、知识点、版本历史及当前版本原件的基础预览/下载，并提供编辑、替换、隐藏内容确认、删除/恢复操作（批量上传并发 2、逐文件反馈）。E08 已在课程资料页接入 `IndexProgressPanel`（索引进度、自动轮询、重建/重试/取消/排除），并在资料详情当前版本与历史版本接入 `IndexPreviewPanel`（结构化块、表格、代码、覆盖率与告警、`300209` 空态），纯文本插值且无 `v-html`。课程问答页分为历史、对话与输入、证据与诊断区域。

检索诊断和引用核对仅面向本人试问。仅检索模式调用向量化与检索，跳过对话模型。完整试问走正式问答链路。两者沿用相同授权和阈值，展示实际检索文本、范围、来源、版本、命中原文、位置、分数、阈值、最终入选情况、耗时及适用的拒答原因。不展示密钥、内部地址、完整系统提示词或他人问答。契约边界：`QaTurnVO` 不返回该轮实际检索/证据元数据，独立“检索诊断”为另行重新检索，不冒充原轮次诊断；`QaCitationDetailVO` 不含资料格式/原文件名，当前版本完整预览复用受限资料页或资料详情入口，不新增后端字段。

### 学生 H5

保留首页、课程、[答疑](../../mobile/src/pages/qa/index.vue)、我的四个 Tab。首次进入答疑先选有权访问的课程，之后按登录身份记住最近有效课程（支持末页课程恢复），提供新建、最近会话和全部历史。首页选课要求 `course:course:list` 和问答 `list` 或 `ask`，仅有 `ask` 时不请求历史列表；`list+update`/`list+delete` 无需 `course:qa:query` 即可重命名/确认删除，`query` 独立控制详情、轮询和复制复核，`ask` 独立控制创建与追问。失权、登出、切号或同账号权限收窄时清除所选课程及相关缓存；正常同账号续期保留合法状态；缺少辅助 `course:material:list`/`course:knowledge:list` 权限时跳过对应范围选项请求，不误清整课问答历史。E05 已在课程详情知识点与进度之间实现“资料”页签（搜索、分类筛选、分页列表、详情、PDF Range 分页预览、TXT/MD 纯文本预览、原件下载；403/`300105`/`300108`/`300109` 清缓存并提示失权/失效）。E08 已在资料详情与知识点详情加入按范围提问入口（`qa-material-ask-btn`/`qa-knowledge-ask-btn`），并把 `/pages/qa/index` 实现为答疑首页（选课程、记住最近有效课程、搜索/分页历史、新建范围选择与删除确认）。

E08 已实现独立对话页 `pages/qa/chat.vue`：持续显示固定提问范围，指定资料仅传递 ID 并清除旧链接中的 `materialName`，历史与回答使用纯文本安全插值，引用使用底部弹层（仅按 `citationId` 读取，支持旧版标识、前后片段展开；打开锁定页面滚动、关闭恢复原滚动位置与 body overflow），支持首次提问创建会话后直接追问、失败后重试、停止、复制前复核和 1.5s→5s 降频轮询；刷新/返回按会话 ID 恢复进度，403 清空当前课程问答缓存并保留登录会话与其他课程。收到 `300408` 或复制复核权威返回 `protectedContent=true` 先同步遮罩全部风险轮次正文、资料名与复制/引用入口，再复核服务端最新授权结果并保留 `PURGED` 永久保护；隐藏/重新显示同会话、同引用 ID 的 onHide/onShow 生命周期会清理引用弹层、失效在途详情请求并在重新点击时重新授权请求。onHide/onUnload/上下文与身份变化及 goBack/goHub 导航前同步使旧页面操作失效：迟到创建结果不得路由替换、旧复制结果不得写剪贴板、旧失败/403 不得污染新页面、旧请求不得恢复滚动或轮询；离开页面不调用取消生成，onHide/onUnload 后重新进入同一新建页仍保留未完成创建幂等键，返回按合法状态恢复。两端按课程和会话分别保留最后一条待确认追问：同文网络重发沿用原键，点击轮次“重试”按主动重问使用新键。刷新历史后优先按已知轮次 ID 确认，否则按新增的同文轮次判断；确认后清除待确认键及仍匹配的草稿。仅保留于 Web 页面实例或 H5 Store 内存，不跨整页重载或账号。重置或切换会话时失效旧复核并清除其忙碌标记，当前复核成功后仅恢复仍可访问的活动轮次轮询。`ask` 无 `query` 时创建/追问成功不自动轮询/读取详情；`query` 无 `ask` 时只读/复制不触发写入。切号/登出/权限收窄清理页面局部引用弹层与滚动锁，正常同账号续期保留合法状态。拒答/故障/受保护状态分别展示引导，隐藏向量距离、内部标识、`failureCode` 与技术诊断信息。

### 独立管理员 Web

E05 已在系统管理实现“模型配置”（`SystemAiModelsView.vue`，独立管理员专属，兼任管理员教师不可见且直访 `/403`）：按类型展示生效项与版本，支持新增、编辑元信息、新建草稿版本、连通性测试（强制幂等键）、启用/切换（`300202` 空间切换二次确认，`300201` 如实提示）、单模型停用、删除及全局紧急停用/恢复；仅展示掩码凭据，`apiKey` 输入为密码框并在提交/关闭后清空；版本历史只读。AI 运行概览与按课程维护性重建（`SystemAiMonitoringView.vue`）、恢复建议与 `AI_MAINTENANCE_REBUILD_REQUESTED` 审计事件已由 E09 实现，入口与数据遵守[独立管理员边界](../adr/0019-private-qa-history-and-aggregate-reporting.md)（待重建课程超过 50 门时展示真实总数、截断提示及按课程 ID 手动重建入口）。

## 工程契约与预留位置

模块分工、核心表、迁移顺序、资源路径与权限、错误与轮次状态、幂等、审计及留存见 [M3 工程契约](rag-engineering.md)。

- 业务代码：`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/`（E03 `material/` 的 `domain/{entity,bo,vo}`、`service/impl`、`storage`、`validation`、`maintenance`、`mapper`；E06 `indexing/` 的 `config`、`domain`、`mapper`、`service`、`support`；E07 `retrieval/`（`RetrievalService`、`RetrievalMapper`、`EvidenceSelector`）与 `qa/`（`config`、`domain/{entity,bo,vo,enums}`、`mapper`、`service`、`maintenance`、`support`））
- 已实现问答后端（M3-E07 #101）：`qa/service/`（`QaServiceImpl`、`QaAccessGuard`、`QaScopeService`、`QaEvidenceAuthorizer`、`QaDeliveryService`、`QaTurnClaimService`、`QaTurnRunner`、`QaTurnWorker`、`QaChatGateway`、`QaTurnControlRegistry`、`QaMaterialPurgeHook`、`QaKnowledgePointReferenceChecker`、`QaCourseDeletableChecker`、`QaCourseDeletedHook`）与 `retrieval/service/RetrievalService`、`retrieval/support/EvidenceSelector`、`qa/support/{CitationValidator,QaPromptBuilder,QaTurnStateMachine,QaQuotaRules,QaTokenEstimator}`；`docs/subsystems/rag-engineering.md` 记录迁移 `V029/V030`、接口、状态、配置与安全契约。E08 仅做页面接线与安全渲染，不改变后端授权、证据或引用规则；E09 复用 `COMPLETED` 业务结果口径扩展反馈与统计。
- 已实现解析组件（M3-E04 #98）：`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/indexing/parser/`。入口 `MaterialDocumentParser.parse(ParseInput, ParseLimits)` 只接收已授权文件名与字节（不接收路径或 URL），输出不可变 `ParsedMaterial`（原文单元、切片、预览、覆盖、告警、Office 信号），失败抛 `MaterialParseException(ParseFailureCode)`；不访问数据库、网络或模型。
- 已实现索引执行（M3-E06 #100）：`indexing/service/`（`IndexJobWorker`、`IndexJobClaimService`、`IndexJobRunner`、`IndexPublishService`、`IndexingEmbeddingSpaceSwitchSupport`、`IndexPurgeHook`、`RagIndexServiceImpl`、`IndexCourseStateService`）与 `indexing/support/`；`docs/subsystems/rag-engineering.md` 记录部署、配置、错误码与接口契约。
- XML SQL：`backend/learnloop-system/src/main/resources/mapper/ai/`（E03 位于 `material/`，E06 位于 `indexing/`，E07 位于 `retrieval/` 与 `qa/`）
- 控制器：`backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/{web,mobile}/`（路由规划 `/api/web/**`、`/api/mobile/**`；E03 已实现 `WebCourseMaterialController` 与 `MobileCourseMaterialController`，E06 已实现 `WebCourseRagIndexController`，E07 已实现 `WebCourseQaController` 与 `MobileCourseQaController`；E06 进度组件已由 E08 接入课程资料页，E07 问答 API 已由 E08 接入 Web/H5 问答页面）
- 前端（M3-E05 #99）：Web 模型配置位于 `web/src/{types/aiModel.ts,api/aiModels.ts,utils/aiModelForm.ts,components/ai/,views/SystemAiModelsView.vue}`；Web 资料位于 `web/src/{types/material.ts,api/materials.ts,utils/materialFiles.ts,utils/pdfPreview.ts,components/materials/,views/GlobalMaterialsView.vue,views/courses/CourseMaterialsView.vue}`；Mobile 资料位于 `mobile/src/{http/,api/materials.ts,store/mobileMaterials.ts,components/MobileMaterialTab.vue,pages/course/detail.vue,pages/course/material-detail.vue,utils/pdfPreview.ts}`；PDF.js 本地资源由两端 `vite.config.ts` 复制至构建产物 `vendor/pdfjs/`，无外部 CDN。

## 待补充（业务开发落地后）

- 实际启用的 Embedding 模型、实测维度、切片参数与各向量空间的阈值校准结果。
- 越权检索与无依据拒答测试命令。
