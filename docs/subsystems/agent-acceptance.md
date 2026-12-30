# M4 精简验收矩阵

[正式规格](agent-delivery.md) · [测试入口](agent-engineering.md) · [实验](agent-evaluation.md) · [三端检查](../code-standards.md)

**V01–V28 已登记 MVP-01–05 受控验证，MVP-03 已运行 Chromium H5 联调。真实对话模型未运行，V29–V32 未运行；V24 的真实模型与 V25–V28 的真实浏览器/双端走查未运行。** 按单元交付时记录版本、环境、角色、输入、预期与实测、证据位置和结论。部分通过、失败、阻塞与未运行分别登记。修复后保留原结果及复测。每项可含多个用例，权限、撤权、输出受众和确认重试必须覆盖所有适用入口。PG 表示核对 PostgreSQL 持久化结果。

| 场景 | 单元 | 可观察的通过条件 | 证据 |
| --- | --- | --- | --- |
| V01 | MVP-01 | 教师按知识点生成任务，原文可定位。确认前无任务，确认后仅草稿，另行发布才可见 | Web、真实模型 |
| V02 | MVP-01 | 教师专用或跨课材料不进入学生内容。证据不足拒答，不新增 M3 问答轮次 | API、检索 |
| V03 | MVP-01 | 拒绝缺角色权限、非成员、伪造课程或目标，工具无越权读取 | API、审计 |
| V04 | MVP-01 | 角色工具白名单生效，恶意输入不得调用写操作，超出轮数停止 | 工具记录 |
| V05 | MVP-01 | 直接生成与多步调用均只返回合法草案。输入错误或无效输出不写正式业务 | API |
| V06 | MVP-01 | 拒绝、重新生成、过期、退课和资料撤权后旧草案均不能生效 | API、PG |
| V07 | MVP-01 | 重复确认、并发拒绝、断网重试至多一次写入，事务失败回滚 | PG |
| V08 | MVP-01 | 限流、并发、超时、模型停用有提示和脱敏记录，手动路径仍可用 | API、Web |
| V09 | MVP-02 | 自主完成任务行为不变，作业型任务不能手动完成或撤销 | H5、PG |
| V10 | MVP-02 | 一次非空文本确认提交即完成，时间一致。并发只成功一次，失败无半条记录 | H5、PG |
| V11 | MVP-02 | 截止后、撤回后、未分配或冒用他人提交均拒绝，未设截止可正常提交 | API |
| V12 | MVP-02 | 教师逐份查看，AI 仅生成反馈且不串答、不评分。人工分数越界拒绝 | Web、真实模型 |
| V13 | MVP-02 | 发布前学生不可见，发布后仅本人可见。手动修正有审计且完成时间不变 | 双端、PG |
| V14 | MVP-03 | 两类记录共用增删改查，可不关联知识点或关联一个本课知识点，跨课或多选拒绝 | H5、API |
| V15 | MVP-03 | 整理笔记可编辑后采纳，拒绝不覆盖原文 | H5、真实模型 |
| V16 | MVP-03 | 错题分析保留错误作答并给出依据。来源收权后隐藏受影响内容 | H5、检索 |
| V17 | MVP-03 | 教师及其他学生不能读取私有记录，未授权错题不进入调整上下文 | API、工具记录 |
| V18 | MVP-04 | 手动及 AI 创建均为七天单目标，并发确认后每人每课至多一份生效 | H5、PG |
| V19 | MVP-04 | 校验日期、时长、预算、截止、归属及来源，用户修改后复验，时间不足显示缺口 | API |
| V20 | MVP-04 | 完成进度准确，已完成项不被覆盖，计划完成不能代交作业 | H5、PG |
| V21 | MVP-04 | 学生主动调整可用任务、评价与获准错题，显示理由、差异。无需调整时不强改 | 真实模型 |
| V22 | MVP-04 | 编辑后整份确认，同时留存依据和差异。拒绝不写计划，业务事件不自动触发 | H5、PG |
| V23 | MVP-04 | 新进度、任务撤回、评价更正或来源变化后旧建议不能覆盖现状 | API、PG |
| V24 | MVP-05 | 教师摘要只用 M2 本课聚合，确认后显示最近结果，学生不可见 | Web、真实模型 |
| V25 | MVP-05 | 默认未共享。开启后仅获准教师能看到完成数、总数及百分比，区分零与未共享 | 双端 |
| V26 | MVP-05 | 撤销、结束、替换及退课立即切断共享，重入不恢复，快照与导出不含进度 | API |
| V27 | MVP-05 | 仅负责人可改课程开关，协作教师与平台管理员不能越权 | Web、API |
| V28 | MVP-05 | 逐一验证停用阻止七项生成、迟到交付及采纳，手动业务与 M3 问答正常 | 双端、API |
| V29 | MVP-06 | 按五类样本核对总数、两组相同输入、失败与未知用量，留存可复核结果 | 实验记录 |
| V30 | MVP-06 | 真实模型走通任务、提交、反馈、记录、调整、共享与撤销，用另一门课验证隔离 | 双端联调 |
| V31 | MVP-06 | 后端、Web、H5 完整检查，回归认证、任务、学情、问答引用与拒答 | 命令输出 |
| V32 | MVP-06 | 逐项登记结果、证据位置、缺陷及复测，核对 M3 收尾结论与答辩材料 | 验收清单 |

