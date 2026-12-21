# 课程级 RAG 问答与引用追溯

> 状态：**Phase 4c 已实现**（`pgvector` 切片/隔离检索/引用/拒答/留痕已落地，Embedding/LLM 支持 SPI 接入官方 `org.springframework.ai`）

## 职责与边界

面向课程资料构建可隔离、可追溯的检索增强生成链路。存储使用 **PostgreSQL + `pgvector`**，框架后续接入官方 `org.springframework.ai`。

## 离线索引流程（资料入库）

1. 教师上传课程资料（元数据存 `course_material`）并绑定 `course_id`、可见范围与知识点。
2. 异步或受控触发文档解析（PDF/Office/TXT/Markdown 等）与分块（chunking）。
3. 每条切片必须携带元数据：`course_id`、`material_id`、`material_name`、`visibility`、`knowledge_point_id`、`page_or_section`、`version`、`chunk_index`。
4. 生成 Embedding 向量写入 `pgvector` 表，并更新资料索引状态（`PENDING` / `INDEXING` / `READY` / `FAILED`）。
5. 资料更新或删除时，按 `material_id` + `version` 清理旧切片，避免过期知识污染。

## 在线问答流程

1. **权限校验（检索前）**：校验当前用户是目标 `course_id` 成员，计算可见资料范围。
2. **受控检索**：向 `pgvector` 发起向量检索（必要时结合关键词/重排），**SQL/Filter 层强制带 `course_id` 与权限条件**。
3. **权限复核（检索后）**：再次校验命中切片对应资料仍有效且当前用户有权访问。
4. **拒答判定**：若无命中切片或最高相似度低于阈值，直接返回“当前课程资料依据不足”，不调用大模型编造答案。
5. **生成与引用映射**：构造带编号的上下文提示词，生成回答并返回结构化引用列表（`materialId`、`materialName`、`location`、`snippet`）。
6. **留痕**：记录问答问题、命中切片 ID、引用结果与耗时，用于审计与质量评测（相关性、忠实度、引用准确率、拒答率）。

## 关键约束

- **严禁**无 `course_id` 过滤的全局向量检索。
- 解析失败或向量化失败不得标记为 `READY`。
- 问答回答中展示的引用必须能回溯到真实切片 ID。

## 已落地源码与 SQL

- 数据库表脚本：[sql/04_ai_schema.sql](../../sql/04_ai_schema.sql)（`ai_material_chunk` 含 `VECTOR(64)`、`ai_rag_qa_log`）
- 索引与问答服务：
  - `backend/learnloop-module-ai/src/main/java/cn/learnloop/module/ai/service/rag/RagIndexService.java`
  - `backend/learnloop-module-ai/src/main/java/cn/learnloop/module/ai/service/rag/RagQaService.java`
  - `backend/learnloop-module-ai/src/main/java/cn/learnloop/module/ai/dal/mapper/AiMaterialChunkMapper.java`
- SPI 扩展点：`EmbeddingProvider`（默认 `DeterministicHashEmbeddingProvider`）、`LlmClient`（默认 `ExtractiveFallbackLlmClient`）
- 接口：`/api/ai/courses/{courseId}/rag/index`、`POST /api/ai/courses/{courseId}/rag/ask`
- 测试：`RagPipelineTest`（越权拒绝、无依据拒答不调 LLM、`teacher_only`/跨课程后复核过滤、失败不标 `READY`）
