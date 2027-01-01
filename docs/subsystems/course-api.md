# M2 课程 API 与权限清单

> **M2.1（#71–#74）、M2.2（#75–#76）、M2.3 T07–T09（#77–#79）、M2.4 T10（#80）实时学情与 T11（#81）P0 归档快照/升级补建/归档读取及 P1 趋势/待关注/受控导出均已完成**，包括课程生命周期、教师团队与交接、学生成员、导入、邀请码、H5 课程接口、Web 知识点目录树/前置关系/引用保护 8 项、Web 知识点 Excel 导入 3 项、Web 教学任务 11 项（含撤回、复制与任务进度）、Web 学情 9 项（5 个视图支持可选 `snapshotId`，另有快照列表、趋势、待关注与导出）、Mobile H5 知识点只读浏览 2 项、学生任务待办/列表/详情/查看/完成/进度事件 6 项、本人学习概览 1 项与本人趋势 1 项接口。

## 通用契约

- 沿用[统一 API 契约](api-contract.md)：JSON 为 `CommonResult<T>`，分页使用 `pageNo/pageSize` 与 `PageResult<T>`，下载成功直接返回文件、失败返回 JSON。ID 为十进制字符串，时间点传 UTC ISO 8601，日期为 `YYYY-MM-DD`。教学时间按[北京时间规则](course-database.md#教学时间)转换，不能依赖设备时区。
- 全部要求对应端的真实会话。表中权限是接口级必要条件，**不是课程授权**。每个请求还须满足[课程访问与资源归属](course-security.md#课程访问与资源归属)。角色分配按表所在端及适用人群显式写入 RBAC 种子，不使用通配符。
- 课程子路径以 `W = /api/web/courses/{courseId}`、`M = /api/mobile/courses/{courseId}` 表示。路径中的 ID 只定位对象。当前用户、实际操作者、状态、成员角色、分配资格和统计结果由服务端决定。拒绝请求白名单外的写入字段。不得直接返回实体或其他端的完整视图。
- 创建返回新对象标识和版本，带版本的修改提交预期 `version`，成功返回新版本。创建、复制等非幂等动作建议提交 `Idempotency-Key`；同一操作重试复用原标识，参数不同须拒绝，不得覆盖原结果。PATCH 省略保持、显式 `null` 只清空可选字段。发布、撤回、交接等独立动作不可通过编辑接口替代。返回空成功时 `data: null`。并发重试见[写操作与并发](course-security.md#写操作与并发)。

## Web 课程与团队

下表由 `teacher` 角色获得对应操作权限。负责人是有效课程教师中的一人，不是新系统角色。除开课、个人列表与工作台外，均须是目标课程教师。“负责人”表示另需匹配当前负责人；所有操作受[课程生命周期](course-loop.md#课程生命周期)约束。

| 方法与路径 | 操作权限 | 输入与可观察结果 |
| --- | --- | --- |
| `GET /api/web/courses` | `course:course:list` | 本人授课分页，按关键词、学年学期、身份、状态筛选。返回卡片字段、本人身份及可用操作。 |
| `GET /api/web/teaching-overview` | `course:course:overview` | 本人工作台，汇总在授课程、真实待发布草稿数 `pendingDraftTaskCount`、未来 7 天内近期截止任务数 `upcomingDueTaskCount`、近期安排 `upcomingArrangements` 与 `recentCourses`（`capabilities.tasksReady=true`、`analyticsReady=true`）。`upcomingArrangements` 为 `TASK_DUE`（附 `courseId/courseName/className/courseStatus/taskId/title/taskType/priority/requirement/dueAt`）或 `COURSE_START`/`COURSE_END`（附课程信息与北京日期 `date`），时间升序最多 20 条；仅含授权课程，失败返回 `503`。**M5.5 5B（#163）已实现**：追加待批改统计 `pendingGradingCount`、`pendingGradingTasks`（每项 `courseId/courseName/className/taskId/title/taskType/priority/dueAt/pendingCount`，按 `dueAt` 升序无截止在后、`taskId` 升序，仅含 `pendingCount>0` 的任务）及 `capabilities.gradingReady`。统计范围为当前用户为有效 `ACTIVE` 课程教师的 `ONGOING` 课程，且仅计 `PUBLISHED` 作业型（`SUBMISSION`）任务中存在提交且尚无评价的提交，与批改列表 `selectSubmissionCounts` 的 `submittedCount` 同口径（未提交、已评价或已修正不重复计数；不另行过滤学生当前成员状态；归档课程、撤回/草稿任务不计入待批改但既有读取路径仍可访问）。无 `course:task:grade` 时返回 `gradingReady=false`、`pendingGradingCount=null`、`pendingGradingTasks=[]`，不得以 `0` 伪装无权。 |
| `POST /api/web/courses` | `course:course:create` | 按[基本信息](course-loop.md#课程基本信息)建筹备课程，创建者成为负责人。 |
| `GET W` | `course:course:query` | 基本信息、负责人、状态、版本与可用操作。 |
| `PATCH W` | `course:course:update` | 负责人编辑基本信息，不能更换编号、状态或负责人。 |
| `POST W/open` | `course:course:open` | 负责人开启筹备课程。 |
| `POST W/archive` | `course:course:archive` | 负责人归档；同一事务内切换课程状态、关闭邀请码、写入不可变学情快照（`ARCHIVE`）与课程审计，任一步失败全部回滚。 |
| `POST W/restore` | `course:course:restore` | 负责人恢复原课程。 |
| `DELETE W` | `course:course:delete` | 负责人逻辑删除空白筹备课程（查询参数 `?version={version}`，避免代理丢弃 DELETE 请求体）。 |
| `GET W/members` | `course:member:list` | 本课成员分页，支持身份、状态、班级以及姓名或学号筛选。 |
| `GET W/member-events` | `course:member:history` | 本课成员变更分页，仅必要操作信息，不返回平台管理审计详情。 |
| `POST W/members/lookup` | `course:member:lookup` | 完整学号或工号、目标身份。仅负责人可查教师。返回核对身份所需字段。 |
| `POST W/members` | `course:member:add` | 确认目标账号及身份，锁内复核。仅负责人可添加教师；恢复已移除学生须明确确认。 |
| `DELETE W/members/{userId}` | `course:member:remove` | 移除学生或由负责人移除协作教师，不得移除负责人。 |
| `POST W/leave` | `course:member:leave` | 协作教师本人退出。 |
| `POST W/transfer` | `course:course:transfer` | 负责人提交 `targetUserId`、版本，转让给启用的协作教师。 |
| `GET W/members/import-template` | `course:member:import` | 下载学生入课模板。 |
| `POST W/members/import` | `course:member:import` | `.xlsx` 单文件 `file`，按[批量入课规则](course-members.md#批量导入)逐行处理。 |
| `GET W/invitation` | `course:invitation:query` | 状态、掩码、发放与到期时间、版本和管理条件。 |
| `POST W/invitation/open` | `course:invitation:open` | 首次开启可省略请求体，关闭或过期后重新开启须传当前 `version`。 |
| `POST W/invitation/reset` | `course:invitation:reset` | 传当前 `version` 更换邀请码，旧码立即失效。 |
| `DELETE W/invitation?version={version}` | `course:invitation:close` | 关闭当前邀请码。 |

[Web 邀请码接口](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseInvitationController.java)仅供本课负责人和协作教师使用。开启与重置可传 `validForSeconds`（86400、604800、2592000，默认 604800）。版本独立于课程版本，首次发放前为 null，首次成功为 1。首次开启传非空版本或后续使用旧版本均返回 `200901`。Web 在版本冲突或提交结果不确定时提示并重新查询状态。查询和关闭返回 `courseId`、`state`（`OPEN`、`CLOSED` 或派生的 `EXPIRED`）、`codeHint`、`expiresAt`、`issuedAt`、`version`、`canManage`。时间均为 UTC ISO 8601。关闭后掩码与到期时间为空。

成员导入结果包含 `total`、`successCount`、`skippedCount`、`failedCount` 和非成功行 `rows`（Excel 实际行号、状态、原因码及提示）。三类数量之和等于总数。Web 可用当次结果生成失败明细，不为下载重复导入。文件级错误不写入。邀请码只有开启和重置成功响应可额外包含 `code` 明文，见[邀请码保护](course-security.md#邀请码保护)。

### 独立管理员异常交接

下表前缀为 `/api/web/system/course-handovers`。要求 `admin` 角色相应权限和独立管理员业务身份，兼任管理员的教师不可使用。仅限[异常交接](course-members.md#负责人异常交接)，不得依此进入教师工作空间。

| 方法与路径 | 操作权限 | 输入与结果 |
| --- | --- | --- |
| `GET` 集合 | `system:course-handover:list` | 仅待交接课程分页与总数，返回必要标识、名称、学期、原负责人和版本。 |
| `POST /{courseId}/lookup` | `system:course-handover:transfer` | 精确工号，返回启用教师的核对信息及是否已有协作资格。 |
| `POST /{courseId}/transfer` | `system:course-handover:transfer` | 提交 `targetUserId`、必填 `reason` 和版本；再次确认原负责人仍禁用。 |

## Web 知识点与教学任务

本课负责人和协作教师使用。节点类型与属性见[知识点体系](course-knowledge.md)，任务字段及各状态可编辑范围见[教学任务](course-tasks.md)。

| 方法与路径 | 操作权限 | 输入与结果 |
| --- | --- | --- |
| `GET W/knowledge-points` | `course:knowledge:list` | 有序目录，支持 `keyword` 名称搜索与 `includeArchived`（默认 `false`）筛选，返回 `archivedCount`、完整路径 `fullPath` 与命中标记（已实现，见 [WebKnowledgePointController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebKnowledgePointController.java)）。 |
| `GET W/knowledge-points/{pointId}` | `course:knowledge:query` | 节点属性、完整路径、前置/后继知识点、`linkedTasks`（本课任务关联摘要）、`deleteBlockedReason`、可用动作与版本（已实现）。 |
| `POST W/knowledge-points` | `course:knowledge:create` | 类型（`CHAPTER`/`POINT`）、名称、父节点及选填属性，支持可选 `Idempotency-Key`（已实现）。 |
| `PATCH W/knowledge-points/{pointId}` | `course:knowledge:update` | 带 `version` 局部编辑属性（省略保持、显式 `null` 清空可选字段），严格拒绝 `nodeType`/`parentId`/`status`/`sortOrder` 等白名单外字段（已实现）。 |
| `PUT W/knowledge-points/{pointId}/position` | `course:knowledge:move` | 提交 `version`、`targetParentId`（根层 `null`）、`targetIndex`，原地更新保留稳定 ID（已实现）。 |
| `PUT W/knowledge-points/{pointId}/prerequisites` | `course:knowledge:prerequisite` | 提交 `version` 与完整 `pointIds` 集合（空集合清空）；课程行锁内全路径无环校验，已有停用关联可保留、禁止新增停用节点（已实现）。 |
| `PUT W/knowledge-points/{pointId}/status` | `course:knowledge:status` | 提交 `version` 与目标状态（`ACTIVE`/`ARCHIVED`），仅 `POINT` 支持停用或恢复（已实现）。 |
| `DELETE W/knowledge-points/{pointId}` | `course:knowledge:delete` | 查询参数 `?version={version}`，逻辑删除无引用知识点或空章节（已实现）。 |
| `GET W/knowledge-points/import-template` | `course:knowledge:import` | 下载标准 6 列 XLSX 模板（已实现，见 [WebKnowledgePointImportController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebKnowledgePointImportController.java)）。 |
| `POST W/knowledge-points/import-preview` | `course:knowledge:import` | 上传单个 `file`（≤5 MiB、≤500 行），返回树预览、新增/跳过/冲突数、行错误、绑定操作者/课程/文件哈希/目录快照的 `previewVersion`，不写库（已实现）。 |
| `POST W/knowledge-points/import` | `course:knowledge:import` | 提交同一 `file` 及表单字段 `previewVersion`，锁内复核；目录/文件/操作者变化返 `200803`，冲突整批零写入，成功记一条 `COURSE_KNOWLEDGE_IMPORTED` 批次审计（已实现）。 |
| `GET W/tasks` | `course:task:list` | 按状态、类型、要求、截止区间、知识点、关键词分页（已实现，见 [WebCourseTaskController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseTaskController.java)）。 |
| `POST W/tasks` | `course:task:create` | 新建草稿，可暂不完整，支持可选 `Idempotency-Key`；拒绝关联章节及跨课知识点（已实现）。 |
| `GET W/tasks/{taskId}` | `course:task:query` | 本课任务详情、版本、创建/修改/发布者及事件记录（已实现）。 |
| `PATCH W/tasks/{taskId}` | `course:task:update` | 带 `version` 编辑草稿（省略保持、显式 `null` 清空可选字段；保留已有停用点、禁新增停用点）；已发布任务仅允许修改 `title`、`instructions`、`learningObjective`、`estimatedMinutes`、`priority`、`dueAt`（标题/说明/优先级修改后不得为空；截止只能保持或严格延后，原无截止禁止新增、原有时禁止清空/缩短），冻结字段 `taskType`/`requirement`/`completionMode`/`pointIds` 传入即返回 `200403`，未知字段 `400`；版本冲突 `200901`，无实际变化不递增版本/不写事件，有变化写 `UPDATED`/`DUE_EXTENDED` 事件（含 `beforeData`/`afterData`）；已撤回编辑返回 `200403`，归档返回 `200002`（已实现）。 |
| `GET W/tasks/{taskId}/publish-preview` | `course:task:query` | 返回课程/教学班/学期、当前符合条件在课启用学生人数、`canPublish`、阻塞原因（含停用知识点）与学生可见内容预览（已实现）。 |
| `POST W/tasks/{taskId}/publish` | `course:task:publish` | 锁内复核课程 `ONGOING`、版本、必填项、严格晚于当前的 `dueAt`、至少 1 个本课有效知识点且零停用点；同事务写事件、分配与 `COURSE_TASK_PUBLISHED` 审计（已实现）。 |
| `DELETE W/tasks/{taskId}` | `course:task:delete` | 查询参数 `?version={version}`；仅仍有授课资格的创建者或负责人可删除草稿并释放知识点引用（已实现）。 |
| `POST W/tasks/{taskId}/withdraw` | `course:task:withdraw` | 严格请求体 `{ version, reason }`（原因去空白必填、最多 500 字符；未知字段 `400`）。仅 `ONGOING` 已发布任务可撤回；锁内复核课程/成员/版本/状态，统计 `completedCount`/`assignedCount`，更新状态为 `WITHDRAWN` 并写 `withdrawn_at`、`WITHDRAWN` 事件（`before_data` 含原状态/空撤回时间/人数，`after_data` 含新状态/撤回时间/人数，原因仅存事件）与 `COURSE_TASK_WITHDRAWN` 审计；已撤回返回 `200402`，草稿返回 `200403`，归档返回 `200002`，返回最新详情（已实现）。 |
| `POST W/tasks/{taskId}/copy` | `course:task:create` | 从有权读取的本课未删除 `DRAFT`/`PUBLISHED`/`WITHDRAWN` 任务复制新 `DRAFT`（复制内容与当前知识点关联，`version=1`，不复制分配、进度、进度事件、任务事件与发布元数据）；可选 `Idempotency-Key`，同键同参重放原草稿、同键异参或源草稿已删除返回 `200902`；`ARCHIVED` 返回 `200002`；返回新草稿详情（已实现）。 |
| `GET W/tasks/{taskId}/progress` | `course:task:progress` | 只读分页查询本课 `PUBLISHED`/`WITHDRAWN` 任务进度（`ONGOING`/`ARCHIVED` 课程；草稿 `200403`）。查询参数 `pageNo/pageSize`、可选 `completion=COMPLETED\|INCOMPLETE`、`scope=REQUIRED\|OPTIONAL\|HISTORICAL`（非法值 `400`）。返回任务汇总（`taskId/courseId/courseName/className/courseStatus/title/taskType/priority/requirement/completionMode/status/dueAt/withdrawnAt/taskVersion/readOnly/assignedCount/completedCount/incompleteCount/viewedCount/total/pageNo/pageSize`）与只读学生行（最小身份、成员状态、分配来源/时间/要求/原截止快照、`assignmentScope`、完成/查看事实与 `progressVersion`，仅进行中已发布任务派生 `progressState`/`overdue`）；无修改/代标入口，不写查看日志或安全审计（已实现）。 |
| `GET W/tasks/{taskId}/submissions` | `course:task:grade` | MVP-02 已实现：分页 `pageNo/pageSize` 与可选 `status=UNSUBMITTED\|SUBMITTED\|EVALUATED`；仅作业型已发布/已撤回任务（`ONGOING`/`ARCHIVED` 可读并返回 `readOnly`），返回计数（已分配/未提交/已提交/已评价）与不含作答正文的学生行；详见 [agent-assignments.md](agent-assignments.md)。 |
| `GET W/tasks/{taskId}/submissions/{submissionId}` | `course:task:grade` | MVP-02 已实现：单份作答正文、提交/完成时间、学生最小信息与当前评价或 `null`；跨任务/跨课/不存在返回 `403` 并审计。 |
| `POST W/tasks/{taskId}/submissions/{submissionId}/evaluations` | `course:task:grade` | MVP-02 已实现：严格 `{score, feedback}`，分数为 0–100 整数、反馈非空 ≤5000；仅 `ONGOING`+`PUBLISHED` 作业型任务；首次发布写评价与 `COURSE_TASK_EVALUATION_PUBLISHED`，重复返回 `201004`，归档 `200002`、撤回 `200402`。 |
| `PATCH W/tasks/{taskId}/submissions/{submissionId}/evaluations/{evaluationId}` | `course:task:grade` | MVP-02 已实现：严格 `{version, score, feedback}`；版本不符 `200901`；修正递增版本、写 `COURSE_TASK_EVALUATION_CORRECTED`（含前后分数与是否改反馈，不含正文），不改提交/完成时间与进度。 |
| `POST W/agent/feedback-generations` | `course:agent:feedback:generate` 且 `course:task:grade` | MVP-02 已实现：严格 `{taskId, submissionId}`；仅对选中单份作答与学生可见作业资料生成 `PENDING` 文字反馈草案（不含/不生成分数），保留手写路径。 |
| `POST W/agent/feedback-drafts/{draftId}/confirm` | `course:agent:feedback:generate` 且 `course:task:grade` | MVP-02 已实现：严格 `{score, feedback}`；教师人工填分后同事务确认草案、首次发布评价与两类审计；同内容重试返回原评价，异内容 `400405`，草案失效 `400402/400404`。 |
| `POST W/agent/feedback-drafts/{draftId}/reject` | `course:agent:feedback:generate` | MVP-02 已实现：仅本人草案；有效 `PENDING -> REJECTED` 幂等，写拒绝审计，不改正式评价。 |
| `POST W/agent/feedback-drafts/{draftId}/regenerate` | `course:agent:feedback:generate` 且 `course:task:grade` | MVP-02 已实现：先使旧 `PENDING` 反馈草案失效并审计，再针对原任务与提交重新生成。 |

## Mobile H5

仅 `student`。以下个人接口从登录上下文确定学生，客户端不指定他人 ID。课程页面只向有效成员开放；邀请码预览与加入是建立资格的专用入口。

| 方法与路径 | 操作权限 | 输入与结果 |
| --- | --- | --- |
| `GET /api/mobile/courses` | `course:course:list` | 本人可见课程分页，区分进行中和已归档。 |
| `POST /api/mobile/course-invitations/preview` | `course:invitation:preview` | JSON 请求体 `code`，仅返回 `courseName`、`className`、`academicYear`、`term`、`ownerName`。 |
| `POST /api/mobile/course-invitations/join` | `course:invitation:join` | 请求体再次提交 `code`，锁内复核后返回 `courseId`、`courseName`、`className`。 |
| `GET M` | `course:course:query` | 课程信息、教师团队与本人可见内容，不返回学生名单。 |
| `POST M/leave` | `course:member:leave` | 本人主动退课。 |
| `GET M/knowledge-points` | `course:knowledge:list` | 本课 `ACTIVE` 目录与名称搜索（`keyword`），筹备课 `403`、归档课 `readOnly=true`（已实现，见 [MobileKnowledgePointController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileKnowledgePointController.java)）。 |
| `GET M/knowledge-points/{pointId}` | `course:knowledge:query` | 说明、目标、属性、同课 `ACTIVE` 前置/后继知识点及 `linkedTasks`（仅该点关联、已向本人开放的 `PUBLISHED` 任务与个人完成摘要，按任务列表规则排序，不记查看）；跨课 `403`，关联列表加载不写入查看记录（已实现）。 |
| `GET /api/mobile/tasks/todo` | `course:task:todo` | 仅本人有权访问的进行中课程，逐条带课程标识；返回 `ongoingCourseCount`、`pendingCount`、`overdueRequiredCount`、`requiredTasks`（未完成必做，逾期优先）与 `optionalTasks`（未完成选做，独立列表）；`HISTORICAL` 不进入待办与逾期计数，排序见[底部导航与学习首页](course-interaction.md#底部导航与学习首页)（已实现，见 [MobileTaskTodoController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileTaskTodoController.java)）。 |
| `GET M/tasks` | `course:task:list` | 仅本人分配、本课 `PUBLISHED` 且未删除任务；可选筛选 `scope=REQUIRED\|OPTIONAL\|HISTORICAL`、`completion=INCOMPLETE\|COMPLETED`、`due=OVERDUE\|WITH_DUE\|NO_DUE`（非法值 `400`）。返回 `courseId`、`courseStatus`、`readOnly`、`counts`（筛选前各范围总数与未完成数）与 `items`；归档课程只读可看（已实现，见 [MobileCourseTaskController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileCourseTaskController.java)）。 |
| `GET M/tasks/{taskId}` | `course:task:query` | 学生版任务详情、本人进度与关联 `ACTIVE` 知识点，只读且不写查看记录或进度。未发布/未删除校验失败或本人无分配 `403`；已撤回 `200402`；筹备课 `403`；归档可读。MVP-02 起返回 `completionMode`、`canSubmit`、本人 `submission{id,content,submittedAt}` 与已发布 `evaluation{id,score,feedback,publishedAt,updatedAt}`（发布前与未提交时为 `null`），列表/摘要同步返回 `completionMode`、`canSubmit`（已实现）。 |
| `POST M/tasks/{taskId}/views` | `course:task:view` | 进行中课程实际打开详情后显式上报：首次查看时间仅首次写入，最近查看时间更新为服务器当前时间，无进度行时新建 `version=1`；不改变完成状态/版本、不写进度事件或安全审计。返回 `firstViewedAt`、`lastViewedAt`、`progressVersion`；归档 `200002` 零写入（已实现）。 |
| `PUT M/tasks/{taskId}/completion` | `course:task:complete` | 请求体严格为 `{"completed": boolean, "progressVersion": 正整数}`（缺失/未知字段/非法版本 `400`）。返回本人 `completed`、`completedAt`、`progressState`、`overdue`、`progressVersion`、`viewed`、`completionMode`、`canComplete`、`canSubmit`、`readOnly`。相同目标状态重复提交幂等无新事件（旧版本亦直接返回当前状态）；目标相反且版本不符返 `200501`；归档 `200002`、撤回 `200402`；作业型任务不进入手动完成/撤销状态机并返回 `201002`（仍先做请求体、课程/任务/分配/撤回/归档等基础校验，已实现）。 |
| `POST M/tasks/{taskId}/submissions` | `course:task:submit` | MVP-02 已实现：严格 `{"content":"非空纯文本"}`（≤5000 字符，未知字段/冒名 `400`）；仅本人有效分配、进行中课程、已发布作业型任务，未过当前截止；同事务写提交、完成进度与 `COMPLETED` 事件且时间一致；返回提交与进度（`canComplete=false/canSubmit=false`）。重复/并发重复 `201001`、截止后 `201003`、撤回 `200402`、归档 `200002`、无分配/越权 `403` 并审计；无自动幂等重试。 |
| `GET M/tasks/{taskId}/progress-events` | `course:task:history` | 仅本人任务的完成与撤销历史 `{ taskId, events: [{ id, eventType, progressVersion, occurredAt }] }`，按时间与 ID 倒序；查看不产生事件，已撤回 `200402`（已实现）。 |
| `GET /api/mobile/feedback/recent` | `course:task:query` | **M5.5 5C 已实现（#163）**：无请求参数，身份仅取登录会话，要求启用学生且为有效课程成员，响应 `no-store`。返回本人已发布的正式评价（不含草案），按评价 `updated_at DESC, id DESC` 排序且不分页（`items` 全量，含 `ARCHIVED` 课程并返回 `courseStatus`）；每条含 `evaluationId/courseId/courseName/className/courseStatus(ONGOING|ARCHIVED)/taskId/taskTitle/score/feedback/version/publishedAt/updatedAt`，查询与响应不含 `course_task_submission.content`、作答正文或 `agent_draft` 字段；修正原地更新原条目；失去成员资格、跨账号或任务已删除/撤回后不可见。沿用既有 401/403/503，不新增错误码。 |
| `GET M/analytics/me` | `course:analytics:me` | **已实现（T10 #80 / T11 P0 #81）**。仅本人学习概览，无 `studentId` 参数，身份仅取登录会话：进行中返回实时统计，归档课程返回最新快照中本人记录（仅当本人在归档时属于当前统计学生；否则 `200601`），每次读取前仍复核当前成员、账号与状态。返回 `meta`（归档/补建含 `archivedAt/capturedAt/sequenceNo`）、`courseId/courseStatus`、必做 `requiredCompletion` 与 `requiredCompletedCount/requiredIncompleteCount`、`deadlines`（四项比例及分母，不含逾期人数）、`optionalAssignedCount/optionalCompletedCount`、`historicalAssignedCount/historicalCompletedCount`、`upcomingDeadlines`（未完成且未逾期的必做，按 `dueAt` 升序最多 5 条）与 `knowledgePoints`（`pointId/name/fullPath/pointStatus/completedCount/totalCount/percent`，其中 `percent` 无必做对时为 `null`；仅任务执行进度，无掌握度）。不含同学名单、排名、有效学生总数或课程级聚合。无可用快照或本人不在归档快照统计范围时 `200601`、筹备课或非当前成员 `403` 并记 `COURSE_ACCESS_DENIED`；读接口不写查看/进度/事件/审计（除越权拒绝）。见 [MobileCourseAnalyticsController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileCourseAnalyticsController.java)。 |
| `GET M/analytics/me/trend` | `course:analytics:me` | **已实现（T11 P1 #81）**。仅本人每日完成趋势，身份只取登录会话，**不接受 `studentId` 或 `snapshotId` 参数**（传入不作跨人/跨批次选择，服务端仍按当前归档/实时规则解析）。查询参数与教师趋势同规则：不传默认近 14 天；`range=7\|14\|30`；或成对 `from`/`to` 北京时间日期闭区间（`YYYY-MM-DD`，最多 366 天，`from<=to`）；`range` 与日期混用、缺一对、非法日期/跨度均 `400`。预设范围结束日为统计时点 `asOf` 的北京日期（实时为请求时点，归档为本人最新快照的 `asOf`），自定义为闭区间；归档且本人不在快照统计范围或无可读快照返回 `200601`，筹备/非当前成员 `403` 并记 `COURSE_ACCESS_DENIED`。返回 `meta`、`courseId`、`mode`（`RANGE`/`CUSTOM`）、`presetDays`（自定义为 `null`）、`from`、`to`、`totalCompletedCount` 与逐日 `items[{ date, completedCount }]`（无完成日补 0）。只统计本人当前有效完成（`completed=true` 且有 `completedAt`），含必做与选做，不含历史补学、撤回任务或已退出当前统计；撤销重算、再完成只计新日期，不读事件表累加；归档按快照冻结事实。只读，不写查看/进度/事件/审计（除越权拒绝）；不含任何同学信息、待关注或导出内容。 |

任务视图分开返回 `requirement`（教师要求）、`assignmentScope`（`REQUIRED/OPTIONAL/HISTORICAL`）、`completionMode`、`completed`、`completedAt`、`firstViewedAt`、`lastViewedAt`、`progressVersion`、`progressState`、`viewed`、`overdue`、`canComplete`、`canSubmit`、`readOnly`，详情另含 `instructions`、`learningObjective`、`estimatedMinutes` 与 `knowledgePoints`。任务摘要/列表/待办/关联任务另返回 `taskVersion`、`updatedAfterPublish`、`latestUpdateAt`（存在发布后修改/延期事件及最近时间），供 H5 展示“任务已更新”；该标记只读。`progressState` 由服务端时钟按当前有效 `due_at` 派生（`NOT_STARTED`、`PENDING`、`OVERDUE`、`COMPLETED`、`OVERDUE_COMPLETED`，选做/历史为 `COMPLETED` 或 `INCOMPLETE` 且 `overdue=false`），`progressVersion` 无进度行时为 `1`，仅有效完成/撤销递增，详见[教学任务](course-tasks.md#标记与撤销完成)。`HISTORICAL` 表示[历史补学](course-tasks.md#发布范围与中途入课)，不能由客户端按当前截止时间反推。归档只读，不上报查看或修改进度。全部 Mobile 任务接口仅从登录会话确定学生，不接受 `studentId` 参数，不存在教师代标或查看他人进度的入口；已撤回任务从学生端全部读取路径移除，详情/查看/完成/撤销/历史返回 `200402`。

## Web 学情与导出

### 学情视图（T10 #80 与 T11 P0 #81 已实现）

以下 5 个视图接口、快照列表、趋势与待关注仅要求 `course:analytics:query`（仅 `teacher` 角色，负责人与协作教师均可，服务层仍校验当前课程教师成员资格）；导出同时要求 `course:analytics:export` 与 `course:analytics:query`。视图、快照、趋势与待关注为只读 `GET`，响应带 `Cache-Control: no-store` 与元数据 `meta: { source, asOf, metricVersion: "M2.4-v1", snapshotId, archivedAt?, capturedAt?, sequenceNo? }`：进行中默认 `LIVE`（`snapshotId=null`，其余快照字段为空）；归档默认最新快照（`ARCHIVE` 或 `UPGRADE_BASELINE`，`asOf` 为归档时点或补建采集时点）。5 个视图接口均接受可选查询参数 `snapshotId`（十进制字符串）：只在完成当前教师成员资格授权后解析并只允许本课批次；跨课快照返回 `403` 并记 `COURSE_ACCESS_DENIED`（不暴露是否存在），本课不存在批次或课程无可用快照返回 `200601`。课程状态门禁：`ONGOING` 默认可读实时；`PREPARING` 返回 `200002`；`ARCHIVED` 无可用快照返回 `200601`，绝不计算实时值；恢复课程后默认回到 `LIVE`，旧批次仅在显式传 `snapshotId` 时读取；再次归档新增下一序号并保留旧批次。数据库/查询异常及快照 JSON 内容损坏或反序列化失败返回 `503`（导出同样不生成文件、不写审计）。比例字段均为 `{ numerator, denominator, percent }`，`percent` 为 0–100 一位小数 `HALF_UP`，分母为 0 时 `null`；空课程快照头保留零计数与 `null` 比例。实现见 [WebCourseAnalyticsController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseAnalyticsController.java)。

| 方法与路径 | 操作权限 | 输入与结果 |
| --- | --- | --- |
| `GET W/analytics` | `course:analytics:query` | 课程概览：`meta`、课程信息、`activeStudentCount`、`publishedTaskCount/requiredTaskCount/optionalTaskCount`、`requiredCompletion`、`deadlines`（`denominator/onTime/overdueCompleted/overdueIncomplete/dueCompleted/overdueStudentCount`）、`statusDistribution`（五类必做人次）、`lowCompletionTasks`（完成率较低的必做任务前 5，仅分母大于 0）。可选 `snapshotId`。 |
| `GET W/analytics/tasks` | `course:analytics:query` | 查询参数 `pageNo/pageSize`、可选 `requirement=REQUIRED\|OPTIONAL`、`keyword`（非法值 `400`）与 `snapshotId`。返回 `meta`、`total/pageNo/pageSize`、学生数、任务计数与分页 `items`：必做含 `requiredCompletion` 与 `deadlines`；选做仅含 `optionalParticipation`（分母为统计范围内有效学生数），不返回逾期指标。 |
| `GET W/analytics/students` | `course:analytics:query` | 查询参数 `pageNo/pageSize`、可选 `scope=CURRENT\|HISTORICAL`（默认 `CURRENT`）、`keyword`（非法值 `400`）与 `snapshotId`。当前行含最小身份、成员/账号状态、必做完成率、逾期未完成数、选做/历史单列计数并包含零分配学生；实时 `LIVE` 下另返回学生自愿共享的 `planProgress`（`null` 为未共享，`{completedCount,totalCount,percent}` 仅含汇总且无计划项时 `percent=null`；快照/历史不读取共享表且 `planProgress` 为 `null`，导出工作簿与归档快照不含进度数据）；历史行 `includedInCurrentStats=false`，仅有 `recordedTaskCount/recordedCompletedCount`，不计入当前比例。 |
| `GET W/analytics/students/{userId}` | `course:analytics:query` | 可选 `snapshotId`。本课当前或历史学生明细：当前学生含 `requiredCompletion`、`deadlines`、选做/历史计数与 `pendingRequiredTasks`（含 `overdue`）；历史学生仅展示“不计入当前统计”与 `recordedTasks`；非本课统计范围内学生成员返回 `403` 并记 `COURSE_ACCESS_DENIED`（快照读取按快照冻结的学生范围）。 |
| `GET W/analytics/knowledge-points` | `course:analytics:query` | 可选 `snapshotId`。未删除知识点/章节（含停用节点及 `status`）：`pointId/parentId/nodeType/name/fullPath/depth`、必做/选做关联任务数、`involvedStudentCount` 与按 `(taskId, studentId)` 去重后的 `requiredCompletion`（快照返回冻结子树）。 |
| `GET W/analytics/snapshots` | `course:analytics:query` | **已实现（T11 P0）**。返回本课快照批次列表（按 `sequenceNo` 倒序）：`courseId`、`defaultSnapshotId`（仅 `ARCHIVED` 且存在快照时为最新批次，否则 `null`）、`items[{ id, sequenceNo, source, archivedAt, capturedAt, actorUserId, metricVersion, defaultSnapshot }]`。仅本课批次，不跨课；`actorUserId` 为最小标识，升级补建为空。 |

### 趋势、待关注与导出（T11 P1 #81 已实现）

| 方法与路径 | 操作权限 | 输入与结果 |
| --- | --- | --- |
| `GET W/analytics/trend` | `course:analytics:query` | 可选 `snapshotId` 与趋势区间参数。不传区间默认近 14 天；`range=7\|14\|30` 与 `from`/`to` 二选一（混用 `400`）；自定义 `from`/`to` 须成对、合法北京时间日期 `YYYY-MM-DD`、`from<=to` 且含端跨度 ≤366 天（否则 `400`）。预设范围结束日为统计时点 `asOf` 的北京日期（实时为请求时点，归档/基线为快照统计时点），自定义为闭区间。返回 `meta`、`courseId`、`mode`（`RANGE`/`CUSTOM`）、`presetDays`、`from`、`to`、`totalCompletedCount`、`items[{ date, completedCount }]`：按北京时间自然日 `[00:00, 次日 00:00)` 归集当前有效学生的当前有效完成记录（`completed=true`、`completedAt` 非空，含必做与选做，不含历史补学、撤回任务、退出当前统计学生），无完成日补 0；撤销后原日期不计、再完成只计新完成日期。只读独立查询，不改变完成率、不写数据/审计（除越权拒绝）；`403`/`200601`/`200002`/`503` 与视图同规则。 |
| `GET W/analytics/attention` | `course:analytics:query` | 可选 `snapshotId`。返回 `meta`、`courseId`、`ruleVersion`（`M2.4-attention-v1`）、`activeStudentCount` 与 `items[{ userId, username, realName, className, rules[] }]`，仅含命中至少一条固定规则的当前有效学生（归档按快照冻结学生与事实），按学号、`userId` 稳定排序。规则 `code`/`label` 为 `OVERDUE_REQUIRED`（逾期未完成必做 ≥1）、`MULTIPLE_OVERDUE_REQUIRED`（≥3）、`LOW_DUE_COMPLETION`（已截止必做分母 ≥5 且完成人次×100 < 分母×60，原始整数比较，恰 60% 不触发）、`LONG_UNVIEWED_REQUIRED`（待完成必做，且 `joinedAt`、`assignedAt` 均 ≤ `asOf-7 天`，`lastViewedAt` 为空或 ≤ `asOf-7 天`）；各规则带可核对依据字段（`overdueRequiredCount`、`dueRequiredDenominator/dueCompletedCount/dueCompletion`、`joinedAt/sevenDaysBeforeAsOf`）与 `relatedTasks[{ taskId, title, taskType, priority, dueAt, overdue, assignedAt, lastViewedAt }]`。只读，不写提醒/事件/安全审计（除越权拒绝），无 Mobile 对应接口；不预测能力、不评价态度、不输出风险分或能力等级。 |
| `POST W/analytics/export` | `course:analytics:export` **且** `course:analytics:query` | **严格请求体** `{ "snapshotId"?: string \| null, "confirmed": true }`（`snapshotId` 为十进制正整数字符串或 `null`；未知字段、缺少确认、`confirmed` 非布尔 `true`、非法 `snapshotId` 均 `400` 且不返回文件）。`source`/`snapshotId` 解析与读取一致（进行中默认实时；归档默认最新快照；可显式选本课旧批次；恢复后默认实时；跨课快照 `403` 并记 `COURSE_ACCESS_DENIED`；本课无此批次 `200601`；筹备 `200002`）。成功直接返回 XLSX 文件字节（`Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`、`Content-Disposition: attachment; filename="course-analytics-<courseId>-live.xlsx"` 或 `...-snapshot-<id>.xlsx`、`Content-Length`、`X-Content-Type-Options: nosniff`，`Cache-Control: no-store`）。四表固定（见[学情导出](course-analytics.md#excel-学情导出)），文本按字符串及 `@` 格式写入并对 `= + - @`/制表/回车/换行开头前置单引号中和，数值列仍为数值，不生成公式/外链/宏。只读事务取数→内存生成→独立事务写 `COURSE_ANALYTICS_EXPORTED` 严格审计并提交→之后才设置 XLSX 头并写字节；生成失败返回 JSON `500`“生成导出文件失败，未导出文件”，审计失败返回 JSON `503`“导出审计写入失败，未导出文件”，失败响应无 XLSX 头/字节且不残留审计。审计仅记导出人、课程、时间、来源、批次/序号、范围与各表行数，不含表格内容；不写教学事件、不改快照/进度/查看时间。 |

各视图按[统计范围](course-analytics.md#统计范围)计算。比例同时返回 `numerator`、`denominator` 与 `percent`（0–100，分母为零时为 `null`）。区分 `LIVE`、`ARCHIVE` 和 `UPGRADE_BASELINE` 数据来源，返回 `asOf`、`metricVersion` 和适用的 `snapshotId`。历史批次参数只在本课权限范围内解析，归档课程默认使用当前归档批次；趋势、待关注与导出共用统一数据集与来源解析。

## 课程业务错误码

沿用[HTTP 与业务码分离](api-contract.md#http-状态码与业务错误码)。未认证 401，权限不足或跨课程 403，限流 429，依赖不可用 503；普通业务冲突为 HTTP 200 且 `code` 非零。仅在完成授权后返回有资源语义的错误。邀请码未通过校验时不泄露课程或成员信息。

| 分段 | 细分码建议 | 客户端处理 |
| --- | --- | --- |
| `2000xx` 课程 | `200001` 重复开课、`200002` 状态不允许、`200003` 非空课程、`200004` 重复归档课程（提示可恢复原课程） | 核对原课程或刷新状态 |
| `2001xx` 成员 | `200101` 已加入、`200102` 不满足添加条件、`200103` 转让冲突 | 刷新名单或重选目标 |
| `2002xx` 邀请 | `200201` 邀请码不可用 | [预览和加入](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileCourseInvitationController.java)仅收 `code`。空白或额外业务字段返回 `400`。非空无效码统一计次。有效码遇已加入、被移除分别返回 `200101`、`200102`。 |
| `2003xx` 知识点 | `200301` 同级重名、`200302` 结构冲突、`200303` 已引用 | 纠正目录或改为停用 |
| `2004xx` 任务 | `200401` 发布条件不足、`200402` 已撤回、`200403` 不允许的修改 | 核对知识点或刷新任务；`200403` 含固定字段改动、缩短/清空/新增截止、草稿查看进度或编辑已撤回任务 |
| `2005xx` 进度 | `200501` 当前进度不可更改（进展版本冲突/并发相反操作） | 刷新本人进度后重试 |
| `2006xx` 学情 | `200601` 统计批次不可用（完成授权后，本课不存在指定快照、归档课程无可用快照、或 Mobile 本人不在归档快照统计范围内；绝不使用实时值或零值伪装冻结快照） | 核对批次或等待快照生成，不用实时值伪装历史 |
| `2007xx` 异常交接 | `200701` 交接条件变化、`200702` 重复开课冲突 | 刷新待交接清单或重选教师 |
| `2008xx` 导入 | `200801` 文件或行数超限、`200802` 模板无效、`200803` 预览已变化 | 修正文件或重新预览 |
| `2009xx` 通用 | `200901` 版本冲突、`200902` 幂等键参数冲突 | 保留本地输入，提示重新加载后核对 |
| `2010xx` 作业与评价（MVP-02 #115） | `201001` 作业已提交不能重复提交、`201002` 当前任务完成方式不允许该操作（作业型手动完成/撤销或非作业型提交评价）、`201003` 已超过截止时间不能提交、`201004` 该作答已发布评价需使用修正 | 保留本地输入；重复/截止刷新任务详情核对，人工评价修正按版本重新加载；详见 [agent-assignments.md](agent-assignments.md) |
| `2011xx` 学习计划（MVP-04 #124） | `201101` 尚无生效学习计划、`201102` 已完成计划项不可修改或删除、`201103` 计划项不存在或不属于当前计划 | 刷新计划后重试；草案失效/版本冲突按错误码重新生成或重载；详见 [agent-study-plan.md](agent-study-plan.md) |

## M4 学习计划 Mobile 接口（MVP-04 #124）

前缀 `M = /api/mobile/courses/{courseId}/study-plan`，全部响应 `no-store` 且严格拒绝未知字段（请求 DTO 使用 Jakarta Validation）；接口基础权限 `course:plan:manage`，AI 入口（`POST M/generations`、`POST M/adjustments`、`POST M/drafts/{id}/confirm|reject|regenerate`）另需 `course:agent:plan:generate`，仅学生角色持有；`POST M/adjustments` 携带非空 `mistakes` 时还要求记录模块 `course:record:manage` 与 `course:agent:record:generate`（空集合调整不依赖）。支持 `GET M` 查询本人当前生效计划、容量/截止提示与待确认草案（ID 为十进制字符串）；`POST M`/`PATCH M` 创建/更新目标与每日预算并替换旧生效计划（旧计划及完成记录保留为 `REPLACED`）；`POST M/items`、`PATCH M/items/{itemId}?version=`、`DELETE M/items/{itemId}?version=`、`PUT M/items/{itemId}/completion` 维护计划项与完成状态（已完成项不可改删；完成不代交作业；已完成项来源失效时仍保留）；`POST M/generations`、`POST M/adjustments` 生成可编辑草案（调整授权错题按 `{id,version}` 本次选择，ID 字符串）；`POST M/drafts/{id}/confirm|reject|regenerate` 整份确认、拒绝、重新生成。MVP-05 追加 `PUT M/share`（`{planId, enabled}`，绑定当前计划与成员资格，默认关闭，撤销/结束/替换/退课即失效）且 `GET M` 返回 `share`。业务与安全细则见 [agent-study-plan.md](agent-study-plan.md) 与 [agent-engineering.md](agent-engineering.md)。
