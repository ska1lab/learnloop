# M4 工程边界与验证入口

沿用现有四模块后端、PostgreSQL、Spring AI、教师 Web 和学生 H5。以下为业务契约，实际迁移号、接口路径和源码位置随实现登记。旧 M4 预排迁移号、表清单及接口清单不再占位。

| 已认证操作 | 应用边界 | 写入与约束 |
| --- | --- | --- |
| 发起七种助手请求之一 | 课程、操作、目标、必要输入和本次授权。返回可编辑草案、影响及依据或明确失败原因 | [运行记录](agent-execution.md)与[统一草案](agent-confirmation.md)分离。角色从当前身份取得，模型不可写业务 |
| 确认或拒绝 | 草案标识、决定、允许修改的字段和预期目标版本。返回决定与成果标识 | 一个终态，按当前权限防重。确认时写入业务及必要审计；确认与重新生成在同一事务重验有效期、成员加入时点、知识点版本、资料版本/可见性/隐藏内容/活动切片/知识点关联 |
| 提交作答、发布或修正评价 | 扩展 M2 任务完成方式，沿用任务分配及课程范围 | [提交与评价](agent-assignments.md)独立存储，提交与完成原子写入 |
| 维护学习记录 | 同一套本人列表、详情和增删改接口，按类型校验 | [统一记录](agent-learning-records.md)按所属学生和课程隔离 |
| 制定、调整与完成 | 当前计划、计划项、调整依据及差异 | [七天计划](agent-study-plan.md)保证单一生效和已完成保护，调整证据可复用确认记录 |
| 共享、查询进度与配置 | 本人选择当前计划，教师端只读必要汇总。课程负责人维护开关 | [授权](agent-security.md)在读取时核对，避免写入历史快照。教师最近摘要可关联已采纳成果 |

遵循[统一 API](api-contract.md)及[权限模型](auth-permission.md)。Web、H5 沿用各自请求封装。校验失败、无权限、限流、停用或超时均返回可理解原因，不暴露私人内容。禁止未接入的工具通过模拟数据对外开放。

## MVP-01 已实现范围（#114）

本单元落地教师任务生成至 M2 草稿确认的后端、Web、迁移与测试。

### 迁移、表与权限

- `sql/migrations/V033__create_agent_tables.sql`：`course_ai_setting`（无行默认开启）、`agent_run`、`agent_tool_call`、`agent_draft`、`agent_draft_evidence`；重建 `ai_invocation_log.purpose` CHECK 加入 `AGENT_GENERATION`、`AGENT_TOOL_RETRIEVAL`。后续场景扩大 `scene` CHECK 时追加迁移。
- `sql/migrations/V034__seed_agent_permissions.sql`：仅向 `teacher` 授予 `course:agent:task:generate`；确认接口同时要求 `course:task:create`。
- 运行记录只保存用户、课程、角色、场景、时间、模型/工具次数、工具名与状态（工具名仅按白名单归一化为 `COURSE_EVIDENCE_SEARCH`/`UNKNOWN`）、耗时、终态和脱敏失败码/分类；不保存提示词、教师要求、草案正文、证据片段或密钥。`AGENT_TOOL_RETRIEVAL` 同时记录初始检索与模型请求的工具检索（`task_ref=agent-task-generation`）；`tool_calls`/`tool_rounds` 统计模型发起的只读工具调用。

### 公开接口（Web 教师端，全部 `no-store`、严格未知字段拒绝）