## MVP-03 实施证据（#117）

分支 `issue-117`，基线 `288f3541783475bfbb0ff13fb44f7991f634f629`，初版 `d9e1b15` 及审查修复提交，迁移 V038。Windows、JDK 21、隔离 PostgreSQL 17.12 + pgvector 1.0.0、Redis 7.4.12，真实认证及 HTTP 接口。Chat 和 Embedding 使用受控 HTTP 服务。本地 Ollama 仅有嵌入模型，未验证真实对话质量。

| 场景 | 实测及结论 | 可复测入口 |
| --- | --- | --- |
| V14 | 通过。本人新增、查看、更新、删除，允许无关联或单个本课知识点，拒绝跨课、多选及缺少错误作答 | `AgentTaskPostgresTest.learningRecordsArePrivateAndCourseScoped`、`learningRecords.spec.ts` |
| V15 | 部分通过。未授权不调用，拒绝保留原文，编辑采纳与重复确认成功，修改后旧建议不可采纳，模型异常保留手写记录。真实模型未运行 | `learningRecordsNoteDecisionsKeepOriginal`、`learning-records.spec.ts` |
| V16 | 受控通过，真实模型未运行。无资料拒答，有资料返回分析与出处，收权后阻止确认。列表只有摘要，详情隐藏生成内容和引用，保留错误作答与手写分析 | `learningRecordsHideGeneratedAnalysisOnRevocation` |
| V17 | 通过。教师及同班他生读取失败，工具拒绝笔记、他人错题、未选错题及成员重新加入前的授权。成功读取有脱敏审计，计划调整联调归 #124 | `learningRecordsArePrivateAndCourseScoped`、`learningRecordsToolConsumesOnlyThisSelection` |

Chromium 156，390 × 844，H5 生产构建经本地转发访问测试服务。学生登录后点击课程、学习记录，新增笔记、拒绝、再生成、编辑采纳、查看、删除，再新增错题并核对引用、采纳和错误作答。首次脚本导航与点击子元素失败，改用实际课程卡片和记录按钮后通过。随后补充列表打开详情时重新请求的回归测试，修复前未请求详情。浏览器未覆盖撤权，撤权由接口及页面测试验证。

**审查修复及复测**

- 初版拒绝新建议后未重新读取旧分析，成员重入后未记录草案失效。`learning-records.spec.ts`、`learningRecordsInvalidateReplacedAndStaleDrafts` 修复前失败，修复后通过。覆盖拒绝后复核、重新生成失败淘汰旧候选、知识点删除、成员重入和失效审计。`learningRecordsDecisionsAreAtomicAndFailuresKeepOriginal` 验证供应商错误、超时、审计失败回滚及并发确认与拒绝仅一次生效。工具测试另覆盖教师身份和跨课请求。
- H5 底部预览面板和列表摘要接口更新后，Chromium 脚本首次点击过早，等待拒绝后的详情请求完成再操作，整条流程通过。关闭浏览器时出现 Playwright `Target closed` 清理警告。浏览器未实测撤权和真实供应商。
- 在启用 pgvector 的独立空库、隔离 Redis 下运行 `.\backend\mvnw.cmd -f backend/pom.xml test package`。初版通过 753 项。补充 V038 审计字段后，复用初版临时库的 5 个教师交接测试因 Flyway 校验值变化启动失败。改用新空库复测通过 755 项，含 47 个 PostgreSQL 测试类的 179 项，零跳过。JAR 内 38 个迁移文件的 SHA-256 与 `sql/migrations/` 一致。定向重跑可用 `test "-Dtest=AgentTaskPostgresTest#learningRecords*" -Dsurefire.failIfNoSpecifiedTests=false` 替换 `test package`。
- `mobile/` 顺序执行 `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`，36 个文件 354 项通过。Web 无变更，未运行 Web 检查。

