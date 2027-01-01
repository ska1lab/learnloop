# M2 Web 与 Mobile H5 交互设计

> **M2.1 课程与成员界面、M2.2（#75–#76）Web/H5 知识点管理/导入/学习导航、M2.3 T07–T09（#77–#79）Web 任务管理/已发布任务跟踪与 H5 学习首页/任务执行/更新同步、M2.4 T10（#80）Web 学情四视图与 H5 本人学习概览、T11（#81）P0 归档快照展示与升级补建标注及 P1 趋势、待关注线索与受控导出均已实现**。对应位置不展示占位结果或虚构数字。
>
> **M5.1 已实现（#150）**：Mobile H5 个人中心（「我的」）移除“暂未开放/待开发”占位，将「课程笔记」「错题本」「学习计划」接入权限过滤与实时选课分流（单门可访问课程直达、多门显式选课并区分进行中与已归档只读、无课程引导前往课程页加入、失权/失败不残留旧课数据且丢弃迟到响应）；`learning-records.vue` 支持白名单 `?tab=NOTE|MISTAKE` 查询参数与归档只读横幅。Web 侧栏与工作台移除集中「人工确认队列」入口，`/agent-teacher` 接入授权课程引导页 [TeacherAssistantView.vue](../../web/src/views/TeacherAssistantView.vue)（只读导航至课程任务、已发布任务批改与班级摘要，显式说明无课、无权、归档与 AI 停用且手动路径可达，仅对教师开放并拦截独立管理员），旧地址 `/agent-approvals` 重定向至 `/agent-teacher?from=approvals` 并展示收敛说明，`PlaceholderView.vue` 已清理；`CourseTasksView.vue` 与 `CourseAnalyticsView.vue` 支持白名单 `?status=` / `?tab=` 初始视图参数。
>
> **M5.2 2A 已实现（#152）**：Mobile H5 任务详情在本人可写课程且存在未失效的已发布评价时显示「记为错题」，跳转仅传课程/任务 ID 与固定标记；学习记录页一次性消费来源并复核任务详情后打开空白错题表单，进入不保存、不调用模型、不写日志或本地存储，保存前再次复核，冲突或退课/跨课/归档均 fail-closed。契约与验证见[统一学习记录](agent-learning-records.md)。
>
> **M5.2 2B 已实现（#152）**：任务详情「查看学习计划」与学习记录页「进入学习计划」均仅跳转 `study-plan?courseId=<id>`；计划页不默认勾选错题、不发送笔记、不自动调用模型，无计划可手建或授权生成，已有计划可查看或授权调整，可核对理由与差异后确认/拒绝，拒绝或来源失效不改原计划。新计划默认不共享，开启后教师 Web 学情仅见进度，撤销后刷新不可见。契约与验证见[七天学习计划](agent-study-plan.md)。
>
> **M5.5 5B/5C/5D 已实现（#163）**：Web 教师工作台接入待批改作业汇总与批改直达（区分零待批改、无批改权限、加载失败，返回工作台刷新后数量与批改列表一致）；Mobile H5 首页接入本人近期已发布反馈（多课程、同名任务、评价修正原地更新、归档标识、下拉/返回刷新、撤权清空与错误重试，不展示作答正文）；学生可从本课知识点详情按 `course:record:manage` 进入已按该知识点筛选的本人学习记录页，切换标签保留筛选，清除筛选恢复当前标签全部记录，空态可按现有权限预选知识点新建，归档只读，失效或跨课知识点返回既有错误且不泄漏记录。**5A（依据 J03 瓶颈优化检索并同口径对照）未实现、未验证**：前置 #157（M5.4）仍为 `ready-for-human` 且 4E 复测测量尚未产出，本阶段不引用或编造 4E 数据，不改变检索管线/索引精度，不将其标记为通过。脱敏验证记录见 [issue-163.json](evidence/issue-163.json)。
>
> **M4 MVP-02 已实现（#115）**：Web 任务编辑器增加完成方式选择（已发布冻结）与「批改作业」入口，`TaskGradingSheet` 支持按未提交/已提交/已评价筛选分页、逐份查看作答、手写反馈或 AI 反馈草案（生成/重新生成/拒绝/编辑后人工填分确认）、评分越界前端拦截及已发布评价修正提示；任务列表展示完成方式标签、发布预览展示完成方式。Mobile H5 任务详情对作业型任务展示一次文本提交确认弹窗、不可修改提示、提交后只读作答与完成时间、教师已发布评价（发布前不展示），底部固定按钮在作业提交后不可撤销，自主完成任务原按钮与撤销流程保持不变；待办/课程概览/知识点关联任务入口按完成方式显示“去完成/去提交”。真实浏览器/H5 端到端联调未运行，组件与页面逻辑由 Vitest 覆盖；源码 [TaskGradingSheet.vue](../../web/src/components/courses/TaskGradingSheet.vue)、[task-detail.vue](../../mobile/src/pages/course/task-detail.vue)。