| 方法与路径 | 权限 | 输入与结果 |
| --- | --- | --- |
| `POST /api/web/courses/{courseId}/agent/task-generations` | `course:agent:task:generate` | `{pointId, requirement}`；按同课启用知识点与学生可见资料执行受控检索与最多 3 轮只读工具调用，仅保存 `PENDING` 草案与证据快照 |
| `POST /api/web/courses/{courseId}/agent/drafts/{draftId}/confirm` | `course:agent:task:generate` 且 `course:task:create` | `{title, instructions}`；重验权限、开关、有效期、成员加入时点、知识点版本、资料版本/可见性/隐藏内容/活动切片及资料-知识点关联，同事务写入 `ACCEPTED`、M2 `DRAFT` 任务（`source=AGENT_DRAFT`）与 `AGENT_DRAFT_CONFIRMED` 审计；`updateAccepted` 未命中也抛出冲突回滚任务 |
| `POST /api/web/courses/{courseId}/agent/drafts/{draftId}/reject` | `course:agent:task:generate` | 仅本人草案；有效 `PENDING -> REJECTED`，幂等重放，写 `AGENT_DRAFT_REJECTED` 审计，不改正式任务；已过期/来源失效则置 `INVALIDATED` 并返回失效错误 |
| `POST /api/web/courses/{courseId}/agent/drafts/{draftId}/regenerate` | `course:agent:task:generate` | 先事务内使旧 `PENDING` 草案失效（有效来源记 `REGENERATED`，已过期/来源失效记实际原因如 `EXPIRED`/`SOURCE_CHANGED`）并记审计，再复用原知识点与要求生成新草案 |

草案状态仅 `PENDING`、`ACCEPTED`、`REJECTED`、`INVALIDATED`：`ACCEPTED` 同内容重试返回原任务 ID，异内容冲突；`REJECTED`/`INVALIDATED` 不能确认；过期、退课重入（`joined_at` 变化）、知识点版本变化、资料撤权/恢复、换版、隐藏内容变化、切片失效或资料解绑均使旧草案失效并保持失效。同一教师/课程/场景成功生成新草案时自动将其他旧 `PENDING` 草案置 `INVALIDATED/REGENERATED`。课程开关关闭与模型不可用仅阻止确认/生成，不永久失效草案。确认前不写 `course_task`，确认后仅创建草稿，M2 另行发布后学生可见。

### 执行与隔离

- `cn.learnloop.system.agent`：`TeacherAgent`/`StudentAgent` 配置注册表按角色和场景维护只读工具白名单（MVP-01 仅 `TeacherAgent` 的 `COURSE_EVIDENCE_SEARCH`）；应用控制 JSON 动作协议（`tool`/`final`/`insufficient_evidence`），每轮单个只读查询，最多 3 轮工具请求/4 次工具调用，不启用底层自动工具循环。实现类 `AgentTaskServiceImpl`、执行网关 `AgentChatGateway`。
- 检索复用 `RetrievalService` 与 M3 评测/索引/引用数据，`RetrievalRequest` 新增受众角色参数，Agent 以真实教师成员身份校验、以 `STUDENT` 受众过滤资料（仅 `ALL_COURSE` 且隐藏内容已确认）；旧 M3 问答默认受众=真实成员角色，行为不变。Agent 不创建 `rag_conversation`/`rag_qa_turn`。
- `AgentAccessGuard` 在受理、每次模型/工具步骤和保存草案/确认前复核 RBAC、会话、成员、课程状态；`AgentRuntimeGuard` 使用 Redis 固定窗口限流（默认每用户每分钟 6 次）与每用户 1/平台 4 并发租约；`AgentChatGateway` 复用 `DynamicAiModelRegistry`/`AiCallExecutor`，总超时 60 秒（`learnloop.agent.*` 可配）。限流/并发返回 HTTP 429，超时/模型停用/课程停用/输出无效返回明确业务错误并落脱敏运行记录；Redis 依赖故障返回 HTTP 503 并记录 `DEPENDENCY_UNAVAILABLE`（不伪装为限流/并发）。
- 任务草稿写入经 `CourseTaskService.createAgentDraft` 在确认事务内调用，复用课程全局锁序 `sys_user -> course -> course_member -> sys_session -> course_task`。

### 业务错误码（`AgentErrorCodeConstants`，400xxx）

`400401` 草案不存在或不可访问、`400402` 草案已失效、`400403` 状态冲突、`400404` 已过期、`400405` 已作出不同决定、`400407` 课程助手停用、`400408` 模型不可用、`400409` 依据不足拒答、`400410` 模型输出无效、`400411` 工具未授权/参数越权、`400412` 工具轮数上限、`400413` 超时、`400416` 运行失败。输入参数校验沿用 HTTP 200 + 业务码 400；HTTP 429/403/503 分别由限流并发、双重权限/资源越界、依赖故障返回。

### Web 接入

