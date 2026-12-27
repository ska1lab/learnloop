# M3 课程资料、模型与问答工程契约

> 设计基线，待实现。业务流程与三端行为见[课程级 RAG 问答与引用追溯](rag-pipeline.md)，已发布迁移以[子系统索引](README.md)为准。

## 模块与数据模型

沿用四个 Maven 模块。业务包位于 `cn.learnloop.system.ai`，控制器留在 `learnloop-admin`，通用类型与异常遵循[编码规范](../code-standards.md)。不新增 Maven 模块、Python 服务或微服务。

| 子包 | 职责 | 计划核心表 |
| --- | --- | --- |
| `model` | 模型配置、凭据、客户端注册与调用 | `ai_model_config`、`ai_model_config_version`、`ai_embedding_space` |
| `material` | 资料、版本、原件、回收站和知识点关联 | `course_material`、`course_material_version`、`course_material_file`、`course_material_knowledge_point` |
| `indexing` | 解析、分块、向量化和任务调度 | `rag_chunk_set`、`rag_document_chunk`、`rag_chunk_embedding`、`rag_index_job`、`rag_course_index_state` |
| `retrieval` | 授权检索、证据选择 | 关联成员、资料、版本、切片与向量，执行[受控 SQL](../adr/0007-custom-pgvector-table-over-spring-ai-vectorstore.md) |
| `qa` | 会话范围、轮次、回答、证据、引用与反馈 | `rag_conversation`、`rag_conversation_material`、`rag_qa_turn`、`rag_qa_evidence`、`rag_qa_citation`、`rag_qa_feedback` |
| `monitoring` | 调用明细、运行指标和质量汇总 | `ai_invocation_log` |

辅助表可在详细设计中调整。问题和最终回答同属一个轮次，不额外抽象通用聊天消息系统。证据记录覆盖实际交给模型的全部切片，另保留实际使用的历史轮次及必要依赖。引用记录只映射正文引用，保证[未引用证据和间接依赖同样受保护](../adr/0009-atomic-material-version-switch-and-masked-historical-citations.md)。

沿用 `BIGINT IDENTITY` 与 Java `Long`。课程业务表显式保存 `course_id`，同课关联优先使用包含它的复合外键。按资料、切片集合、配置各自的归属限定版本号或切片序号唯一。用外键、`CHECK`、唯一及条件唯一索引约束空间、维度、状态和重复执行。核心关联使用关系字段，`JSONB` 仅保存弹性参数、脱敏诊断等信息。

沿用[扩展初始化脚本](../../sql/00_init_extensions.sql)准备 `vector`。Flyway 依次落地模型管理、资料与版本、索引与向量、问答与引用、反馈与运行统计，各批配套权限种子。从 V023 起规划，开发时按最新主线、在途分支与[合入顺序](../agents/parallel-development.md)分配实际版本。同步更新迁移资源、真实 PostgreSQL 迁移和权限种子测试。

## 资源与授权

沿用[统一 API 契约](api-contract.md)与[课程 API](course-api.md)，返回 `CommonResult<T>`、`PageResult<T>`，ID 用十进制字符串，时间点传 UTC。下表中 W、M 分别表示 `/api/web/courses/{courseId}`、`/api/mobile/courses/{courseId}`，S 表示 `/api/web/system`。

| 资源路径 | 操作边界 |
| --- | --- |
| W、M 下的 `/materials` | 教师查阅、上传、编辑、替换、删除、恢复。学生仅查阅和下载获授权的资料 |
| W 下的 `/rag-index` | 本课教师维护索引 |
| W、M 下的 `/conversations` | 本人会话与历史。首问可在一次请求中原子创建会话和首轮 |
| `/conversations/{conversationId}/turns` | 同一课程路径下本人提交、查询轮次及管理本人反馈 |
| `/conversations/{conversationId}/turns/{turnId}/citations/{citationId}` | 同一课程路径下核对本人轮次及原文授权 |
| W 下的 `/retrieval-tests`、`/qa-quality` | 本课教师诊断本人试问、查阅课程汇总 |
| S 下的 `/ai-models`、`/ai-monitoring` | 独立管理员配置、测试、启停、运行监控及维护性重建 |

按 `course:material`、`course:rag`、`system:ai-model` 等类别逐操作定义具体权限，显式授予角色，禁止通配授权。控制器使用 `@PreAuthorize("@ss.hasPermission('...')")`。课程入口复用 [CourseAccessService](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/access/CourseAccessService.java) 并检查资源归属、资料可见性与本人范围。平台模型入口另验独立管理员身份，排除兼任管理员的教师。[维护性重建](../adr/0008-runtime-openai-client-registry-and-embedding-isolation.md)不授予课程内容访问权。

### 原件传输

