# M4 作业与评价

> **MVP-02 已实现（#115）**：任务完成方式扩展、单次文本提交、教师逐份批改、人工评价发布/修正与单份 AI 反馈草案已落地后端、Web、Mobile H5 与 `V035`–`V037` 迁移；真实模型与真实浏览器证据待补录。接口与验证见 [agent-engineering.md](agent-engineering.md) 与 [验收矩阵](agent-acceptance.md)。

## 任务与提交

沿用 [M2 任务](course-tasks.md)的标题、要求、分配、知识点、截止、草稿和发布。活动类型与完成方式独立，既有任务继续自主完成；`course_task.completion_mode` 取值 `SELF_MARK`（默认）或 `SUBMISSION`，已发布任务冻结完成方式，草稿可修改、复制保留。选择「提交作业」后禁止自主标记完成和撤销，不另建作业管理体系。

学生在 H5 任务详情查看要求，输入纯文本并在不可修改提示后确认一次。服务端核实本人有效分配、任务仍开放及当前截止时间。未设截止不附加期限。逾期、重复、空白或越权请求不写入。按学生和任务保证唯一，提交正文、时间、继承的知识点关系与任务完成进度在同一事务生效。失败全部回滚。本人可查看作答和提交时间。无附件、重交、补交、订正或撤回。

实现口径：
- 完成方式枚举 `TaskCompletionMode`；创建/编辑请求、列表、详情、发布预览与 Mobile 摘要统一返回 `completionMode`。创建幂等哈希对默认 `SELF_MARK` 保持旧值兼容，对 `SUBMISSION` 追加区分。
- 表 `course_task_submission`（`V035`）以 `(course_id, task_id, student_id)` 唯一并复合外键绑定 `course_task_assignment`；提交写入与 `course_task_progress` 完成、`course_task_progress_event` `COMPLETED` 使用同一 UTC 微秒时间戳。
- Mobile 接口 `POST /api/mobile/courses/{courseId}/tasks/{taskId}/submissions`（`course:task:submit`，严格 `{content}`，最多 5000 字符）返回本人提交与完成进度；`PUT .../completion` 对作业型任务不进入手动完成/撤销状态机并返回 `201002`（仍先做基础校验）。截止按既有分钟边界判定，超过截止返回 `201003`；重复提交或并发唯一键冲突返回 `201001`；撤回返回 `200402`，归档返回 `200002`，无分配/冒用/跨课返回 `403`。
- 主要源码：[MobileCourseTaskServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/MobileCourseTaskServiceImpl.java)、[CourseTaskEvaluationRules](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/CourseTaskEvaluationRules.java)、[MobileCourseTaskController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileCourseTaskController.java)。

## 评价

按每名学生显示未提交、已提交、已评价。逾期按时间计算。教师在任务详情区分未交与已交，逐份查看。支持手写反馈，或对一份作答生成仅含问题和改进建议的文字。模型不得给分或推荐分数。教师手填 0～100 分，编辑后确认发布。学生仅可读本人已发布评价。

有权教师可直接修正并审计，不改提交时间或完成状态。防止旧表单覆盖较新评价，引用旧评价的待确认计划须重新复核。无领取、批量、审批或多版本评价流程。

实现口径：
- 表 `course_task_evaluation`（`V035`）按 `(course_id, task_id, student_id)` 唯一；首次发布写入 `published_by/published_at` 与 `version=1`，修正原地更新 `score/feedback/version+1/updated_by/updated_at`，保留原发布时间；学生端仅返回正式评价，发布前为 `null`。
- Web 接口（`course:task:grade` + 当前课程教师成员）：`GET /api/web/courses/{courseId}/tasks/{taskId}/submissions`（`status=UNSUBMITTED|SUBMITTED|EVALUATED` 分页，返回计数与不含正文的学生行）、`GET .../submissions/{submissionId}`（单份作答与当前评价）、`POST .../submissions/{submissionId}/evaluations`（严格 `{score, feedback}`，已存在返回 `201004`）、`PATCH .../submissions/{submissionId}/evaluations/{evaluationId}`（严格 `{version, score, feedback}`，旧版本返回 `200901`）。读接口允许 `ONGOING`/`ARCHIVED` 课程的 `PUBLISHED`/`WITHDRAWN` 任务并返回 `readOnly`；写接口仅 `ONGOING` + `PUBLISHED` 作业型任务，归档返回 `200002`，撤回返回 `200402`。
- 审计：发布写 `COURSE_TASK_EVALUATION_PUBLISHED`，修正写 `COURSE_TASK_EVALUATION_CORRECTED`（含 `previousScore`、`score`、`feedbackChanged`、`evaluationVersion` 等白名单字段），同一事务失败整单回滚；不记录作答正文、反馈正文或学生名单；未发布/修正不改变提交时间、完成时间与进度版本。提交成功不写安全审计。
- 单份反馈的 final 输出若仅缺少 citations 字段且其他字段有效，在剩余模型轮次与原超时预算内最多重试一次。重试前复核运行权限，沿用本轮证据，不回传失败正文，不允许扩搜。仍漏引、空数组、越界、评分建议或修复时请求工具均拒收（400410）。依据不足按 400409 拒答，教师可手动评价。见 [#157 专项证据](evidence/issue-157-plan-a.json)。
- AI 只生成文字反馈草案（`AgentFeedbackServiceImpl`，场景 `SUBMISSION_FEEDBACK`）：只加载选中单份作答、当前作业要求和 `STUDENT` 受众 `ALL_COURSE` 证据；提示词与解析器禁止 `score` 字段及分数/得分/打分等建议（含数字分数表述，违规返回 `400410` 且不保存草案）；模型不可用/证据不足/校验失败均保留手写反馈与评分手动路径。草案确认由教师填写 0～100 整数分，在草案事务内复核权限、课程 `ONGOING`、任务已发布且版本未变、提交未变、尚无评价、证据资料版本/可见性/切片仍有效，同事务写正式评价、草案 `ACCEPTED`、`AGENT_DRAFT_CONFIRMED` 与 `COURSE_TASK_EVALUATION_PUBLISHED` 审计；拒绝只写决定与审计；重新生成只使同一教师、同一课程/任务/提交的旧待确认反馈草案失效。
- 主要源码：[CourseTaskEvaluationServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/CourseTaskEvaluationServiceImpl.java)、[WebCourseTaskEvaluationController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseTaskEvaluationController.java)、[AgentFeedbackServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/agent/service/AgentFeedbackServiceImpl.java)、[WebCourseFeedbackAgentController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseFeedbackAgentController.java)、Web [TaskGradingSheet.vue](../../web/src/components/courses/TaskGradingSheet.vue)、Mobile [task-detail.vue](../../mobile/src/pages/course/task-detail.vue)。
- 后续依赖：评价保留 `version/updatedAt`；MVP-04（#124）调整计划草案的快照已引用评价版本并在确认时复核，评价更正会使旧建议失效（`EVALUATION_CHANGED`）。
