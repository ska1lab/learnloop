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
| M2 课程数据模型与迁移 | [course-database.md](course-database.md) | M2.1 四张表、M2.2 两张知识点表、M2.3 六张任务表、M2.4 T11 P0 两张快照表及 V022 教师导出权限均已落地；M4 MVP-01–05 追加 V033–V040（任务完成方式与提交/评价两表、Agent 表/反馈/摘要扩展与权限、V038 学习记录、V039 七天学习计划、V040 计划进展共享与课程 AI 设置权限；当前断言教师 67、管理员 26、学生 29） |
| M2 课程 API 与权限清单 | [course-api.md](course-api.md) | M2.1、M2.2、M2.3 T07–T09 及 M2.4 T10/T11 全部已实现：Web 学情 9 项（含快照列表、趋势、待关注、导出）、Mobile 个人概览与本人趋势 2 项；M4 追加学习记录、MVP-04 `/study-plan` 与看板、MVP-05 `/study-plan/share`、班级摘要与课程 AI 设置接口及 `2011xx` 等错误码 |
| M2 课程访问、安全与事务 | [course-security.md](course-security.md) | M2.1–M2.3 T09 双重权限、并发锁、跨课隔离、导入绑定预览、进度事务与归档互斥及审计，M2.4 T10 只读学情与隐私边界、T11 P0 归档快照事务一致性/不可变约束/升级补建隔离及 P1 受控导出先审计后交付/文本安全已实现 |
| M2 交付与验收 | [course-acceptance.md](course-acceptance.md) | M2.1–M2.4（#71–#81）与最终全量验收 T12（#82，57 项矩阵、M1 回归、真实浏览器 H01–H06）均已完成并关闭 #70 / #82，准备进入 M3（课程级 RAG） |
| M3 交付计划与范围 | [rag-delivery.md](rag-delivery.md) | 159 项决策已冻结，按[方案 E](../agents/sprint-e.md)重排为 11 个交付单元（[父规格 #94](https://github.com/ska1lab/learnloop/issues/94)），E02–E10（#96–#104，含 PR #130/#137/#138/#139）已合入 `main`；E11（#105）真实对照实验、三端全量回归、双端联调及 65 项验收矩阵已归档，待用户最终裁定与关闭 `#94` |
| 课程级 RAG 问答与引用追溯 | [rag-pipeline.md](rag-pipeline.md) | E02–E10 已合入 `main`（含 V023–V032 与离线评测资产）；E11（#105）真实对照实验、三端回归及双端联调证据已归档，65 项汇总含 24 项部分/2 项待人工核验/1 项未达标 |
| M3 数据模型、接口与安全治理 | [rag-engineering.md](rag-engineering.md) | E02–E09（V023–V032）及 E10 评测资产已合入 `main`；365 天独立匿名统计留存表与 >50 门待重建课程分页接口仍未实现；E11 证据已归档 |
| M3 质量评测与交付验收 | [rag-acceptance.md](rag-acceptance.md) | E02–E11 证据与 65 项最终验收总表已登记（`evidence/issue-105.json`：38 通过、24 部分、2 待人工核验 J01/J02、1 未达标 J03；安全 H01–H30：23 通过、7 部分） |
| M4 正式规格与交付顺序 | [agent-delivery.md](agent-delivery.md) | [父规格 #113](https://github.com/ska1lab/learnloop/issues/113) 采用精简 Q1～Q14。MVP-01–05（#114/#115/#117/#124/#125）已合入，MVP-06（#128）48 例真实模型实验、V30 双端联调、V31 三端回归与 V01–V32 总表已归档（[evidence/issue-128.json](evidence/issue-128.json)），待用户裁定关闭 #128 / #113 |
| M4 师生工作流与交互 | [agent-workflow.md](agent-workflow.md) | 教师 3 项、学生 4 项，Web 复用页面，H5 新增学习记录与学习计划两个主要页面；MVP-01–05 已接入并完成 MVP-06 API 闭环与 7 组真实交互式 Playwright 弹窗走查（详见 [evidence/issue-128.json](evidence/issue-128.json)） |
| M4 工程契约 | [agent-engineering.md](agent-engineering.md) | 操作边界与测试入口；MVP-01–05 已分配 V033–V040 迁移、`/agent`、提交/批改、`/learning-records`、`/study-plan`、班级摘要/设置与共享接口、`400xxx`/`2010xx`/`2011xx` 错误码 |
| M4 执行、工具与治理 | [agent-execution.md](agent-execution.md) | 单次上下文、有限工具调用与运行保护；MVP-01 TeacherAgent 只读工具、三轮上限、限流/并发/超时与脱敏运行记录，MVP-02/V04/V05 单份反馈、学习计划与班级摘要复用同一保护与脱敏记录已实现 |
| M4 权限、检索与共享 | [agent-security.md](agent-security.md) | 受众隔离、当前计划自愿共享、课程总开关；MVP-01 学生受众检索过滤与课程开关后端检查，MVP-02 单份作答输入最小化与课程/本人隔离，MVP-04 学习计划本人/课程隔离与授权错题读取，MVP-05 班级聚合摘要、授权计划进度与负责人开关已实现 |
| M4 人工确认 | [agent-confirmation.md](agent-confirmation.md) | 统一四态草案、权限复核与事务防重；MVP-01 任务草案确认/拒绝/失效/重试及 M2 草稿联动，MVP-02 反馈草案确认须人工填分并同事务发布评价，MVP-04 学习计划整份确认/拒绝/重新生成，MVP-05 班级摘要草案确认/拒绝/重新生成与来源失效复核已实现 |
| M4 作业与评价 | [agent-assignments.md](agent-assignments.md) | 一次文本提交、人工评分、单份反馈；MVP-02（#115）已实现，已完成 MVP-06 双端真实交互走查（提交→AI 反馈→评分→修正→学生可见）及 `D-M4-03` 文案修复 `53945c8`（见 [evidence/issue-128.json](evidence/issue-128.json)） |
| M4 学习记录 | [agent-learning-records.md](agent-learning-records.md) | MVP-03 笔记与错题统一管理、AI 辅助、授权错题读取已实现，并接入 #124 计划调整 |
| M4 动态学习计划 | [agent-study-plan.md](agent-study-plan.md) | MVP-04 单课程固定七天、手动维护与完成、AI 生成/调整草案与来源失效复核，MVP-05 当前计划进度自愿共享与即时切断已实现；已完成 MVP-06 `f21ca9f` 修复、12 例 A/B 对照（B 组 12/12）及 V30 真实模型与 H5 渲染核验（见 [evidence/issue-128.json](evidence/issue-128.json)） |
| M4 论文实验 | [agent-evaluation.md](agent-evaluation.md) | 48 个冻结独立样本（指纹 `b5c6317aa347...fbf3`）、12 例 A/B 计划对照及 R2/R3 复跑已基于真实本地代理模型完成并归档（修复前 B 组 2/12 → `f21ca9f` 修复后 12/12，三轮 36/36；总体 46/48，保留 `M4-S03`/`M4-S08` `400410` 与原型局限声明） |
| M4 验收矩阵 | [agent-acceptance.md](agent-acceptance.md) | 32 项场景总表与 [evidence/issue-128.json](evidence/issue-128.json) 已归档（**28 通过 / 4 部分通过 / 0 失败 / 0 阻塞 / 0 未运行**；含 `D-M4-03` 修复 `53945c8`、7 组真实交互式浏览器走查、M3 `#105`/`#94` 收尾结论与答辩清单） |
| M5 教学闭环完善、质量验证与毕业设计交付 | [正式需求规格](m5-delivery.md) · [审查依据](../m5-review.md) | [父规格 #149](https://github.com/ska1lab/learnloop/issues/149) 已发布。M5.1（#150）双端入口与教师导航已实现并完成双端单测与 16/16 真实浏览器 E2E 走查；M5.2（#152）评价→私人错题→七天计划闭环已实现，Mobile 单测 395 项通过并完成真实双端浏览器联调（评价发布→H5 记为错题与隐私校验→计划进入→授权调整确认/拒绝/来源失效→进度共享默认/开启/撤销；脱敏证据见 [issue-152.json](evidence/issue-152.json)）；M5.3（#154）权限隔离、内容安全与故障降级复测完成（3A/3B/3C、H10/H18/H22–H24/H29/H30 与 V08/V28 缺口补齐，含真实浏览器与本地故障注入；脱敏证据见 [issue-154.json](evidence/issue-154.json)）。M5.4（#157）已完成 4A–4D 与 [4E 测量](evidence/issue-157-4e.json)，5 万切片 P95 为 2,761.76 ms，J03 未达标；[4F 复测](evidence/issue-157-4f.json) 已完成，主实验 44/48，安全拦截 11/12，计划 A/B 理由事实匹配均为 10/12。[方案 A 专项回归](evidence/issue-157-plan-a.json) 中 T05、C04 通过，部分依据题 6/6，全量忠实度未重新评定。M5.5（#163）5B 教师工作台待批改作业、5C 学生首页近期反馈、5D 知识点进入本人关联学习记录已实现并验证（脱敏证据见 [issue-163.json](evidence/issue-163.json)）。5A 检索性能优化（[#176](https://github.com/ska1lab/learnloop/issues/176)）已完成：`searchTopK` 改为窄行有序 Top-K 后按主键回连引用列，30/30 guard、全部 30 查询有序 Top-12 与引用字段、34/34 隔离对照一致；本机原流程候选 P95 513.33–518.35 ms 但 4E 历史 2,761.76 ms 未复现，J03 历史未达标保留（脱敏证据见 [issue-176.json](evidence/issue-176.json)）；未分配新迁移。M5.6（#168）已在**已纳入 #176 合入后的 main 基线**（`a0c71c4`）完成 6A 空库部署复现、二次启动幂等、缺密钥/违规配置 fail-fast、两课隔离资料索引与引用拒答，以及 6B 三端回归、离线双套件与真实双端走查（含已合入 P1 5B/5C/5D）；历史 J03 2,761.76 ms 未达标保留单列（脱敏证据见 [issue-168.json](evidence/issue-168.json)） |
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
