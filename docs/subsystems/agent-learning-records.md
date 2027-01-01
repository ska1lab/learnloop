# M4 统一学习记录

本课学生通过同一列表、详情与编辑表单管理本人记录。课程和所有者由服务端核验，包含类型、标题、正文、创建与更新时间，可选关联零或一个有效本课知识点。支持纯文本增删改查。教师和其他学生不可见。

| 类型 | 手动输入 | AI 草案 |
| --- | --- | --- |
| NOTE 课程笔记 | 原始正文 | 根据本次输入整理结构，保留原意 |
| MISTAKE 错题 | 题目正文、错误作答，可填写分析 | 分析错因、正确思路与改进建议，知识性结论遵循[证据规则](agent-security.md) |

预览或拒绝不覆盖原文。用户可编辑后确认保存。手写内容与依赖受限资料的生成部分应可区分。删除记录、更新内容或撤权后，依赖旧内容的待确认建议须复核。

仅学生本次主动选择并授权的错题可用于[计划调整](agent-study-plan.md)，普通笔记不参与。无从问答或作业自动提取、标签分类、历史版本、掌握度、订正或间隔复习流程。

## MVP-03 实现（#117）

H5 在课程概览进入 `pages/course/learning-records`。学生先保存手写原文，再授权模型处理当前版本。笔记仅传标题和正文。错题用题目检索本课学生可见片段，关联知识点时限定关联资料，向对话模型提供题目、错误作答和命中片段。自写分析不发送。模型只能提出建议，课程停用助手、模型失败或检索依据不足时仍可手动维护。

采纳后 `learning_record.accepted_draft_id` 指向已采纳草案，编辑后的生成文本仍受全部输入证据约束。列表只给出手写摘要，打开详情、拒绝后恢复详情及决定时复核资料及版本、隐藏内容、活动切片与知识点关联。任一来源不可用时隐藏整个生成部分和引用，手写字段保持独立。修改手写记录会解除原采纳关联。更新、删除和受理重新生成时使旧待确认草案失效，后续模型失败也不会恢复旧候选。

`AuthorizedMistakeTool.authorize` 由服务端按单次请求的选择集合和版本建立授权。调用方须在请求结束时关闭 `Selection`。工具 `read(id)` 仅返回题目、标题、错误作答及手写分析，复核会话、成员加入时点、开关及版本，审计 `AGENT_MISTAKE_READ` 不含正文。MVP-04（#124）已在计划调整的 `AUTHORIZED_MISTAKE_READ` 工具中接入该授权与关闭流程，仍未开放独立工具 HTTP 接口。

## M5.2 2A 实现（#152）

H5 [task-detail.vue](../../mobile/src/pages/course/task-detail.vue) 仅对本人可写课程中已发布的评价显示「记为错题」，受 `course:record:manage` 控制；归档、未发布、非提交模式、发布后任务已更新或无权限时不显示且处理函数再次校验；入口按钮在页面内导航完成前忽略重复点击。点击只导航到 `learning-records?courseId=<id>&tab=MISTAKE&sourceTaskId=<taskId>&compose=1`，URL 只有 ID 与固定标记。[learning-records.vue](../../mobile/src/pages/course/learning-records.vue) 将 `sourceTaskId`、`compose` 纳入查询白名单并一次性消费，刷新或 `onShow` 不重复打开编辑器；列表成功后立即打开来源编辑器，知识点目录并行加载，不等待或覆盖用户输入。

进入时重新读取既有 Mobile 任务详情（沿用 `course:task:query`），复核课程、任务、提交模式、未归档、未在发布后更新、评价存在。来源只以页面内存保存任务版本与评价 `publishedAt`/`updatedAt` 时间戳；不复制或持久化作答正文、分数、反馈，不写入 URL、日志、localStorage/sessionStorage、`uni.setStorage` 或 Pinia 持久化状态，不调用保存或模型接口。错题表单的题目、错误作答、分析默认为空，标题可由任务标题预填；知识点仅来自本课 ACTIVE 列表且可保持“不关联”直接保存。该入口在导航完成前忽略重复点击，进入学习计划入口同样受导航锁保护。

保存前再次读取任务详情核对任务版本与评价时间戳；来源失效、任务撤回、课程归档或退课/移出时不写入记录，其中 401/403/404 清空页面私有状态，来源变更则清除来源标记并保留手填输入等待用户明确改走普通错题保存。新建保存请求继续只提交既有手写字段，不提交来源标识；成功后提示仅本人可见且不建立评价来源关联。该流程不新增来源关联表，不修改 V001–V040，也不改变学习记录 API 契约。

## M5.2 2B 实现（#152）

学习记录页在已保存或保存后的 `MISTAKE` 记录、非只读课程且学生具备 `course:plan:manage` 时显示「进入学习计划」；`NOTE`、只读/归档课程、无权限或尚未保存的记录不显示，处理函数再次校验后 no-op。点击仅导航到 `study-plan?courseId=<id>`，URL 不带错题 ID、标题、错误作答或分析，也不自动勾选该错题或调用任何生成/调整/保存接口；错题数据与哪些错题可授权给模型仍由学习计划页本次手动选择、后端授权读取。该入口在页面内导航完成前忽略重复点击，不改变学习记录 API、表结构或迁移；计划侧行为见[七天学习计划](agent-study-plan.md)。

## M5.5 5D 实现（#163）

知识点详情页 [knowledge-detail.vue](../../mobile/src/pages/course/knowledge-detail.vue) 仅对持有 `course:record:manage` 的学生显示「查看本知识点学习记录」入口，导航到 `learning-records?courseId=<id>&pointId=<pointId>`；归档课程仍可进入只读列表但隐藏新建与预选写入入口。列表接口 `GET /api/mobile/courses/{courseId}/learning-records` 新增可选查询参数 `pointId`：缺省时保持原契约；提供时先完成课程访问校验，再仅返回本课本人且 `point_id` 匹配的记录。跨课或不存在知识点返回既有 `403` 并写 `COURSE_ACCESS_DENIED` 审计；停用、已删除或非 `POINT` 节点以及空值、非法值、溢出值返回既有 `400`「请选择有效的本课知识点」。列表页切换 NOTE/MISTAKE 标签保留当前筛选与已加载结果；清除筛选移除 URL 中的 `pointId` 并按当前标签恢复本课全部记录。筛选生效且课程可写时，新建记录预选当前有效知识点；归档课程保持只读且不预选可写表单；筛选失效或错误时清空记录行、保留可清除筛选的状态且不串用他课知识点。M5.2 来源错题（`sourceTaskId`/`compose`）流程保持显式空知识点与保存前复核不变。未新增迁移、权限码或业务错误码，详见[工程契约](agent-engineering.md#mvp-03-学习记录117)与[交互说明](course-interaction.md#知识点管理)。

## 验证（M5.2 #152）

Mobile [learning-records.spec.ts](../../mobile/src/pages/course/__tests__/learning-records.spec.ts)、[courseDetail.spec.ts](../../mobile/src/router/__tests__/courseDetail.spec.ts) 与 [study-plan.spec.ts](../../mobile/src/pages/course/__tests__/study-plan.spec.ts) 覆盖入口条件、无敏感参数、空白表单、取消不保存、重复点击与导航锁、来源失效/跨课/退课拦截、并行加载不覆盖输入；真实双端浏览器联调脱敏记录见 [issue-152.json](evidence/issue-152.json)。
