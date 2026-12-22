# 课程业务与知识点学习闭环

> 状态：**设计基线**（业务表与接口待开发）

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
4. **计划调整**：基于学习目标、可用时间、任务进度与错题/评价触发规则 → 生成调整建议（说明依据与对应知识点）→ **学生确认或修改** → 更新计划并记录采纳/修改日志 → 向授课教师反馈必要的学习进展。

## 关键约束

- 资料、任务、作业、笔记、错题、评价和计划都必须可追溯到 `course_id`，并在适用的场景关联 `knowledge_point_id`。
- 教师或学生未确认的 Agent 草案不得直接覆盖正式任务、评价或学习计划。
- 计划调整后向教师反馈学习进展须遵守课程权限和**最小必要原则**，不得默认向教师开放学生的全部私人学习记录（如个人笔记等）。
- 计划调整日志需保存触发依据、变更前后内容与操作时间，支撑可解释性与论文测试。

## 预留位置

- 业务代码：`backend/learnloop-system/src/main/java/cn/learnloop/system/course/`（`domain/{entity,bo,vo}`、`service/impl`、`mapper`）
- XML SQL：`backend/learnloop-system/src/main/resources/mapper/course/`
- 控制器：`backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/{web,mobile}/`

## 待补充（业务开发落地后）

- 数据库表结构与 `sql/` 脚本链接。
- 闭环主流程与越权拦截测试说明。
