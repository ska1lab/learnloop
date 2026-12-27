# M2 学情统计与数据隐私

> **M2.4 T10（#80）实时学情统计与学生个人概览，以及 T11（#81）P0 归档快照、升级补建与归档读取已实现；T11 P1 趋势、待关注名单与受控导出仍待实现**。V020 仅补充 `course:analytics:query`（教师）与 `course:analytics:me`（学生）权限种子；V021 创建快照两表与不可变触发器，不改变权限。M2.4 按单门课程展示学习行为和任务执行进度。学生自主标记完成不能证明知识掌握程度。M2 不生成成绩、能力等级或学生排名，不提供跨课程、跨学院或全平台教学排名。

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
- 统一事实集（`AnalyticsDataset`）由实时加载器或快照加载器构造，现有四视图、Mobile `/me` 与后续趋势/待关注/导出共用同一口径，不另造公式。到期判定复用 `CourseTaskRules.isPastDue`（当前任务 `due_at + 1 分钟` 为逾期起点），延期后按当前 `due_at` 重算；到期必做人次为必做、有截止且 `asOf` 已逾期的当前统计对。五项状态分布（未逾期且未完成、按时完成、逾期完成、逾期未完成、无截止且已完成）对全部有效必做人次不重不漏；逾期学生数按去重学生 ID。
- 选做参与率分母为当前有效学生总数；历史补学与选做均不进入必做完成率、逾期指标或状态分布。学生列表从当前有效学生 LEFT JOIN 统计对，未打开任何任务的学生仍展示且完成率为 `null`。历史学生明细仅返回本课程曾为学生者的已记录任务，标明 `includedInCurrentStats=false`，不计入当前统计。
- 知识点统计按任务关联节点逐点计数，向上汇总到祖先章节及课程时按 `(taskId, studentId)` 去重；保留仍被已发布任务引用的停用节点并标记状态。所有接口只读，不写 `last_viewed_at`、进度、事件或安全审计；仅越权拒绝仍记录 `COURSE_ACCESS_DENIED`，查询/数据库故障统一 `503`。

## 教师端看板

#80 已接入四视图（实时与归档快照共用）；趋势（`trend`）、待关注名单（`attention`）与导出（`export`）在 #81 P1 接入前不展示占位结果或虚构数字。`GET W/analytics/snapshots` 已返回本课快照批次与默认批次，Web 学情页提供批次选择器与来源标注：`LIVE` 为实时统计；`ARCHIVE` 为归档冻结快照；`UPGRADE_BASELINE` 明确显示“升级时补建 · 采集于 …”，不冒充原始归档时点数据。

Web 学情追踪提供课程选择器，默认进入课程概览。

| 视图 | 内容 |
| --- | --- |
| 课程概览 | #80 实时视图：当前有效学生人数、已发布任务数（必做/选做）、必做完成率、逾期未完成人数（去重）、到期的四项比例、五类状态分布与完成率较低的必做任务（前 5，仅分母大于 0）；完成趋势与待关注学生待 #81 |
| 任务分析 | #80 实时视图：已发布任务分页，支持 `requirement=REQUIRED\|OPTIONAL` 与关键词筛选；必做展示完成率及截止四项人次/比例与逾期人数，选做单列参与率且无逾期指标 |
| 学生分析 | #80 实时视图：`scope=CURRENT\|HISTORICAL`（默认 `CURRENT`）分页与关键词筛选；当前行展示必做完成率、逾期未完成数、选做/历史单列计数，历史行标明未计入当前统计；学生明细 Sheet 展示待完成必做任务（含逾期标记）或历史已记录任务。触发关注依据待 #81 |
| 知识点分析 | #80 实时视图：未删除节点与章节（含停用状态及标记）、完整路径、必做/选做关联任务数、涉及当前学生数及去重必做完成率，横向进度条仅展示任务完成率 |

每日任务完成人次折线图（#81）按当前有效完成记录的北京时间自然日归集。撤销后移除原计数，再次完成只计入新完成日期。时间范围支持最近 7 天、14 天（默认）、30 天及自定义日期。时间筛选仅影响趋势图和明确按日期查询的明细，不改变全课程完成率。

必做任务状态环形图划分为未逾期且未完成、按时完成、逾期完成、逾期未完成、无截止时间且已完成。未设置截止时间且未完成的任务归入第一类，每个应完成人次只落入一类。

### 待关注学生（#81 待实现）