## MVP-01 实施证据（#114）

- **代码版本与基线**：分支 `issue-114`，基于 `main` 的 `1debdecd381ba853fc963a23328ab0686831366e`（提交 `2dc1431` 及审查修复追加提交）；迁移 `V033`、`V034`。
- **环境**：Windows 11 + JDK 21.0.12 + Maven Wrapper；PostgreSQL 17.12（pgvector，隔离临时库）；Redis 本地；受控本地 HTTP Embedding/Chat 替身（非真实供应商）；Web Vitest + Vue TSC。
- **自动化命令**：`AgentTaskPostgresTest`（3 项集成场景）、`AgentOutputParserTest`、`AgentDraftPolicyTest`、`WebCourseAgentControllerTest`、`FlywayMigrationPostgresTest`、`MigrationResourcesTest`、`RagGovernancePostgresTest`；后端全量 `.\backend\mvnw.cmd -f backend/pom.xml -B test package`（learnloop-admin 272 项全部通过并打包，须仅注入 `DB_PASSWORD`，勿导出 `.env.local` 的 `LEARNLOOP_DEMO_ENABLED`）；Web `TaskGenerationSheet.spec.ts`（含错误/失效态）、`agent.spec.ts`、`CourseTasksView.spec.ts`（权限与手动入口）及全量 `pnpm test:unit`（63 文件 508 项通过）、`pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm build` 通过。复测：审查修复后定向复跑 `AgentTaskPostgresTest`/`RagGovernancePostgresTest`/`FlywayMigrationPostgresTest`/`MigrationResourcesTest` 与 Web 全量单测通过，最后全量复跑见交接记录。

