# M2 教学任务与学习进度

> **M2.3 T07（#77）、T08（#78）与 T09（#79）已实现**：T07 交付教师端草稿协作、发布预览与确认、五入口补分配及 A05/C04 删除保护；T08 交付学生端 H5 待办首页、课程任务列表/详情、查看上报、自主完成/撤销与进度历史，以及知识点关联任务与个人进度（见 [MobileCourseTaskServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/MobileCourseTaskServiceImpl.java)、[StudentTaskRules](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/StudentTaskRules.java)）；T09 交付已发布任务受限编辑/延期、撤回、复制为新草稿、只读教师任务进度与真实教师工作台（见 [CourseTaskServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/CourseTaskServiceImpl.java)、[CourseTaskRules](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/CourseTaskRules.java)）。统计分母、汇总时点与可见范围见[学情统计与数据隐私](course-analytics.md)，完整统计与归档快照仍待 M2.4 T10。

## 任务内容

| 信息 | 规则 |
| --- | --- |
| 标题、类型、任务说明 | 发布必填。类型可选预习、学习、复习、练习、其他。说明为多行纯文本，M2 不支持附件和富文本。 |
| 关联知识点 | 按[教学要素关联规则](course-knowledge.md#教学要素关联)选择，发布时复核全部关联。 |
| 完成要求 | 必做或选做，默认必做。必做任务进入应完成人员的完成率和逾期统计，选做任务单独统计参与情况。 |
| 学习目标、预计完成时长 | 选填。 |
| 优先级 | 普通、重要、紧急，默认普通。 |
| 截止时间 | 选填。发布时如有截止时间，须晚于当前时间。 |
| 系统维护信息 | 所属课程、创建教师、最后修改者、实际发布教师、任务状态、创建时间、发布时间、更新时间和任务来源。 |

任务类型描述学习活动，完成方式决定如何认定完成。`course_task.completion_mode` 默认 `SELF_MARK`（本人自主标记/撤销），M4 [作业型任务](agent-assignments.md)选择 `SUBMISSION` 后以唯一一次正式文本提交认定完成；草稿可修改完成方式，已发布任务冻结（PATCH 传入返回 `200403`），复制保留，Agent 生成草稿默认 `SELF_MARK`。创建/编辑/列表/详情/发布预览/Mobile 摘要与任务进度均返回 `completionMode`；创建幂等哈希对默认 `SELF_MARK` 保持旧值兼容、对 `SUBMISSION` 追加区分。状态流转与流水记录口径见 [agent-assignments.md](agent-assignments.md) 与 [agent-engineering.md](agent-engineering.md)。

## 教师协作与任务状态

负责人和协作教师按[课程成员权限](course-members.md)共同管理课程任务。筹备中可起草，进行中才可发布，归档后只读并保留原任务状态。涉及课程状态的操作以[课程生命周期](course-loop.md#课程生命周期)为准。

| 状态 | 教师操作 | 学生可见性 |
| --- | --- | --- |
| 草稿 `DRAFT` | 可保存不完整内容。任一课程教师均可编辑并确认发布，只有创建者或负责人可删除草稿。 | 不可见 |
| 已发布 `PUBLISHED` | 可查看完成情况、受限编辑或撤回。 | 全体有权访问课程的学生可查看。 |
| 已撤回 `WITHDRAWN` | 仅供追溯，可查看原任务及历史完成记录。不可编辑、删除或直接重新发布。 | 不可见，不可操作 |

- 任务从草稿经教师确认后立即发布，M2 不提供定时发布。已发布的任务只能通过撤回终止。截止时间和个人完成情况不改变任务的发布状态。
- 所有状态均可复制为新草稿，受课程写入权限限制。新任务须重新确认发布，不继承原任务的学生进度。
- 多人修改时检测版本冲突，禁止静默覆盖其他教师的修改。教师退出课程后，原有任务及其操作人记录仍归属该课程。
- 后续 [TeacherAgent 草案确认](agent-workflow.md)须保留人工确认，草案采纳状态与正式任务的发布状态分别管理。

### 发布后修改与撤回

- 允许纠正标题文字、补充或纠正说明、补充学习目标、调整预计时长和优先级、延长截止时间。禁止缩短截止时间或更改任务类型、必做或选做要求、关联知识点及所属课程。实质性改变学习要求时，须撤回并将修改后的新任务另行发布。
- 记录修改人、时间及变更前后的内容。学生端提示“任务已更新”，已有完成记录保留。
- 撤回前展示当前完成人数，要求教师填写撤回原因并二次确认。撤回后从当前统计中排除，保留历史记录供课程教师追溯。

#### 发布后受限编辑、延期、撤回与复制（T09 实现口径）

- 仅 `ONGOING` 课程的 `PUBLISHED` 任务可受限编辑或延期；`DRAFT` 沿用完整草稿编辑，`WITHDRAWN` 编辑返回 `200403`。已归档课程写操作返回 `200002` 且零写入。
- 白名单仅允许 `title`、`instructions`、`learningObjective`、`estimatedMinutes`、`priority`、`dueAt`。`title`/`instructions`/`priority` 修改时不能为空；`learningObjective`/`estimatedMinutes` 可显式 `null` 清空。请求出现 `taskType`、`requirement`、`pointIds` 即使值与当前相同也返回 `200403`；未知字段按严格白名单返回 `400`。
- 截止时间只能保持或严格延后：原截止为空时禁止新增（返回 `200403`），已有截止时禁止缩短或清空（返回 `200403`）。延期不修改 `course_task_assignment` 的资格/原截止快照，不扩大原分配与必做范围，不修改 `course_task_progress` 或历史完成/撤销记录；服务端按当前 `due_at` 动态重算展示状态（如原逾期完成后重算为按时完成）。
- 带 `version` 乐观锁；版本不符返回 `200901`。仅当至少一个字段实际变化才递增 `version` 并写一条 `course_task_event`（延期归类为 `DUE_EXTENDED`，其他为 `UPDATED`），`before_data`/`after_data` 仅保存实际变化字段的规范化前后值，`actor_user_id`/`occurred_at` 记录操作者与 UTC 时间；无差异不递增版本、不写事件，直接返回当前详情。保留 `created_by`、`published_by`、`published_at`。普通编辑/延期不写安全审计。
- 撤回仅允许 `PUBLISHED` 任务；草稿返回 `200403`，已撤回返回 `200402` 且不重复写事件/审计。请求严格为 `{ version, reason }`（原因去空白后必填、最多 500 字符），未知字段 `400`。锁内统计当前 `completedCount` 与 `assignedCount`，更新 `status=WITHDRAWN`、`withdrawn_at`、递增版本，写 `WITHDRAWN` 事件（`before_data` 含 `PUBLISHED`、`withdrawnAt=null` 与统计人数，`after_data` 含 `WITHDRAWN`、`withdrawnAt` 与更新后人数，`reason` 单独保存在事件中），并同事务写 `COURSE_TASK_WITHDRAWN` 安全审计（仅课程/任务标识、版本、计数与动作，不含原因正文或学生个人列表）。
- 撤回后学生端任务列表、待办、近期任务、知识点关联与详情均不可见，查看/完成/撤销/历史返回 `200402` 且零写入；教师可继续查看详情、变更记录与只读进度。已撤回任务不能编辑、删除或直接重发，只能复制为新草稿后重新发布。
- 复制允许本课未删除的 `DRAFT`/`PUBLISHED`/`WITHDRAWN` 任务，课程须为 `PREPARING`/`ONGOING`（归档返回 `200002`）。复制内容字段与当前知识点关联为新 `DRAFT`（`version=1`、当前教师为创建者，清空发布/撤回元数据）；不复制分配、进度、进度事件、任务事件及发布后更新标记。支持可选 `Idempotency-Key`：同键同参重放原草稿，同键异参或已删除草稿返回 `200902`。已有停用知识点随继承关联保留，发布前需移除，否则发布被 `200401` 阻止。
- 任务列表 `allowedActions` 随状态与权限计算：`edit = 可写课程 && (草稿 || (已发布 && 进行中))`、`publish = 可写课程 && 草稿`、`delete = 可写课程 && 草稿 && (负责人 || 创建者)`、`withdraw = 可写课程 && 进行中 && 已发布`、`copy = 可写课程`、`progress = 已发布 || 已撤回`。

## 发布范围与中途入课

任务面向课程全体学生发布。M2 不支持指定学生或分组发布。按[分配时点](../adr/0005-task-assignment-scope.md)保存个人范围、分配来源及当时的截止时间。任务发布时为启用的正常学生成员分配；入课、重入或账号重新启用时，只为当时仍在课的有效学生补齐已发布任务中缺失的分配。

| 场景 | 是否纳入个人必做统计 |
| --- | --- |
| 启用且在课期间发布的必做任务 | 纳入 |
| 入课、重入或账号启用时尚未截止或无截止时间的未分配必做任务 | 纳入 |
| 该时点已截止的未分配必做任务 | 单列为历史补学，不纳入 |
| 选做任务 | 不纳入，单独统计 |

学生[重新加入同一门课程](course-members.md#学生退出移除和重新加入)时，恢复本人原有进度和此前已承担的任务。退出或被移除不会抹去已产生的逾期记录，重新加入也不会自动延期。禁用期间已存在的分配不变。补分配使用账号启用或重入的实际时点，不按首次打开任务的时间计算；已被移除的学生不能因启用账号而恢复分配。

历史补学可在课程进行中标记或撤销完成，单独展示，不计入待办、逾期、必做完成率或选做参与率。例：任务 5 日截止，学生 8 日入课，教师 10 日延期至 15 日；该学生仍只作历史补学。延期只改变已有应做任务的时间判定，不扩大个人必做范围。

## 截止时间与个人进度

截止时间按北京时间（`Asia/Shanghai`）输入和展示，精确到分钟，包含所选分钟的全部时间。例如 12 月 28 日 23:59 截止，12 月 29 日 00:00:00 起才判逾期。后端按当前有效截止时间判定是否逾期，课程预计结课日期不改变任务截止时间。教师延期后重新计算展示状态，保留原截止时间、变更记录和学生实际完成时间。

学生的完成状态仅分为未完成、已完成。系统单独记录首次和最近查看时间。打开详情只能说明学生查看过任务，不能证明学习时长、学习投入或知识点掌握程度。

以下逾期标签只用于本人应做任务。选做与历史补学单独展示是否完成。

| 当前情况 | 学生端展示 |
| --- | --- |
| 未完成，尚未超时或无截止时间，未查看 | 未开始 |
| 未完成，尚未超时或无截止时间，已查看 | 待完成 |
| 未完成，已超过截止时间 | 已逾期 |
| 已完成，完成时未超过有效截止时间或无截止时间 | 已完成 |
| 已完成，完成时已超过有效截止时间 | 逾期完成 |

### 标记与撤销完成

- 仅课程进行中、任务已发布且学生仍具有访问权时，学生可操作本人进度。超过截止时间仍可补完成或撤销完成。课程归档、任务撤回或成员资格失效后禁止操作。教师不能代学生标记完成。
- 撤销须二次确认。再次完成时以新的完成时间判断是否逾期。每次有效完成、撤销均记录时间并保留历史。重复提交相同操作不重复写入记录。

#### 查看、版本与幂等（T08 实现口径）

- 仅显式上报 `POST M/tasks/{taskId}/views` 写入首次与最近查看时间（进行中课程、已发布、本人有分配）。`GET M/tasks`、`GET M/tasks/{taskId}`、待办与知识点关联任务列表只读，加载或预取均不产生查看记录；`GET` 详情也不写库。上报不改变完成状态与进度版本、不写进度事件或安全审计；归档返回 `200002` 且零写入。
- `progressVersion` 在无进度行时为 `1`，首次查看插入空进度行仍为 `1`；仅有效完成或撤销时加 `1` 并追加一条 `COMPLETED`/`REVOKED` 事件（唯一键 `(course_id, task_id, student_id, progress_version)` 防重），锁后重新读取不复用一级缓存。
- 完成/撤销请求携带目标 `completed` 与预期 `progressVersion`：目标与当前状态相同直接幂等返回，不递增版本也不追加事件（即使请求版本较旧）；目标相反但版本不符返回 `200501`，旧版本不能覆盖此后的相反操作。有效完成写入服务器 UTC 当前时间（撤销后再次完成取新时间），有效撤销清空当前完成时间并记录 `last_revoked_at`。
- 写操作与归档、撤回、成员移除/退课、补分配共用课程行锁串行化：完成先提交则归档保留该进度；归档先提交则完成/查看返回 `200002` 且无残留写入。归档后课程列表/详情/进度历史仍只读可查（`readOnly=true`、`canComplete=false`），已撤回任务返回 `200402`，失去资格返回 `403` 并记 `COURSE_ACCESS_DENIED`。
- `progressState` 与 `overdue` 始终按服务器时钟、当前有效 `course_task.due_at` 与 `completed_at` 派生；无进度行且未查看的必做任务为 `NOT_STARTED`，首次查看后为 `PENDING`。选做与历史补学恒不逾期（`COMPLETED`/`INCOMPLETE`），历史补学可正常标记与撤销但不计入待办、逾期及必做/选做统计。列表与待办排序：待办必做逾期优先，其次有截止按 `due_at` 升序，无截止按优先级（紧急 > 重要 > 普通），再按 `taskId` 升序；选做单列同规则；课程任务列表未完成在前，再按逾期、截止升序（空靠后）、优先级、`taskId`。

### 教师任务进度与工作台（T09 实现口径）

- 教师只读任务进度 `GET /api/web/courses/{courseId}/tasks/{taskId}/progress` 限 `ONGOING`/`ARCHIVED` 课程的 `PUBLISHED` 或 `WITHDRAWN` 任务（草稿返回 `200403`）；已撤回或归档课程设置 `readOnly=true`、不派生当前逾期状态。按 `pageNo/pageSize` 分页，支持 `completion=COMPLETED|INCOMPLETE`、`scope=REQUIRED|OPTIONAL|HISTORICAL` 筛选，全部查询条件（含 `course_id`、`task_id`）在总数与分页前生效。返回任务汇总（状态、截止、撤回时间、版本、分配/完成/未完成/已查看人数）与学生行（最小身份信息、当前成员状态、分配来源/时间/要求/原截止快照、`assignmentScope`、完成与查看事实、`progressVersion`，仅进行中已发布任务派生 `progressState`/`overdue`）。不返回私人笔记、问答、完整查看日志或其他课程数据，不提供修改/代标接口，成功查看不写安全审计。
- 教师工作台 `GET /api/web/teaching-overview` 仅聚合当前登录教师有效协作身份的可写/可读课程：`pendingDraftTaskCount` 为 `PREPARING`/`ONGOING` 课程的未删除草稿数；`upcomingDueTaskCount` 为 `ONGOING` 课程中 `PUBLISHED` 且截止时间落在当前 UTC 时间所属分钟起点之后（含当前分钟）、未来 7 天内（含边界）的任务数；`upcomingArrangements` 合并窗口内任务到期（`TASK_DUE`，附课程/任务 ID、标题、优先级、要求、截止时间）与进行中课程结课日/筹备中课程开课日安排（`COURSE_END`/`COURSE_START`，按北京时间自然日判断），统一按时间升序、最多 20 条。归档、撤回与草稿不进入近期截止；查询失败返回 `503`，不以全零冒充；`capabilities.tasksReady=true`、`analyticsReady=true`（M2.4 已实现）。
- Mobile H5 任务摘要补充 `taskVersion`、`updatedAfterPublish`（存在发布后 `UPDATED`/`DUE_EXTENDED` 事件）与 `latestUpdateAt`，用于展示“任务已更新”与最新更新时间；不新增学生端确认或写入接口。
- M4 MVP-02（#115）补充：任务详情与摘要增加 `completionMode`；作业型任务 `canComplete=false`、未提交且未过截止时 `canSubmit=true`。学生 `POST /api/mobile/courses/{courseId}/tasks/{taskId}/submissions` 严格 `{content}` 一次提交，成功返回提交与完成时间并写 `COMPLETED` 事件（历史事件 UI 按完成方式标注“提交作业”）；`PUT .../completion` 对作业型任务不进入手动完成/撤销状态机并返回 `201002`（仍先做基础校验）。教师逐份批改与评价发布/修正接口见 [agent-engineering.md](agent-engineering.md)，旧版 `GET M/tasks/{taskId}` 返回本人 `submission` 与 `evaluation`，评价发布前为空；源码 [MobileCourseTaskServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/MobileCourseTaskServiceImpl.java)、[CourseTaskEvaluationServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/CourseTaskEvaluationServiceImpl.java)。
