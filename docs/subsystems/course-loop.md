# 课程业务与知识点学习闭环

> 状态：**Phase 4b 已实现**（`learnloop-module-course` 闭环核心表与接口已落地，Agent 草案生成待 Issue #6 接入）

## 职责与边界

承载轻量 LMS 业务，并以**知识点**为核心关联教学要素，打通“**任务发布 — 学习执行 — 评价反馈 — 计划调整**”闭环。

## 核心实体关系

```text
课程 (course)
 ├── 课程成员 (course_member: teacher / student)
 ├── 知识点 (knowledge_point: 树形/章节关联)
 ├── 教学资料 (course_material: PDF/PPT/文档/视频元数据 + 知识点关联)
 ├── 教学任务 (course_task: 关联知识点、截止时间、状态)
 │    └── 作业提交与评价 (task_submission / evaluation)
 ├── 学习记录 (note / wrong_question: 绑定课程与知识点)
 └── 学习计划 (study_plan / plan_item / plan_adjustment_log)
```

## 主状态流转

1. **任务发布**：教师创建草稿（可由 `TeacherAgent` 草拟）→ **教师确认发布** → 课程学生可见。
2. **学习执行**：学生查看资料/任务 → 提问（RAG 答疑）→ 记录笔记/错题 → 提交作业。
3. **评价反馈**：教师批改或由 `TeacherAgent` 草拟评语/学情摘要 → **教师确认** → 反馈写入学生记录。
4. **计划调整**：基于学习目标、可用时间、任务进度与错题/评价触发规则 → 生成调整建议（说明依据与对应知识点）→ **学生确认或修改** → 更新计划并记录采纳/修改日志。

## 关键约束

- 资料、任务、作业、笔记、错题、评价和计划都必须可追溯到 `course_id`，并在适用的场景关联 `knowledge_point_id`。
- 教师或学生未确认的 Agent 草案不得直接覆盖正式任务、评价或学习计划。
- 计划调整日志需保存触发依据、变更前后内容与操作时间，支撑可解释性与论文测试。

## 已落地源码与 SQL

- 数据库表脚本：[sql/03_course_schema.sql](../../sql/03_course_schema.sql)（12 张课程闭环表 + `course:*` 角色权限种子数据）
- 成员边界校验：`backend/learnloop-module-course/src/main/java/cn/learnloop/module/course/service/member/CourseMembershipService.java`
- 教学闭环服务：`backend/learnloop-module-course/src/main/java/cn/learnloop/module/course/service/loop/CourseLoopService.java`
- REST 控制器：
  - `backend/learnloop-module-course/src/main/java/cn/learnloop/module/course/controller/CourseController.java`
  - `backend/learnloop-module-course/src/main/java/cn/learnloop/module/course/controller/CourseLoopController.java`
- 单元测试：`CourseMembershipServiceTest`（越权/审计/可见性）、`CourseLoopServiceTest`（发布→提交→评价→计划调整闭环）