| 场景 | 结论 | 操作、预期与实测 | 脱敏证据 / 位置 |
| --- | --- | --- | --- |
| V01 | 部分通过（受控替身+API/Web 组件；真实模型与真实浏览器未运行） | 教师选择启用知识点并输入要求生成草案，返回标题/说明与可定位原文出处；`course_task` 确认前为 0，确认编辑后仅生成 `DRAFT`/`AGENT_DRAFT` 任务且无分配，M2 另行发布后 Mobile 任务列表可见。 | `AgentTaskPostgresTest#directGenerationConfirmPublishAudienceFilterAndNoQaTurns`；`TaskGenerationSheet.spec.ts`；`AgentDraftVO.evidence` 含资料名、版本、位置、片段；未运行原因：无已批准真实模型/费用授权与真实浏览器环境。 |
| V02 | 部分通过（受控替身+真实 PG 检索） | 教师专用与跨课资料不进入模型提示词、草案证据或学生内容；仅教师专用资料时返回 `400409` 拒答，`rag_conversation`/`rag_qa_turn`/`rag_qa_evidence` 计数保持 0，不新增 M3 问答轮次。 | `AgentTaskPostgresTest#directGenerationConfirmPublishAudienceFilterAndNoQaTurns`、`#toolSecurityOutputValidationRuntimeProtectionAndManualPath`；`RetrievalMapper.xml` 受众过滤；真实模型提示注入鲁棒性未运行。 |
| V03 | 通过（API/审计自动化） | 缺 `course:agent:task:generate`、非成员、学生、管理员、伪造跨课知识点/跨课草案路径、他人草案确认/拒绝/重新生成、缺 `course:task:create`、会话撤销均被拒绝且不产生越权写入；跨课知识点与归属不匹配写 `COURSE_ACCESS_DENIED` 审计（草案审计含 `courseId`）；工具请求写操作/越权参数被拒绝并记录 `agent_tool_call` DENIED（未知工具名归一化 `UNKNOWN`）；运行中停用课程开关拦截迟到结果且不落草案。 | `AgentTaskPostgresTest#confirmationInvalidationSecurityRetryAndRollback`、`#toolSecurityOutputValidationRuntimeProtectionAndManualPath`；`WebCourseAgentControllerTest` 注解与权限断言。 |
| V04 | 通过（工具记录自动化，受控替身） | `TeacherAgent` 白名单仅 `COURSE_EVIDENCE_SEARCH`；`publish_task` 写操作被拒、多余参数 `courseId` 被拒；达到 3 轮工具上限后第 4 次工具请求停止并记录 `TOOL_LIMIT`；`StudentAgent` 无教师场景入口。 | `AgentTaskPostgresTest#toolSecurityOutputValidationRuntimeProtectionAndManualPath`；`AgentDraftPolicyTest#separatesTeacherAndStudentAgentProfiles`；`agent_tool_call` 行含工具名/状态/失败码/查询长度/结果数/耗时。 |
| V05 | 通过（API/策略自动化，受控替身） | 直接生成与 1 次工具多步生成均只落合法 `PENDING` 草案；空/未知字段输入 400；畸形 JSON、越界引用、模型拒答均不创建草案或 `course_task`。 | `AgentTaskPostgresTest#toolSecurityOutputValidationRuntimeProtectionAndManualPath`；`AgentOutputParserTest`；`AgentDraftPolicyTest`。 |
| V06 | 通过（API/PG 自动化） | 拒绝后确认被 `400405` 拦截；重新生成使旧草案 `INVALIDATED/REGENERATED`，同一教师/课程/场景新生成自动淘汰旧 `PENDING` 草案；过期确认/拒绝/重新生成置失效（`EXPIRED`）；退课后 403，重入 `joined_at` 变化置失效（`MEMBER_CHANGED`）；知识点版本变化置 `POINT_CHANGED`；资料撤权即使恢复、换版或解绑知识点置 `SOURCE_CHANGED`，旧草案均不能生效。 | `AgentTaskPostgresTest#confirmationInvalidationSecurityRetryAndRollback`；`agent_draft` 状态/原因与 `sys_audit_log`。 |
| V07 | 通过（PG 并发/故障注入自动化） | 重复同内容确认返回原任务，异内容 `400405`；两线程并发同内容确认仅 1 条任务；并发确认/拒绝仅一个终态；审计触发器故障时确认返回 503、`updateAccepted=0` 防御路径返回 `400403`，两种情况草案保持 `PENDING` 且无任务/审计残留。 | `AgentTaskPostgresTest#confirmationInvalidationSecurityRetryAndRollback`（`create_idempotency_key=agent-draft-{id}`、行锁与事务回滚）。 |
| V08 | 部分通过（API/PG/Web 组件自动化；真实模型故障与真实浏览器提示未运行） | 每用户 2 次/分钟限流第 3 次 HTTP 429 且运行记录 `RATE_LIMITED`；同用户并发 HTTP 429 记录 `CONCURRENT`；400ms 超时返回 `400413` 记录 `TIMEOUT`；全局模型停用返回 `400408` 记录 `MODEL_UNAVAILABLE`；课程开关关闭阻止生成/确认/运行中迟到结果且不影响手动创建任务；`agent_run`/`agent_tool_call` 无提示词、要求正文、证据片段或密钥列；Web 组件展示 429 等错误并保留外部手动创建入口，权限不足隐藏 AI 入口。 | `AgentTaskPostgresTest#toolSecurityOutputValidationRuntimeProtectionAndManualPath`；`TaskGenerationSheet.spec.ts`、`CourseTasksView.spec.ts`；未运行原因：真实供应商超时/停用与真实浏览器提示需批准配置。 |

## MVP-02 实施证据（#115）

- **代码版本与基线**：分支 `issue-115`，基于 `main` 的 `1869bb1f2de299016d64e1a4936afa61f5560c7c`（起始 HEAD，含前序 PR #143）；提交 `4135e07` 及审查修复提交；迁移 `V035`、`V036`、`V037`。
- **环境**：Windows 11 + JDK 21.0.12 + Maven Wrapper；PostgreSQL 17.12（pgvector，隔离临时库）；Redis 本地；受控本地 HTTP Embedding/Chat 替身（非真实供应商）；Web Vitest + Vue TSC；Mobile H5 Vitest + `build:h5`。真实模型供应商调用与真实浏览器/H5 端到端联调未运行（无已批准模型目标/费用授权与浏览器环境），不得以替身结果替代。
- **自动化命令**：后端定向 `.\backend\mvnw.cmd -f backend/pom.xml -q test "-Dtest=CourseTaskEvaluationRulesTest,AgentOutputParserTest,TaskSubmissionEvaluationPostgresTest,AgentTaskPostgresTest#submissionFeedbackDraftConfirmPublishAndIsolation,WebCourseTaskEvaluationControllerTest,WebCourseFeedbackAgentControllerTest,FlywayMigrationPostgresTest" "-Dsurefire.failIfNoSpecifiedTests=false"`（仅注入 `DB_PASSWORD`）通过；后端全量 `.\backend\mvnw.cmd -f backend/pom.xml -B test package`（`learnloop-admin` 281 项全部通过并打包）；Web `TaskGradingSheet.spec.ts`、`CourseTaskEditorView.spec.ts`、`agent.spec.ts` 及 `pnpm lint`/`format:check`/`type-check`/`test:unit`（64 文件 513 项）/`build` 通过；Mobile `courseTasks.spec.ts`、`mobileTasks.spec.ts`、`courseDetail.spec.ts` 及 `pnpm build:h5`/`type-check`/`lint`/`test:run`（34 文件 352 项）通过。复测：审查修复后已完整复跑三端上述全量命令并通过。