| 关注原因 | M2 固定触发条件 |
| --- | --- |
| 存在逾期任务 | 本人应完成的必做任务中，至少 1 项逾期未完成 |
| 多项任务逾期 | 本人应完成的必做任务中，至少 3 项逾期未完成 |
| 已截止任务完成率偏低 | 本人应完成且已截止的必做任务至少 5 项，完成率低于 60% |
| 长期未查看任务 | 存在待完成的必做任务，入课及任务分配均已满 7 天，且连续 7 天未查看任务 |

对每名学生展示触发原因、相关数量或比例及任务明细入口。这些规则只供教师跟进，不自动发送警告，不预测风险或评价学习态度。后续 TeacherAgent 使用同一授权范围，发布学情摘要仍须[教师确认](agent-workflow.md)。

## 学生端与数据可见范围

Mobile H5 仅展示本人在所选课程的学习概览，包括必做完成率、必做与选做情况、按时完成和逾期完成及未完成数量、即将截止的任务、知识点关联任务进度；归档课程展示本人归档快照事实及来源标注。学生看不到其他学生的姓名、记录、排名和教师待关注名单。近期个人完成趋势在 #81 P1 接入前不展示占位。

**T10（#80）与 T11 P0（#81）已实现**：`GET /api/mobile/courses/{courseId}/analytics/me` 仅从登录会话确定学生，不接受 `studentId` 参数；进行中返回本人实时数据，归档课程读取最新快照中的本人记录（仅当本人在归档时属于当前统计学生，否则返回 `200601`，不制造零值），每次读取前仍校验当前课程资格与账号状态。响应仅含本人当前必做完成率与未完成数、到期四项计数（不返回逾期人数与课程级聚合）、选做/历史单列计数、按 `dueAt` 升序且仅含未逾期的即将截止必做任务（最多 5 条）与各关联知识点的任务进度 `completedCount/totalCount/percent`（`percent` 无必做对时为 `null`；仅任务执行进度，无掌握度）。H5 [MobileProgressTab.vue](../../mobile/src/components/MobileProgressTab.vue) 已替换课程详情“进度”页签占位，顶部固定文案“仅本人任务执行进度，不代表知识掌握程度，不含同学数据或排名。”；归档与升级补建来源按同一规则标注（升级补建显示“升级时补建 · 采集于 …”）；课程详情页在页面显示（含从任务详情返回）、窗口聚焦与 `visibilitychange` 时重新加载，切换课程取消迟到响应；`403` 通知课程页清理对应缓存并回到无权态，确实无可用快照的 `200601` 显示专属提示且不展示实时值，`503` 可重试；加载与刷新均不写查看、进度或审计。