- `web/src/api/agent.ts`、`web/src/types/agent.ts`、`web/src/components/courses/TaskGenerationSheet.vue` 与 `CourseTasksView.vue` 的「AI 生成任务」入口：选择启用知识点、输入要求、预览并编辑标题/说明、查看资料受众/可见范围与原文出处、确认/拒绝/重新生成；确认后跳转现有 M2 任务编辑器补齐字段并另行发布。确认/拒绝/重新生成遇到失效类业务错误时本地草案切换为失效并禁用按钮；切换课程重置本地草案；手动新建/编辑/发布路径保持不变，入口需同时具备 `course:agent:task:generate` 与 `course:task:create`。
- `SystemAiMonitoringView.vue` 增加两种新调用用途的中文标签。

### 验证记录

- 后端定向：`.\backend\mvnw.cmd -f backend/pom.xml -q test "-Dtest=AgentOutputParserTest,AgentDraftPolicyTest,WebCourseAgentControllerTest,FlywayMigrationPostgresTest,MigrationResourcesTest,AgentTaskPostgresTest,RagGovernancePostgresTest" "-Dsurefire.failIfNoSpecifiedTests=false"`（环境：PostgreSQL 17 + pgvector、Redis 本地，受控 HTTP 模型替身；`DB_PASSWORD` 由本地 `.env.local` 注入，勿导出演示数据环境变量污染测试）。
- 后端全量：`.\backend\mvnw.cmd -f backend/pom.xml -B test package`（learnloop-admin 272 项通过）；Web：`pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（63 文件 508 项通过）、`pnpm build`（详见验收矩阵）。
- 真实模型供应商调用与真实浏览器/H5 联调未运行：当前会话未获真实模型费用/目标授权，真实模型语义与浏览器证据需在具备批准目标与凭据的环境补录，不得以替身结果替代。

## MVP-02 已实现范围（#115）

已落地任务完成方式、单次文本提交、教师逐份批改、人工评价发布/修正、单份反馈助手草案与 Mobile H5 提交/评价查看；真实模型供应商与真实浏览器/H5 联调证据待补录。范围与页面见[作业与评价](agent-assignments.md)、[工作流](agent-workflow.md)。

### 迁移、表与权限

- `sql/migrations/V035__extend_course_task_for_submission_evaluation.sql`：`course_task.completion_mode`（默认 `SELF_MARK`）、`course_task_submission`（同任务/学生唯一并外键绑定分配）、`course_task_evaluation`（同任务/学生唯一，分数 0–100 CHECK）。
- `sql/migrations/V036__extend_agent_for_submission_feedback.sql`：`agent_run.point_id` 可空、场景 CHECK 扩展 `SUBMISSION_FEEDBACK` 并约束反馈运行 `point_id IS NULL`；`agent_draft` 增加目标任务/版本、学生、提交、原始/最终反馈、评价外键与按场景重建的形态/终态 CHECK；新增反馈目标索引。
- `sql/migrations/V037__seed_assignment_feedback_permissions.sql`：仅向 `student` 授予 `course:task:submit`，仅向 `teacher` 授予 `course:task:grade`、`course:agent:feedback:generate`；`admin` 不获得课程权限。

### 公开接口（Web/Mobile，全部 `no-store`、严格未知字段拒绝）

| 方法与路径 | 权限 | 输入与结果 |
| --- | --- | --- |
| `POST/PATCH /api/web/courses/{courseId}/tasks[/{taskId}]` | `course:task:create`/`course:task:update` | 新增 `completionMode`；草稿可改，已发布传入即 `200403`，复制保留、Agent 草稿默认 `SELF_MARK` |
| `GET /api/web/courses/{courseId}/tasks/{taskId}/submissions` | `course:task:grade` | 分页与 `status=UNSUBMITTED\|SUBMITTED\|EVALUATED` 筛选，返回计数与不含作答正文的学生行 |
| `GET /api/web/courses/{courseId}/tasks/{taskId}/submissions/{submissionId}` | `course:task:grade` | 单份作答正文、提交/完成时间、最小学生信息与当前评价或 `null` |
| `POST /api/web/courses/{courseId}/tasks/{taskId}/submissions/{submissionId}/evaluations` | `course:task:grade` | 严格 `{score, feedback}` 首次发布；重复返回 `201004` |
| `PATCH /api/web/courses/{courseId}/tasks/{taskId}/submissions/{submissionId}/evaluations/{evaluationId}` | `course:task:grade` | 严格 `{version, score, feedback}` 修正；旧版本 `200901`，写修正审计且不改提交/完成时间 |
| `POST /api/web/courses/{courseId}/agent/feedback-generations` | `course:agent:feedback:generate` 且 `course:task:grade` | 严格 `{taskId, submissionId}`；仅返回该份作答生成的 `PENDING` 反馈草案与证据，不返回分数 |
| `POST /api/web/courses/{courseId}/agent/feedback-drafts/{draftId}/confirm` | `course:agent:feedback:generate` 且 `course:task:grade` | 严格 `{score, feedback}`；同事务确认草案、首次发布评价与两类审计，返回评价 |
| `POST /api/web/courses/{courseId}/agent/feedback-drafts/{draftId}/reject` | `course:agent:feedback:generate` | 仅本人草案，幂等拒绝，不改正式评价 |
| `POST /api/web/courses/{courseId}/agent/feedback-drafts/{draftId}/regenerate` | `course:agent:feedback:generate` 且 `course:task:grade` | 先使旧待确认反馈草案失效再针对原目标重新生成 |
| `POST /api/mobile/courses/{courseId}/tasks/{taskId}/submissions` | `course:task:submit` | 严格 `{content}` 非空且 ≤5000 字符；同事务写提交、完成进度与事件，返回提交与完成信息 |
| `PUT /api/mobile/courses/{courseId}/tasks/{taskId}/completion` | `course:task:complete` | 自主任务保持原行为；作业型任务不进入手动完成/撤销状态机并返回 `201002`（仍先做请求体、课程/任务/分配/撤回/归档等基础校验） |
| `GET /api/mobile/courses/{courseId}/tasks/{taskId}` | `course:task:query` | 返回 `completionMode`、`canSubmit`、本人 `submission{id,content,submittedAt}` 与已发布 `evaluation{id,score,feedback,publishedAt,updatedAt}`；发布前评价为 `null` |

### 业务错误码与审计

- `CourseErrorCodeConstants` 新增 `201001` 提交已存在、`201002` 完成方式不允许该操作、`201003` 超过截止时间、`201004` 评价已发布；分数越界/非整数/反馈为空/内容非法为 HTTP 200 + 业务码 `400`；版本冲突复用 `200901`；撤回复用 `200402`；归档 `200002`；越权/跨课 `403` 并写 `COURSE_ACCESS_DENIED`。
- `AuditEventType` 新增 `COURSE_TASK_EVALUATION_PUBLISHED`、`COURSE_TASK_EVALUATION_CORRECTED`；审计白名单新增 `evaluationId`、`submissionId`、`studentId`、`score`、`previousScore`、`feedbackChanged`、`evaluationVersion`。反馈草案继续使用 `AGENT_DRAFT_CONFIRMED`/`AGENT_DRAFT_REJECTED`/`AGENT_DRAFT_INVALIDATED`。

### 执行与隔离

- `AgentFeedbackServiceImpl` 复用 `TeacherAgent` 配置（白名单仍仅 `COURSE_EVIDENCE_SEARCH`）、`AgentAccessGuard`、`AgentRuntimeGuard`、`AgentCourseSwitchService`、`RetrievalService`（`RetrievalScope.allCourse()` + `audienceRole=STUDENT`）、`AgentChatGateway`（`task_ref=agent-submission-feedback`）与 `AgentOutputParser.parseFeedback`；输入只含当前任务要求、选中单份作答与学生可见课程证据，不读取其他学生作答或教师专用/跨课资料。
- 反馈草案确认在课程行锁内复核成员加入时点、任务版本、提交、尚无评价、证据资料版本/可见性/隐藏内容/切片；生成时同一目标新草案使该教师同一课程/任务/提交的旧待确认草案 `INVALIDATED/REGENERATED`。模型输出 `score` 字段或数字分数/得分/打分/评分/给分/等级等表述按 `400410` 拒绝且不保存草案；模型不可用、超时、证据不足、输出无效或草案失效时保留手写反馈与人工评分路径。
- 评价发布/修正与反馈确认复用课程全局锁序 `sys_user -> course -> course_member -> sys_session -> course_task -> course_task_assignment -> course_task_progress`；提交与完成同事务、同时间戳，并发提交由课程行锁与唯一约束保证只成功一次；审计失败整单回滚且不在持锁事务内开独立审计事务（反馈确认直接复用外层草案事务写入评价，不再嵌套独立事务；拒绝/越权审计在事务回滚后记录）。

## MVP-03 学习记录（#117）

`V038__student_learning_records.sql` 新增 `learning_record`，扩展 `agent_run`、`agent_draft` 的学生场景与记录版本约束。学生持有 `course:record:manage` 并为当前课程有效成员时可访问本人记录。归档后只读。后三项助手操作另需 `course:agent:record:generate`。前缀为 `/api/mobile/courses/{courseId}/learning-records`，响应禁止缓存。

| 方法和路径 | 公开契约 |
| --- | --- |
| `GET` | `{readOnly,items}`，仅返回本人记录 ID、类型、标题和正文前 80 字。可独立于知识点树权限使用。**M5.5 5D（#163）**：增加可选查询参数 `pointId`；缺省时行为不变，提供时先完成课程访问校验（列表只读校验使用非锁定查询，不对知识点行加 `FOR UPDATE` 锁），再仅返回 `point_id` 匹配的本人记录；跨课/不存在知识点返回 `403` 并记 `COURSE_ACCESS_DENIED`，停用/已删除/非 `POINT` 节点及空值/非法/溢出值返回 `400`“请选择有效的本课知识点”；归档课程返回 `readOnly=true`，不改变写入口限制 |
| `GET /{id}` | 本人详情。手写字段与 `generated`、`citations` 分离，引用含资料 ID、名称、位置、原文片段。时间按 UTC 带 `Z` 返回 |
| `POST`、`PUT /{id}` | `type` 取 `NOTE` 或 `MISTAKE`，必填 `title`（120 字以内）、`body`，可选单个 `pointId`。仅错题填写必需的 `wrongAnswer` 及可选 `analysis`。正文、作答、分析各至多 5000 字。更新必须提供 `version`，类型不可变 |
| `DELETE /{id}?version=…` | 按当前版本删除，旧版本不得覆盖或删除新记录 |
| `POST /{id}/generate` | `{authorized:true,version}` 生成或重新生成，返回 `{id,text,citations}`。`NOTE_ORGANIZE` 直接整理，`MISTAKE_ANALYZE` 先受控检索。证据不足 `400409`，模型不可用 `400408`，故障 `400416` |
| `POST /drafts/{id}/confirm` | `{version,text}` 按生成时记录版本确认并返回记录 ID。同内容重试返回原 ID，冲突拒绝 |
| `POST /drafts/{id}/reject` | 拒绝并返回记录 ID。无正式记录更新 |

入口为 `backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileLearningRecordController.java`，事务和授权见 `backend/learnloop-system/src/main/java/cn/learnloop/system/agent/record/`。H5 使用 `mobile/src/api/learningRecords.ts` 和 `mobile/src/pages/course/learning-records.vue`。授权错题工具与来源保护见[统一学习记录](agent-learning-records.md)。

## MVP-04 学习计划（#124）

`V039__student_study_plans.sql` 新增 `study_plan`（单一生效部分唯一索引 `uk_study_plan_active`、七天内日期 CHECK、目标/预算 CHECK、`ACTIVE/REPLACED`）、`study_plan_item`（同课任务/知识点复合外键、类型与时长 CHECK、已完成状态保护），为 `agent_run` 扩展 `PLAN_GENERATION`/`PLAN_ADJUSTMENT` 学生场景，为 `agent_draft` 增加 `plan_id/plan_version/plan_payload/final_plan_payload/plan_reason/plan_basis/plan_diff/applied_plan_id` 及计划草案形状/终态 CHECK、`uk_plan_pending_draft`；仅向 `student` 授予 `course:plan:manage`、`course:agent:plan:generate`（`admin`/`teacher` 不获得）。学生角色权限数变为 29（管理员 26、教师 65 不变）。

公开接口前缀 `M = /api/mobile/courses/{courseId}/study-plan`（全部 `no-store`、严格未知字段拒绝；`course:plan:manage` 为接口基础权限，AI 四个入口另需 `course:agent:plan:generate`）：

| 方法和路径 | 公开契约 |
| --- | --- |
| `GET M` | `{readOnly, plan, pendingDraft}`；`readOnly` 表示课程非 `ONGOING`；`plan` 含 `goal/dailyBudgetMinutes/startDate/endDate/version/source/items/completedCount/totalCount/completionPercent/gaps`（容量缺口、未安排必做任务与截止风险），无计划为 `null` |
| `POST M`、`PATCH M` | 创建/更新目标与每日预算；创建从服务端北京今日起连续七天并替换旧 `ACTIVE` 计划（旧项与完成记录保留，状态 `REPLACED`）；`PATCH` 必须带当前 `version` |
| `POST M/items`、`PATCH M/items/{id}?version=`、`DELETE M/items/{id}?version=`、`PUT M/items/{id}/completion` | 新增/修改/删除未完成计划项、标记完成（`{completed:true,version}`）；已完成项不可改删并返回 `201102`；每次变更递增计划版本并使待确认计划草案失效 |
| `POST M/generations` | 严格 `{authorized:true,goal,dailyBudgetMinutes}`；返回 PENDING 生成草案，含可编辑目标/预算/七天计划项、理由、依据与差异，不写正式计划 |
| `POST M/adjustments` | 严格 `{authorized:true,planVersion,mistakes:[{id,version}]}`；无调整返回 `noAdjustment=true` 与理由且不建草案；有调整返回 PENDING 草案并保存依据/差异 |
| `POST M/drafts/{id}/confirm` | 严格整份 `{goal,dailyBudgetMinutes,items}`（已有项带 `id`）；锁内复核并原子写入新计划/调整，同内容重试幂等、异内容 `400405` |
| `POST M/drafts/{id}/reject`、`POST M/drafts/{id}/regenerate` | 拒绝保留原计划且幂等；重新生成使旧候选择失效并复用原请求参数 |

规则与来源：`StudyPlanRules` 统一校验七天窗口、正时长与每日预算、任务截止、课程与本人归属、知识点有效性及已完成项保护；容量不足返回未安排必做任务/时长缺口/截止风险。`StudyPlanAgentServiceImpl` 复用 `StudentAgent` 配置、`AgentRuntimeGuard`、`AgentChatGateway`、课程开关与脱敏运行/工具记录；生成工具为 `COURSE_TASK_QUERY`/`KNOWLEDGE_POINT_QUERY`，调整增加 `MY_EVALUATION_QUERY`/`AUTHORIZED_MISTAKE_READ`/`STUDY_PLAN_QUERY`，错题内容必须经 `AuthorizedMistakeTool.Selection.read` 授权读取并写 `AGENT_MISTAKE_READ`（选择非空错题集合时还需记录模块 `course:record:manage`/`course:agent:record:generate`，空集合不依赖记录权限）。生成/调整仅在成功写入新草案的同一事务内淘汰旧待确认草案；重新生成先复核旧草案有效性后再失效为 `REGENERATED`。确认/拒绝/重新生成复核快照，来源变化分别以 `TASK_CHANGED`、`EVALUATION_CHANGED`、`POINT_CHANGED`、`RECORD_CHANGED`、`PLAN_CHANGED`、`MEMBER_CHANGED`、`EXPIRED` 失效草案；确认编辑后的整份计划会重算并保存最终 `plan_diff`。计划草案请求 DTO 使用 Jakarta Validation 校验，业务细则由服务层复核。新增业务错误码 `201101`（尚无生效计划）、`201102`（已完成项不可修改/删除）、`201103`（计划项不存在）；版本冲突 `200901`、归档写入 `200002`、助手错误沿用 `400xxx`。

源码：`backend/learnloop-system/src/main/java/cn/learnloop/system/agent/plan/`（规则、服务、草案决策、提示词、工具、视图）、`backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileStudyPlanController.java`；H5 页面 `mobile/src/pages/course/study-plan.vue`（课程详情概览入口 `course-study-plan`）与 `mobile/src/api/studyPlan.ts`。验证见 `StudyPlanRulesTest`、`AgentOutputParserTest`、`AgentDraftPolicyTest`、`MobileStudyPlanControllerTest`、`StudyPlanPostgresTest`、`FlywayMigrationPostgresTest`、`MigrationResourcesTest` 及 Mobile 页面/API 测试；真实模型与真实 H5 浏览器未运行。

## MVP-05 班级摘要、授权进度与课程总开关（#125）

`V040__class_summary_and_plan_share.sql` 创建 `study_plan_share`（课程/计划/学生绑定、`member_joined_at`、共享状态与版本，唯一约束 `(course_id, plan_id)`），扩展 `agent_run` 场景 `CLASS_SUMMARY`（教师且 `point_id` 为空），为 `agent_draft` 增加 `original_summary/final_summary/summary_basis` 及摘要形状/终态约束（保留 V036/V038/V039 既有教师、学生和计划约束），并仅向 `teacher` 授予 `course:agent:summary:generate`、`course:agent:setting:manage`（教师 67、学生 29、管理员 26）。

### 公开接口（Web/Mobile，全部 `no-store`、严格未知字段拒绝）

| 方法与路径 | 权限 / 约束 | 输入与结果 |
| --- | --- | --- |
| `GET /api/web/courses/{courseId}/agent/settings` | `course:agent:setting:manage` + 本课有效教师 | `{enabled, platformAllowed, canManage, version, updatedAt}`；无设置行且平台允许时默认 `enabled=true`，版本 0；`canManage` 表示当前课程负责人 |
| `PUT /api/web/courses/{courseId}/agent/settings` | 同上且仅课程负责人 | 严格 `{enabled, version}`；乐观锁冲突 `200901`，写 `COURSE_AI_SETTING_UPDATED` 脱敏审计（仅课程、版本与启停状态） |
| `GET /api/web/courses/{courseId}/agent/class-summary` | `course:agent:summary:generate` 且 `course:analytics:query` + 本课教师 | `{latest, pendingDraft}`；`latest` 为全课最近一次已采纳摘要，`pendingDraft` 仅本人待确认草案；学生/管理员/非成员拒绝 |
| `POST /api/web/courses/{courseId}/agent/class-summary-generations` | 同上，仅课程 `ONGOING`（`PREPARING`/`ARCHIVED` 在写入运行记录前拒绝） | 只读取 `ICourseAnalyticsService.getOverview` 的 M2 本课实时班级聚合（`activeStudentCount`、任务计数、完成率、截止分布、状态分布、低完成率任务及 `asOf/metricVersion`），保存 `PENDING` 摘要草案与聚合事实/指纹；不保存或请求学生个人行、共享进度、问答、笔记错题或任务明细 |
| `POST /api/web/courses/{courseId}/agent/class-summary-drafts/{draftId}/confirm` | 同上 | 严格 `{summary}`（去空白非空 ≤5000）；锁内复核权限、开关、有效期、成员加入时点与 M2 聚合事实指纹，同事务写入 `ACCEPTED`、最终正文与 `AGENT_DRAFT_CONFIRMED` 审计；同内容重试返回原决定，异内容 `400405`，过期 `400404`，来源变化 `400402/SOURCE_CHANGED` |
| `POST /api/web/courses/{courseId}/agent/class-summary-drafts/{draftId}/reject`、`.../regenerate` | 同上 | 仅本人草案；拒绝幂等保留最近结果；重新生成先使旧待确认草案失效为 `REGENERATED`（过期/来源变化记实际原因）再重新生成 |
| `PUT /api/mobile/courses/{courseId}/study-plan/share` | `course:plan:manage` + 当前学生有效成员 | 严格 `{planId, enabled}`；仅当前 `ACTIVE` 且仍在七天有效期内的计划且 `planId` 匹配可切换；绑定计划与成员 `joined_at` 写入 `study_plan_share`，写 `STUDY_PLAN_SHARE_CHANGED` 审计。`GET /study-plan` 追加 `share:{planId, shared}`（尚无当前计划时为 `null`） |
| `GET /api/web/courses/{courseId}/analytics/students` | `course:analytics:query` + 本课教师 | 仅实时 `LIVE` 当前有效学生行追加 `planProgress: null \| {completedCount,totalCount,percent}`；`null` 表示未共享，共享且无计划项时 `totalCount=0, percent=null`；快照/历史读取不访问共享表且 `planProgress` 为 `null`（不含任何进度数据），导出工作簿与归档快照不含该字段或进度数据 |

### 共享与摘要隔离规则

- 共享默认关闭；读取时实时复核 `study_plan_share.shared=true`、当前 `ACTIVE` 计划、计划窗口（北京时间今日不晚于 `end_date`）、课程 `ONGOING` 未删除、当前学生 `ACTIVE` 且 `joined_at` 等于授权时成员加入时点。撤销、计划结束/归档、手动或 AI 替换计划（替换事务内撤销旧计划共享）、退课/移除及重入（`joined_at` 变化）立即不再提供进度，重入不恢复。共享选择不调用模型、不受课程 AI 总开关影响。
- 课程 AI 总开关由 `AgentCourseSwitchService` 同时约束平台 `learnloop.agent.enabled` 与课程 `course_ai_setting`；停用阻止七项场景的新生成、运行中迟到交付/后续工具调用与待确认草案采纳（`400407`），手动任务、计划、学习记录、共享选择与 M3 问答保持可用。
- 摘要绝不使用共享进度、快照、导出、学生个人行或私人记录；确认后仅教师端显示最近已采纳结果，学生无任何摘要读取入口。摘要草案与既有任务/反馈/计划/记录草案共用四态与 `AGENT_DRAFT_CONFIRMED/REJECTED/INVALIDATED` 审计，不记录摘要正文到审计详情。

### 源码与验证

- 源码：`backend/learnloop-system/src/main/java/cn/learnloop/system/agent/summary/`、`agent/service/CourseAgentSettingServiceImpl.java`、`agent/mapper/StudyPlanShareMapper.java`、`agent/mapper/SummaryDraftMapper.java`、`web/controller/web/WebCourseAgentSettingsController.java`、`WebCourseClassSummaryController.java`、`MobileStudyPlanController.java`、`CourseAnalyticsServiceImpl.java`；Web `CourseSettingsView.vue`、`CourseAnalyticsSummaryPanel.vue`、`CourseAnalyticsStudentsPanel.vue`；Mobile `study-plan.vue` 与 `api/studyPlan.ts`。
- 验证：`AgentClassSummaryPostgresTest`、`StudyPlanPostgresTest#planShareLifecycleAndTeacherVisibility`、`AgentTaskPostgresTest`（各场景停用矩阵）、`FlywayMigrationPostgresTest`、`MigrationResourcesTest`、`AgentOutputParserTest`、`WebCourseAgentSettingsControllerTest`、`WebCourseClassSummaryControllerTest`、`WebCourseAnalyticsControllerTest`、`MobileStudyPlanControllerTest` 与 Web/Mobile 组件测试；真实模型供应商与真实浏览器联调未运行（无批准目标/凭据），以受控 HTTP 替身和组件/API 结果登记，不得替代真实模型结论。

