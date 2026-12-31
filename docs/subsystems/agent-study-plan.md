# M4 单课程七天学习计划

## 生成与执行

每人每课至多一份生效计划。输入一个文字目标和本课程每日可用分钟数，按固定连续七天展示日期。允许手动制定或由 StudentAgent 结合本课任务、截止、知识点和完成情况生成候选。学生编辑后明确确认创建。已有计划时明确提示替换影响。新周期不继承共享许可，保留已有完成记录。

计划项包含日期、内容、预计分钟数、关联任务或知识点及完成状态。知识点学习项至少关联一个有效本课知识点。按日列出，允许手动新增、编辑与删除未完成项、标记完成。进度按完成数和总数展示。标记完成不代交作业，不回写任务完成。共享见[权限约束](agent-security.md)。

## 主动调整

学生发起时读取当前计划和进度，核对任务新增、延期、未完成事项、本人已发布评价、获准错题及目标或时间变化。说明采用的事实及关联知识点，不凭缺失评价推断能力。无须调整时说明理由。没有事件监听、后台生成或自动采纳。

预览调整原因、依据、增删改前后差异及风险。允许修改后整体确认或拒绝。保留已完成项。以原计划版本防止覆盖新进度。成功时一起写入新安排、差异、依据、操作者及时间，拒绝时原计划不变。无需独立回滚链。

## 基础规则

手动、模型候选、用户修改后及确认时均适用。后端负责校验，不做复杂重排。

1. 日期落在该计划七天内。
2. 每项预计时长为正，每日总量不超过本课预算。
3. 必做事项优先考虑截止。关联任务不得排在截止后，日期粒度无法保证当天具体时点时显示准确截止及风险。
4. 数据只来自当前课程和有权访问的对象。
5. 调整不覆盖已完成记录，不重复布置已完成任务。
6. 任务、知识点和依据仍有效，来源变化需重新复核。

容量不足列出未安排任务、时间缺口和截止风险，禁止虚构时间或改教师截止。无跨课时间协调、时段锁定、加权优先级、休息算法或日历。

## MVP-04 实现（#124）