所有查看、筛选、明细及导出均须通过[双重权限判定](auth-permission.md#双重权限判定)和资源可见性校验。负责人和协作教师仅可查看自己授课范围内的必要数据。独立管理员无教学数据访问权，教师兼任管理员也不扩大教学范围。账号管理和安全审计沿用 M1 的授权边界。

| 数据 | 学生本人 | 本课程教师 |
| --- | --- | --- |
| 姓名、学号和必要班级信息 | 可见 | 可见 |
| 任务完成状态与时间、是否查看、最近查看时间、知识点关联任务进度 | 可见 | 可见 |
| 完成与撤销操作历史 | 可见 | 仅必要追溯 |
| 每次查看的完整行为日志 | 默认不展示 | 不可见 |
| 后续作业提交与教师评价 | 可见 | 授权范围内可见 |
| 私人笔记、错题内容、完整 AI 问答、完整个人学习计划 | 仅本人可见 | 不可见 |
| 后续学习计划执行进展 | 可见 | 仅经授权的必要进展 |

## 归档与恢复

**T11 P0（#81）已实现归档快照、升级补建与归档读取**。数据库迁移 V021 建立 `course_analytics_snapshot` 与 `course_analytics_snapshot_detail`，并用触发器拒绝 `UPDATE`/`DELETE`，使快照批次不可变且不随会话或审计清理删除。正常归档在[课程归档](../adr/0006-course-archive-snapshot.md)同一事务内写入 `ARCHIVE` 快照：课程行锁保证与完成/撤销/发布/撤回/移除及归档并发串行；快照写入或明细写入失败会抛出让课程状态、邀请码关闭、快照与课程审计全部回滚，不遗留半个头或空明细。空课程仍写入快照头、零计数与 `percent=null` 的零分母比例，不生成伪造比例或明细行。每份快照记录归档时间、操作人、统计口径版本、参与统计的学生、有效任务及个人应做范围、课程整体指标、各任务完成情况、个人进度和知识点关联任务统计；归档后发生的账号状态、名称或任务变化不改写当时数据。

启动时幂等补建扫描仍为 `ARCHIVED` 且缺少任何快照的存量课程，每课独立事务、锁课程行并重查后以 `UPGRADE_BASELINE` 写入序号 1：`actor_user_id` 为空，`archived_at` 仅沿用课程已有的归档时间（可空），`captured_at` 为实际采集时刻；不推断原归档人，也不把当前数据伪造成原始归档结果，失败仅记脱敏日志待下次启动重试。补建器在演示课程数据初始化之后运行（`@Order(30)`），演示数据中的归档课程同样可得到明确的升级基线。

读取解析规则：`ONGOING` 默认返回 `LIVE`，显式 `snapshotId` 时只读本课历史快照；`PREPARING` 仍返回 `200002`；`ARCHIVED` 默认返回最新序号快照（`ARCHIVE` 或 `UPGRADE_BASELINE`），显式 `snapshotId` 可选旧批次，没有任何快照时仍返回 `200601`。所有读取先校验当前教师成员、账号与角色资格，再校验批次归属；跨课 `snapshotId` 返回 `403` 并记录 `COURSE_ACCESS_DENIED`，本课不存在的批次返回 `200601`。恢复课程后默认回到实时 `LIVE`，旧批次只能显式选择；再次归档生成下一序号的新批次并保留历次版本。快照读取不写查看时间、进度或审计。

## Excel 学情导出（T11 P1 待实现）

当前（P0）不提供 `course:analytics:export` 权限、导出接口或页面入口；该权限与导出功能在 P1 通过 V022 一并落地。

仅本课程负责人和协作教师可导出。导出前二次确认，记录导出人、课程、时间及范围。导出权限与页面查询一致，已归档课程导出对应快照。

| 工作表 | 内容 |
| --- | --- |
| 课程概览 | 课程信息、统计时间、整体指标和统计口径 |
| 学生学习进度 | 学号、姓名、应完成数、已完成数和逾期数 |
| 教学任务分析 | 任务名称、类型、发布时间、截止时间和完成率等适用指标 |
| 知识点分析 | 知识点路径、关联任务数、关联任务完成率 |

学号按文本保留前导零，用户输入一律按文本安全写入，防止被解释为公式。禁止导出私人笔记、错题、问答记录、联系方式和完整行为日志。论文与答辩材料使用虚构或脱敏数据。

## 接口与代码索引

- 后端：控制器 [WebCourseAnalyticsController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseAnalyticsController.java)（概览、任务、学生分页、学生明细、知识点与快照列表 6 项，5 个视图接口支持可选 `snapshotId`）与 [MobileCourseAnalyticsController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileCourseAnalyticsController.java)（`/me`）；服务 [CourseAnalyticsServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/CourseAnalyticsServiceImpl.java) 与 [MobileCourseAnalyticsServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/analytics/MobileCourseAnalyticsServiceImpl.java)；实时/快照数据集加载器 `AnalyticsDatasetLoader`、快照写入器 `CourseAnalyticsSnapshotWriter`、归档 hook `CourseAnalyticsArchiveHook` 与升级补建 `CourseAnalyticsBaselineBackfillService`；查询 [CourseAnalyticsMapper.xml](../../backend/learnloop-system/src/main/resources/mapper/course/CourseAnalyticsMapper.xml) 与 [CourseAnalyticsSnapshotMapper.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/mapper/CourseAnalyticsSnapshotMapper.java)。
- Web：[CourseAnalyticsView.vue](../../web/src/views/courses/CourseAnalyticsView.vue) 四个页签（课程概览/任务分析/学生分析/知识点分析）与快照批次选择器 [AnalyticsSnapshotSelector.vue](../../web/src/components/courses/analytics/AnalyticsSnapshotSelector.vue)，[GlobalAnalyticsView.vue](../../web/src/views/GlobalAnalyticsView.vue) 选择授权课程后进入课程学情；共用元数据条、比例条、四面板与学生明细 Sheet。归档课程默认加载最新快照，实时/归档/升级补建来源分别标注，切换批次会取消旧请求并将批次传给所有视图与学生明细。接口与路由均要求 `course:analytics:query`，独立管理员无入口且直达 `403`。`403` 进入课程禁止访问态，`200601`（无可用快照或批次不存在）/`200002` 显示专属不可用态，`503` 可重试，零分母比例显示“暂无数据”。切换课程/页签/批次取消旧请求并丢弃迟到响应。
- Mobile：`mobile/src/api/courseAnalytics.ts`、`mobile/src/store/mobileAnalytics.ts`（按课程缓存、序号丢弃迟到响应与错误分类）与 `MobileProgressTab.vue`；归档课程展示本人快照及来源标注，仅缺可用快照或本人不在归档统计范围时提示不可用；仅 H5 验收，不构建原生 App 或小程序。