| 场景 | 结论 | 操作、预期与实测 | 脱敏证据 / 位置 |
| --- | --- | --- | --- |
| V09 | 部分通过（API/PG + 双端组件自动化；真实 H5 浏览器未运行） | 默认/既有任务 `SELF_MARK` 完成/撤销行为回归不变；`SUBMISSION` 任务创建、草稿由 `SELF_MARK` 编辑切换为 `SUBMISSION` 后发布，已发布 `PATCH completionMode` 返回 `200403`；学生 H5 展示作业模式与 `canComplete=false/canSubmit=true`，进度接口同步返回 `completionMode`/`canSubmit`，`PUT completion` 的 true/false 均返回 `201002` 且无进度/事件/提交残留。 | `TaskSubmissionEvaluationPostgresTest#selfMarkUnchangedAndSubmissionModeRejectsManualCompletion`；Web `CourseTaskEditorView.spec.ts`、`TaskGradingSheet.spec.ts`；Mobile `mobileTasks.spec.ts`、`courseDetail.spec.ts`。复测：审查修复后随三端全量自动化复测通过；真实 H5 浏览器仍未运行。 |
| V10 | 部分通过（API/PG/并发/故障注入 + Mobile 组件自动化；真实 H5 浏览器未运行） | 非空文本一次提交后提交时间与完成时间一致且同事务写进度与 `COMPLETED` 事件；重复/并发（两线程）仅 1 次 `201001` 成功一条记录；事件写入注入失败回滚提交/进度/事件三表零残留；空白与未知 `studentId` 返回 `400`；客户端提交不使用自动重试。 | `TaskSubmissionEvaluationPostgresTest#oneTimeSubmissionAtomicConcurrentAndBoundaries`；Mobile `courseTasks.spec.ts`、`mobileTasks.spec.ts`、`courseDetail.spec.ts`。复测：审查修复后随后端/Mobile 全量自动化复测通过；真实 H5 浏览器仍未运行。 |
| V11 | 通过（API/PG 自动化） | 截止分钟后提交 `201003`、撤回后 `200402`、无分配/教师冒用/跨课返回 `403` 且写 `COURSE_ACCESS_DENIED` 零提交，未设截止可正常提交，截止分钟最后一秒（UTC 15:59:59.999999）实际提交成功。 | `TaskSubmissionEvaluationPostgresTest#oneTimeSubmissionAtomicConcurrentAndBoundaries`。复测：审查修复后随全量后端自动化复测通过。 |
| V12 | 部分通过（受控替身+API/PG/Web 组件；真实模型与真实浏览器未运行） | 教师列表按学生区分未提交/已提交/已评价且不返回作答正文；单份详情只含目标作答；AI 只生成文字反馈草案，提示词仅含选中作答与学生可见证据，不含他人作答/教师专用/跨课资料；模型输出 `score` 字段或数字分数/得分/打分/评分/给分/等级等表述（含 `90/100`、`Your score is 90`、`grade: A`、`满分 100`）被 `400410` 拒绝且不落草案，`5 分钟内` 等合法表述不误杀；人工评分越界/缺失/非整数（含评分 88.5/95.5、version 1.5）/反馈为空/未知字段均 `400` 且零评价；Web 批改面板在 AI 请求期间禁用切换学生并校验响应归属；手写路径在 AI 故障/撤权后仍可用。 | `AgentTaskPostgresTest#submissionFeedbackDraftConfirmPublishAndIsolation`；`TaskSubmissionEvaluationPostgresTest#teacherGradingAuditAndStudentVisibility`；`AgentOutputParserTest`；Web `TaskGradingSheet.spec.ts`；未运行原因：无已批准真实模型与真实浏览器环境。复测：审查修复后随全量后端/Web 自动化复测通过；真实模型与真实浏览器仍未运行。 |
| V13 | 部分通过（API/PG + 双端组件自动化；真实双端浏览器未运行） | 评价发布前学生 `evaluation=null`、发布后仅本人可见且另一学生仍为 `null`；首次重复发布 `201004`；旧版本修正 `200901` 不覆盖，成功修正递增版本并写 `COURSE_TASK_EVALUATION_CORRECTED`（含前值/分数/是否改反馈，不含正文），提交/完成时间与进度版本保持不变；发布审计不含正文；AI 确认同事务写评价、草案与两类审计，来源撤权后草案失效 `400402` 且不写评价；发布/修正/确认审计触发器故障均整单回滚（发布与修正评价零残留、确认草案保持 `PENDING` 且零评价）；归档课程读取只读、写入 `200002`。 | `TaskSubmissionEvaluationPostgresTest#teacherGradingAuditAndStudentVisibility`、`#evaluationPublishAndCorrectionAuditFailureRollBack`；`AgentTaskPostgresTest#submissionFeedbackDraftConfirmPublishAndIsolation`；Web `TaskGradingSheet.spec.ts`；Mobile `mobileTasks.spec.ts`、`courseDetail.spec.ts`。复测：审查修复后随三端全量自动化复测通过；真实双端浏览器仍未运行。 |

