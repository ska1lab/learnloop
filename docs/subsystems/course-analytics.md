# M2 学情统计与数据隐私

> **M2.4 T10（#80）实时学情统计与学生个人概览，T11（#81）P0 归档快照、升级补建与归档读取，以及 P1 北京时间趋势、教师待关注线索与受控四表导出均已实现**。V020 仅补充 `course:analytics:query`（教师）与 `course:analytics:me`（学生）权限种子；V021 创建快照两表与不可变触发器，不改变权限；V022 仅新增 `course:analytics:export` 并授予教师（`ON CONFLICT DO NOTHING`，不授管理员、学生或通配符），教师权限增至 40 项、管理员 14 项、学生 14 项，导出接口同时要求 `course:analytics:export` 与 `course:analytics:query`。M2.4 按单门课程展示学习行为和任务执行进度。学生自主标记完成不能证明知识掌握程度。M2 不生成成绩、能力等级或学生排名，不提供跨课程、跨学院或全平台教学排名。

## 统计范围

进行中的课程按当前有效学生统计，即账号启用且在该课程中处于正常成员状态的学生。教师在成员管理中可查看各成员状态。已退课、被移除或账号禁用的学生不计入当前人数、分子或分母，历史记录单独筛选。重新加入或账号重新启用后，按[成员资格](course-members.md)和[个人应完成范围](course-tasks.md#发布范围与中途入课)判断。

草稿和已撤回任务不参与当前统计。学生看得到的任务未必计入本人的必做范围。[历史补学](course-tasks.md#发布范围与中途入课)单列，不计入必做分子或分母、逾期、待办或选做参与率。筹备中无教学进度；已归档课程默认读取本课最新归档快照，不再计算实时值；只有确实缺少可用快照或本人不在该快照统计范围内时，学情接口才在完成授权后返回 `200601`（该课程统计批次暂不可用），页面显示“统计批次暂不可用”，不展示实时值或零值。

### 完成率与选做参与率

每名学生每项应完成的必做任务计一个人次。按时完成、逾期完成和无截止时间的已完成均计为完成。按原始数量计算，百分比显示一位小数。分母为零显示“暂无数据”。权限失败或查询失败应明确提示，不能显示成无数据。

| 指标 | 分子 | 分母 |
| --- | --- | --- |
| 个人必做完成率 | 本人已完成的应做任务数 | 本人应完成的必做任务数 |
| 单项必做任务完成率 | 应做该任务且已完成的学生数 | 应做该任务的学生数 |
| 课程必做完成率 | 全课程已完成的必做任务人次 | 全课程应完成的必做任务人次 |
| 单项选做任务参与率 | 完成该任务的有效学生数 | 当前有效学生数 |

例如，三名学生的完成情况依次为 2/2、1/2、0/1，合计 3/5，课程必做完成率为 60.0%。选做任务单独统计，不参与必做和逾期指标。

### 截止与逾期

仅统计本人应完成且已到期的必做任务。以下四项指标共用这部分应完成人次作分母，延期和撤销后的判定见[截止时间与个人进度](course-tasks.md#截止时间与个人进度)。

| 指标 | 分子 |
| --- | --- |
| 按时完成率 | 截止时间内已完成的人次 |
| 逾期完成率 | 超过截止时间后完成的人次 |
| 逾期未完成率 | 逾期仍未完成的人次 |
| 已截止任务完成率 | 按时完成与逾期完成人次之和 |

例如，100 个已截止的应完成人次中，70 个按时完成、10 个逾期完成、20 个逾期未完成，对应四项指标依次为 70.0%、10.0%、20.0%、80.0%。概览中的逾期未完成**人数**按学生去重。

### 知识点关联任务完成率

先筛选与该知识点关联的必做任务，再按个人任务数或课程任务人次计算完成率。综合任务分别计入各关联知识点，汇总到章节或整门课程时按[教学要素关联规则](course-knowledge.md#教学要素关联)去重。同一学生完成一项同时关联三个知识点的任务，在共同上级章节和课程中各计一次。

### 实时统计实现（T10 #80）

- 统一规则由 [AnalyticsRules](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsRules.java) 与 [AnalyticsCalculator](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsCalculator.java) 计算，SQL 只读取“当前有效学生 + 已发布未删除任务 + `course_task_assignment` LEFT JOIN `course_task_progress`”基线，过滤条件始终先于聚合。当前有效学生为 `member_role='STUDENT'`、`member_status='ACTIVE'` 且账号启用未删除；退出、移除、禁用账号归入历史分组。
- 每个成功响应都包含 `meta`：`source` 取 `LIVE`、`ARCHIVE` 或 `UPGRADE_BASELINE`，`asOf` 为统计时点（实时在请求开始时取一次，归档为归档时点，升级补建为实际采集时点），`metricVersion` 固定 `M2.4-v1`，`snapshotId` 为快照批次 ID（实时为 `null`）；快照响应另带 `archivedAt`、`capturedAt` 与 `sequenceNo`。来源仅由服务端决定。实时查询在只读 `REPEATABLE READ` 事务内完成；快照查询读取快照头与明细 JSONB，不读当前成员名、任务名或知识点名。
- 统一事实集（`AnalyticsDataset`）由实时加载器或快照加载器构造，现有四视图、Mobile `/me`、趋势、待关注与导出共用同一口径，不另造公式。到期判定复用 `CourseTaskRules.isPastDue`（当前任务 `due_at + 1 分钟` 为逾期起点），延期后按当前 `due_at` 重算；到期必做人次为必做、有截止且 `asOf` 已逾期的当前统计对。五项状态分布（未逾期且未完成、按时完成、逾期完成、逾期未完成、无截止且已完成）对全部有效必做人次不重不漏；逾期学生数按去重学生 ID。
- 选做参与率分母为当前有效学生总数；历史补学与选做均不进入必做完成率、逾期指标或状态分布。学生列表从当前有效学生 LEFT JOIN 统计对，未打开任何任务的学生仍展示且完成率为 `null`。历史学生明细仅返回本课程曾为学生者的已记录任务，标明 `includedInCurrentStats=false`，不计入当前统计。
- 知识点统计按任务关联节点逐点计数，向上汇总到祖先章节及课程时按 `(taskId, studentId)` 去重；保留仍被已发布任务引用的停用节点并标记状态。所有接口只读，不写 `last_viewed_at`、进度、事件或安全审计；仅越权拒绝仍记录 `COURSE_ACCESS_DENIED`，查询/数据库故障及快照 JSON 内容损坏或反序列化失败统一 `503`（不降级为实时值，导出不生成文件且不留审计）。

## 教师端看板

#80 接入四视图（实时与归档快照共用），#81 P1 接入趋势（`trend`）、待关注线索（`attention`）与导出（`export`）。`GET W/analytics/snapshots` 返回本课快照批次与默认批次，Web 学情页提供批次选择器与来源标注：`LIVE` 为实时统计；`ARCHIVE` 为归档冻结快照；`UPGRADE_BASELINE` 明确显示“升级时补建 · 采集于 …”，不冒充原始归档时点数据。批次列表加载失败时显示明确错误与重试入口，不把失败当作空列表，也不在归档课程或批次状态未知时提供实时作为兜底选项。

Web 学情追踪提供课程选择器，默认进入课程概览。

| 视图 | 内容 |
| --- | --- |
| 课程概览 | 当前有效学生人数、已发布任务数（必做/选做）、必做完成率、逾期未完成人数（去重）、到期的四项比例、五类状态分布与完成率较低的必做任务（前 5，仅分母大于 0）；含独立请求的每日完成趋势（7/14/30 天或自定义）及受权限控制的导出入口 |
| 任务分析 | #80 实时视图：已发布任务分页，支持 `requirement=REQUIRED\|OPTIONAL` 与关键词筛选；必做展示完成率及截止四项人次/比例与逾期人数，选做单列参与率且无逾期指标 |
| 学生分析 | `scope=CURRENT\|HISTORICAL`（默认 `CURRENT`）分页与关键词筛选；当前行展示必做完成率、逾期未完成数、选做/历史单列计数，以及实时 `LIVE` 下学生自愿共享的当前计划进度 `planProgress`（完成数/总数/百分比；`null` 显示“未共享”，共享无计划项时百分比为空显示“—”）；快照/历史行既不读取共享表也不把空值显示为“未共享”（显示“—”），历史行标明未计入当前统计；学生明细 Sheet 展示待完成必做任务（含逾期标记）或历史已记录任务。子页签“待关注线索”按固定规则展示可核对依据与相关任务。学情页新增“班级摘要”页签，仅教师可审核/编辑/确认 M2 本课班级聚合生成的内部摘要并查看最近已采纳结果，摘要不进入学生视图、快照或导出 |
| 知识点分析 | #80 实时视图：未删除节点与章节（含停用状态及标记）、完整路径、必做/选做关联任务数、涉及当前学生数及去重必做完成率，横向进度条仅展示任务完成率 |

每日任务完成人次折线图（Web 概览与 H5 本人进度）共用同一趋势规则（[AnalyticsTrendRules](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsTrendRules.java)）：按统一数据集中当前有效完成记录（`completed=true` 且存在 `completedAt`）的当前完成日期归集到北京时间自然日，不含历史补学、已撤回任务、已退出当前统计学生或未完成记录；计数只取 `completedAt` 所在日期，不读事件表累加，撤销后不再计原日期，再次完成只计新完成日期所在北京日。每天按 `[北京零点, 次日北京零点)` 对应 UTC 左闭右开窗口归集，区间内无完成日期补 `0`。时间范围支持最近 7、14（默认）、30 天及自定义 `from/to` 闭区间（最多 366 天）；预设范围以统计时点 `asOf` 的北京日期为结束日（实时为请求时点，归档/基线为快照统计时点），避免之后打开归档课只看到空白。趋势接口为独立只读查询，切换范围不重算、不重拉概览，全课程完成率与统计范围不受区间影响；Web/H5 仅用折线与数据点，不绘制面积图或预测线。H5 趋势缓存按“课程 + 规范化查询（range 或 from/to）”区分；页面保持打开且概览来源/批次/统计时点变化（例如归档或恢复）时，趋势按当前所选范围自动重拉，避免旧 `LIVE` 结果与归档事实并存。

必做任务状态环形图划分为未逾期且未完成、按时完成、逾期完成、逾期未完成、无截止时间且已完成。未设置截止时间且未完成的任务归入第一类，每个应完成人次只落入一类。

### 待关注线索（#81 P1 已实现，仅教师端）

`GET W/analytics/attention` 沿用 `course:analytics:query`、当前教师资格与来源/`snapshotId` 解析规则：实时按当前有效学生，归档按快照冻结事实。只读，不修改任何数据、不写提醒/教学事件/安全审计（越权拒绝仍记 `COURSE_ACCESS_DENIED`），不提供 Mobile 接口。规则由 [AnalyticsAttentionRules](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsAttentionRules.java)（`ruleVersion=M2.4-attention-v1`）纯函数实现，所有边界均以统一数据集的 `asOf` 比较：

| 规则码 | 展示标签 | 固定触发条件 |
| --- | --- | --- |
| `OVERDUE_REQUIRED` | 存在逾期必做任务 | 本人应完成的必做任务中，至少 1 项逾期未完成 |
| `MULTIPLE_OVERDUE_REQUIRED` | 多项必做任务逾期 | 本人应完成的必做任务中，至少 3 项逾期未完成 |
| `LOW_DUE_COMPLETION` | 已截止必做任务完成率偏低 | 本人应完成且已截止的必做任务分母 ≥ 5，且“按时 + 逾期完成”人次 / 分母严格小于 60%；用原始整数交叉相乘比较，恰为 60% 不触发，不使用一位小数显示值判断；未到期、无截止、选做、历史补学不进分母 |
| `LONG_UNVIEWED_REQUIRED` | 长期未查看待完成必做任务 | 存在待完成必做任务，学生当前 `joinedAt` 不晚于 `asOf - 7 天`、该分配 `assignedAt` 不晚于 `asOf - 7 天`，且 `lastViewedAt` 为空或不晚于 `asOf - 7 天`；边界时刻算“已满 7 天”，最近 7 天看过该任务或已完成不触发 |

每行仅返回最小身份（`userId/username/realName/className`）与命中的规则列表；规则含可核对依据字段（逾期数、`dueRequiredDenominator/dueCompletedCount/dueCompletion`、`joinedAt/sevenDaysBeforeAsOf`）及 `relatedTasks`（任务 ID、标题、类型、优先级、截止、`overdue`、`assignedAt`、`lastViewedAt`），按固定顺序列出。同一学生可同时命中多条规则；未命中者不进入名单；行按学号、`userId` 稳定排序，仅作关注线索，不合并为风险分、不排序为能力等级、不预测能力或评价学习态度，不自动发送警告。M4 [教师摘要](agent-workflow.md)仅取班级聚合统计，不读取个人线索或计划共享数据。

## 学生端与数据可见范围

Mobile H5 仅展示本人在所选课程的学习概览，包括必做完成率、必做与选做情况、按时完成和逾期完成及未完成数量、本人每日完成趋势（7/14/30 天或自定义）、即将截止的任务、知识点关联任务进度；归档课程展示本人归档快照事实与来源标注，趋势以快照 `asOf` 的北京日期为锚。学生看不到其他学生的姓名、记录、排名和教师待关注线索，也没有导出入口。

**T10（#80）、T11 P0 与 P1（#81）已实现**：`GET /api/mobile/courses/{courseId}/analytics/me` 仅从登录会话确定学生，不接受 `studentId` 参数；进行中返回本人实时数据，归档课程读取最新快照中的本人记录（仅当本人在归档时属于当前统计学生，否则返回 `200601`，不制造零值），每次读取前仍校验当前课程资格与账号状态。响应仅含本人当前必做完成率与未完成数、到期四项计数（不返回逾期人数与课程级聚合）、选做/历史单列计数、按 `dueAt` 升序且仅含未逾期的即将截止必做任务（最多 5 条）与各关联知识点的任务进度 `completedCount/totalCount/percent`（`percent` 无必做对时为 `null`；仅任务执行进度，无掌握度）。H5 [MobileProgressTab.vue](../../mobile/src/components/MobileProgressTab.vue) 已替换课程详情“进度”页签占位，顶部固定文案“仅本人任务执行进度，不代表知识掌握程度，不含同学数据或排名。”；归档与升级补建来源按同一规则标注（升级补建显示“升级时补建 · 采集于 …”）；课程详情页在页面显示（含从任务详情返回）、窗口聚焦与 `visibilitychange` 时重新加载，切换课程取消迟到响应；`403` 通知课程页清理对应缓存并回到无权态，确实无可用快照的 `200601` 显示专属提示且不展示实时值，`503` 可重试；加载与刷新均不写查看、进度或审计。

所有查看、筛选、明细及导出均须通过[双重权限判定](auth-permission.md#双重权限判定)和资源可见性校验。负责人和协作教师仅可查看自己授课范围内的必要数据。独立管理员无教学数据访问权，教师兼任管理员也不扩大教学范围。账号管理和安全审计沿用 M1 的授权边界。

| 数据 | 学生本人 | 本课程教师 |
| --- | --- | --- |
| 姓名、学号和必要班级信息 | 可见 | 可见 |
| 任务完成状态与时间、是否查看、最近查看时间、知识点关联任务进度 | 可见 | 可见 |
| 完成与撤销操作历史 | 可见 | 仅必要追溯 |
| 每次查看的完整行为日志 | 默认不展示 | 不可见 |
| 后续作业提交与教师评价 | 可见 | 授权范围内可见 |
| 私人笔记、错题内容、完整 AI 问答、完整个人学习计划 | 仅本人可见 | 不可见 |
| 后续学习计划执行进展 | 可见 | 仅按[当前计划授权](agent-security.md)展示必要进度 |
| 课程学情四表导出（不含笔记、错题、问答或完整行为日志） | 不可导出 | 需同时具备 `course:analytics:query` 与 `course:analytics:export` |

## 归档与恢复

**T11 P0（#81）已实现归档快照、升级补建与归档读取**。数据库迁移 V021 建立 `course_analytics_snapshot` 与 `course_analytics_snapshot_detail`，并用触发器拒绝 `UPDATE`/`DELETE`，使快照批次不可变且不随会话或审计清理删除。正常归档在[课程归档](../adr/0006-course-archive-snapshot.md)同一事务内写入 `ARCHIVE` 快照：课程行锁保证与完成/撤销/发布/撤回/移除及归档并发串行；快照写入或明细写入失败会抛出让课程状态、邀请码关闭、快照与课程审计全部回滚，不遗留半个头或空明细。空课程仍写入快照头、零计数与 `percent=null` 的零分母比例，不生成伪造比例或明细行。每份快照记录归档时间、操作人、统计口径版本、参与统计的学生、有效任务及个人应做范围、课程整体指标、各任务完成情况、个人进度和知识点关联任务统计；归档后发生的账号状态、名称或任务变化不改写当时数据。

启动时幂等补建扫描仍为 `ARCHIVED` 且缺少任何快照的存量课程，每课独立事务、锁课程行并重查后以 `UPGRADE_BASELINE` 写入序号 1：`actor_user_id` 为空，`archived_at` 仅沿用课程已有的归档时间（可空），`captured_at` 为实际采集时刻；不推断原归档人，也不把当前数据伪造成原始归档结果，失败仅记脱敏日志待下次启动重试。补建器在演示课程数据初始化之后运行（`@Order(30)`），演示数据中的归档课程同样可得到明确的升级基线。

读取解析规则：`ONGOING` 默认返回 `LIVE`，显式 `snapshotId` 时只读本课历史快照；`PREPARING` 仍返回 `200002`；`ARCHIVED` 默认返回最新序号快照（`ARCHIVE` 或 `UPGRADE_BASELINE`），显式 `snapshotId` 可选旧批次，没有任何快照时仍返回 `200601`。所有读取先校验当前教师成员、账号与角色资格，再校验批次归属；跨课 `snapshotId` 返回 `403` 并记录 `COURSE_ACCESS_DENIED`，本课不存在的批次返回 `200601`。恢复课程后默认回到实时 `LIVE`，旧批次只能显式选择；再次归档生成下一序号的新批次并保留历次版本。快照读取不写查看时间、进度或审计。

## Excel 学情导出（#81 P1 已实现）

仅当前负责人和协作教师，接口同时要求 `course:analytics:export`（V022 仅授教师）与 `course:analytics:query`，服务层仍校验课程成员资格与状态/来源解析。`POST W/analytics/export` 请求体严格为 `{ snapshotId?: string | null, confirmed: true }`：未知字段、缺少确认或 `confirmed` 非布尔 `true`、`snapshotId` 非正整数字符串或 `null` 均 `400` 且不生成文件。`source` 规则与读取一致：进行中默认实时，归档默认最新快照，可显式选本课旧批次，恢复后默认实时；跨课批次 `403` 并审计。Web 二次确认弹窗展示课程/教学班、来源与批次、归档或采集时间、四张表名称及提示“含学生学号姓名和任务执行统计，不含笔记、错题、问答或完整行为日志”；取消不发请求，用户确认后才调用导出。

交付顺序由 [AnalyticsExportService](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsExportService.java) 控制：只读 `REPEATABLE READ` 事务取统一数据集 → 内存生成工作簿 → 独立 `REQUIRES_NEW` 事务写 `COURSE_ANALYTICS_EXPORTED` 严格审计并提交 → 控制器才设置 `Content-Type`（XLSX）、`Content-Disposition`、`Content-Length`、`X-Content-Type-Options: nosniff` 并写出字节（`Cache-Control: no-store` 从方法开始即设置）。任一步失败均返回 JSON 错误且不出现 XLSX 头或文件字节：生成失败返回 `500`“生成导出文件失败，未导出文件”；审计失败返回 `503`“导出审计写入失败，未导出文件”。审计只记导出人、课程、时间、来源、快照/批次、固定范围与各表行数（白名单：`source`、`snapshotId`、`sequenceNo`、`metricVersion`、`scope`、`overviewRowCount`、`studentRowCount`、`taskRowCount`、`knowledgeRowCount`、`courseId`、`courseNo`、`action`），不记任何表格内容；导出不产生教学事件，不改快照、进度或查看时间。文件名 `course-analytics-<courseId>-live.xlsx` 或 `course-analytics-<courseId>-snapshot-<snapshotId>.xlsx`。生成器为 [AnalyticsExportWorkbookGenerator](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsExportWorkbookGenerator.java) 与 [AnalyticsExportWorkbook](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsExportWorkbook.java)，文本安全由 [SpreadsheetTextSafety](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/SpreadsheetTextSafety.java) 统一处理。

| 工作表 | 内容 |
| --- | --- |
| 课程概览 | 课程信息、统计时间、整体指标和统计口径 |
| 学生学习进度 | 学号、姓名（必要时另列班级）、应完成数、已完成数和逾期数 |
| 教学任务分析 | 任务名称、类型、发布时间、截止时间和完成率等适用指标 |
| 知识点分析 | 知识点完整路径、关联必做/选做任务数、去重后的任务完成率 |

四张表固定为 `课程概览`、`学生学习进度`、`教学任务分析`、`知识点分析`，全部只来自同一 `AnalyticsDataset`，与页面/快照口径一致。所有学号、姓名、班级、任务名、知识点路径等文本按字符串单元格写入，学号列与文本列设 `@` 文本格式，绝不转数字或公式，不生成外部链接、宏或公式；统一文本安全函数对以 `=`、`+`、`-`、`@`、制表、回车或换行开头的文本前置单引号中和，原本的数值计数仍写数值。学号 `0020231001` 往返读取仍为原串。禁止导出私人笔记、错题、问答记录、联系方式和完整行为日志。论文与答辩材料使用虚构或脱敏数据。

## 接口与代码索引

- 后端：控制器 [WebCourseAnalyticsController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseAnalyticsController.java)（概览、任务、学生分页、学生明细、知识点、快照列表、趋势、待关注与导出）与 [MobileCourseAnalyticsController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileCourseAnalyticsController.java)（`/me` 与 `/me/trend`）；服务 [CourseAnalyticsServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/CourseAnalyticsServiceImpl.java)、[MobileCourseAnalyticsServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/MobileCourseAnalyticsServiceImpl.java) 与 [AnalyticsExportService](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsExportService.java)；规则 [AnalyticsRules](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsRules.java)、[AnalyticsCalculator](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsCalculator.java)、[AnalyticsTrendRules](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsTrendRules.java) 与 [AnalyticsAttentionRules](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsAttentionRules.java)；数据集加载 [AnalyticsDatasetLoader](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsDatasetLoader.java) 与 [AnalyticsDatasetResolver](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsDatasetResolver.java)；快照写入 [CourseAnalyticsSnapshotWriter](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/CourseAnalyticsSnapshotWriter.java)、归档 hook [CourseAnalyticsArchiveHook](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/CourseAnalyticsArchiveHook.java) 与升级补建 [CourseAnalyticsBaselineBackfillService](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/CourseAnalyticsBaselineBackfillService.java)；工作簿生成 [AnalyticsExportWorkbookGenerator](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsExportWorkbookGenerator.java)、[AnalyticsExportWorkbook](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/AnalyticsExportWorkbook.java) 与文本安全 [SpreadsheetTextSafety](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/SpreadsheetTextSafety.java)；查询 [CourseAnalyticsMapper.xml](../../backend/learnloop-system/src/main/resources/mapper/course/CourseAnalyticsMapper.xml) 与 [CourseAnalyticsSnapshotMapper.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/mapper/CourseAnalyticsSnapshotMapper.java)。
- Web：[CourseAnalyticsView.vue](../../web/src/views/courses/CourseAnalyticsView.vue) 四个页签（课程概览/任务分析/学生分析/知识点分析）与快照批次选择器 [AnalyticsSnapshotSelector.vue](../../web/src/components/courses/analytics/AnalyticsSnapshotSelector.vue)，概览内独立趋势面板 [CourseAnalyticsTrendPanel.vue](../../web/src/components/courses/analytics/CourseAnalyticsTrendPanel.vue)，学生分析内待关注线索面板 [CourseAnalyticsAttentionPanel.vue](../../web/src/components/courses/analytics/CourseAnalyticsAttentionPanel.vue)，受控导出确认弹窗 [CourseAnalyticsExportDialog.vue](../../web/src/components/courses/analytics/CourseAnalyticsExportDialog.vue)，以及 [GlobalAnalyticsView.vue](../../web/src/views/GlobalAnalyticsView.vue) 选择授权课程后进入课程学情；共用元数据条、比例条、四面板与学生明细 Sheet。归档课程默认加载最新快照，实时/归档/升级补建来源分别标注，切换批次/课程/页签会取消旧请求并丢弃迟到响应并把批次传给现有视图、趋势、待关注与学生明细。趋势切换 7/14/30 或自定义只重拉趋势并取消迟到响应，不重算或重拉概览；批次列表加载失败显示错误与重试且不误显示选择器。待关注仅在选到该子页签时拉取，展示固定规则、数值/时间依据与相关任务，不使用评价或预测措辞。导出入口仅在有查询与导出权限且概览已加载时显示，快照批次选择同时作用于导出；无权限直达 `403` 走课程禁止访问态。接口与路由要求 `course:analytics:query`，导出另要求 `course:analytics:export`。`403` 进入课程禁止访问态，`200601`（无可用快照或批次不存在）/`200002` 显示专属不可用态，`503` 可重试，零分母比例显示“暂无数据”；导出失败保留弹窗并显示错误、不下载文件，审计/生成失败不产生文件；实时导出回退文件名带 `-live.xlsx`。
- Mobile：`mobile/src/api/courseAnalytics.ts`、`mobile/src/store/mobileAnalytics.ts`（概览按课程缓存，趋势按课程与规范化查询缓存；概览与趋势独立状态/请求序号、丢弃迟到响应与错误分类，按课程清理时清除该课全部趋势查询缓存）、`MobileProgressTab.vue` 与独立趋势组件 [MobileAnalyticsTrendPanel.vue](../../mobile/src/components/MobileAnalyticsTrendPanel.vue)。趋势接口 `GET /api/mobile/courses/{courseId}/analytics/me/trend` 仅本人，无 `studentId`/`snapshotId` 参数，范围 7/14/30/自定义；切换范围或重试只重拉趋势，不清空、不重载概览，任一失败（含 `403` 清理对应缓存）不影响其他课程或概览状态；SVG 仅折线与数据点，无面积或预测线；无同学信息、待关注线索或导出入口。归档课程展示本人快照及来源标注，仅缺可用快照或本人不在归档统计范围时提示不可用；概览来源/批次/时点变化时保持页面挂载并重拉当前范围趋势；仅 H5 验收，不构建原生 App 或小程序。