- 迁移：[V039](../../sql/migrations/V039__student_study_plans.sql) 创建 `study_plan`、`study_plan_item` 并使用部分唯一索引 `uk_study_plan_active` 保证同课程同学生至多一份 `ACTIVE` 计划；`study_plan_item` 以复合外键绑定同课任务或知识点，数据库 CHECK 保证完成状态与完成时间一致，已完成项不可修改/删除由服务层校验与 Mapper 的 `completed=FALSE` 条件共同保证；仅授予 `student` `course:plan:manage`、`course:agent:plan:generate`。
- 公开入口：`/api/mobile/courses/{courseId}/study-plan`（全部 `no-store`、严格未知字段拒绝，请求 DTO 使用 Jakarta Validation 约束并保留服务层业务复核）。`GET` 返回 `{readOnly, plan, pendingDraft}`；`POST` 创建并替换当前生效计划；`PATCH` 修改目标/每日预算；`POST /items`、`PATCH /items/{itemId}?version=`、`DELETE /items/{itemId}?version=`、`PUT /items/{itemId}/completion` 维护未完成项并标记完成。`POST /generations`（`{authorized:true,goal,dailyBudgetMinutes}`）、`POST /adjustments`（`{authorized:true,planVersion,mistakes:[{id,version}]}`）生成/调整草案；`POST /drafts/{draftId}/confirm|reject|regenerate` 作决定。确认前不写正式计划项。
- 权限补充：选择非空错题集合时，错题读取还要求记录模块的 `course:record:manage` 与 `course:agent:record:generate`（学生角色默认全部具备）；`mistakes: []` 的调整不依赖记录权限。
- 规则：服务端按北京时间今日起连续七天（生成草案确认时若日期已变化则按 `EXPIRED` 失效；调整沿用原窗口）；每项 1~1440 分钟、每日合计不超过每日预算；日期必须在窗口内；任务型只能关联本人本课已发布任务且不得排在截止之后（截止当天返回精确截止风险，且不得为已完成任务新增计划项），知识点型只能关联本课有效启用知识点；全部来源由服务端复核，不信任客户端/模型输入。`PATCH`、计划项增删改与完成都会递增计划版本，并失效待确认计划草案（`PLAN_CHANGED`）；已完成项保持原样且不得覆盖，其来源后续失效时仍保留展示为来源不可用而不阻塞计划的维护；计划完成不写入任务进度或提交。
- AI 草案：`StudentAgent` 生成场景仅允许 `COURSE_TASK_QUERY`/`KNOWLEDGE_POINT_QUERY`；调整场景增加 `MY_EVALUATION_QUERY`/`AUTHORIZED_MISTAKE_READ`/`STUDY_PLAN_QUERY`。每次运行最多 3 轮工具，沿用 `AgentRuntimeGuard`、`AgentChatGateway`、课程开关与脱敏运行/工具记录。调整仅向模型提供学生本次选择的错题编号，内容必须经 `AuthorizedMistakeTool.Selection.read(id)` 读取并写 `AGENT_MISTAKE_READ` 审计；无变更时返回 `noAdjustment=true` 与理由，不建草案、不改计划。
- 草案与失效：计划草案复用 `agent_draft` 四态及 `AGENT_DRAFT_CONFIRMED/REJECTED/INVALIDATED` 审计，新增 `plan_payload/final_plan_payload/plan_basis/plan_diff` 等字段保存依据与增删改差异（ID 按统一契约返回为十进制字符串）。生成/调整仅在成功校验并写入新草案的同一事务内淘汰旧待确认草案为 `REGENERATED`，模型/限流失败不会清除旧候选；重新生成先重验旧草案有效性，有效则按 `REGENERATED` 失效后重新发起，失效则记录实际原因并返回 `400402/400404`。确认时在锁内重验权限、开关、有效期、成员加入时点、目标计划版本，以及任务版本/状态/进度、评价版本、知识点版本与本次授权错题版本（快照变化分别失效为 `TASK_CHANGED`/`EVALUATION_CHANGED`/`POINT_CHANGED`/`RECORD_CHANGED`）；用户编辑后的整份确认会重算并保存最终 `plan_diff` 与 `final_plan_payload`。同内容重复确认返回原决定与原确认版本，异内容或拒绝后确认返回 `400405`；编辑后的整份计划先校验再原子写入，失败全部回滚。到期或来源失效草案的拒绝与 M4 其他草案一致：按实际原因置 `INVALIDATED` 并返回 `400404/400402`。
- 错误码：`201101` 尚无生效计划、`201102` 已完成计划项不可修改或删除、`201103` 计划项不存在；计划版本冲突 `200901`，归档写入 `200002`，助手通用错误沿用 `400401`–`400416`。
- 审计：`AGENT_DRAFT_*` 的 `planId` 在生成确认时表示新建计划 ID，在调整/拒绝/失效时表示目标计划 ID；`planVersion` 记录对应的计划版本。
- 主要源码：[StudyPlanServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/agent/plan/StudyPlanServiceImpl.java)、[StudyPlanAgentServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/agent/plan/StudyPlanAgentServiceImpl.java)、[StudyPlanRules](../../backend/learnloop-system/src/main/java/cn/learnloop/system/agent/plan/StudyPlanRules.java)、[MobileStudyPlanController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileStudyPlanController.java)、Mobile [study-plan.vue](../../mobile/src/pages/course/study-plan.vue) 与 [studyPlan.ts](../../mobile/src/api/studyPlan.ts)。
- 验证：`StudyPlanRulesTest`、`AgentOutputParserTest`、`AgentDraftPolicyTest`、`MobileStudyPlanControllerTest`、`StudyPlanPostgresTest`、`FlywayMigrationPostgresTest`；真实模型与真实 H5 浏览器未运行，按受控 HTTP 替身与接口/页面组件测试登记，详见[验收矩阵](agent-acceptance.md)。

## 计划进展共享（MVP-05 #125 已实现）

`V040__class_summary_and_plan_share.sql` 创建 `study_plan_share`：学生通过 `PUT /api/mobile/courses/{courseId}/study-plan/share` 严格提交 `{planId, enabled}`（基础权限 `course:plan:manage`，仅 `ONGOING` 当前有效学生、`ACTIVE` 且仍在七天有效期内的计划且 `planId` 匹配可修改，已过计划窗口返回 `400` 且不写入共享），绑定计划与成员 `joined_at`；`GET /study-plan` 返回 `share:{planId, shared}`（无当前计划时为 `null`），默认不共享。教师学情学生列表实时接口 `GET W/analytics/students` 仅为当前有效学生追加 `planProgress`（完整数/总数/百分比；`null` 为未共享，共享但无计划项时 `totalCount=0, percent=null`），不返回目标、计划项或明细。撤销、计划窗口结束（北京时间超过 `end_date`）、课程归档、手动/AI 替换计划、退课/移除及重入（`joined_at` 变化）立即切断共享且重入不恢复；共享选择不受课程 AI 总开关影响，共享数据不进入班级摘要、归档快照、M2 导出或移动端其他字段。审计事件 `STUDY_PLAN_SHARE_CHANGED` 仅记录课程、计划与共享决定。验证见 `StudyPlanPostgresTest#planShareLifecycleAndTeacherVisibility`、`MobileStudyPlanControllerTest` 与 Mobile/Web 组件测试。

