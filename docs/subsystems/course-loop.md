# 课程业务与知识点学习闭环

> **M2.1 课程生命周期、团队与交接、学生成员及邀请码（#71–#74）、M2.2 知识点体系与 H5 学习导航（#75–#76）、M2.3 T07–T09（#77–#79）及 M2.4 T10（#80）实时学情统计与学生个人概览已实现**；归档快照、升级补建、趋势、待关注与导出待 T11（#81）。具体接口命名和数据库实现建议可在不改变已确认行为的前提下细化。业务规则见下文及各阶段专题。实现与验收入口：[双端交互](course-interaction.md) · [数据模型与迁移](course-database.md) · [接口与权限](course-api.md) · [安全与事务](course-security.md) · [验收矩阵](course-acceptance.md)。

## 职责与边界

承载轻量 LMS 业务，并以**知识点**为核心关联教学要素，打通“**任务发布 — 学习执行 — 评价反馈 — 计划调整**”闭环。

## M2 交付范围

| 阶段 | 优先级 | 可演示的业务行为 |
| --- | --- | --- |
| M2.1 课程与成员 | P0 | 教师在 Web 自主开课、组织教师团队和管理学生。学生在 Mobile H5 查看已加入的课程及详情。按[成员与权限规则](course-members.md)隔离不同课程的数据。 |
| M2.2 知识点体系 | P0 | 教师在 Web 维护或导入[课程知识点树](course-knowledge.md)，设置前置关系。学生在 H5 浏览、搜索并查看知识点详情。 |
| M2.3 教学任务与个人进度 | P0 | 教师协作起草[教学任务](course-tasks.md)、关联知识点并确认发布；已发布任务可受限纠错/补充/调时长优先级/延期、撤回及复制为新草稿，教师只读查看任务进度与真实工作台安排。学生在 H5 查看任务、自主标记或撤销完成，知识点详情同步展示关联任务及个人进度，任务更新后显示已更新标记。 |
| M2.4 学情统计与看板 | P0/P1 | P0：教师查看[课程概览、学生、任务和知识点分析](course-analytics.md)，学生查看个人概览，执行隐私保护并保存归档快照。P1：趋势图增强、待关注名单、Excel 学情导出。 |

学生自主标记完成只反映本人申报的进度。学情看板不得据此推断知识点掌握程度或生成成绩。

课程资料上传与文件管理、RAG、师生 Agent、作业提交与批改评分、笔记、错题和学习计划留待后续里程碑。M2 不建设独立的教务班级管理系统。

### 课程与成员

- 以[一次具体开课](../adr/0003-course-offering-boundary.md)为隔离边界。同名课程分别开设时，成员、知识点、资料、任务和学习记录各自独立。
- 普通教师和兼任管理员的教师均可自主开课，无须审批。创建者自动成为该课程的负责人。学生与独立管理员无开课权限。
- 每门课程有一名负责人，可有多名协作教师。两者都是课程内的教师身份，沿用平台的 `teacher` 系统角色。访问已有课程数据遵循[双重权限规则](auth-permission.md)，管理员角色不赋予额外教学权限。
- 一门课程可接收多个行政班级的学生，一名学生可加入多门课程。行政班级为空不妨碍入课，变更行政班级也不改变课程成员资格。
- 教师团队管理、学生加入与退出、账号禁用及历史记录恢复按[课程成员与权限](course-members.md)执行。

## 课程基本信息

| 信息 | 填写与展示规则 |
| --- | --- |
| 课程名称、教学班名称 | 必填。教学班名称由教师自由填写，可表示合班或全校选修班，无须绑定行政班级。 |
| 所属学期 | 必填。选择连续两个年份组成的学年（如 2026–2027 学年）和第一学期、第二学期或短学期。默认选中推算的当前学期，教师可调整。M2 不单独建设学期管理模块。 |
| 课程简介、课程目标 | 选填。课程目标供后续教学任务草拟与学习计划制定参考。 |
| 课程封面 | 选填，使用系统预设封面。 |
| 开课日期、结课日期 | 选填，仅用于展示和页面提醒，不触发状态变更。 |
| 系统维护的信息 | 课程 ID、课程编号、负责人、课程状态、创建时间和更新时间。 |

### 标识与重复开课

- 课程 ID 用于内部关联和权限校验。系统自动生成全平台唯一、不可修改的课程编号，供师生展示与查询。课程邀请码独立管理，可开启、关闭或重新生成，变更邀请码不影响课程编号与历史记录。
- 课程列表展示教学班名称、学期与课程编号，帮助师生区分同名课程。同一负责人在同一学期开设课程时，课程名称和教学班名称均相同则拒绝重复创建。已有匹配的归档课程时，提示负责人可恢复原课程。
- 不同负责人可分别开设同名同班课程。同一负责人可跨学期开设同名课程，也可在同一学期为不同教学班开设同名课程。

## 课程生命周期

创建后课程处于**筹备中**。负责人手动开启课程后进入**进行中**，此后不能回到筹备中。负责人可将进行中的课程归档，也可将**已归档**的课程恢复为进行中。

到达开课日期或超过结课日期时，教师端按课程状态在页面内提示开启或归档。负责人可提前开课或延期结课，未填写日期也可手动操作。M2 不发送站外提醒。

### 各状态允许的操作

下表限定课程状态允许的操作范围。每次操作还须满足[课程成员与权限](course-members.md)中的角色和成员资格要求。