## 验证入口

从真实身份的页面和 API 判断能否完成业务及拒绝后的可见状态。沿用 CourseTaskDraftPostgresTest、CourseTaskPublishPostgresTest、MobileCourseTaskPostgresTest、CourseAnalyticsPostgresTest 同类测试的真实数据库边界，验证跨角色访问、唯一性、事务失败及重试。对真实模型验证授权工具和来源，对故障采用可控输入验证超时及畸形输出。测试允许等价路径，不断言内部方法调用顺序。按[验收矩阵](agent-acceptance.md)归档。

### M5.3 权限隔离、内容安全与故障降级复测（#154）

- `AgentTaskPostgresTest` 新增 `learningRecordsSurviveLeaveRejoinAndKeepOwnershipAndRevocationProtection`：退课拒绝全部学习记录路径且保留数据；邀请重入恢复本人记录、生成分析与引用；他人/教师不可读；资料收权使旧草案确认 `400402` 并隐藏生成内容/引用，保留手写字段。
- 验证入口：后端全量 `.\backend\mvnw.cmd -f backend/pom.xml test package`（隔离临时库，49 个 `*PostgresTest` 类 193 项、全量 779 项，零失败/零跳过）；V08/V28/3C 故障与浏览器场景通过本地边界代理、受控 Chat 替身与真实浏览器验证；证据与未运行项见 [evidence/issue-154.json](evidence/issue-154.json)。未改生产源码或迁移，未运行前端全量检查（仅真实浏览器走查）。