## MVP-04 实施证据（#124）

- **代码版本与基线**：分支 `issue-124`，基于 `main` 的 `8304f0f9d15f45ff54b019c23b518a9e283301c6`；迁移 `V039`。
- **环境**：Windows 11 + JDK 21 + Maven Wrapper；PostgreSQL 17.12（pgvector，隔离临时库）；Redis 本地；受控本地 HTTP Chat 替身（非真实供应商）；Mobile Vitest + Vue TSC + `build:h5`。真实模型供应商调用与真实 H5 浏览器端到端联调未运行（无已批准模型目标/费用授权与浏览器环境），不得以替身结果替代。
- **自动化命令**：后端定向 `.\backend\mvnw.cmd -f backend/pom.xml -q test "-Dtest=StudyPlanRulesTest,AgentOutputParserTest,AgentDraftPolicyTest,MobileStudyPlanControllerTest,StudyPlanPostgresTest,FlywayMigrationPostgresTest,MigrationResourcesTest" "-Dsurefire.failIfNoSpecifiedTests=false"`（仅注入 `DB_PASSWORD`）及后端全量 `.\backend\mvnw.cmd -f backend/pom.xml -B test package`（`learnloop-admin` 295 项通过并打包，全模块零跳过）；Mobile `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（38 文件 358 项通过）。Web 无变更，未运行 Web 检查。

| 场景 | 结论 | 操作、预期与实测 | 脱敏证据 / 位置 |
| --- | --- | --- | --- |
| V18 | 部分通过（API/PG + Mobile 组件自动化；真实模型与真实 H5 浏览器未运行） | 手动及受控替身 AI 创建均为连续七天单目标（`start_date` 至 `+6`），替换旧计划保留旧项；并发相同确认返回同一计划且仅一份 `ACTIVE`，并发确认/拒绝仅一个终态，并发手动替换后 `ACTIVE` 仍为 1；`uk_study_plan_active` 由迁移与 PG 测试覆盖。 | `StudyPlanPostgresTest#manualCreationValidationAndSevenDayWindow`、`#aiGenerationToolsDraftConfirmAndFallback`、`#isolationRevocationAndFailureAtomicity`；`FlywayMigrationPostgresTest`；Mobile `study-plan.spec.ts`、`studyPlan.spec.ts`。 |
| V19 | 通过（API/PG 与单元自动化） | 校验七天窗口、日期范围、正时长、每日预算、任务/知识点归属与任务截止；编辑后确认再次校验；容量不足返回未安排必做任务、时间缺口分钟数与截止风险（含截止当天/逾期/未安排）；跨课任务/知识点、双关联、超预算、未知字段均不写库。 | `StudyPlanRulesTest`；`StudyPlanPostgresTest#manualCreationValidationAndSevenDayWindow`、`#aiGenerationToolsDraftConfirmAndFallback`；`MobileStudyPlanControllerTest`。 |
| V20 | 通过（API/PG + Mobile 组件自动化；真实 H5 浏览器未运行） | 完成计划项更新 `completed/completed_at/version`，进度为真实完成数/总数百分比；已完成项编辑/删除返回 `201102`，旧版本返回 `200901`；计划完成不写入 `course_task_progress` 或 `course_task_submission`。 | `StudyPlanPostgresTest#manualProgressCompletionAndSubmissionIsolation`；Mobile `study-plan.spec.ts`。 |
| V21 | 部分通过（受控替身 + API/PG/工具与审计；真实模型未运行） | 调整请求先校验成员、当前计划存在与版本，模型可调用 `authorized_mistake_read` 与 `my_evaluation_query` 等只读工具；仅本次授权错题经 `AuthorizedMistakeTool.Selection` 读取并写不含正文的 `AGENT_MISTAKE_READ` 审计；选择非空错题还要求记录权限、空集合调整不依赖记录权限，错误类型/版本选择返回 `403`；返回理由、项级增删改差异与保留完成数；`noAdjustment=true` 时返回理由且不建草案、不改计划；未授权工具拒绝并记录 `agent_tool_call`；失败生成不清除已有待确认草案。 | `StudyPlanPostgresTest#aiAdjustmentToolsReasonDiffAndNoAdjustment`、`#aiGenerationToolsDraftConfirmAndFallback`；`StudyPlanRulesTest`、`AgentOutputParserTest`、`AgentDraftPolicyTest`；Mobile `study-plan.spec.ts`。 |
| V22 | 通过（API/PG + Mobile 组件自动化） | 编辑后整份确认在单事务写入新计划/项、最终草案、重算后的最终 `plan_diff`、`plan_basis` 与 `AGENT_DRAFT_CONFIRMED` 审计（含 `planId/planVersion`）；同内容重试返回原计划与原确认版本，异内容 `400405`；有效草案拒绝保留原计划且幂等；拒绝后确认 `400405`；审计触发器故障整单回滚（草案保持 `PENDING`、无计划变更/审计）；批准完成项保持不变；移动端页面确认/拒绝/重新生成、草案项编辑与失效清草案有组件测试。 | `StudyPlanPostgresTest#aiAdjustmentToolsReasonDiffAndNoAdjustment`、`#isolationRevocationAndFailureAtomicity`；Mobile `study-plan.spec.ts`。 |
| V23 | 通过（API/PG 自动化） | 计划新进度/手动修改、任务撤回与延期、评价更正、错题版本变化、知识点版本变化、成员加入时点变化、过期及课程开关关闭分别触发对应失效或阻断（`PLAN_CHANGED`/`TASK_CHANGED`/`EVALUATION_CHANGED`/`RECORD_CHANGED`/`POINT_CHANGED`/`MEMBER_CHANGED`/`EXPIRED`/`AGENT_DISABLED`），旧草案不可覆盖现状；重新生成先复核旧草案，有效候选失效为 `INVALIDATED/REGENERATED`，过期候选失效为 `EXPIRED` 并返回 `400404`；已完成项来源失效后仍可维护不变。 | `StudyPlanPostgresTest#staleDraftCannotOverwriteProgressAndSources`、`#manualProgressCompletionAndSubmissionIsolation`、`#isolationRevocationAndFailureAtomicity`。 |

