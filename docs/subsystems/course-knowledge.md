# M2 知识点体系

> **M2.2 T05（#75）与 T06（#76）已实现**：Web 知识点目录树、前置关系、引用保护、课程删除保护扩展、标准 6 列 Excel 预览/导入（见 [WebKnowledgePointImportController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebKnowledgePointImportController.java)、[KnowledgePointImportWorkbook](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/knowledge/KnowledgePointImportWorkbook.java)、[KnowledgePointImportPlanner](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/knowledge/KnowledgePointImportPlanner.java)、[KnowledgePointImportServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/knowledge/KnowledgePointImportServiceImpl.java) 及 [KnowledgePointImportDialog.vue](../../web/src/components/courses/KnowledgePointImportDialog.vue)）以及 Mobile H5 目录浏览、搜索区分同名节点与前置关系详情页（见 [MobileKnowledgePointController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileKnowledgePointController.java)、[MobileKnowledgePointServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/knowledge/MobileKnowledgePointServiceImpl.java)、[MobileKnowledgeTab.vue](../../mobile/src/components/MobileKnowledgeTab.vue) 及 [knowledge-detail.vue](../../mobile/src/pages/course/knowledge-detail.vue)）。**M2.3 T07（#77）已完成任务草稿引用与发布复核，T08（#78）已接入 Mobile 知识点详情的关联任务与本人个人进度（不记查看、归档只读）**；后续教学资料、RAG、学习记录及智能体仅在此约定衔接规则。

## 课程目录

每门课程独立维护一棵树。章节组织内容，知识点是叶子节点。负责人和协作教师按[成员权限](course-members.md)及[课程生命周期](course-loop.md#课程生命周期)维护本课程的目录。筹备期间学生不可见，课程进行中学生可查看，归档后师生按权限只读。

| 层级（不计课程根目录） | 可创建的节点 |
| --- | --- |
| 第一级 | 章节或知识点 |
| 第二级 | 一级章节下的子章节或知识点 |
| 第三级 | 二级章节下的知识点 |

课程可直接在根目录放置知识点，无须补齐层级。章节仅维护名称、说明、所属章节和排序位置。知识点仅名称必填，根目录下的知识点无须选择所属章节。

| 知识点属性 | 规则与用途 |
| --- | --- |
| 名称、所属章节 | 选择时展示完整路径，以区分不同章节中的同名知识点。 |
| 说明、学习目标 | 分别介绍学习内容和预期能力，为后续资料检索和教学任务草拟提供上下文。 |
| 难度等级、预计学习时长 | 难度可选基础、进阶、挑战，预计时长以分钟计。未填写时保持未知，后续学习建议须区分教师填写值与系统估算值。 |
| 教学重点 | 可标记重点，供学生复习和后续学习建议参考。 |
| 排序位置 | 系统按同级顺序维护。 |

### 编辑、移动与排序

- 同一父节点下名称不能重复，根目录也遵循此规则。不同章节下允许重名。
- Web 提供拖拽和按钮两种操作方式，可同级排序或在同一门课程内移动节点。重命名、移动和排序均保留节点标识及原有业务关联。
- 禁止跨课程移动、将章节移到自身或后代节点下、将子节点挂到知识点下，以及移动后整棵子树超出三级。知识点不能直接转换为章节。

### 删除、停用与恢复

- 未被引用的知识点可以逻辑删除。已被引用的知识点禁止删除，可以由正常使用（`ACTIVE`）改为停用（`ARCHIVED`），也可以恢复使用。
- 停用保留已有资料、任务和学习记录的关联，禁止新增关联。知识点停用不等同于整门课程归档。
- 私人学习记录阻止删除时，只提示“存在关联学习记录”，不披露学生身份、内容或私人记录数量。
- 章节包含子节点时禁止删除，须先移动或处理子节点。课程归档后禁止维护目录，包括删除、停用和恢复知识点。

## 前置知识点

教师手动选择零个或多个本课程有效知识点作为前置知识点。禁止跨课程、自身引用和直接或间接成环。例如，若学习“多表连接”前建议先学“基础查询”，则不能再把“多表连接”设为“基础查询”的前置知识点。

前置关系仅用于学习建议，不锁定学生的浏览或学习顺序。使用现有 PostgreSQL 维护，无须图数据库。[ADR-0004](../adr/0004-course-tree-and-prerequisites.md)说明前置关系与目录层级分开的原因。

## 教学要素关联

每个业务对象可关联多个同一课程中的具体知识点。章节用于组织、筛选和汇总。任务内的知识点不得重复，按章节汇总时，同一任务关联多个下属知识点也只计一次。

| 业务对象 | 关联规则 |
| --- | --- |
| M2 教学任务 | 草稿可暂不关联。发布时复核全部关联，至少保留一个本课正常使用的知识点。草稿中已停用的知识点必须先移除或替换，不能因另有正常节点而跳过检查。已发布任务保留原关联。 |
| 教学资料 | 可选，可关联多个知识点。 |
| 作业提交 | 自动继承教学任务的知识点关联。 |
| 教师评价 | 通过作业提交追溯所属任务。 |
| 学生笔记与错题 | 每条[学习记录](agent-learning-records.md)可选关联一个本课知识点。 |
| 学习计划项 | 知识点学习类计划项至少关联一个知识点。 |
| RAG 文档切片 | 按解析和标注结果关联零个或多个知识点，原文位置按 [RAG 引用规则](rag-pipeline.md)独立记录。 |

## 学生端浏览

Mobile H5 在课程详情提供知识点入口，可展开目录、按名称搜索并进入知识点详情。详情展示知识点属性、前置知识点、已向该学生开放的关联任务和本人完成状态。关联任务（`linkedTasks`）仅返回本知识点关联、已发布且本人有分配的任务摘要，包含 `assignmentScope`、`completed`、`progressState`、`dueAt` 等字段，排序与课程任务列表一致；加载列表不写入查看记录，点击进入独立任务详情后才由任务接口按规则上报查看。归档课程只读展示。

后续按模块接入可见资料、知识点问答、本人笔记与错题和个性化建议。未接入的功能不展示虚假数据或无效入口。

## Excel 批量导入

1. 教师下载标准模板，填写一级章节、二级章节、知识点名称、难度、预计时长和教学重点。章节可按层级省略。前置关系在页面手动配置。
2. 系统按路径识别已有章节，规划创建缺失章节。同路径已有知识点跳过，不覆盖现有内容。
3. 导入前预览章节结构与新增数量。若有格式错误或层级冲突，整批不写入，包括待创建的章节。校验通过后整批写入。

后续由 TeacherAgent 从教学大纲提取知识点时，必须经教师确认后才能写入课程目录。
