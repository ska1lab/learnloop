# 课程级 RAG 问答与引用追溯

> 状态：**设计基线**（业务表与接口待开发）

## 职责与边界

面向课程资料构建可隔离、可追溯的检索增强生成链路。存储使用 **PostgreSQL + `pgvector`**，框架后续接入官方 `org.springframework.ai`。

## 离线索引流程（资料入库）

1. 教师上传课程资料并绑定 `course_id` 和可见范围，可按[教学要素关联规则](course-knowledge.md#教学要素关联)关联本课程的多个知识点。
2. 异步或受控触发文档解析（PDF/Office/TXT/Markdown 等）与分块（chunking）。
3. 每条切片必须携带 `course_id`、`material_id`、`material_name`、`visibility`、`page_or_section`、`version` 和 `chunk_index`。根据解析和标注结果，切片可关联零个或多个本课程知识点。引用位置由原始资料的页码或章节确定，知识点路径不能替代原文位置。
4. 生成 Embedding 向量写入 `pgvector` 表，并更新资料索引状态（`PENDING` / `INDEXING` / `READY` / `FAILED`）。
5. 资料版本更新后，旧版本切片应退出当前有效检索范围；资料删除或权限撤销时，不得继续检索或泄露受限原文。

## 在线问答流程

1. **权限校验（检索前）**：校验当前用户是目标 `course_id` 成员，计算可见资料范围。
2. **受控检索**：向 `pgvector` 发起向量检索（必要时结合关键词/重排），**SQL/Filter 层强制带 `course_id` 与权限条件**。
3. **权限复核（检索后）**：再次校验命中切片对应资料仍有效且当前用户有权访问。
4. **拒答判定**：若无命中切片或最高相似度低于阈值，直接返回“当前课程资料依据不足”，不调用大模型编造答案。
5. **生成与引用映射**：构造带编号的上下文提示词，生成回答并返回结构化引用列表（`materialId`、`materialName`、`location`、`snippet`）。
6. **留痕**：记录问答问题、命中切片 ID、引用结果与耗时，用于审计与质量评测（相关性、忠实度、引用准确率、拒答率）。

## 关键约束

- **严禁**无 `course_id` 过滤的全局向量检索。
- 按知识点提问时仍须在检索前校验成员关系，并按课程和资料权限过滤。知识点关联不授予资料访问权。
- 解析失败或向量化失败不得标记为 `READY`。
- 检索系统异常（如数据库、向量查询或服务故障）不得被简单解释为“没有找到相关资料”，须明确返回错误/不可用状态并留痕。
- 问答回答中展示的引用必须能回溯到真实切片 ID。
- **版本更新与历史引用追溯原则**：
  - 资料版本更新后，旧版本应退出当前有效检索范围，避免过期知识污染新问答。
  - 历史引用应能够识别对应的资料版本及原始片段。
  - 历史引用展示仍须遵守当前访问权限；资料删除或权限撤销后，不得继续泄露受限原文。

## 预留位置

- 业务代码：`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/`（`domain/{entity,bo,vo}`、`service/impl`、`mapper`）
- XML SQL：`backend/learnloop-system/src/main/resources/mapper/ai/`
- 控制器：`backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/{web,mobile}/`（路由规划 `/api/web/**`、`/api/mobile/**`）

## 待补充（业务开发落地后）

- Embedding 模型、向量维度、切片策略与相似度阈值选型。
- 越权检索与无依据拒答测试命令。