每个文件独立使用 `multipart/form-data` 上传。上传和原件下载的客户端超时初始 120 秒，普通接口保留 15 秒。同步调整 Spring multipart 限制并保留头像和 Excel 导入的独立限额。PDF 预览支持逐请求鉴权的 HTTP Range。成功返回文件字节，失败返回统一 JSON。禁止公共缓存及在 URL 中放置登录令牌。首版不支持断点续传。存储和补偿见[私有原件管理](../adr/0012-private-course-originals-and-controlled-previews.md)。

### 错误与问答状态

| 业务码段 | 领域 |
| --- | --- |
| `3000xx` | 资料与文件校验 |
| `3001xx` | 版本、配额与回收站 |
| `3002xx` | 索引与向量空间 |
| `3003xx` | 模型配置与服务调用 |
| `3004xx` | 会话、问答与引用 |
| `3005xx` | 反馈与运行统计 |
| `3009xx` | 并发、幂等与状态冲突 |

请求层沿用 HTTP 401、403、429、503 及现有业务错误约定。成功读到轮次时，即使该轮失败或取消，查询仍返回成功，客户端依据持久化状态展示结果。

| 执行状态 | 含义 |
| --- | --- |
| `PENDING` | 等待执行 |
| `RETRIEVING` | 检索中 |
| `GENERATING` | 生成中 |
| `VALIDATING` | 校验中 |
| `COMPLETED` | 处理完毕，另记完整回答、部分回答、依据不足拒答等业务结果 |
| `FAILED` | 技术失败 |
| `CANCELLED` | 已取消 |
| `TIMED_OUT` | 已超时 |

`COMPLETED` 表示服务端已完成业务判定。仅下表前三项计入有效问答并允许本人反馈。

| 业务结果 | 语义 |
| --- | --- |
| `ANSWERED` | 完整回答 |
| `PARTIALLY_ANSWERED` | 部分回答并说明依据缺口 |
| `INSUFFICIENT_EVIDENCE` | 依据不足拒答。检索正常但无合格命中时必须跳过生成 |
| `NO_AVAILABLE_MATERIAL` | 当前授权范围没有可用资料 |
| `INDEX_NOT_READY` | 索引尚未就绪 |
| `INDEX_REBUILD_REQUIRED` | 切换向量空间后须重建课程索引 |
| `EVIDENCE_CHANGED` | 生成期间证据发生变化，未交付正文，仍有权访问时提示重新提问 |
| `MODEL_UNAVAILABLE` | 必要模型未配置或已停用 |

技术调用故障用 `FAILED`，超时和取消保留各自终态。业务结果不能代替拒绝访问，已失去课程访问权时遵守[课程授权](course-security.md#课程访问与资源归属)。恢复、计数与交付按[异步轮次规则](../adr/0018-asynchronous-course-qa-turns.md)处理。

## 幂等与事务

首问、追加提问、上传、替换、版本恢复、模型测试和索引重建强制提交 `Idempotency-Key`。按用户、操作类型、目标范围与键判重，首问不依赖尚未创建的会话 ID。相同参数重新授权后返回原进度或结果，参数不同拒绝执行。通用记录默认保留 24 小时，轮次请求标识的唯一约束随轮次保留。

按[课程事务规范](course-security.md#写操作与并发)锁定所需记录，顺序为 `sys_user → course → course_member → sys_session → M3 业务对象`。资料编辑、调整可见性、版本切换和模型启用均提交预期版本。文件传输、解析、向量化及外部模型调用在事务外执行。发布索引或保存回答时以短事务复核权限、业务版本和执行资格。

## 审计、调用与留存

沿用[M1 审计失败处理](auth-security.md#写入与失败)。上传、替换、恢复、模型启用等变更与审计同事务提交。删除资料、收回可见性、紧急停用模型等收权操作与审计补偿事件同事务提交。越权先退出业务事务再独立审计。下载只记录必要访问元数据。普通问答保存受控历史和运行指标，免去逐轮安全审计。

按每次实际外部调用记录用途、配置版本、追踪标识、开始时间、耗时、成功状态、重试次数及脱敏失败分类。区分向量化、回答生成、引用修正、检索诊断和管理员连通性测试。输入、输出及总 token 数分别保留，缺失值记空。关联任务或轮次标识仅供受控追踪。审计、异常日志和监控禁止写入明文密钥、完整问题、回答、资料正文、向量及供应商原始响应。

| 数据 | 默认期限 |
| --- | --- |
| 正常资料与有效历史版本 | 随课程生命周期 |
| 未删除的私人问答 | 随课程和账号生命周期 |
| 已删除资料及会话正文 | 30 天，分别执行[资料清理](../adr/0013-course-material-recovery-and-purge.md)及[会话清理](../adr/0019-private-qa-history-and-aggregate-reporting.md) |
| 脱敏调用明细、文件访问元数据、已完成索引任务执行明细 | 90 天 |
| 安全审计 | 沿用 M1 的 180 天 |
| 匿名汇总统计 | 365 天 |

部署方可调整留存配置。定时任务分批执行、可安全重跑。跳过未完成的任务和待补偿审计。有效历史引用仍依赖的原文按资料生命周期管理，资料永久清理时同步清除可能泄露其内容的副本。