## Web 教师与管理员端

### 导航与课程切换

保留现有侧边栏和工作台。课程管理组提供课程列表、教学任务和学情追踪。M2 将“任务与作业”暂称为“教学任务”。系统管理组增加课程异常交接，仅对拥有相应权限的独立管理员开放。

进入课程后，内容区提供课程概览、成员管理、知识点、教学任务、学情分析、课程设置六个入口。全局任务与学情入口提供课程选择器，复用课程内部页面。相关页面持续展示课程名称、教学班与学期。

- 通过路由或查询参数保留课程标识。刷新后重新校验访问资格，后端独立验证每次请求。
- 课程内操作绑定当前课程，创建后的任务不能更换所属课程。发布任务、批量导入及归档前再次显示目标课程。
- 离开有未保存内容的表单或切换课程前提示用户。确认切换后清除原课程的列表、筛选和详情，避免旧请求的迟到响应覆盖新课程内容。

### 工作台

| 业务身份 | 首页内容 |
| --- | --- |
| 普通教师 | 创建课程入口、进行中课程数、待发布草稿数、近期截止任务数、本人授课课程和近期教学安排 |
| 独立管理员 | 用户、在线会话、安全审计等授权入口，以及待异常交接课程数量 |
| 兼任管理员的教师 | 教师工作台下方增加授权范围内的系统管理快捷入口 |

正式工作台移除技术栈说明和开发联调信息。保留后端健康检查接口。普通教师首页已接入真实 `GET /api/web/teaching-overview`：展示进行中课程数、待发布草稿数、未来 7 天内近期截止任务数与本人授课课程，并在“近期教学安排”列出窗口内任务到期（含课程名、任务标题、北京时间截止、优先级/要求/类型徽章，可跳转教学任务）及课程开课/结课日期（`COURSE_START`/`COURSE_END`）；支持加载、空态（明确暂无安排）、失败重试（`503` 不显示伪造零值），切换课程或刷新时先清空旧值避免残留。M2.4 学情已落地，`analyticsReady` 为 `true`。**M5.5 5B**：工作台新增“待批改作业”区，展示 `pendingGradingCount` 与待批改任务列表（课程、任务标题、班级、待批改数、任务类型、截止时间），统计口径与批改列表 `submittedCount` 一致；任务链接进入任务编辑页并带 `?grading=1` 自动打开批改 Sheet 后移除该查询参数，从批改返回或点击刷新会重新读取统计与列表。`capabilities.gradingReady=false` 时仅显示无批改权限提示（不显示 0 或空态），`pendingGradingCount=null` 显示暂不可用；待批改数为 0 时显示明确空态；`503` 等加载失败显示错误与重试，不展示伪造零值。协作教师（`ACTIVE TEACHER`）计入，被移除教师、归档课程、撤回/草稿任务与跨课内容不计入。

### 课程列表与设置