| 操作 | 筹备中 | 进行中 | 已归档 |
| --- | --- | --- | --- |
| 教师查看、编辑课程信息 | 可读写 | 可读写 | 只读 |
| 常规教师团队管理、添加或移除学生 | 允许 | 允许 | 禁止 |
| 已加入的学生查看课程 | 不可见 | 可见 | 可查阅历史内容 |
| 学生凭邀请码加入 | 禁止 | 可开启 | 禁止 |
| 教师维护知识点、起草任务 | 允许 | 允许 | 禁止 |
| 教师发布任务、学生标记完成 | 禁止 | 允许 | 禁止 |
| 查看历史学情 | 无教学进度 | 按权限查看 | 按权限查看 |

### 归档与恢复

- 归档时立即关闭邀请码，保留成员关系、资料、任务与学习记录。师生仍须通过[双重权限校验](auth-permission.md)，按当前权限查看课程信息、知识点、已开放的任务及历史学情。学生只能查看本人的学习记录。已发布任务受限编辑、延期、撤回、复制及学生查看/完成/撤销写操作均返回 `200002` 且零写入；教师任务详情、变更记录与只读进度仍可追溯（归档或已撤回任务 `readOnly=true`）。
- M2.4 起归档时保存[学情快照](course-analytics.md#归档与恢复)。恢复后沿用原课程及其数据，旧邀请码不自动启用。
- **后续模块的权限约束**。归档课程允许师生查阅当前有权访问的原有资料，并按 [RAG 检索与引用规则](rag-pipeline.md)发起复习问答。教师可在授权范围内查看历史作业与评价，学生仅可查看本人记录。禁止新增或修改教学内容，Agent 也不得发起教学业务变更。

### 删除误建课程

仅课程负责人可逻辑删除处于筹备中、仅有负责人且没有其他业务数据的课程。已有其他成员或教学内容时须先清理，删除前须二次确认并记录审计日志。正式开启过的课程只能归档，管理员无通用删除权限。

## 完整教学闭环设计基线

以下模型与流程涵盖后续里程碑，M2 仅交付[本期范围](#m2-交付范围)内的功能。

### 核心实体关系

```text
课程 (course)
 ├── 课程成员 (course_member: teacher / student)
 ├── 章节与知识点（课程目录树、知识点之间的前置关系）
 ├── 教学资料 (course_material: PDF/PPT/文档/视频元数据 + 知识点关联)
 ├── 教学任务 (course_task: 关联知识点、截止时间、状态)
 │    ├── 学生自主标记的完成状态（M2）
 │    └── 作业提交与评价 (task_submission / evaluation)
 ├── 学习记录 (note / wrong_question)
 └── 学习计划 (study_plan / plan_item / plan_adjustment_log)
```

### 主状态流转

1. **任务发布**：教师创建草稿（可由 `TeacherAgent` 草拟）→ **教师确认发布** → 课程学生可见。
2. **学习执行**：学生查看资料/任务 → 提问（RAG 答疑）→ 记录笔记/错题 → 提交作业。
3. **评价反馈**：教师批改或由 `TeacherAgent` 草拟评语/学情摘要 → **教师确认** → 反馈写入学生记录。
4. **计划调整**：基于学习目标、可用时间、任务进度与错题/评价触发规则 → 生成调整建议（说明依据与对应知识点）→ **学生确认或修改** → 更新计划并记录采纳/修改日志 → 向授课教师反馈必要的学习进展。

## 关键约束

- 资料、任务、作业、笔记、错题、评价和计划都必须可追溯到 `course_id`。各业务对象按[教学要素关联规则](course-knowledge.md#教学要素关联)关联同一课程中的知识点。
- 教师或学生未确认的 Agent 草案不得直接覆盖正式任务、评价或学习计划。
- 计划调整后向教师反馈学习进展须遵守课程权限和**最小必要原则**，不得默认向教师开放学生的全部私人学习记录（如个人笔记等）。
- 计划调整日志需保存触发依据、变更前后内容与操作时间，支撑可解释性与论文测试。

## 源码位置与当前实现（M2.1）

- 迁移脚本：[V007__create_course_core_tables.sql](../../sql/migrations/V007__create_course_core_tables.sql)、[V008__seed_course_base_permissions.sql](../../sql/migrations/V008__seed_course_base_permissions.sql)
- 错误码：[CourseErrorCodeConstants.java](../../backend/learnloop-common/src/main/java/cn/learnloop/common/exception/enums/CourseErrorCodeConstants.java)
- 业务代码：`backend/learnloop-system/src/main/java/cn/learnloop/system/course/`（`domain/{entity,bo,vo,enums}`、`mapper`、`service/access/CourseAccessService.java`、`service/lifecycle/CourseServiceImpl.java`、`CourseRules.java`、`CourseDeletableChecker.java`、`CourseArchiveHook.java`）
- XML SQL：[CourseMapper.xml](../../backend/learnloop-system/src/main/resources/mapper/course/CourseMapper.xml)
- 控制器：[WebCourseController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseController.java)、[WebTeachingOverviewController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebTeachingOverviewController.java)
- Web 页面与状态：`web/src/types/course.ts`、`web/src/api/courses.ts`、`web/src/stores/courseContext.ts`、`web/src/components/courses/`、`web/src/views/DashboardView.vue`、`web/src/views/CoursesView.vue`、`web/src/views/courses/`

- [成员与入课](course-members.md)记录团队、学生与 H5 入口，[迁移](course-database.md)和[邀请码保护](course-security.md#邀请码保护)记录后续脚本、源码及部署配置。

## 后续待补充

- M2.4 落地后补充实际 Flyway 脚本、实现与测试路径；按[编号场景](course-acceptance.md)登记结果、证据及未运行原因。M2.3 T07–T09 的实现与阶段证据见[验收矩阵](course-acceptance.md#m23-汇总证据)。