## MVP-05 实施证据（#125）

- **代码版本与基线**：分支 `issue-125`，基于 `main` 的 `b646abc2eaf49ad552b3ba0f6de6127137d759ea`；迁移 `V040`。
- **环境**：Windows 11 + JDK 21 + Maven Wrapper；PostgreSQL 17.12（pgvector，隔离临时库）；Redis 本地；受控本地 HTTP Chat 替身（非真实供应商）；Web Vitest + Vue TSC；Mobile Vitest + Vue TSC + `build:h5`。真实模型供应商调用与真实浏览器/H5 端到端联调未运行（无已批准模型目标/费用授权与浏览器环境），不得以替身结果替代。
- **自动化命令**：后端定向 `.\backend\mvnw.cmd -f backend/pom.xml -q test "-Dtest=AgentClassSummaryPostgresTest,AgentTaskPostgresTest,StudyPlanPostgresTest,CourseAnalyticsPostgresTest,FlywayMigrationPostgresTest,MigrationResourcesTest,AgentOutputParserTest,MobileStudyPlanControllerTest,WebCourseAgentSettingsControllerTest,WebCourseClassSummaryControllerTest,WebCourseAnalyticsControllerTest" "-Dsurefire.failIfNoSpecifiedTests=false"`（仅注入 `DB_PASSWORD`）；后端全量 `.\backend\mvnw.cmd -f backend/pom.xml -B test package`（`learnloop-admin` 302 项通过并打包，全模块零跳过）；Web `pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（65 文件 519 项）、`pnpm build` 通过；Mobile `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（38 文件 358 项）通过。

