# Subsystem design references

本目录按子系统描述 `learnloop` 当前的职责边界、单一事实来源（source of truth）、运行路径、状态流转、约束条件与验证方式。

| 子系统 | 文档 | 状态 |
| --- | --- | --- |
| 认证与双重权限（RBAC + 课程成员） | [auth-permission.md](auth-permission.md) | M1 全部（#30–#53）已实现，已移除预览认证与 `VITE_ENABLE_DEV_AUTH`（M2.1 课程成员校验已接入） |
| M1 认证与权限数据模型 | [auth-database.md](auth-database.md) | M1 全部 11 张表与 V001–V006 迁移已实现 |
| M1 认证与用户管理接口 | [auth-api.md](auth-api.md) | M1 全部认证、个人中心、用户/角色/会话/审计/批量开户/受控头像接口已实现 |
| M1 安全与审计 | [auth-security.md](auth-security.md) | M1 全部安全审计能力、留存清理与生产环境隔离（#53）已实现 |
| M1 交付与验收 | [auth-acceptance.md](auth-acceptance.md) | M1 全部子任务（#30–#53）已实现，含 D07/D08 生产隔离与日志脱敏验证 |
| 课程业务与知识点学习闭环 | [course-loop.md](course-loop.md) | M2.1–M2.4 T10（#71–#80）与 T11（#81）P0 归档快照、P1 趋势/待关注/受控导出均已实现 |
| M2 课程成员与权限 | [course-members.md](course-members.md) | M2.1 团队、交接、成员、导入及邀请码已实现 |
| M2 知识点体系 | [course-knowledge.md](course-knowledge.md) | M2.2（#75–#76）知识点树、前置关系、引用保护、Excel 导入与 H5 浏览及 M2.3 T07 任务引用复核、T08 H5 关联任务与个人进度已实现 |
| M2 教学任务与学习进度 | [course-tasks.md](course-tasks.md) | M2.3 T07–T09（#77–#79）任务协作/发布/分配、学生执行/个人进度、已发布受限修改与延期、撤回、复制新草稿及教师任务进度与工作台已实现 |
| M2 学情统计与数据隐私 | [course-analytics.md](course-analytics.md) | T10（#80）实时学情统计、Web 四视图与 H5 本人学习概览及 T11（#81）P0 归档快照/升级补建与 P1 趋势/待关注/受控导出全部已实现 |
| M2 Web 与 Mobile H5 交互 | [course-interaction.md](course-interaction.md) | 已实现 M2.1 Web/H5 课程与成员交互、M2.2 知识点管理/导入/学习导航、M2.3 Web 任务管理/进度/工作台与 H5 学习首页、任务执行和更新同步、M2.4 T10 Web 学情四视图/H5 本人进度、T11 P0 快照批次选择与归档/基线标注及 P1 趋势/待关注/导出确认弹窗/H5 本人趋势 |
| M2 课程数据模型与迁移 | [course-database.md](course-database.md) | M2.1 四张表、M2.2 两张知识点表、M2.3 六张任务表、M2.4 T11 P0 两张快照表及 V022 教师导出权限均已落地至 V022（教师 40、管理员 14、学生 14） |
| M2 课程 API 与权限清单 | [course-api.md](course-api.md) | M2.1、M2.2、M2.3 T07–T09 及 M2.4 T10/T11 全部已实现：Web 学情 9 项（含快照列表、趋势、待关注、导出）、Mobile 个人概览与本人趋势 2 项 |
| M2 课程访问、安全与事务 | [course-security.md](course-security.md) | M2.1–M2.3 T09 双重权限、并发锁、跨课隔离、导入绑定预览、进度事务与归档互斥及审计，M2.4 T10 只读学情与隐私边界、T11 P0 归档快照事务一致性/不可变约束/升级补建隔离及 P1 受控导出先审计后交付/文本安全已实现 |
| M2 交付与验收 | [course-acceptance.md](course-acceptance.md) | M2.1–M2.4（#71–#81）与最终全量验收 T12（#82，57 项矩阵、M1 回归、真实浏览器 H01–H06）均已完成并关闭 #70 / #82，准备进入 M3（课程级 RAG） |
| M3 交付计划与范围 | [rag-delivery.md](rag-delivery.md) | 159 项决策已冻结，按[方案 E](../agents/sprint-e.md)重排为 11 个交付单元（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)），E02（#96）、E03（#97）、E04（#98）、E05（#99）、E06（#100）、E07（#101，PR #137 / `88a97c7`）已合入；E08（#102）教师 Web/学生 H5 问答闭环已实现待独立审查/合入，E09–E11 待实施 |
| 课程级 RAG 问答与引用追溯 | [rag-pipeline.md](rag-pipeline.md) | E03 课程资料后端（V025/V026）、E04 独立文档解析组件、E05 三端页面（管理员模型配置 Web、教师资料 Web、学生资料 H5）、E06 索引执行/向量存储/版本切换/重建（V027/V028）、E07 授权检索/异步问答/拒答/引用保护（V029/V030）与 E08 教师 Web/学生 H5 问答闭环（问答页、范围/追问、引用定位、安全文本渲染、索引进度与结构化预览接线）已实现；真实模型/浏览器正式验收待 E11 |
| M3 数据模型、接口与安全治理 | [rag-engineering.md](rag-engineering.md) | 模型接入 E02（#96：V023–V024）、资料管理 E03（#97：V025–V026）、解析组件 E04（#98）、前端页面 E05（#99：Web 模型配置/课程资料、Mobile 资料 H5、受保护二进制 Range 与本地 PDF.js 资源）、索引执行 E06（#100：V027–V028、pgvector、任务调度/发布、重建、教师接口与独立进度组件）、课程问答 E07（#101：V029–V030、授权检索、异步轮次队列、引用校验、历史保护与清理钩子，真实 PostgreSQL 集成已验证）与 E08（#102：Web 教师问答/检索诊断、Mobile H5 问答/引用弹层、索引预览接线与安全文本渲染）已实现；E09 与真实模型/浏览器正式验收待后续任务 |
| M3 质量评测与交付验收 | [rag-acceptance.md](rag-acceptance.md) | E02、E03 阶段自动化证据（含真实 PostgreSQL 零跳过）、E04 解析层 C01–C05/H24、E05 前端自动化与真实浏览器联调、E06 索引执行/真实 PostgreSQL 证据、E07 授权问答/拒答/引用保护真实 PostgreSQL 证据及 E08 前端自动化、真实模型 20 题及 Chromium 冒烟已登记，正式离线评测未运行 |
| M4 师生智能体、人工确认与动态学习闭环 | [agent-delivery.md](agent-delivery.md) | 324 项决策已冻结，[父规格 #113](https://github.com/ska1lab/learnloop/issues/113) 与 15 个子 Issue 已登记，业务待实现 |
| M4 Web 与学生 H5 交互 | [agent-interaction.md](agent-interaction.md) | 页面与跨端交互已冻结，待实现 |
| M4 运行额度与管理 | [agent-governance.md](agent-governance.md) | 计量、批量反馈与管理端已冻结，待实现及实测 |
| M4 论文实验与指标 | [agent-evaluation.md](agent-evaluation.md) | 160 个基础样本的实验设计已冻结，未运行 |
| M4 交付验收 | [agent-acceptance.md](agent-acceptance.md) | 75 项验收矩阵已冻结，未运行 |
| 师生 Agent 与人工确认工作流 | [agent-workflow.md](agent-workflow.md) | M4 角色、执行与人工确认边界已确认，待实现 |
| M4 智能体草案与人工确认 | [agent-confirmation.md](agent-confirmation.md) | 草案生命周期、采纳规则、版本冲突和确认事务已确认，待实现 |
| M4 智能体权限、隐私与安全 | [agent-security.md](agent-security.md) | 逐次授权、数据用途、自动建议、共享撤销与留存规则已确认，待实现 |
| M4 后端工程、数据模型与 API | [agent-engineering.md](agent-engineering.md) | 模块、持久化、事务、接口与迁移依赖已确认，待实现 |
| M4 智能体执行与恢复 | [agent-execution.md](agent-execution.md) | 规划、工具请求、执行预算与恢复规则已确认，待实现及真实模型验证 |
| M4 师生助手工具 | [agent-tools.md](agent-tools.md) | 工具清单、授权、结果与业务依据已确认，待实现及联调 |
| M4 Spring AI 与课程检索 | [agent-rag.md](agent-rag.md) | 模型调用、受控检索、结果依据与模型切换规则已确认，待实现及联调 |
| M4 助手会话与记忆 | [agent-memory.md](agent-memory.md) | 连续追问、历史上下文、显式偏好及会话删除规则已确认，待实现 |
| M4 教师助手 | [agent-teacher.md](agent-teacher.md) | 教师业务流程与结果受众已确认，待实现 |
| M4 学生助手 | [agent-student.md](agent-student.md) | 学习辅助、私人内容使用与计划进展共享范围已确认，待实现 |
| M4 作业与教师评价 | [agent-assignments.md](agent-assignments.md) | 提交、订正、批改与任务进度规则已确认，待实现 |
| M4 课程笔记与错题本 | [agent-learning-records.md](agent-learning-records.md) | 私人学习记录、版本与复习规则已确认，待实现 |
| M4 动态学习计划 | [agent-study-plan.md](agent-study-plan.md) | 排程、调整与对照实验方案已确认，待实现，初始参数待校准 |
| 统一 API 契约与错误码 | [api-contract.md](api-contract.md) | 底座、M1.1 认证、M1.2 全部接口（#39–#46）与 `101001`/`101002`/`101003` 错误码已实现 |

## 维护规则

采用**渐进式维护**方式：工程化阶段只维护已实现的基础能力与核心设计约束；开发具体业务模块时同步补充实体、接口与状态流转；实现完成后补上真实源码路径与验证方法；业务设计发生变化时同步更新对应文档。

1. **同提交更新**：改动文档化的职责边界、接口契约、状态流转、权限规则或失败行为时，在同一次提交中更新对应子系统文档。纯内部重构无需改文档。
2. **单一事实来源**：每条契约只在一个文档维护，其他文档和 `AGENTS.md` 用相对链接引用。
3. **区分现状与规划**：文档明确区分“已实现 / 工程化底座已实现 / 开发占位 / 设计基线 / 待实现 / 待选型”，不把设想写成已完成能力。
4. **链接源码**：代码落地后，在文档中补上关键类/方法/表的路径与测试命令，方便审查与毕业论文编写。

## 变更描述与审查要点

提交重要改动时说明：
- 影响了哪个子系统、触发条件是什么；
- 变更前 / 变更后的可观察行为（接口、状态、权限、失败处理）；
- 对应的文档链接、源码位置与验证结果（未验证项如实写出）。