## M5.2 2B 实现（#152）

Mobile H5 评价到计划的入口分流与调整闭环复用上述 MVP-04/05 接口，不新增后端接口、表或迁移，也不修改 Web 或 V001–V040：

- 入口：任务详情评价卡片在本人可写课程、已发布评价且具备 `course:plan:manage` 时显示「查看学习计划」，跳转 `study-plan?courseId=<id>`；学习记录页仅在已保存/保存后的 `MISTAKE` 记录、非只读课程且具备 `course:plan:manage` 时显示「进入学习计划」，同样只带 `courseId`。两个跳转不携带错题选择、笔记、作答、分数或反馈，不触发保存、生成或调整接口。
- 进入计划页：无计划时可手动创建，或在用户显式确认授权弹窗后调用 `POST /generations`（弹窗说明发送学习目标、每日可用时间及本课任务/知识点目录，并注明“笔记不会发送给模型”）；已有计划时可查看进度、手动维护/完成计划项，或发起 AI 调整。进入页面不默认勾选错题（`selectedMistakes` 初始为空，仅列出本课 MISTAKE 且必须本次手动选择）、不发送笔记、不调用 `GET` 之外的记录/模型接口；列表与记录内容不写入 URL 或本地存储。
- 授权调整：点击「AI 调整」先弹窗说明将发送当前计划、进度、本课任务、本人已发布评价及本次选中的错题，明确“笔记不会发送给模型”且确认前不改当前计划；取消弹窗不调用任何接口。同意后仅对本次选中的错题读取版本并发 `POST /adjustments` `{authorized:true, planVersion, mistakes:[{id,version}]}`（未选错题发送空集合并省略错题读取），错题正文由后端 `AuthorizedMistakeTool.Selection.read` 按授权读取；从未选错题时不会读取、发送笔记记录。
- 草案核对与确认：草案展示调整理由、依据（含本次授权错题数量）与增删改差异（新增、修改、移除均展示日期、内容、预计分钟数、类型与关联任务/知识点，覆盖仅时长或来源变化）；已完成项在编辑器中锁定为“已完成（保留）”，未完成项可编辑，确认载荷携带已完成项的 `id` 与原字段（`date/content/estimatedMinutes/type/taskId|pointId`，不包含 `completed`），后端按 `id` 保留其完成状态。确认成功后按既有整份计划替换规则落盘；选择拒绝不修改原计划。草案过期或来源失效时显示后端返回的具体原因（含对象型 `message`，如 `400402`）并清空草案，原计划保持不变。
- 共享：新计划与替换后的计划共享状态默认 `false`，进入页面、刷新、生成或调整均不自动调用 `PUT /share`；仅学生显式点击「开启共享/撤销共享」才调用 `PUT /study-plan/share`。开启后仅本课获准教师在 Web 学情列表看到 `planProgress` 的完成数、总数与百分比，不展示目标/计划项/笔记；撤销后教师刷新学情列表即不可见。共享状态与提示复用 MVP-05 既有行为。
- 主要源码：Mobile [study-plan.vue](../../mobile/src/pages/course/study-plan.vue)、[learning-records.vue](../../mobile/src/pages/course/learning-records.vue)、[task-detail.vue](../../mobile/src/pages/course/task-detail.vue)、[errorMessage.ts](../../mobile/src/utils/errorMessage.ts)。
- 验证：Mobile [study-plan.spec.ts](../../mobile/src/pages/course/__tests__/study-plan.spec.ts) 与 [learning-records.spec.ts](../../mobile/src/pages/course/__tests__/learning-records.spec.ts) 覆盖不默认勾选、无自动模型/写调用、授权弹窗文案、未选错题不读取记录、编辑后确认保留已完成项、差异明细、重复点击导航锁、拒绝与 `400402` 来源失效不改原计划、默认不共享及仅进度共享提示；[courseDetail.spec.ts](../../mobile/src/router/__tests__/courseDetail.spec.ts) 覆盖评价入口可见条件、重复点击导航锁与无敏感参数跳转；真实双端浏览器联调脱敏记录见 [issue-152.json](evidence/issue-152.json)。
