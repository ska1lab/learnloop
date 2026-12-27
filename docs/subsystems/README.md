# Subsystem design references

本目录按子系统描述 `learnloop` 当前的职责边界、单一事实来源（source of truth）、运行路径、状态流转、约束条件与验证方式。

| 子系统 | 文档 | 状态 |
| --- | --- | --- |
| 认证与双重权限（RBAC + 课程成员） | [auth-permission.md](auth-permission.md) | M1 全部（#30–#53）已实现，已移除预览认证与 `VITE_ENABLE_DEV_AUTH`（M2.1 课程成员校验已接入） |
| M1 认证与权限数据模型 | [auth-database.md](auth-database.md) | M1 全部 11 张表与 V001–V006 迁移已实现 |
| M1 认证与用户管理接口 | [auth-api.md](auth-api.md) | M1 全部认证、个人中心、用户/角色/会话/审计/批量开户/受控头像接口已实现 |
| M1 安全与审计 | [auth-security.md](auth-security.md) | M1 全部安全审计能力、留存清理与生产环境隔离（#53）已实现 |
| M1 交付与验收 | [auth-acceptance.md](auth-acceptance.md) | M1 全部子任务（#30–#53）已实现，含 D07/D08 生产隔离与日志脱敏验证 |
| 课程业务与知识点学习闭环 | [course-loop.md](course-loop.md) | M2.1–M2.4 T10（#71–#80）与 T11 P0（#81）归档快照已实现；T11 P1 趋势、待关注与导出待实现 |
| M2 课程成员与权限 | [course-members.md](course-members.md) | M2.1 团队、交接、成员、导入及邀请码已实现 |
| M2 知识点体系 | [course-knowledge.md](course-knowledge.md) | M2.2（#75–#76）知识点树、前置关系、引用保护、Excel 导入与 H5 浏览及 M2.3 T07 任务引用复核、T08 H5 关联任务与个人进度已实现 |
| M2 教学任务与学习进度 | [course-tasks.md](course-tasks.md) | M2.3 T07–T09（#77–#79）任务协作/发布/分配、学生执行/个人进度、已发布受限修改与延期、撤回、复制新草稿及教师任务进度与工作台已实现 |
| M2 学情统计与数据隐私 | [course-analytics.md](course-analytics.md) | T10（#80）实时学情统计、Web 四视图与 H5 本人学习概览及 T11 P0（#81）归档快照、升级补建与归档读取已实现；趋势、待关注与导出待 P1 |
| M2 Web 与 Mobile H5 交互 | [course-interaction.md](course-interaction.md) | 已实现 M2.1 Web/H5 课程与成员交互、M2.2 知识点管理/导入/学习导航、M2.3 Web 任务管理/进度/工作台与 H5 学习首页、任务执行和更新同步、M2.4 T10 Web 学情四视图/H5 本人进度及 T11 P0 快照批次选择与归档/基线标注 |
| M2 课程数据模型与迁移 | [course-database.md](course-database.md) | M2.1 四张表、M2.2 两张知识点表、M2.3 六张任务表与 M2.4 T11 P0 两张快照表已落地至 V021（V021 新增不可变触发器且不改权限）；V022 导出权限待 P1 |
| M2 课程 API 与权限清单 | [course-api.md](course-api.md) | M2.1、M2.2、M2.3 T07–T09 及 M2.4 T10 Web 学情 5 项/Mobile 个人概览 1 项、T11 P0 快照列表与可选 `snapshotId` 已实现；P1 趋势/待关注/导出待实现 |
| M2 课程访问、安全与事务 | [course-security.md](course-security.md) | M2.1–M2.3 T09 双重权限、并发锁、跨课隔离、导入绑定预览、进度事务与归档互斥及审计，M2.4 T10 只读学情与隐私边界及 T11 P0 归档快照事务一致性/不可变约束/升级补建隔离已实现 |
| M2 交付与验收 | [course-acceptance.md](course-acceptance.md) | 含 M2.1、M2.2、M2.3 T07–T09（#77–#79）、M2.4 T10（#80）与 T11 P0（#81）阶段证据及后续待验项 |
| 课程级 RAG 问答与引用追溯 | [rag-pipeline.md](rag-pipeline.md) | 设计基线（待实现） |
| 师生 Agent 与人工确认工作流 | [agent-workflow.md](agent-workflow.md) | 设计基线（待实现） |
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