- 使用预设封面的分页卡片。显示课程名称、教学班、学期、编号、状态和本人身份，按阶段接入学生人数与任务数。支持按名称、编号、教学班搜索，按学期、身份、状态筛选。优先展示进行中课程，已归档课程可单独筛选。M2 不提供卡片与表格切换。
- 创建和编辑复用右侧 Sheet，字段遵循[课程基本信息](course-loop.md#课程基本信息)。创建筹备课程后进入课程概览，引导添加成员、维护知识点和准备任务。教师可直接开启课程，无须完成全部引导项。
- 归档、恢复、删除和负责人转让集中在课程设置，执行前展示影响并二次确认。异常交接使用独立管理入口，遵循[负责人异常交接边界](course-members.md#负责人异常交接)。

### 成员管理

| 页签 | 主要操作 |
| --- | --- |
| 学生成员 | 表格支持在本课程已有成员中按姓名或学号搜索，按行政班级和状态筛选。单个添加弹窗要求完整学号，核对身份后确认。 |
| 教师团队 | 展示负责人和协作教师，按权限提供添加、移除、转让和退出操作。 |
| 成员变更记录 | 查看加入、退出、移除、重新加入及教师团队变更记录。 |

学生批量导入窗口依次提供模板下载、文件上传、结果核对及失败明细下载。[邀请码弹窗](../../web/src/components/courses/CourseInvitationDialog.vue)仅在开启或重置成功时完整展示并允许复制。关闭后只能查看掩码、状态与有效期，可重置或关闭邀请码。具体限制见[学生加入课程](course-members.md#学生加入课程)。

### 知识点管理

已实现 [CourseKnowledgeView.vue](../../web/src/views/courses/CourseKnowledgeView.vue) 与 [KnowledgePointImportDialog.vue](../../web/src/components/courses/KnowledgePointImportDialog.vue)：左侧为可搜索、展开和折叠的目录树，支持原生拖拽及上移/下移/移动弹窗操作，并可切换是否显示停用节点（显示停用计数）。工具栏提供受 `course:knowledge:import` 与可写状态控制的“导入 Excel”弹窗，依次支持下载 6 列标准模板、上传 `.xlsx`（5 MiB / 500 行）、树预览（`EXISTING`/`CREATE`/`SKIP` 徽章及冲突/跳过明细）与确认整批导入，更换文件或遇 `200803` 自动废弃旧预览并强制重做预览。右侧展示所选节点详情、完整路径、前置/后继知识点与已关联的教学任务列表。窄屏（`< lg`）下目录与详情单栏切换，详情顶部提供返回目录按钮。新增或编辑打开右侧 Sheet，前置知识点支持按名称与完整路径搜索多选。

Mobile H5 课程详情页「知识点」页签已接入 [MobileKnowledgeTab.vue](../../mobile/src/components/MobileKnowledgeTab.vue) 与独立详情页 [knowledge-detail.vue](../../mobile/src/pages/course/knowledge-detail.vue)：支持展开/折叠目录、按名称搜索（搜索态自动展开祖先并在节点下展示完整路径以区分同名知识点）、查阅属性及同课 `ACTIVE` 前置/后继关系并自由跳转（不锁定学习顺序），归档课程只读；详情页已接入“关联任务”卡片，展示已向本人开放的关联任务、范围/状态/优先级标签与北京时间截止时间并跳转任务详情，返回时刷新本人进度；未接入的资料与问答仅保留纯文本说明，不提供假入口或虚构数量。**M5.5 5D**：知识点详情仅对持有 `course:record:manage` 的学生显示“查看本知识点学习记录”入口（归档课程亦以只读方式进入），跳转学习记录页并携带 `courseId` 与 `pointId`；列表仅返回本课本人且关联该知识点的笔记/错题，顶部显示当前筛选与“清除筛选”，切换 NOTE/MISTAKE 标签保留筛选，清除后移除 URL 参数并恢复当前标签的课程全部记录。筛选下无记录时显示专属空态；课程可写且具备权限时“新建”预选该有效知识点，归档只读课程不提供新建或预选写入。跨课/不存在知识点返回既有 `403`，停用/已删除/非知识点或非法值返回既有 `400`（“请选择有效的本课知识点”），页面清空旧记录、保留可清除筛选项且不泄漏或串用他课数据。

### 教学任务与学情

- 教学任务采用表格与状态页签，支持按类型、必做或选做、截止时间和知识点筛选。创建与编辑使用独立页面，提供保存草稿和预览并发布操作。
- 发布前展示学生实际可见内容，突出课程、教学班、截止时间和发布范围。教师最终确认后发布。修改、撤回和复制遵循[教学任务规则](course-tasks.md)。
- **已实现（T09）**：[CourseTasksView.vue](../../web/src/views/courses/CourseTasksView.vue) 按状态与 `allowedActions` 展示动作：草稿为编辑/预览发布/删除；已发布为“纠错”（受限编辑）、撤回、复制为新草稿、进度与变更记录；已撤回仅保留复制、进度与变更记录且无编辑/发布按钮。操作成功后刷新列表并提示影响（撤回后学生不可见、复制未继承分配与进度）；版本/状态冲突（`200901`/`200402`/`200002`）刷新列表并保留明确错误提示。
- [TaskWithdrawDialog.vue](../../web/src/components/courses/TaskWithdrawDialog.vue) 打开时只读拉取进度汇总展示已分配/已完成人数；第一步必填撤回原因（≤500 字符），第二步展示完成人数与原因并二次确认；成功关闭并刷新列表，失败保留弹窗与输入并提示错误，冲突关闭/刷新并提示。[TaskHistoryDrawer.vue](../../web/src/components/courses/TaskHistoryDrawer.vue) 通过任务详情展示时间线事件（类型、版本、时间、操作者、撤回原因）及 `beforeData`→`afterData` 字段前后值对照表（北京时间格式化），已撤回含只读提示。
- [CourseTaskEditorView.vue](../../web/src/views/courses/CourseTaskEditorView.vue) 已发布模式将任务类型、必做/选做与知识点控件冻结为只读，截止时间仅允许保持或延后（`min` 为当前值，不提供清空）；客户端拦截空白标题/说明、缩短/清空截止及原无截止新增截止，`PATCH` 仅提交白名单字段（`version`、`title`、`instructions`、`learningObjective`、`estimatedMinutes`、`priority`、`dueAt`）；保存成功区分延期提示“不扩大原分配范围、保留历史完成记录”，`200901` 保留本地输入并提示重新加载；已撤回或归档课程显示只读提示与撤回时间。详情页可直接打开变更记录抽屉。
- 新增只读进度页 [CourseTaskProgressView.vue](../../web/src/views/courses/CourseTaskProgressView.vue)（路由 `/courses/:courseId/tasks/:taskId/progress`，权限 `course:task:progress`，课程工作区“教学任务”页签保持选中）：展示任务汇总（分配/完成/未完成/已查看人数、当前截止、撤回时间与只读徽章）、按完成状态与分配范围筛选、分页学生进度表（最小身份、成员状态、分配范围/来源/要求/原截止快照、完成/查看事实、服务端派生状态）；已撤回或归档课程显示只读追溯提示；页面不提供代标完成、撤销或修改学生进度入口；`403` 调用 `courseContext.markForbidden` 不展示学生数据，通用失败提供重试。
- **已实现（T10 #80 / T11 P0 #81 快照展示）**：[CourseAnalyticsView.vue](../../web/src/views/courses/CourseAnalyticsView.vue)（路由 `/courses/:courseId/analytics`，权限 `course:analytics:query`）提供“课程概览 / 任务分析 / 学生分析 / 知识点分析”四个页签，共用 [AnalyticsMetaBar.vue](../../web/src/components/courses/analytics/AnalyticsMetaBar.vue) 展示来源（`LIVE` 实时、`ARCHIVE` 归档冻结、`UPGRADE_BASELINE` 显示“升级时补建 · 采集于 …”且说明不代表原始归档时点、`asOf` 北京时间、口径版本 `M2.4-v1`、批次序号与快照 ID）；[AnalyticsSnapshotSelector.vue](../../web/src/components/courses/analytics/AnalyticsSnapshotSelector.vue) 在归档课程默认选择最新批次并可切换本课历史批次，进行中/恢复后默认选中实时并可显式选择旧批次；切换批次会取消旧请求并把批次 ID 传给当前视图与学生明细；`GET /analytics/snapshots` 非 `403` 失败时显示批次列表错误与重试，不把失败当成空列表，归档课程或批次状态未知时不显示/回退实时批次。`403` 走 `courseContext.markForbidden` 禁止访问态，`200601` 仅在无可用快照或指定批次不存在时显示“统计批次暂不可用”，不展示实时值或零值；`200002` 显示课程状态不可统计；`503` 可重试。原始方案中的 `AnalyticsRatioBar.vue`、[CourseAnalyticsOverviewPanel.vue](../../web/src/components/courses/analytics/CourseAnalyticsOverviewPanel.vue)、[CourseAnalyticsTasksPanel.vue](../../web/src/components/courses/analytics/CourseAnalyticsTasksPanel.vue)、[CourseAnalyticsStudentsPanel.vue](../../web/src/components/courses/analytics/CourseAnalyticsStudentsPanel.vue)、[CourseAnalyticsKnowledgePanel.vue](../../web/src/components/courses/analytics/CourseAnalyticsKnowledgePanel.vue) 与 [CourseAnalyticsStudentDetailSheet.vue](../../web/src/components/courses/analytics/CourseAnalyticsStudentDetailSheet.vue) 保持四视图与只读明细，快照读取同样只读且不回写当前数据。[GlobalAnalyticsView.vue](../../web/src/views/GlobalAnalyticsView.vue)（路由 `/analytics`，权限 `course:analytics:query`）复用课程选择器，仅列出本人有权的课程并进入课程学情页；独立管理员无入口且直达 `403`。T11 P1 已接入同一页面：概览 KPI 下方 [CourseAnalyticsTrendPanel.vue](../../web/src/components/courses/analytics/CourseAnalyticsTrendPanel.vue) 提供 7/14/30 天与自定义日期（闭区间，客户端先校验完整/格式/`from<=to`/跨度 ≤366 天）切换，独立请求趋势接口并带 AbortController 与序号丢弃迟到响应，切换范围/快照不重拉概览；以轻量 SVG 折线与数据点展示每日完成人次（无面积图、无预测线），零完成日显示 0。学生分析面板新增子页签“学生名单 / 待关注线索”[CourseAnalyticsAttentionPanel.vue](../../web/src/components/courses/analytics/CourseAnalyticsAttentionPanel.vue)，仅在切到线索页签时拉取 `/attention`，按批次/课程切换取消旧请求，展示规则标签、规则码、可核对数值/时间依据与相关任务表，使用中性可核对措辞（无评价/预测话术），无命中时显示空态。概览头仅在概览已加载且同时具备 `course:analytics:query` 与 `course:analytics:export` 时显示导出按钮；[CourseAnalyticsExportDialog.vue](../../web/src/components/courses/analytics/CourseAnalyticsExportDialog.vue) 展示课程/教学班、来源与批次、归档或采集时间、四张表名称与固定提示“含学生学号姓名和任务执行统计，不含笔记、错题、问答或完整行为日志”；取消不发请求，确认提交严格 `{ snapshotId, confirmed: true }` 且加载中防重复；成功后下载 `course-analytics-...xlsx`，失败保留弹窗显示错误且不下载、不关闭；`403`/禁止导出通知课程页进入禁止访问态；切换批次/课程关闭弹窗，切课重置学生子页签。快照批次选择同时作用于四视图、趋势、待关注与导出。

## Mobile H5 学生端

### 底部导航与学习首页

保留首页、课程、答疑、我的四个 Tab。首页替换工程说明，展示待完成、已逾期和课程数量、待办任务及我的课程。答疑在接入 RAG 前明确标注待开发。我的保留个人资料、修改密码和设备管理。M2 仅验收 H5。

首页汇总本人在有权访问的进行中课程中的待办，每项注明所属课程，并可直达任务详情。先展示逾期未完成的必做任务，再按截止时间从近到远展示有截止时间的其余必做任务。无截止时间的必做任务按优先级排列，选做任务另列。历史补学不进入首页待办和逾期提醒。后端返回排序后的必做与选做列表及 `ongoingCourseCount`、`pendingCount`、`overdueRequiredCount`，学生端通过 [mobileTasks.ts](../../mobile/src/store/mobileTasks.ts) 缓存并展示加载、失败重试与空态，支持下拉刷新；首页在页面显示时重新加载待办与课程，并监听 `visibilitychange` 在浏览器页面重新可见时调用 `loadHome()` 刷新最新任务数据（`onLoad` 注册、`onUnload` 移除）。`task.detail` 刷新回写列表/待办/近期任务缓存，不残留旧版本或旧截止值。

已实现 [index.vue](../../mobile/src/pages/index/index.vue) 与 [MobileTaskTab.vue](../../mobile/src/components/MobileTaskTab.vue)（课程「任务」页签），任务卡片与详情页 [task-detail.vue](../../mobile/src/pages/course/task-detail.vue) 均使用纯函数 [beijingTime.ts](../../mobile/src/utils/beijingTime.ts) 将 UTC 时间格式化为北京时间，不依赖设备时区；是否逾期、完成状态与进度版本一律采用服务端返回值。课程详情「概览」展示近期必做任务（未完成必做前 3 项），可跳转详情或“查看全部任务”切换至任务页签。任务卡片、近期任务与知识点关联任务统一复用 [MobileTaskUpdateBadge.vue](../../mobile/src/components/MobileTaskUpdateBadge.vue)：当 `updatedAfterPublish=true` 时显示“任务已更新”与北京时间最近更新时间。

**M5.5 5C**：首页新增“近期反馈”区，调用 `GET /api/mobile/feedback/recent`（无请求参数，身份仅取登录会话）展示本人已发布评价，按评价更新时间倒序；每条显示课程、班级、任务标题、分数、反馈、最近更新时间，以及 `version>1` 的“已修正”和 `courseStatus=ARCHIVED` 的“已归档”标识，修正后同一 `evaluationId` 原地更新且不保留旧条目。点击条目只带 `courseId` 与 `taskId` 进入任务详情（不携带反馈正文或评价 ID），首页不渲染作答正文或草案内容。支持加载态、明确空态（“暂无近期反馈”）、错误提示与重试；进入页面（包括从任务详情返回）、下拉刷新和 `visibilitychange` 恢复时重新加载，收到 401/403 等撤权响应立即清空旧反馈并显示无权/已离开课程提示。

### 课程与任务详情

课程列表区分进行中和已归档，右上角提供加入课程入口。[输入邀请码](../../mobile/src/components/CourseJoinModal.vue)后先预览、再确认加入。[切换输入或会话](../../mobile/src/composables/useCourseInvitationJoin.ts)会废弃原预览和迟到响应。加入成功刷新进行中列表并进入对应课程详情。课程详情展示教学班、学期和教师团队，不展示其他学生名单。退课放在更多操作中。

| 课程页签 | 内容 |
| --- | --- |
| 概览 | 课程简介、目标、教师团队与近期任务 |
| 任务 | 必做、选做、历史补学分别展示，提供完成状态与截止筛选。历史补学允许标记与撤销，不显示逾期。 |
| 知识点 | 可展开目录、名称搜索和[知识点详情](course-knowledge.md#学生端浏览) |
| 进度 | **已接入（T10 #80 / T11 P0 #81 归档快照 / T11 P1 趋势）**：[MobileProgressTab.vue](../../mobile/src/components/MobileProgressTab.vue) 展示[本人学习概览](course-analytics.md#学生端与数据可见范围)、归档本人快照与来源标注、[MobileAnalyticsTrendPanel.vue](../../mobile/src/components/MobileAnalyticsTrendPanel.vue) 本人每日完成趋势及知识点关联任务进度 |

在进行中的课程进入独立任务详情页时记录查看行为，列表展示与 `GET` 详情加载不计为查看；显式查看上报在首次加载详情成功后触发，从知识点返回重新进入详情时再次上报最近查看时间，同一任务并发上报去重。详情展示要求、截止时间、预计时长、说明、目标及可跳转的知识点。任务修改后显示“任务已更新”提示卡（最近更新时间与版本，提示以当前截止时间与状态为准且历史完成记录不变），卡片与标题同时展示更新徽标；延期后按服务器最新 `dueAt` 与派生 `progressState` 展示，不覆盖本人历史完成/撤销记录。任务详情监听 `visibilitychange` 在页面重新可见时静默刷新详情与服务端同步标记（`onShow` 刷新保留，`onUnload` 移除监听）。本人应做任务逾期时明确可补完成。历史补学标明“不计入必做进度”。底部固定主要操作（`position: fixed`）：标记完成直接提交，成功后同步更新任务列表、首页待办、近期任务与当前详情缓存；撤销须二次确认；提交期间禁用按钮防重复，遇 `200501` 自动刷新进度并提示，遇 `200402` 提示已撤回、清除详情/列表/待办/近期任务缓存并返回任务列表，遇 `200002` 切换为归档只读且停止写入，失去资格（`403`）清理对应缓存并提示。课程详情与知识点详情页同样在 `onLoad` 注册、`onUnload` 移除 `visibilitychange` 监听并在重新可见时刷新当前视图（详情/关联任务），同时保留 `onShow` 刷新。返回列表保留当前课程页签的筛选（`scope`/`completion`/`due`）与滚动位置：按 `courseId` 保存在 Pinia，页面滚动时记录，返回刷新列表时不清空旧数据，数据更新后恢复滚动；切换课程立即清空旧课程列表并用请求序号丢弃迟到响应。归档课程只读，不上报查看或修改进度。

### 学情进度页签（T10 #80）

课程详情「进度」页签已替换原占位，接入 [MobileProgressTab.vue](../../mobile/src/components/MobileProgressTab.vue) 与 `mobile/src/store/mobileAnalytics.ts`：顶部固定说明“仅本人任务执行进度，不代表知识掌握程度，不含同学数据或排名。”，仅展示本人必做完成率与分子分母、完成/未完成数、到期四项计数（不返回逾期人数）、选做与历史补学单列计数、即将截止未完成必做（最多 5 条，可跳转任务详情）与知识点关联任务 `x/y` 进度及进度条；不展示同学名单、有效学生总数、排名、课程级聚合或导出入口，不以“掌握度”指代进度。T11 P1 在必做概要与近期截止之间接入独立趋势面板 `MobileAnalyticsTrendPanel.vue`：支持近 7/14/30 天与自定义起止日期，调用 `GET .../analytics/me/trend`（无 `studentId`/`snapshotId`），以轻量 SVG 折线与数据点展示每日完成人次（无面积图/预测线），无完成日显示 0；趋势在 store 中按“课程 + 规范化查询”缓存并拥有独立加载/错误/序号状态，切换范围、重试或趋势 `403` 只影响趋势请求与趋势缓存（`403` 按课程清理全部趋势查询并通知课程页处理），不清空、不重载概览，也不影响其他课程；页面保持挂载时若概览来源/批次/统计时点变化（如归档/恢复），面板按当前所选范围自动重拉趋势；趋势请求带 `hideErrorToast` 并由面板展示加载、错误与重试。归档课程展示最新快照中的本人记录与来源标注（`ARCHIVE` 归档统计时点；`UPGRADE_BASELINE` 显示“升级时补建 · 采集于 …”、原课程归档时间如存在及不代表原始归档时点说明），仅当无可用快照或本人不在归档统计范围时返回 `200601` 并显示“统计批次暂不可用”（不显示实时值或零值）；`403` 无权态通知课程页清理该课程缓存并回到无权态，`503` 可重试与通用失败分离；零分母比例显示“暂无数据”。页面在课程页面显示（含从任务详情返回）、课程可见性恢复、窗口聚焦、切换回该课程与 `visibilitychange` 时刷新，离开或切课取消迟到响应；仅只读查询，不写查看时间、进度或安全审计。课程页 [detail.vue](../../mobile/src/pages/course/detail.vue) 在进度页或其余子视图返回 `403` 时同步清理 `mobileAnalytics`、任务与知识点缓存并进入禁止访问态。

知识点详情与任务详情双向联动：任务详情的知识点条目跳转知识点详情，知识点详情的关联任务跳转任务详情，任一入口完成/撤销后，经页面 `onShow` 刷新与共享缓存同步保证首页、课程任务列表、任务详情与知识点关联任务状态一致。

## 双端反馈与刷新

| 场景 | 处理 |
| --- | --- |
| 加载、空数据、请求失败 | 首次用骨架屏或局部加载反馈。无课程时按身份引导创建或加入。无知识点时向教师提供新增与导入入口，学生看到暂无内容。无任务时说明暂无已发布任务。失败明确提示并提供重试。 |
| 访问被拒绝 | 保留登录会话，清除对应失效数据。学生或协作教师被移出后停止该课程操作并返回或刷新可访问课程列表。 |
| 任务撤回、课程归档 | 任务撤回时提示并返回任务列表，立即清除该任务在详情、列表、待办与近期任务中的缓存，知识点关联任务在返回/刷新时重新拉取最新列表；课程归档时刷新状态并切换为只读。 |
| 版本冲突、重复提交 | 冲突时提示其他教师已修改，禁止静默覆盖；Web 已发布编辑冲突保留本地输入并提示重新加载；提交期间禁用操作按钮，后端保证幂等。 |
| 任务更新（T09） | 教师受限修改/延期后，H5 任务列表、待办、近期任务、知识点关联与详情显示“任务已更新”与最近更新时间，同步最新截止时间与派生状态；页面重新可见或详情重进时刷新。 |
| 学情不可用与隐私（T10 / T11） | Web 学情 `403` 清除课程数据并展示禁止访问态，`200601`（无可用归档快照或指定批次不存在）与 `200002`（课程状态不可统计）展示专属提示且不显示实时值或零值，`503` 提供重试，零分母比例显示“暂无数据”；归档/升级补建来源与批次在元数据条和批次选择器明确标注。趋势/待关注/导出失败分别有独立加载与错误重试/提示；导出失败不下载、不关闭弹窗。H5 进度页固定本人/非掌握度说明，`403` 清理对应课程缓存，归档展示本人快照与来源标注，仅确实无可用快照时 `200601` 提示不可用，趋势范围切换不清空概览且缓存按查询区分，概览来源变化时重拉当前范围趋势，迟到响应丢弃一致；Web 批次列表失败显示错误重试且不以实时冒充归档。 |

进入页面、重新获得焦点或从后台恢复时刷新关键数据和权限。成功操作后刷新受影响的数据，学生列表支持下拉刷新。M2 不引入 WebSocket 推送。

## 视觉与组件

Web 延续 shadcn-vue、Tailwind CSS v4 和现有品牌主题，按场景使用表格、分页、Sheet、独立表单、Toast、Alert 与确认对话框。H5 延续 WotUI v2、UnoCSS 和绿色主题，使用卡片、列表、分段筛选、独立表单、底部弹层、Toast 和 Dialog。Web 图表和拖拽组件在实现时按需选型，H5 优先轻量进度条和趋势图。

进行中与正常使用主题色，完成与成功用绿色，筹备和草稿用蓝色或中性色，即将截止用橙色，逾期和失败用红色，归档、撤回和停用用灰色。状态同时提供文字或图标。