| 场景 | 结论 | 操作、预期与实测 | 脱敏证据 / 位置 |
| --- | --- | --- | --- |
| V24 | 部分通过（受控替身+API/PG/Web 组件；真实模型与真实浏览器未运行） | 摘要提示词与草案依据仅含 M2 本课聚合统计，不含学生用户名/私人记录/共享进度；确认前无已采纳结果，编辑确认后仅本课教师读取 latest；来源统计变化使旧草案 `SOURCE_CHANGED` 失效且不覆盖最近结果；学生/非成员/管理员拒绝；拒绝/重新生成/非法输出/供应商失败分支保留最近结果；停用与迟到结果被 `COURSE_DISABLED` 拦截。 | `AgentClassSummaryPostgresTest#classSummaryUsesOnlyM2AggregatesConfirmsLatestAndStaysTeacherOnly`、`#disablingDuringSummaryGenerationBlocksLateResult`、`CourseAnalyticsSummaryPanel.spec.ts`、`AgentOutputParserTest#parsesClassSummaryStrictly`；未运行原因：无批准真实模型/浏览器环境。 |
| V25 | 部分通过（API/PG+双端组件自动化；真实 H5 浏览器与双端人工走查未运行） | 默认未共享；开启后仅本课负责人与协作教师看到完成数/总数/百分比，零进度与 `null` 未共享区分；学生/管理员/非本课教师拒绝；共享行不含目标或计划明细。 | `StudyPlanPostgresTest#planShareLifecycleAndTeacherVisibility`、`MobileStudyPlanControllerTest`、`CourseAnalyticsView.spec.ts`、Mobile `study-plan.spec.ts` 与 `studyPlan.spec.ts`。 |
| V26 | 部分通过（API/PG 自动化；真实浏览器非必需） | 撤销、计划窗口结束、手动替换计划、退课/移除及重入 `joined_at` 变化立即切断且重入不恢复；替换时旧共享行撤销；导出的 XLSX 与归档快照明细/摘要不含计划进度或计划项内容。 | `StudyPlanPostgresTest#planShareLifecycleAndTeacherVisibility`（含导出工作簿与归档快照断言）、`MigrationResourcesTest`。 |
| V27 | 部分通过（API/PG+Web 组件；真实浏览器未运行） | 默认开启、负责人可改并递增版本，协作教师/管理员/学生不可改，旧版本 `200901` 不改库，操作写 `COURSE_AI_SETTING_UPDATED` 脱敏审计；设置页仅负责人可操作、协作教师只读、平台停用提示只读。 | `AgentClassSummaryPostgresTest#courseSwitchIsOwnerOnlyAndBlocksSummaryWhileManualPathsStayAvailable`、`WebCourseAgentSettingsControllerTest`、`CourseWorkspace.spec.ts`。 |
| V28 | 部分通过（API/PG+双端组件；真实模型故障注入与真实浏览器未运行） | 逐一覆盖七场景停用拒绝：任务生成/确认/重新生成与迟到结果、作业反馈生成/确认/重新生成、笔记整理生成/确认、错题分析生成、计划生成/调整/确认（与共享选择不受影响）、班级摘要生成/确认/重新生成与迟到结果；手动任务/记录/计划/共享与 M3 会话列表仍可用（禁用态 M3 真实问答未单独运行，代码路径不依赖课程开关）。 | `AgentTaskPostgresTest#toolSecurityOutputValidationRuntimeProtectionAndManualPath`、`#submissionFeedbackDraftConfirmPublishAndIsolation`、`#learningRecordsNoteDecisionsKeepOriginal`、`#learningRecordsHideGeneratedAnalysisOnRevocation`；`StudyPlanPostgresTest#staleDraftCannotOverwriteProgressAndSources`、`#planShareLifecycleAndTeacherVisibility`；`AgentClassSummaryPostgresTest` 两方法；组件测试覆盖停用错误提示与手动入口。 |
