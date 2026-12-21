# 师生 Agent 与人工确认工作流

> 状态：**Phase 4c 已实现**（`TeacherAgent` / `StudentAgent` 边界、草案人工确认流转与运行留痕已落地）

## 职责与边界

将智能体按角色拆分为 `TeacherAgent` 与 `StudentAgent`，在权限与人工确认约束下辅助教学任务执行，避免“单一万能助手”越权操作业务数据。

## 角色与工具边界

| Agent | 允许角色 | 可用工具（只读/草拟） | 禁止直接执行（须人工确认） |
| --- | --- | --- | --- |
| `TeacherAgent` | 课程教师 | 本课程资料 RAG 检索、班级/个人学情统计、作业汇总、任务/反馈/学情摘要草拟 | 直接发布任务、直接提交正式评语/成绩、跨课程读取数据 |
| `StudentAgent` | 课程学生 | 本课程资料 RAG 检索（含引用）、本人笔记/错题检索与整理建议、本人学习计划调整建议 | 读取他人作业/评价/错题、未确认直接覆盖学习计划 |

## 人工确认状态流转

```text
Agent 生成草案 (DRAFT)
   ├── 教师/学生确认采纳 (CONFIRMED) ──► 写入正式业务表，记录确认人与时间
   ├── 教师/学生编辑后采纳 (MODIFIED) ─► 写入修改后内容，保留原始草案对比
   └── 教师/学生拒绝 (REJECTED) ───────► 仅留审计记录，不改变业务状态
```

## 关键约束

- 每个 Agent Tool 执行前必须重新读取当前 `LoginUser` 并校验 `course_id` 与工具授权范围，不得信任提示词中传入的用户 ID 或课程 ID。
- 所有工具调用、输入摘要、引用来源、草案状态与人工确认动作均写入运行日志表。
- 保留人工接管路径：大模型不可用或超时时，常规 LMS 业务仍可手动完成。

## 已落地源码与 SQL

- 数据库表脚本：[sql/04_ai_schema.sql](../../sql/04_ai_schema.sql)（`ai_agent_draft`、`ai_agent_run_log`）
- 工作流服务：`backend/learnloop-module-ai/src/main/java/cn/learnloop/module/ai/service/agent/AgentWorkflowService.java`
- 接口：`/api/ai/courses/{courseId}/agents/**`
- 测试：`AgentWorkflowTest`（学生调 `TeacherAgent` 拦截并记 `DENIED`、`MODIFIED`/`REJECTED` 状态流转与重复确认拦截）
