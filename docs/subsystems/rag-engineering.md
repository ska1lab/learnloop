# M3 课程资料、模型与问答工程契约

> 状态：**E02–E10 已合入 `main`，E11（#105）证据已归档**（365 天独立匿名统计留存表与 >50 门待重建课程分页接口仍未实现；见 [rag-acceptance.md](rag-acceptance.md#m3-e11-真实对照实验三端回归与最终验收105)）。模型接入模块（M3-E02，`model` / `monitoring` 子包、`/api/web/system/ai-models`、`V023–V024`）、课程资料管理（M3-E03，#97，`material` 子包、`V025–V026`）、独立文档解析组件（M3-E04，#98）、三端页面（M3-E05，#99：管理员模型配置 Web、教师资料 Web、学生资料 H5）、索引执行（M3-E06，#100，`indexing` 非 parser 子包、`/api/web/courses/{courseId}/rag-index`、`V027–V028`）、课程问答后端（M3-E07，#101，`retrieval` / `qa` 子包、Web/Mobile `/api/{web,mobile}/courses/{courseId}/...`、`V029–V030`）、M3-E08 教师 Web/学生 H5 问答闭环（#102，问答页、范围/追问、引用定位、检索诊断、索引进度与结构化预览接线）及 M3-E09 反馈、问答质量汇总与平台运行治理（#103，`V031–V032`，含 365 天独立匿名统计留存仍未实现说明）已实现。业务流程与三端行为见[课程级 RAG 问答与引用追溯](rag-pipeline.md)，已发布迁移以[子系统索引](README.md)为准。

## 模块与数据模型

沿用四个 Maven 模块。业务包位于 `cn.learnloop.system.ai`，控制器留在 `learnloop-admin`，通用类型与异常遵循[编码规范](../code-standards.md)。不新增 Maven 模块、Python 服务或微服务。

| 子包 | 职责 | 计划核心表 |
| --- | --- | --- |
| `model` | 模型配置、凭据、客户端注册与调用 | `ai_model_config`、`ai_model_config_version`、`ai_embedding_space` |
| `material` | 资料、版本、原件、回收站、知识点关联、配额、幂等与访问日志（E03 已实现） | `course_material`、`course_material_version`、`course_material_file`、`course_material_knowledge_point`、`course_material_quota`、`course_material_idempotency`、`course_material_access_log`（另有 E03 前置的 `rag_index_job`） |
| `indexing` | 解析、分块、向量化和任务调度（E06 已实现 worker/engine/管理服务/清理钩子/空间切换适配；E04 parser 已实现） | `rag_chunk_set`、`rag_document_chunk`、`rag_chunk_embedding`、`rag_index_job`、`rag_course_index_state`、`rag_course_rebuild_target` |
| `retrieval` | 授权检索、证据选择 | 关联成员、资料、版本、切片与向量，执行[受控 SQL](../adr/0007-custom-pgvector-table-over-spring-ai-vectorstore.md) |
| `qa` | 会话范围、轮次、回答、证据、引用与反馈 | `rag_conversation`、`rag_conversation_material`、`rag_qa_turn`、`rag_qa_evidence`、`rag_qa_citation`、`rag_qa_feedback` |
| `monitoring` | 调用明细、运行指标和质量汇总 | `ai_invocation_log` |

辅助表可在详细设计中调整。问题和最终回答同属一个轮次，不额外抽象通用聊天消息系统。证据记录覆盖实际交给模型的全部切片，另保留实际使用的历史轮次及必要依赖。引用记录只映射正文引用，保证[未引用证据和间接依赖同样受保护](../adr/0009-atomic-material-version-switch-and-masked-historical-citations.md)。

沿用 `BIGINT IDENTITY` 与 Java `Long`。课程业务表显式保存 `course_id`，同课关联优先使用包含它的复合外键。按资料、切片集合、配置各自的归属限定版本号或切片序号唯一。用外键、`CHECK`、唯一及条件唯一索引约束空间、维度、状态和重复执行。核心关联使用关系字段，`JSONB` 仅保存弹性参数、脱敏诊断等信息。

沿用[扩展初始化脚本](../../sql/00_init_extensions.sql)准备 `vector`。Flyway 依次落地模型管理、资料与版本、索引与向量、问答与引用、反馈与运行统计，各批配套权限种子。从 V023 起规划，开发时按最新主线、在途分支与[合入顺序](../agents/parallel-development.md)分配实际版本。同步更新迁移资源、真实 PostgreSQL 迁移和权限种子测试。

### 文档解析组件（M3-E04 #98 已实现）

- **包与入口**：`cn.learnloop.system.ai.indexing.parser`（`learnloop-system` 纯 Java 包，无 Spring Bean、无数据库/网络/模型依赖、无共享可变解析状态，可并发实例调用）。入口 `MaterialDocumentParser.parse(ParseInput, ParseLimits)`；`ParseInput` 仅含文件名与调用方已授权的 `byte[]`；产物 `ParsedMaterial`（`SourceUnit`/`ContentBlock`/`DocumentChunk`/`PreviewDocument`/`CoverageReport`/`ParseWarning`/`OfficeSignals`）。失败抛 `MaterialParseException` 与 `ParseFailureCode`；由 E06 映射到任务失败/`3002xx` 与后续接口错误，不修改共享错误码常量。
- **格式与安全预检**：按扩展名与魔数/容器结构双重识别；PDF 使用 PDFBox 3.0.7（加密/损坏/纯无文字失败，保留物理页号、空页列表与部分覆盖告警）；PPTX/DOCX 先经内存 `ZipPackageGuard`（Commons Compress）预检条目数、累计解压体积、加密条目、重复/穿越路径、宏/VBA/ActiveX/嵌入对象、外部关系与宏内容类型，并配置 POI `ZipSecureFile` 全局 ZIP 阈值；对清单 `[Content_Types].xml` 与 `.rels` 使用禁用 DOCTYPE 与外部实体的安全 DOM 解析，其余 OOXML XML 部件依赖 POI/XMLBeans 自身的默认安全行为（测试覆盖 `word/document.xml` 的 DOCTYPE/XXE 拒绝）；不落盘、不执行宏、不解析外部实体或请求外链；Markdown 使用 CommonMark 0.22.0 + GFM 表格 + SourceSpan，原始 HTML 仅字面纯文本、链接/图片仅保留标签文字；TXT 使用严格 `CharsetDecoder`（BOM UTF-8/UTF-16LE/BE、无 BOM ASCII 主导 UTF-16、严格 UTF-8、GB18030）。
- **默认限额（`ParseLimits.defaults()`）**：PDF/PPTX 50 MiB、DOCX 30 MiB、TXT/MD 5 MiB；PDF 1000 页、PPTX 500 张、Office 累计解压 256 MiB 且 5000 条目；单文档 200 万提取字符、5000 切片、120 秒解析预算；分块目标 500 字、范围 400–600 字、重叠 80 字、短片段合并 50 字。超限/超时/格式错误/恶意包明确失败，不截断为成功。
- **迁移与路由**：**不占用 Flyway 迁移号**，无新增表、Mapper XML、权限种子、控制器、文件路由或配置项。
- **验证**：`.\backend\mvnw.cmd -f backend/pom.xml -pl learnloop-system -am test '-Dtest=cn.learnloop.system.ai.indexing.parser.*Test' '-Dsurefire.failIfNoSpecifiedTests=false'`（8 个测试类 112 项通过）；解析在保留总预算的同时使用有界工作池与许可准入，满载快速拒绝，超时后无法中断的第三方调用会占用名额直至返回（有界降级，后续可评估进程级隔离）；记录见 [M3 验收实施证据](rag-acceptance.md#实施证据登记)。

E03 实际使用 [V025__create_course_material_tables.sql](../../sql/migrations/V025__create_course_material_tables.sql) 与 [V026__seed_course_material_permissions.sql](../../sql/migrations/V026__seed_course_material_permissions.sql)：建立 7 张资料表与 `rag_index_job`，种子 8 项 `course:material:{list,query,upload,update,replace,delete,restore,download}` 权限（教师全部、学生仅 list/query/download、管理员不授予）。

## 资源与授权

沿用[统一 API 契约](api-contract.md)与[课程 API](course-api.md)，返回 `CommonResult<T>`、`PageResult<T>`，ID 用十进制字符串，时间点传 UTC。下表中 W、M 分别表示 `/api/web/courses/{courseId}`、`/api/mobile/courses/{courseId}`，S 表示 `/api/web/system`。

| 资源路径 | 操作边界 |
| --- | --- |
| W、M 下的 `/materials` | 教师查阅、上传、编辑、替换、删除、恢复及确认隐藏内容（`POST .../versions/{versionId}/confirm-hidden-content`）；另有 `/quota` 与 `GET .../versions/{versionId}/original`。学生仅查阅和下载获授权的资料。E03 已实现后端接口，Web/H5 页面待接入 |
| W 下的 `/rag-index` | 本课教师维护索引（E06 已实现 `GET /`、`GET /materials/{materialId}/versions/{versionId}/preview`、`POST /rebuild`、`POST /jobs/{jobId}/retry`、`POST /jobs/{jobId}/cancel`、`POST /rebuild/targets/{targetId}/exclude`、`POST /materials/{materialId}/versions/{versionId}/restore`；要求 `course:rag:{list,rebuild,retry,cancel,exclude}` 与教师课程成员，恢复版本要求 `course:material:replace`；Web `IndexProgressPanel` 已接入课程资料页并展示结构化预览） |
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
| `3000xx` | 资料与文件校验（E03 已定义 `300001`–`300010`） |
| `3001xx` | 版本、配额与回收站（E03 已定义 `300101`–`300112`） |
| `3002xx` | 索引与向量空间 |
| `3003xx` | 模型配置与服务调用 |
| `3004xx` | 会话、问答与引用 |
| `3005xx` | 反馈与运行统计 |
| `3009xx` | 并发、幂等与状态冲突（E03 已定义 `300901`–`300903`） |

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
| 匿名汇总统计 | 365 天（**尚未实现**独立匿名日汇总表） |

部署方可调整留存配置。定时任务分批执行、可安全重跑。跳过未完成的任务和待补偿审计。有效历史引用仍依赖的原文按资料生命周期管理，资料永久清理时同步清除可能泄露其内容的副本。

## 模型接入实现（M3-E02）

> 对应 Issue #96（父规格 #94），已实现范围仅后端、迁移与文档；Web/Mobile 页面、运行概览查询（E09）、真实供应商调用与向量重建实现不在本批。

### 数据模型与迁移

| 表 | 职责 | 关键约束 |
| --- | --- | --- |
| `ai_model_config` | 模型配置（CHAT/EMBEDDING）、名称/备注、生效指针、乐观版本、软删除 | 部分唯一索引保证每类至多一个生效配置（`active_version_id IS NOT NULL AND NOT deleted`） |
| `ai_model_config_version` | 不可变参数快照 + 版本状态 `DRAFT/ACTIVE/SUPERSEDED/DISCARDED`、凭据密文/nonce/密钥版本/掩码、测试结果、Embedding 空间指针 | `(config_id, version_no)` 唯一；每配置至多一个 `DRAFT`/`ACTIVE`；凭据列同空或同非空；Chat/Embedding 专用列互斥；`ACTIVE` Embedding 必须绑定空间；复合外键保证版本与配置类型一致 |
| `ai_embedding_space` | 不可变向量空间身份：SHA-256 语义键（provider + modelName + 实测模型修订 + dimensions + inputProcessingVersion）、创建来源版本、退役时间 | `space_key` 唯一；同维度不同模型必得不同空间；退役空间可被再次切回时激活 |
| `ai_runtime_control` | 单行（`id=1`）全局紧急停用状态、操作人、时间、版本 | 迁移内初始化启用行；仅允许 `global_disabled` 与对应字段一致的状态 |
| `ai_invocation_log` | 每次实际外部调用：purpose、模型/配置/版本、traceId、任务引用、时间/耗时、成功与脱敏失败分类、重试次数、HTTP 状态、token 用量 | 不保存问题/回答/资料正文/提示词/向量/供应商原始响应；索引覆盖时间、配置、用途、追踪号 |
| `ai_idempotency_record` | 通用幂等记录：`(actor_user_id, operation, scope_key, idem_key)` 唯一、请求指纹、状态、只含白名单结果的响应 JSON、过期时间（24h） | 供模型测试及后续 E06/E07 复用（E03 使用独立的 `course_material_idempotency`） |

- `V023__create_ai_model_tables.sql` 创建上述表、约束、检查与索引，并插入 `ai_runtime_control` 初始行。
- `V024__seed_ai_model_permissions.sql` 仅向 `admin` 角色授予 10 项 `system:ai-model:{list,query,create,update,delete,test,activate,disable,emergency-disable,emergency-restore}`，不授予教师/学生或课程权限。
- 迁移约定：V001–V022 保持不变；模型迁移先于后续资料/索引迁移落地。

### 凭据与出站策略

- `AiCredentialCipher`（`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/service/model/AiCredentialCipher.java`）使用 AES-256-GCM（12 字节随机 nonce、128 位 tag），AAD 为 `modelType:configId:versionNo`。主密钥环来自 `learnloop.ai.security.master-keys`，当前活跃版本来自 `active-key-version`。主密钥缺失、格式非法、重复版本或缺少活跃版本时只关闭凭据能力，不影响应用启动与非 AI 功能；任何日志/异常/响应/审计均不输出现明文凭据。
- 保存/响应只暴露 `credentialPresent` 与掩码（长度 ≥8 保留末 4 位，否则 `****`）。`credentialAction=KEEP` 不要求重新提交明文，由凭据组件在内部按新版本号 AAD 与新 nonce 重加密，旧密文不能跨版本直接搬运，旧版本历史也不可回滚取回旧凭据；`REPLACE` 重新加密；`CLEAR` 仅允许部署方批准的可免密本地目标。
- 修改目标地址时必须 `REPLACE`（或获批本地目标 `CLEAR`），沿用旧凭据改地址返回 `300304`。
- `AiOutboundPolicy` 负责保存、建连和请求前校验：目标须匹配批准的规范化 `origin + 路径前缀`，无 userinfo/query/fragment；默认仅允许 HTTPS；`allow-local-targets=true`（仅非生产）才允许白名单内显式本地/私网目标使用 HTTP 与免密。始终阻断云元数据/链路本地与未获批私网/回环地址。
- `RestrictedHttpClient` 基于 OkHttp（okhttp 4.12.0）：自定义 `Dns` 对每次解析出的全部 IP 复核防 DNS 重绑定，`followRedirects(false)`、`followSslRedirects(false)`、`Proxy.NO_PROXY`、`retryOnConnectionFailure(false)`；3xx 直接映射 `REDIRECT_BLOCKED` 且不向第二目标发请求；并发监听器统计实际尝试次数（`retryCount = 尝试数 - 1`）。
- `ProductionEnvironmentGuard` 在 `prod` 下拒绝 `learnloop.ai.outbound.allow-local-targets=true`，并校验批准目标为 HTTPS 非环回、无 `*`/userinfo/query/fragment（字面 IP 亦须通过公网判定）。

### 动态客户端、热切换与调用执行

- `AiModelClientFactory` 直接基于官方 Spring AI `2.0.4` 构建 `OpenAiChatModel`/`ChatClient`/`OpenAiEmbeddingModel`（`ObservationRegistry.NOOP`、`MetadataMode.NONE`），不启用 Starter 自动装配；OpenAI SDK 为 `openai-java-core 4.101.0`，超时与重试显式传入，重试仅由 SDK 执行且对认证/参数错误不重试。
- `DynamicAiModelRegistry` 按 `(modelType, configId, versionId)` 缓存并复用客户端：
  - 每次取得租约前读取 `ai_runtime_control` 与当前生效版本，保证切换/停用后新请求只走新状态；
  - 普通启用提交后旧实例停止接收新租约并排空（超过 `learnloop.ai.registry.drain-timeout` 强制关闭）；在途旧调用完成，新调用走新版本；
  - 单模型停用撤销该配置缓存与一次性客户端；全局停用撤销全部实例；`revoke` 取消 OkHttp 在途调用并让迟到结果映射为 `CANCELLED`；
  - 连通性测试使用一次性租约，不进入缓存但纳入停用撤销范围。
- `AiCallExecutor` 统一包装调用与异常映射：将连接失败、超时、限流、认证、参数、服务端、异常响应、维度不符、出站拒绝、重定向、取消、凭据不可用、模型不可用等映射为有限 `AiFailureCategory`，绝不透传供应商原始响应或异常 message；`InterruptedIOException` 归类为超时/连接失败而非取消（除非实例已被撤销）。
- `AiInvocationRecorder` 在一次调用结束后以独立短事务尽力写 `ai_invocation_log`，写入失败只记脱敏类名，不改变调用结果；token 用量取 Spring AI 响应元数据，缺失保持 NULL。

### 连通性测试与幂等

- 测试只允许对 `DRAFT` 版本发起，强制请求头 `Idempotency-Key`（1–128 个可见 ASCII 字符），缺省或非法返回业务码 `400`；请求体可缺省或 `{}`，未知字段返回 `400`。
- 测试详情：固定连通性探针（Chat 要求非空响应文本并按配置验证流式；Embedding 要求有限数值且实测维度等于配置 `dimensions`），单次请求超时上限 10 秒、`maxRetries=0`；成功后记录 `observedModel`、`observedDimensions`、耗时、状态码、重试次数、traceId 并置 `PASSED`，失败仅记录脱敏 `failureCategory` 并置 `FAILED`。任何版本编辑（新草稿）都会产生新版本号，旧测试结果不沿用。
- 幂等键按 `(actorUserId, AI_MODEL_CONNECTIVITY_TEST, configId:versionNo, idemKey)` 唯一，`request_hash = SHA-256("AI_MODEL_CONNECTIVITY_TEST\u001FconfigId\u001FversionNo")`：
  - 同键同参已完成且未过期：重放持久化的白名单结果 JSON，不再外呼、不新增调用明细与审计；
  - 同键异参：`300902`（防御性校验：当前连通性测试接口没有可变请求参数，正常客户端无法对同一键产生不同哈希；仅保留用于数据库篡改或未来扩展请求参数）；
  - 处理中（未过期 `IN_PROGRESS`）：`300903`；过期记录可在测试阶段被回收重排；
  - 结果落库与审计、幂等完成同一事务；探针本身在事务外执行。
- 全局停用期间连通性测试直接返回 `300307`，不发起外呼且不创建幂等记录。

### 管理接口（Web 管理端，独立管理员）

前缀 `/api/web/system/ai-models`，全部响应 `Cache-Control: no-store`。每个方法先 `@PreAuthorize("@ss.hasPermission('system:ai-model:...')")`，服务层再调用 `ManagementScopeGuard.requireIndependentAdminScope`（`admin` 角色且用户类型为 `ADMIN`）；兼任管理员的教师即使持有权限也返回 HTTP `403` 并写 `MANAGEMENT_SCOPE_DENIED` 独立审计。独立管理员不具备课程内容访问权。

| 方法与路径 | 权限 | 行为 |
| --- | --- | --- |
| `GET /`（可选 `modelType=CHAT\|EMBEDDING`） | `list` | 返回 `{globalDisabled, globalVersion, disabledAt, disabledBy, items[]}`；配置项含生效/草稿版本摘要与仅掩码凭据 |
| `POST /` | `create` | 新建配置与 v1 `DRAFT`；`credentialAction` 必填且不允许 `KEEP`；未知字段/越界/类型专用字段混用返回 `400` |
| `GET /{id}`、`GET /{id}/versions` | `query` | 详情与版本历史（仅掩码，不含密文/明文/探针响应） |
| `PATCH /{id}` | `update` | 仅允许 `name`/`remark`，必须提交 `expectedConfigVersion`；未知字段 `400`，过期 `300901` |
| `POST /{id}/versions` | `update` | 新建草稿版本：旧 `DRAFT` 置 `DISCARDED`，版本号只增不复用，不动生效版本与在途调用；改地址沿用凭据返回 `300304` |
| `POST /{id}/versions/{versionNo}/test` | `test` | 强制 `Idempotency-Key`；行为见上节 |
| `POST /{id}/versions/{versionNo}/activate` | `activate` | 必须提供 `expectedConfigVersion` 且 `confirmed=true`；仅最新 `DRAFT` 且 `test_status=PASSED`；事务内锁定同模型类型全部配置行，旧 `ACTIVE→SUPERSEDED`、目标 `→ACTIVE`、更新配置生效指针；并发切换仅一方成功且失败方不覆盖生效版本；Embedding 语义空间变化需 `confirmSpaceChange=true` 且存在 `EmbeddingSpaceSwitchSupport` |
| `DELETE /{id}?expectedConfigVersion=` | `delete` | 仅软删除非生效配置并置草稿 `DISCARDED`；生效中返回 `300904` |
| `POST /{id}/disable` | `disable` | 单模型紧急停用（`expectedConfigVersion`）：清空生效指针、版本置 `SUPERSEDED`、同事务写待补偿审计 `AI_MODEL_DISABLED`，提交后撤销注册表实例并取消在途；无生效版本返回 `300904` |
| `POST /emergency-disable` | `emergency-disable` | 全局紧急停用（可空请求体或 `{}`），幂等；同事务写待补偿审计 `AI_MODEL_EMERGENCY_DISABLED`，提交后 `revokeAll()`；实现为先持久化停用再补偿，数据库不可用入队失败时整体回滚并返回 HTTP `503` |
| `POST /emergency-restore` | `emergency-restore` | 全局恢复，必须 `expectedGlobalVersion` 且 `confirmed=true`；版本不符 `300901`，非停用状态 `300904`；正常审计与恢复同事务，审计失败回滚 |

### 向量空间门禁

- 语义空间键 `AiSpaceKey.compute(provider, modelName, observedModel, dimensions, inputProcessingVersion)`；首次启用 Embedding 创建空间并绑定版本。
- 当前存在生效 Embedding 且新版本语义键不同时：无 `EmbeddingSpaceSwitchSupport` 实现返回 `300201`（基线行为，原生效配置/版本/空间保持不变，禁止混搜）；有实现但未显式 `confirmSpaceChange=true` 返回 `300202`。E06 已提供 `IndexingEmbeddingSpaceSwitchSupport` 实现，因此当前运行时未确认切换返回 `300202`，确认后按下方流程切换（`300201` 仅保留为无 SPI 实现的兼容分支）。
- 若提供 SPI 实现并通过确认：在同一启用事务内先创建/激活新空间、调用 `support.prepareSwitch(context)`（含 configId、versionNo、actorUserId、前后空间 ID/键、provider、modelName、observedRevision、dimensions、inputProcessingVersion），随后退役旧空间并切换版本；SPI 抛异常则整个事务回滚，原状态与空间均不变。
- 语义键未变（仅更换密钥/超时/重试等）复用既有空间，无需确认，也不触发 SPI。

### 幂等、冲突与错误码

| 业务码 | 含义 |
| --- | --- |
| `300201` | 尚未具备向量空间重建能力，拒绝语义切换 |
| `300202` | 切换向量空间需要明确确认 |
| `300203` | 向量空间信息不可用 |
| `300301` | 模型配置不存在或已删除 |
| `300302` | 版本不存在 |
| `300303` | 目标不在批准范围或地址被禁止 |
| `300304` | 修改目标地址须重新授权凭据 |
| `300305` | 未获批本地目标禁止免密 |
| `300306` | 凭据保护/解密不可用 |
| `300307` | 模型不可用或全局停用 |
| `300308` | 版本未通过当前连通性测试 |
| `300901` | 配置/运行状态版本冲突 |
| `300902` | 幂等键相同但请求参数不同（防御性校验，当前接口正常客户端不可达） |
| `300903` | 相同幂等请求处理中 |
| `300904` | 当前状态不允许该操作（非草稿/无生效版本/重复停用等） |

权限不足保持 HTTP `403`；数据库/依赖不可用返回 HTTP `503`；业务错误沿用 `CommonResult` HTTP 200 + 业务码；未预期异常统一 HTTP 200 + `500` 且不暴露堆栈/供应商信息。

### 审计与脱敏边界

- 审计事件：`AI_MODEL_CONFIG_CREATED`、`AI_MODEL_CONFIG_UPDATED`、`AI_MODEL_CONFIG_DELETED`、`AI_MODEL_VERSION_TESTED`、`AI_MODEL_ACTIVATED`、`AI_MODEL_DISABLED`、`AI_MODEL_EMERGENCY_DISABLED`、`AI_MODEL_EMERGENCY_RESTORED`；`AuditLogService` 详情白名单仅追加 `modelType`、`configId`、`versionNo`、`changedFields`、`testOutcome`、`failureCategory`、`spaceId`、`previousSpaceId`、`credentialAction`、`globalDisabled`。
- 写入边界：配置新增/修改/删除、测试结果落库、正常启用、全局恢复走 `recordInCurrentTx`（审计失败整事务回滚）；单模型/全局紧急停用走 `enqueueOutboxInCurrentTx` + 提交后补偿（补偿失败不回滚停用，outbox 保留按退避重试，手动 `flushOutboxBatch` 可补写）；越权拒绝走既有独立审计，审计失败不影响 `403` 拒绝。
- AI 审计事件 `target_user_id` 为空且不在兼管教师可查事件范围内，兼管教师经审计查询接口不可见（H09）。所有 AI 事件/调用明细/日志均不记录明文凭据、掩码以外的凭据片段、请求/响应正文、探针或教学正文、供应商原始异常。

### 源码与测试索引

- 迁移：`sql/migrations/V023__create_ai_model_tables.sql`、`sql/migrations/V024__seed_ai_model_permissions.sql`
- 错误码：`backend/learnloop-common/src/main/java/cn/learnloop/common/exception/enums/AiErrorCodeConstants.java`
- 配置：`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/config/{AiProperties,AiConfiguration}.java`
- 领域与 Mapper：`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/domain/**`、`.../ai/mapper/**`、`backend/learnloop-system/src/main/resources/mapper/ai/**`
- 模型运行时：`.../ai/service/model/{AiCredentialCipher,AiOutboundPolicy,RestrictedHttpClient,AiModelClientFactory,DynamicAiModelRegistry,AiCallExecutor,AiConnectivityTester,AiSpaceKey,EmbeddingSpaceSwitchSupport}.java`
- 调用监控：`.../ai/service/monitoring/{AiFailureClassifier,AiInvocationRecorder}.java`
- 管理服务与控制器：`.../ai/service/impl/AiModelAdminServiceImpl.java`、`backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemAiModelController.java`
- 生产守卫：`backend/learnloop-admin/src/main/java/cn/learnloop/web/config/ProductionEnvironmentGuard.java`
- 单元与替身测试：`backend/learnloop-system/src/test/java/cn/learnloop/system/ai/**`（AES-GCM、出口策略、空间键、失败分类、本地受控 HTTP 的连通性/运行/重试/超时/流式/热切换/紧急停用）
- 真实 PG 测试：`backend/learnloop-admin/src/test/java/cn/learnloop/web/AiModelAdminPostgresTest.java`、`AiEmbeddingSwitchPostgresTest.java`（配合 `FlywayMigrationPostgresTest`、`MigrationResourcesTest`、`ProductionIsolationTest`）
- 定向检查命令（需真实 PG 与 `DB_PASSWORD`）：
  `./backend/mvnw.cmd -f backend/pom.xml -pl learnloop-admin -am test -Dtest="AiModelAdminPostgresTest,AiEmbeddingSwitchPostgresTest,FlywayMigrationPostgresTest,ProductionIsolationTest" -Dsurefire.failIfNoSpecifiedTests=false`
  以及 `-pl learnloop-system -am test -Dtest="cn.learnloop.system.ai.**"`；全量检查见[编码规范](../code-standards.md#验收清单acceptance-criteria)。

## E03 实现位置与验证

- 迁移与权限：`sql/migrations/V025__create_course_material_tables.sql`、`sql/migrations/V026__seed_course_material_permissions.sql`（7 张资料表与 `rag_index_job`；8 项 `course:material:*` 权限：教师全部、学生仅 list/query/download、管理员不授予）。
- 领域与服务：`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/material/`（`domain`、`mapper`、`storage`、`validation`、`service`、`maintenance`）；XML 位于 `backend/learnloop-system/src/main/resources/mapper/ai/material/`；错误码位于 `backend/learnloop-common/src/main/java/cn/learnloop/common/exception/enums/MaterialErrorCodeConstants.java`；审计事件追加于 `backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/enums/AuditEventType.java`。
- 接口：`backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseMaterialController.java` 与 `.../mobile/MobileCourseMaterialController.java`；私有原件存储、配额、留存与 multipart 限额配置在 `backend/learnloop-admin/src/main/resources/application.yaml` 的 `learnloop.material.*` 与 `spring.servlet.multipart.*`（单文件 50 MiB/请求 55 MiB，业务层按格式保留更严格上限）。
- 维护与钩子：`MaterialMaintenanceService`/`MaterialMaintenanceScheduler` 处理到期回收站清理、幂等与访问日志留存、孤立原件与暂存区清理；`MaterialArchiveHook`、`MaterialVersionGuard`、`MaterialKnowledgePointReferenceChecker`、`MaterialCourseDeletableChecker` 供归档、索引、知识点与课程删除调用。
- 已验证（2026-12-28，含 #98/#96 合入后）：单元/控制器 `PptxHiddenContentInspectorTest`、`MaterialFileValidatorTest`、`MaterialRulesTest`、`MaterialFileStorageTest`、`WebCourseMaterialControllerTest`、`MobileCourseMaterialControllerTest`、`MigrationResourcesTest`、`MaterialMultipartLimitContainerTest`（2 项，容器层单文件/请求超限均映射 `300004` 且不暴露旧 2 MB 文案）通过；真实 PostgreSQL `CourseMaterialPostgresTest` 6 项与 `FlywayMigrationPostgresTest` 的 E03 迁移/权限/约束用例通过、零跳过；全量测试统计见 [M3 验收实施证据](rag-acceptance.md#实施证据登记)。Web/H5 页面、`rag_index_job` 消费、索引、检索与问答未实现。

## 前端页面与接口封装（M3-E05）

> 对应 Issue #99（父规格 #94），仅新增/修改 `web/`、`mobile/` 与文档；复用 E02/E03 已实现契约，不改后端接口、权限种子或迁移；不调用真实模型或付费供应商，不包含索引执行、候选激活、结构化预览、问答与运行概览（E06/E08/E09）。

### Web 管理员模型配置

- 路由与导航：`web/src/config/pages.ts`、`navigation.ts`、`router/index.ts` 新增 `systemAiModels`（路径 `system/ai-models`，标题「模型配置」，`allowedUserTypes: ['admin']`、`requiredPermission: 'system:ai-model:list'`，归入「系统管理」）。`usePermission().isIndependentAdmin` 仅辅助显隐，路由守卫与后端为准；兼任管理员角色的教师不显示入口，直接访问被守卫送至 `/403`。
- 类型与接口：`web/src/types/aiModel.ts`、`web/src/api/aiModels.ts` 封装列表/详情/新增/元信息 PATCH/新建版本/连通性测试（强制 `Idempotency-Key`，参数键由 `crypto.randomUUID()` 生成）/启用/删除/停用/全局紧急停用与恢复；所有写操作提交对应 `expectedConfigVersion` 或 `expectedGlobalVersion`，启用/恢复提交 `confirmed: true`，向量空间切换按 `300202` 二次确认后提交 `confirmSpaceChange: true`。
- 页面与组件：`web/src/utils/aiModelForm.ts` 负责按 `CHAT`/`EMBEDDING` 只构建对应类型白名单字段（不含未变更字段；`baseUrl` 变更时拒绝 `KEEP`；`populateFormFromVersion` 始终清空 `apiKey` 且不落盘），`web/src/components/ai/AiModelFormFields.vue` 与 `web/src/views/SystemAiModelsView.vue` 只展示后端 `credentialMask`，`apiKey` 输入为 `type="password"` 且提交/关闭后立即清空，不写入状态持久化、日志或快照。`300901`/`300904`/`300308` 等冲突提示后刷新；403 清空数据并显示无权态；版本历史只读，不提供重建/回调假入口。

### Web 教师课程资料

- 路由与导航：分组「知识库与 RAG」更名为「课程资源与答疑」；全局 `materials` 指向 `web/src/views/GlobalMaterialsView.vue`（选课后进入课程工作区 `courseMaterials`）；课程工作区新增路由 `materials`（「教学资料」，`course:material:list`），`web/src/views/courses/CourseWorkspaceLayout.vue` 增加「教学资料」页签；「检索测试/引用审计」继续占位，不提前开放假入口。
- 接口与工具：`web/src/types/material.ts`、`web/src/api/materials.ts` 封装列表（`view=all|processing|failed|trash`、关键词/分类/可见性/索引状态/知识点/分页）、配额、详情、multipart 上传（`Idempotency-Key`、120 秒超时、重复 `knowledgePointIds`）、编辑（PATCH 仅变更字段 + `expectedVersion`）、替换（multipart + `expectedVersion` + 幂等键）、隐藏内容确认、删除/恢复、原件完整/分段下载；`web/src/utils/request.ts` 新增 `fetchProtectedBinary`（`responseType: 'arraybuffer'`、放行受控 `200/206` 非 JSON 二进制、`416/4xx` JSON 体解析为 `ApiError`、401 刷新重试保留 Range、配置及 `Idempotency-Key`/`idempotency-key` 请求头、绝不把令牌放入 URL）；`web/src/utils/materialFiles.ts` 负责扩展名/大小客户端校验、`Content-Disposition` 文件名解析、Blob 下载与对象 URL 释放；`decodeMaterialText` 识别 UTF-8/UTF-16 BOM、无 BOM UTF-16 特征并在严格 UTF-8 失败时回退 GB18030。
- 页面与组件：`web/src/views/courses/CourseMaterialsView.vue` 展示配额、四视图、筛选、分页与权限化操作，不显示索引重试/候选激活按钮，并负责资料行下载的课程切换/卸载中止与 403 清理；`web/src/components/materials/MaterialUploadSheet.vue` 最多 10 份、并发 2、逐文件状态与重试（同文件同参数复用同一幂等键，取消或结果不明先刷新列表再决定重试），通过批次取消令牌在取消/403/关闭/卸载时中止在途请求并停止后续队列，重启后忽略旧队列晚到结果；`MaterialDetailSheet.vue` 展示基本信息、知识点、版本历史，隐藏内容仅当前版本 `HIDDEN_DETECTED` 且未确认时可确认，`INDETERMINATE` 禁用并说明，`300901` 刷新后保留提示，预览 403 时清空受限详情并关闭；`MaterialEditSheet.vue`、`MaterialReplaceSheet.vue` 覆盖冲突 `300901`、重复替换 `300104`、隐藏内容 `300008`/`300009` 等提示与归档只读态，其中替换冲突后进入刷新等待并禁用文件选择/提交，由父组件刷新列表并在成功后同步新 `expectedVersion` 再允许操作，刷新失败则关闭面板并提示手动刷新；`CourseMaterialsView.vue` 以 `replaceRefreshSeq` 及目标 `(courseId, materialId, version)` 隔离在途刷新，打开/关闭/切换目标、403、课程初始化、替换成功与卸载都会使其失效，旧刷新响应或失败（非 403）不修改新面板的 `replaceRefreshing`/`replaceOpen`/`replaceTarget`/`listActionError`/`listError`（403 仍统一走失权清理）；`loadMaterials` 自动纠页时递归重载并等待最终结果，父组件仅在完整重载完成后同步目标版本；`MaterialPreviewPanel.vue` 使用 `web/src/utils/pdfPreview.ts`（`pdfjs-dist@6.5.438`，本地 worker 与 `/vendor/pdfjs/{cmaps,standard_fonts,wasm,iccs}` 资源，不引用外部 CDN）通过鉴权 Range `1..end` 分页请求并按页渲染，403 发出 `forbidden` 并清空已加载内容；TXT/MD 用编码回退解码后以转义纯文本显示，不使用 `v-html`、不加载外部资源；PPTX/DOCX 仅说明暂不支持在线预览并提供下载。
- 构建资源：`web/vite.config.ts` 增加 `learnloop-pdfjs-local-assets` 插件，开发期由中间件从 `pdfjs-dist` 读取，构建期复制到 `dist/vendor/pdfjs/`（无额外依赖）。

### Mobile 学生资料 H5

- 请求与接口：`mobile/src/http/types.ts`、`http.ts` 追加 `binaryResponse`/`httpBinary` 支持（`200/206` 且非 JSON 返回字节、状态码与响应头；`4xx` 继续走既有 JSON 错误与刷新/失权链；不改变既有 JSON 请求行为），并支持 `cancelSignal: AbortSignal` 取消链路（提交前已中止立即返回 canceled、监听外部中止后 abort 请求任务并移除监听、忽略晚到回调，401 刷新重试保留取消信号）；`mobile/src/api/materials.ts` 只调用 `/api/mobile/courses/{courseId}/materials/{list,detail,original}`，原件读取/下载显式设置 `timeout: 120000`（普通接口保持 15 秒默认），支持 Range 与取消信号。
- 缓存与失权：`mobile/src/store/mobileMaterials.ts` 按课程与资料键缓存列表/详情，请求序列编号防迟到覆盖，支持 `knowledgePointId` 筛选并在 `loadList`/`loadMore` 中传入；403 类型与 `300105/300108/300109/300110` 分类处理；`clear` 接口在 `pages/course/detail.vue` 的 `handleForbidden`/`clearCourseView` 中同步清理资料缓存，并监听认证登出/账号切换/登录 epoch 变化重置列表、筛选与详情缓存。
- 页面：`mobile/src/components/MobileMaterialTab.vue` 提供搜索、分类筛选、知识点选择器、分页加载、空态/错误重试，条目展示资料名/分类/格式/大小/版本/更新时间；切换课程时先自增 `knowledgeToken` 并重置 `knowledgeLoading` 再重新加载知识点树与列表，避免旧课程在途请求拦截新课程下拉，旧响应按 token/课程校验丢弃；`pages/course/detail.vue` 在「知识点」与「进度」之间新增「资料」页签并接入组件；`pages/course/material-detail.vue` 展示元数据与关联知识点、预览与下载。预览使用 `mobile/src/utils/pdfPreview.ts`（同样本地 PDF.js 资源与鉴权 Range 分页，`mobile/vite.config.ts` 仅 H5 平台启用同一本地资源插件，`mobile/src/utils/pdfjsAssets.ts` 将 `.js/.mjs` 模块返回 `text/javascript; charset=utf-8`、`.wasm` 返回 `application/wasm`，避免浏览器模块加载失败），支持外部取消信号串联初始 Range 请求、分片与销毁；Range 错误在抛出时消费并清空 `lastRangeError`，失败后可重试，渲染失败时页面销毁旧控制器并按目标页重建、旧渲染任务不覆盖新的 `activeRenderTask`；TXT/MD 使用与 Web 相同的编码回退解码（UTF-8/UTF-16 BOM、无 BOM UTF-16、GB18030）后纯文本安全显示，PPTX/DOCX 仅说明与下载；下载在 H5 侧取回 Blob 后触发保存，并在点击后延迟 1000ms 释放对象 URL；每次预览/下载重新鉴权，403 清缓存并上报失权，`300105/300108/300109` 清详情缓存并提示失效，离开页面或切换课程/参数时中止在途下载与 PDF 打开，不持久化 `no-store` 受保护数据。

### 验证与边界

- 依赖：`web/package.json`、`mobile/package.json` 与对应 `pnpm-lock.yaml` 锁定 `pdfjs-dist@6.5.438`，无其他新增运行时依赖。
- 自动化测试位置：Web `web/src/{api,utils,config,router,components/materials,views}/**/__tests__/*.spec.ts`（含 `requestBinary.spec.ts`、`pdfPreview.spec.ts`、`SystemAiModelsView.spec.ts`、`CourseMaterialsReplaceIntegration.spec.ts`、`CourseMaterialsView.spec.ts` 等）；Mobile `mobile/src/{http,api,store,router,components,pages/course,utils}/**/__tests__/*.spec.ts`（含 `utils/__tests__/pdfjsAssets.spec.ts` 等）。
- 结论（2026-12-28，命令退出码均为 0）：Web 经复审修复后复跑 `pnpm lint`/`pnpm format:check`/`pnpm type-check` 通过，`pnpm test:unit` 50 个文件 370 项通过，`pnpm build` 成功；Mobile `pnpm build:h5` → `pnpm type-check`/`pnpm lint`/`pnpm test:run`（25 个文件 194 项通过）→ 复跑 `pnpm build:h5` 成功；两端构建产物均含 `vendor/pdfjs/{cmaps,iccs,standard_fonts,wasm}`（约 3.6 MB）。后端无改动未运行（未运行：无后端改动）。2026-12-28 主控在真实 PostgreSQL + 本地后端 + Web/H5 服务 + 本机 Chrome 上复跑上述完整检查并完成管理员模型配置、教师资料 Web 与学生 H5 的真实登录/授权/PDF Range/删除恢复/收权恢复联调（使用本地受控 AI HTTP 替身，未调用真实或付费模型；临时脚本与证据不提交），**验收条件 1 已满足**；真实供应商、真实模型、到期清理浏览器操作与后续索引/问答场景未运行，详见 [M3 验收实施证据](rag-acceptance.md#实施证据登记)。

## E06 实现位置与契约（索引执行、向量存储、版本切换与重建）

- **迁移与权限**：`sql/migrations/V027__create_rag_index_tables.sql` 扩展 `rag_index_job`（`vector_space_id`、`lease_token`、`stage`、`total_chunks`、`completed_chunks`、`chunk_set_id`、`started_at`、`finished_at`；`max_retries` 默认 2 并收敛既有值）并新建 `rag_chunk_set`、`rag_document_chunk`、`rag_chunk_embedding`（维度 CHECK `128–4096` 且 `vector_dims = dimensions`）、`rag_course_index_state`、`rag_course_rebuild_target`。`V028__seed_rag_index_permissions.sql` 种子 **5 项** `course:rag:{list,rebuild,retry,cancel,exclude}`，仅授予 `teacher` 角色；学生/管理员不授予。所有时间列为 UTC 语义 `TIMESTAMP`。
- **索引引擎**：`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/indexing/` 下的 `config`、`domain`、`mapper`、`service`、`support`（保留 E04 `parser/**` 只读）。`IndexJobWorker` 使用独立有界线程池与固定延迟轮询；`IndexJobClaimService` 以 `pg_advisory_xact_lock` + 条件更新实现全局并发 2、同课程并发 1、租约 120s/续租 30s/预算 30m 与过期租约回收（`LEASE_EXPIRED`，旧令牌后续写入被拒）；`IndexJobRunner` 在事务外解析与调用模型，阶段 `SAFETY_CHECK → PARSING → EMBEDDING → PUBLISH`，短事务写切片/向量并更新进度；`IndexJobRunner.run` 成功发布时返回 `SUCCEEDED`（将 `IndexPublishService.PublishStatus.PUBLISHED` 映射为 `SUCCEEDED`）。`IndexPublishService` 发布前复核 `MaterialVersionGuard`、当前向量空间、完整性（切片数 = 向量数 = 总切片）与全课可见隐藏内容确认，成功时提交 `course → material → version → job` 短事务原子切换候选版本（旧 `CURRENT → HISTORY`、候选 `→ CURRENT`、旧 chunk set 停用、新 chunk set 激活、`index_status=READY`），失败/阻塞不改变旧可用版本。
- **重试、阻塞与取消**：`IndexRetryPolicy` 对限流/超时/服务端错误按 30s、120s 固定退避且任务级最多 2 次；模型不可用、全局停用/缺模型、隐藏未确认/不可检测为 `BLOCKED` 不消耗重试，条件满足后由 `blockedRecheck`（默认 5s）重新认领；发布时向量空间与当前激活空间不一致则取消任务并记录 `VECTOR_SPACE_SWITCHED`（不置 `BLOCKED`）；鉴权失败、解析失败、配置/维度异常与 `LIMIT_EXCEEDED`/预算超时为终态 `FAILED` 并只记录脱敏中文原因。教师取消仅允许候选版本的在途任务（`TEACHER_CANCELLED`），同时将候选版本置为 `INVALIDATED`；归档课程拒绝候选任务但允许维护性重建/重试/排除。
- **向量空间切换与清理**：`IndexingEmbeddingSpaceSwitchSupport` 实现 E02 `EmbeddingSpaceSwitchSupport`，在模型启用事务内暂停受影响课程（`REBUILD_REQUIRED`）、按新空间创建 `PENDING` 目标并重置当前版本索引状态、取消绑定旧空间的活动任务（`VECTOR_SPACE_SWITCHED`）；不自动入队重建，由教师显式触发。`IndexPurgeHook` 在资料永久清理同一事务内取消活动任务、清除任务 `chunk_set_id` 引用、删除目标与 chunk set（级联切片/向量）并在无未解决目标时恢复课程。`IndexingEmbeddingSpaceSwitchSupport` 不与旧空间向量混用：所有向量按 `(chunk_id, space_id)` 唯一，`IndexJobRunner` 发布前校验 `job.vector_space_id` 等于当前激活空间。
- **错误码**：`backend/learnloop-common/src/main/java/cn/learnloop/common/exception/enums/IndexErrorCodeConstants.java` 定义 `300204`–`300210`（任务/重建目标/预览/配置冲突）并复用 `300901`–`300903` 幂等与状态冲突；预览不可用返回 `300209`，重建缺 `Idempotency-Key` 返回 `400`。
- **教师接口**：`backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebCourseRagIndexController.java`，前缀 `/api/web/courses/{courseId}/rag-index`，全部显式 `@PreAuthorize` + `CourseAccessService` 课程成员校验 + `no-store`：
  - `GET ""`（`course:rag:list`）：课程状态、目标统计/列表、每资料版本最新任务的阶段、进度、重试、脱敏失败码/原因、隐藏确认状态与时间。
  - `GET /materials/{materialId}/versions/{versionId}/preview`（`course:rag:list`）：优先 active chunk set，否则最新 chunk set 的脱敏结构化预览 JSON；无可用预览 `300209`。
  - `POST /rebuild`（`course:rag:rebuild`，必填 `Idempotency-Key`，body `{"scope":"COURSE"|"MATERIAL","materialId"?}`）：暂停课程按未解决目标入队 `REBUILD`；就绪课程按当前版本维护性重建；幂等记录 `ai_idempotency_record` operation `RAG_INDEX_REBUILD` scope `courseId`，24h 保留，同键同参重放结果、异参 `300902`、处理中 `300903`。
  - `POST /jobs/{jobId}/retry`（`course:rag:retry`）：仅最新终态 `FAILED` 或取消原因为 `VECTOR_SPACE_SWITCHED` 的 `CANCELLED` 任务，新建同类型任务并保留版本号；恢复或维护重建均不把已 `READY` 的当前版本降级。
  - `POST /jobs/{jobId}/cancel`（`course:rag:cancel`）：仅候选版本活动任务；取消后候选版本置为 `INVALIDATED`，须替换/恢复或删除。
  - `POST /rebuild/targets/{targetId}/exclude`（`course:rag:exclude`）：仅当前暂停空间下 `FAILED` 目标可排除，全部目标 `READY` 或 `EXCLUDED` 后课程恢复 `READY`。
  - `POST /materials/{materialId}/versions/{versionId}/restore`（`course:material:replace`，必填 `Idempotency-Key`）：仅 `HISTORY` 且原件未清理版本可恢复为新 `CANDIDATE`（新版本号、复用物理原件与原文件名，不重复占配额；PPTX 重新检测隐藏内容且不继承旧确认），入队 `REPLACE_INDEX`；幂等操作 `RAG_INDEX_RESTORE_VERSION` scope `materialId`。
  - 审计事件追加 `RAG_INDEX_REBUILD_REQUESTED`、`RAG_INDEX_JOB_RETRIED`、`RAG_INDEX_JOB_CANCELLED`、`RAG_INDEX_REBUILD_TARGET_EXCLUDED`（允许详情键追加 `jobId`、`materialId`、`versionId`、`jobKind`、`targetState`）。
- **配置**：`application.yaml` 的 `learnloop.indexing.*`：`enabled`（默认 `true`，可设 `LEARNLOOP_INDEXING_ENABLED=false` 停用调度，API 与数据保留）、`poll-interval`、`lease`、`renew`、`budget`、`global-concurrency`、`per-course-concurrency`、`retry-delays[0..1]`、`max-task-retries`、`batch-size`、`worker-pool`；`blocked-recheck` 默认 5s 仅在 `IndexingProperties` 默认值中提供，未写入 yaml；`IndexingProperties` 启动校验 `renew < lease`。测试可通过 `learnloop.indexing.enabled=false` 后由 `IndexJobClaimService`/`IndexJobRunner` 手动驱动。
- **Web 组件（独立、未接页面）**：`web/src/api/ragIndex.ts`、`web/src/types/ragIndex.ts`、`web/src/components/rag/IndexProgressPanel.vue` 与 `web/src/components/rag/__tests__/IndexProgressPanel.spec.ts`。`IndexProgressPanel` 接收 `courseId`，展示加载/错误/暂停横幅与目标计数/目标列表/版本进度、脱敏失败原因、隐藏确认状态；仅当存在活动任务时每 3s 递归轮询，切课、终态、错误与卸载均停止或作废旧响应；整课重建、单资料重建、重试、取消、排除操作经 `window.confirm` 确认，重建提交每次生成新的 `Idempotency-Key`；模板纯 mustache 插值、不使用 `v-html`。
- **验证状态（2026-12-28，rebase 到 `6eb7b9a` 并完成 `/learnloop-review 100` 核对，真实 PostgreSQL 17 + pgvector + Redis）**：执行 `DB_URL=jdbc:postgresql://127.0.0.1:5434/learnloop DB_USERNAME=learnloop DB_PASSWORD=<runtime> REDIS_DATABASE=2 ./backend/mvnw.cmd -f backend/pom.xml -B test package` 通过，`learnloop-common` 4 项、`learnloop-framework` 11 项、`learnloop-system` **421** 项、`learnloop-admin` **237** 项（总计 **673** 项、43 个 `*PostgresTest` 类 148 项），0 失败/错误、**0 跳过**；`RagIndexPostgresTest` **17/17**、`FlywayMigrationPostgresTest` 7/7、`AiEmbeddingSwitchPostgresTest` 1/1、`CourseMaterialPostgresTest` 6/6、`AiModelAdminPostgresTest` 6/6、`WebCourseRagIndexControllerTest` 7/7 通过。E05+E06 `300202` 切换契约已逐字段核对一致，并将 Web Embedding 表单校验对齐为 `dimensions: 128–4096`、`maxInputLength: 200–1000000`；`IndexProgressPanel.vue` 已修复 `403`/错误轮询停止与 `runAction` 竞态。Web `pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（51 文件 383 项，含 `IndexProgressPanel.spec.ts` 7 项）、`pnpm build` 均通过；Mobile 未改动。真实模型供应商/付费调用、H24 真实浏览器渲染、H27 检索侧隔离、I02 页面接入及审查记录的 4 项非阻塞后端改进项详见 [M3 验收实施证据](rag-acceptance.md#m3-e06-索引执行向量存储版本切换与重建阶段证据)。

## E07 实现位置与契约（授权检索、异步问答、拒答与引用保护）

> 对应 Issue #101（父规格 #94），仅后端、迁移、测试与契约文档；Web/Mobile 页面接线属 E08，反馈/汇总/运行治理属 E09，真实模型实验与浏览器验收属 E11。契约已冻结供 E08/E09 复用。

### 迁移、权限与数据模型

- `sql/migrations/V029__create_rag_qa_tables.sql` 新建 6 表：`rag_conversation`（会话固定范围 `ALL_COURSE` / `MATERIALS` / `KNOWLEDGE_POINT`、`turn_count`、软删除与 `purged_at`）、`rag_conversation_material`（指定 1–5 份资料）、`rag_qa_turn`（请求键 `(user_id, request_key)` 唯一、执行状态、八种业务结果、脱敏失败码/原因、`auth_session_id` 无外键、空间/阈值/耗时/模型/用量、总预算 `deadline_at` 与多实例恢复用 `worker_instance`/`lease_expires_at`）、`rag_qa_evidence`（实际送入模型的全部切片快照，非仅引用项；同课/同轮复合外键）、`rag_qa_citation`（正文编号去重映射，引用必须属于同一轮证据）与 `rag_qa_turn_history`（实际使用前文依赖）。
- `sql/migrations/V030__seed_rag_qa_permissions.sql` 仅授予 `course:qa:{ask,list,query,update,delete,cancel}` 给 teacher 与 student，`course:rag:test` 仅 teacher；admin 不授予。无通配授权。
- 业务码 `QaErrorCodeConstants`（`300401`–`300409`，幂等冲突复用 `300902`）：会话/轮次/引用不存在、50 轮上限、会话在途占用、范围无效/失效、引用受限、状态冲突；指定资料/知识点不可访问（含跨课、受限、不存在）统一返回不泄露存在性的 `300406` 并在跨课时保留独立越权审计；配额与队列超限返回 HTTP `429`，依赖不可用 fail-closed 返回 `503`。

### 接口

前缀 W/M = `/api/{web,mobile}/courses/{courseId}`；全部响应 `Cache-Control: no-store`、`Pragma: no-cache`；控制器逐方法显式 `@PreAuthorize`，服务层再按数据库复核账号、有效课程成员与角色、训练会话有效、具体权限码与课程/资源归属。

| 方法与路径 | 权限 | 行为 |
| --- | --- | --- |
| `GET W/M /conversations?keyword=&pageNo=&pageSize=20` | `course:qa:list` | 本人未删除会话分页，仅按标题模糊搜索（关键词 ≤100 字；`pageSize` 1–100） |
| `POST W/M /conversations` | `course:qa:ask` | 强制 `Idempotency-Key`；`{question, scope?}`（`scope` 缺省为 `ALL_COURSE`；`MATERIALS` 提供 1–5 个正资料 ID 且不重复；`KNOWLEDGE_POINT` 提供单个启用且未删除的本课知识点）原子建会话与首轮，返回 `{conversation, turn}` |
| `GET W/M /conversations/{conversationId}` | `course:qa:query` | 本人会话详情与全部轮次（按当前权限逐轮遮罩/永久保护） |
| `PATCH W/M /conversations/{conversationId}` | `course:qa:update` | `{title}` 1–50 字符重命名 |
| `DELETE W/M /conversations/{conversationId}` | `course:qa:delete` | 立即对本人隐藏、取消在途轮次；30 天后永久清理 |
| `POST W/M /conversations/{conversationId}/turns` | `course:qa:ask` | 强制 `Idempotency-Key`；`{question}`（strip 后 1–2000 字符）；沿用会话固定范围；每会话同时 1 轮、每用户同时 2 轮/每分钟 10 轮/北京时间自然日 100 轮、全局队列容量上限 |
| `GET W/M /conversations/{conversationId}/turns/{turnId}` | `course:qa:query` | 轮次状态与结果（成功读到轮次即 HTTP 200，客户端按持久化状态展示；失败/取消/超时无正文；脱敏 `failureCode` 仅教师端返回，学生端仅返回安全执行状态与业务结果） |
| `POST W/M /conversations/{conversationId}/turns/{turnId}/cancel` | `course:qa:cancel` | 活动态协作取消并返回轮次；重复取消同态返回，终态冲突 `300409` |
| `GET W/M /conversations/{conversationId}/turns/{turnId}/citations/{citationId}?expand=PREV\|NEXT` | `course:qa:query` | 仅凭本人轮次引用关系定位原文；只接受 `citationId`（绝不接受任意 `chunkId`）；受限返回 `300408`；同原文单元前后各至多展开一片；返回版本是否当前及旧版标识 |
| `POST W /retrieval-tests` | `course:rag:test` | 纯检索诊断（跳过 Chat），每人每分钟 20 次（Redis 固定窗口，多实例一致，Redis 不可用 fail-closed `503`，非法参数不计数）；返回检索文本、范围、阈值、最高分、耗时、候选排名/分数/位置/原文/是否过阈值/是否最终入选/原因及状态；不返回密钥、内部地址、提示词或他人问答 |

幂等：首问与追加均以 `(user_id, Idempotency-Key)` 唯一；请求哈希绑定课程、会话、范围与规范化问题；相同键同参在重新鉴权后返回原轮次/会话且不重复计数或调用模型，异参 `300902`。`Idempotency-Key` 缺失/非法 `400`；参数错误不建轮次不计数。

### 执行、状态与安全

- **逐问判据**：生成提示要求逐问核实每项事实并就近引用。仅部分有依据时返回 PARTIALLY_ANSWERED，逐项说明无法回答的主题，不追加资料外答案。归纳和示例也须由所引片段支持。无依据时沿用固定拒答。提示词提供生成约束，引用结构校验无法证明语义忠实度。见 [#157 专项复测](evidence/issue-157-plan-a.json)。
- **状态机**：`PENDING → RETRIEVING → GENERATING → VALIDATING → COMPLETED`；`FAILED / CANCELLED / TIMED_OUT` 为终态；`COMPLETED` 必带八种业务结果之一：`ANSWERED`、`PARTIALLY_ANSWERED`、`INSUFFICIENT_EVIDENCE`、`NO_AVAILABLE_MATERIAL`、`INDEX_NOT_READY`、`INDEX_REBUILD_REQUIRED`、`EVIDENCE_CHANGED`、`MODEL_UNAVAILABLE`。仅前三者保存/允许正文（依据不足固定拒答文案“当前课程资料依据不足”，无合格命中跳过 Chat）。`FAILED / CANCELLED / TIMED_OUT` 不保存正文；Worker 捕获技术异常/依赖 503 时尽力落 `FAILED`（脱敏失败码），避免轮次滞留在执行态。
- **检索**：`RetrievalService` 先校验主体/成员/可见性/范围，再检查课程索引状态与活动 Embedding 空间（未配置/停用/退休不匹配→`MODEL_UNAVAILABLE`，`REBUILD_REQUIRED`→`INDEX_REBUILD_REQUIRED`），无可用资料→`NO_AVAILABLE_MATERIAL`，无活动切片→`INDEX_NOT_READY`；SQL 强制 `course_id`、活动成员与账号、教师/学生可见性、`CURRENT` 版本与 `READY`、活动 `rag_chunk_set`、活动空间与维度及范围过滤；按 `1 - (embedding <=> query)` 取前 12 候选。证据选择默认阈值 `0.50`、总 5 条、每资料 3 条（指定单资料 5 条）、4000 token 预算，去重后按相关性降序；证据/历史预算按实际 Chat 模型 `context_window` 与输出预留动态收紧；不静默吞掉数据库/向量/模型故障。
- **生成与引用校验**：`QaPromptBuilder` 分离固定系统指令、可信历史消息与用户/证据数据，资料内指令无效且无工具/联网；历史回答注入前剥离旧 `[n]` 标记，要求模型输出 `{"result":"...","answer":"... [n]"}`。`CitationValidator` 仅信任正文 `[n]` 并校验 1..N、去重，忽略模型自报位置/链接；首次发送与 `CITATION_REPAIR` 前均复核证据仍获授权且范围有效，缺引用、越界、无法解析时最多用原有且仍获授权的证据修正一次，收权后不再发送受限证据，仍不合格 `FAILED/CITATION_VALIDATION_FAILED` 不交付正文。
- **历史前文与依赖**：最多使用本会话最近 3 轮仍获授权且未受保护的完整/部分回答及问题，1500 token 预算（按模型窗口收紧）；知识点范围还要求前文依赖资料仍关联该启用知识点；实际使用轮次写入 `rag_qa_turn_history`；仅对简短/指代追问由最近授权问题补充检索文本（保留完整当前问题、按 code point 截断，不额外调用改写模型），每轮仍重新检索。
- **交付前复核**：短事务按 `sys_user → course → course_member → sys_session → conversation → materials(排序) → turn` 锁序复核账号、成员、登录会话未撤销、当前权限、课程未删除、证据仍为当前版本/活动切片/活动空间且 Chat 模型仍有生效版本、范围仍有效（指定资料仍可访问或知识点仍启用且关联未解除）及递归历史依赖当前可访问；`INSUFFICIENT_EVIDENCE` 等业务终态同样复核范围与（已有证据时）证据快照；任何证据/版本/空间/会话/成员变化分别落 `EVIDENCE_CHANGED` / `INDEX_REBUILD_REQUIRED` / `MODEL_UNAVAILABLE` 或 `FAILED(ACCESS_REVOKED/AUTH_SESSION_REVOKED/PERMISSION_REVOKED)`，不交付正文。全局紧急停用/单模型停用/取消经 `AiCallControl` 取消单次在途 HTTP 调用并丢弃迟到结果；每次模型调用超时取配置超时与轮次剩余总预算较小者；在途权限失败在事务外记独立 `COURSE_ACCESS_DENIED` 审计。
- **历史保护**：读取轮次时按当前权限重新评估直接证据（含未被引用项）与递归前文依赖；任一证据资料删除/变为仅教师可见/版本清理则整轮隐藏正文、引用仅保留序号与版本号（`masked=true`，不返回资料名/位置/原文/下载，引用接口返回 `300408`）；资料恢复且重新开放后自动恢复展示；永久清理后 `protectionReason=PURGED`、文案“部分依据已永久删除”，清除 `rag_qa_evidence` 原文/位置/名称与受影响轮次正文并保持永久保护，重传同文件也不解锁。
- **清理与引用保护钩子**：`QaMaterialPurgeHook` 在资料永久清理同事务清洗证据并递归清除依赖轮次正文；`QaMaintenanceService.runOnce()` 对删除满 30 天会话删除轮次/证据/引用/历史依赖并保留最小已清理标记；`QaKnowledgePointReferenceChecker` 在未永久清理会话引用该知识点时以 `200303`/“存在关联学习记录”阻止删除；`QaCourseDeletableChecker` 阻止含非负责人问答记录的筹备课程删除，`QaCourseDeletedHook` 在允许删除负责人本人试问的筹备课程时同事务清理全部问答；`QaTurnClaimService.recoverAfterRestart()` 仅将租约已过期/缺失的 `GENERATING/VALIDATING` 轮次标记 `FAILED/PROCESS_RESTARTED`（不自动重发）、`RETRIEVING` 且尚未生成者回到 `PENDING`，不触碰其他存活实例租约（租约 30 秒并由 Worker 轮询续租）。
- **注册表/队列**：持久化轮次队列 + 独立有界工作线程，全局同时 8（可配置，仅统计 `RETRIEVING/GENERATING/VALIDATING` 运行态，`PENDING` 仅占队列容量）；跨用户全局容量检查通过事务级 advisory lock 串行化，提交时校验 `global-queue-capacity`；单实例内 `QaTurnControlRegistry` 注册取消控制，单次第三方 HTTP 调用通过内部追踪头跨 SDK 异步/流式线程精确取消且该头不发送给供应商；跨实例由交付前数据库状态复核兜底。

### 配置与源码索引

- `application.yaml` 追加 `learnloop.qa.*`：`enabled`、`poll-interval`、`turn-budget`（180s）、`max-turns-per-conversation`（50）、`per-user-concurrency`（2）、`per-user-per-minute`（10）、`per-user-per-day`（100）、`global-queue-capacity`（200）、`global-concurrency`（8）、`worker-pool`、`default-threshold`（0.50）、`retrieval-top-k`（12）、`max-evidence`（5）、`max-evidence-per-material`（3）、`single-material-max-evidence`（5）、`evidence-token-budget`（4000）、`max-history-turns`（3）、`history-token-budget`（1500）、`deleted-conversation-retention`（30d）、`retrieval-diagnostic-per-minute`（20）、`maintenance.*`。
- 代码：`backend/learnloop-system/src/main/java/cn/learnloop/system/ai/{retrieval,qa}/**`；XML：`backend/learnloop-system/src/main/resources/mapper/ai/{retrieval,qa}/*.xml`；错误码：`QaErrorCodeConstants`；控制器：`WebCourseQaController`、`MobileCourseQaController`；模型取消扩展：`AiCallControl`（取消、剩余预算与内部追踪标识）、`AiCallTrace`、`RestrictedHttpClient`（按追踪头/同步线程精确取消并剥离内部头）、`AiCallExecutor` 向后兼容重载与 `QaChatGateway` 单次调用超时收缩；检索诊断限频：`QaRetrievalDiagnosticRateLimiter`（Redisson Lua）；课程删除钩子接口：`CourseDeletedHook`（`CourseServiceImpl.deleteCourse` 同事务调用）。
- 测试：纯规则 `CitationValidatorTest`、`QaPromptBuilderTest`、`QaTurnStateMachineTest`、`QaQuotaRulesTest`、`EvidenceSelectorTest`、`QaScopeBOTest`；模型运行时 `AiRuntimeLocalHttpTest`（含并发流式按追踪取消与内部头不外发）；控制器 `WebCourseQaControllerTest`、`MobileCourseQaControllerTest`；真实 PostgreSQL/Redis 端到端 `RagQaPostgresTest`（7 项，本地 Embedding/Chat HTTP 替身）；迁移 `FlywayMigrationPostgresTest`、`MigrationResourcesTest`。证据见 [M3 验收实施证据](rag-acceptance.md#m3-e07-授权检索异步问答拒答与引用保护阶段证据)。

## E09 实现位置与契约（反馈、问答质量与平台运行治理）

> 对应 Issue #103（父规格 #94），交付本人反馈、课程问答质量汇总、独立管理员运行概览、维护性重建、90 天留存治理与历史版本恢复界面。

### 迁移、权限与错误码

- `sql/migrations/V031__create_rag_qa_feedback_and_retention_indexes.sql`：新建 `rag_qa_feedback`（`turn_id` 唯一、复合外键级联随轮次清理、`HELPFUL`/`UNHELPFUL` 与 7 项负面原因互斥检查、撤回时间戳一致检查），并补充 `ai_invocation_log`、`rag_index_job` 终态及 `rag_qa_turn` 质量汇总索引。
- `sql/migrations/V032__seed_rag_governance_permissions.sql`：显式授予 4 项权限（无通配）：`course:qa:feedback`（teacher/student）、`course:qa:quality`（仅 teacher）、`system:ai-monitoring:query` 与 `system:ai-monitoring:rebuild`（仅 admin）。
- 错误码 `AiGovernanceErrorCodeConstants`（`300501`–`300505`）：不支持反馈、参数非法、无有效反馈可撤回、统计日期范围无效、目标课程不可维护重建。
- 审计：`AuditEventType.AI_MAINTENANCE_REBUILD_REQUESTED`，`AuditLogService.ALLOWED_DETAIL_KEYS` 增加 `enqueuedCount`；维护性重建与审计同事务提交（审计失败整体回滚）。

### 接口与配置

- `PUT/DELETE W/M /conversations/{conversationId}/turns/{turnId}/feedback`（`course:qa:feedback`）：仅本人未受保护的 `COMPLETED` 且 `ANSWERED`/`PARTIALLY_ANSWERED`/`INSUFFICIENT_EVIDENCE` 轮次可提交、修改或撤回；`QaTurnVO.feedback` 在受保护或撤回时不返回。
- `GET W /qa-quality?preset=LAST_7_DAYS|LAST_30_DAYS|SEMESTER|CUSTOM&fromDate=&toDate=`（`course:qa:quality`）：复用 `QaAccessGuard`（含 DB `sys_session` 与课程可见性复核），以单条 SQL 一致性快照同时聚合指标与 7 项负面原因分布；仅统计学生有效问答，排除教师试问、技术故障、超时、取消及其他 5 种业务结果；参与学生 `<5` 或有效反馈学生 `<5` 时分别隐藏对应细分并返回 `null`（不以 `0` 替代）；空分母返回 `null`；不含姓名、账号、个人次数、正文或自由文本说明。**未实现项**：365 天匿名统计留存（独立匿名日汇总/去重留存方案）尚未实现；当前直接基于尚存的 `rag_qa_turn`/`rag_qa_feedback` 实时聚合，`CUSTOM` 仅限制单次区间跨度 ≤366 天，`SEMESTER` 无 365 天统一截断，且已删除满 30 天并永久清理的会话会退出统计。
- `GET /api/web/system/ai-monitoring/overview`（`system:ai-monitoring:query` + `ManagementScopeGuard.requireIndependentAdminScope`）：返回全局停用态（`ai_runtime_control` 单例缺失时 fail-closed 返回 HTTP `503`）、生效模型（仅掩码）、当日（北京时间自然日）调用/成功/失败/重试/平均与 P95 耗时、token 用量（无用量时 `usageProvided=false`）、用途与失败分类统计、索引队列、待重建课程最小标识（列表上限 50 门，附真实总数 `rebuildCourseTotalCount` 与截断标记 `rebuildCoursesTruncated`，仅 `courseId`/`courseNo`/`courseStatus`/`indexState`/目标计数）、近期配置变更、近期脱敏异常（UTC `TIMESTAMP` 直出 `Z`，不受 PG 会话时区影响）与恢复建议告警。
- `POST /api/web/system/ai-monitoring/courses/{courseId}/rebuild`（`system:ai-monitoring:rebuild` + `ManagementScopeGuard.requireIndependentAdminScope` + 强制 `Idempotency-Key`）：按课程触发维护性重建（允许 `PREPARING`/`ONGOING`/`ARCHIVED`，不改变教学内容与归档快照），非暂停课程缺有效 Embedding 空间时 fail-closed 拒绝（`300208`），幂等记录 `ai_idempotency_record`（`AI_ADMIN_COURSE_REBUILD`，过期 `COMPLETED` 回收时同步清空 `response_code`/`response_json`，过期 `IN_PROGRESS` 自动回收，竞态重放同样校验 `expiresAt`）。
- 留存配置：`application.yaml` 追加 `learnloop.ai.retention.*`（`enabled`/`cron`/`zone`/`invocation-log-retention: P90D`/`index-job-retention: P90D`/`batch-size`/`max-batches-per-run`）；`AiGovernanceMaintenanceService` 校验正数保留周期后分批（`REQUIRES_NEW` + `FOR UPDATE SKIP LOCKED`）清理到期调用明细、终态索引任务（保留 `CANDIDATE` 版本的最新 `FAILED` 或 `VECTOR_SPACE_SWITCHED` `CANCELLED` 任务，以及仍关联当前 `REBUILD_REQUIRED` 空间 `required_space_id` 未解决 `FAILED` 重建目标且 `vector_space_id` 为空或匹配该空间的 `FAILED` 任务；已失效历史空间的失败目标任务正常释放）及过期幂等记录，跳过在途任务与 `sys_audit_outbox`；`QaMaintenanceService` 防御性跳过仍含活动轮次的已删除会话。

### 源码与前端位置

- 后端：`cn.learnloop.system.ai.qa.{domain,mapper,support,service}`（反馈与 `CourseQaQualityServiceImpl`）、`cn.learnloop.system.ai.monitoring.{domain,mapper,service,maintenance}`、`WebSystemAiMonitoringController`、`WebCourseQaController`、`MobileCourseQaController`。
- Web：`web/src/{types/qa.ts,api/qa.ts,components/qa/QaTurnCard.vue,components/qa/CourseQaQualityPanel.vue,views/courses/CourseQaView.vue,types/aiMonitoring.ts,api/aiMonitoring.ts,views/SystemAiMonitoringView.vue,types/audit.ts,config/pages.ts,config/navigation.ts,router/index.ts,components/materials/MaterialDetailSheet.vue,views/courses/CourseMaterialsView.vue}`（`MaterialDetailSheet` 为未清理的 `HISTORY` 版本补齐恢复为新候选版本按钮）。
- Mobile H5：`mobile/src/{api/qa.ts,store/mobileQa.ts,components/QaTurnCard.vue,pages/qa/chat.vue}`。
- 测试：`QaFeedbackRulesTest`、`QaQualityCalculatorTest`、`WebSystemAiMonitoringControllerTest`、`WebCourseQaControllerTest`、`MobileCourseQaControllerTest`、`FlywayMigrationPostgresTest`、`MigrationResourcesTest`、`RagGovernancePostgresTest`；Web `CourseQaQualityPanel.spec.ts`、`SystemAiMonitoringView.spec.ts`、`MaterialDetailSheet.spec.ts`、`CourseQaView.spec.ts`、`navigation.spec.ts`；Mobile `api/__tests__/qa.spec.ts`、`store/__tests__/mobileQa.spec.ts`。

---

### M4 检索受众扩展（#114）

- `RetrievalRequest` 新增可选 `audienceRole`（默认等于 `principal.memberRole()`），`RetrievalMapper.xml` 的资料可见性过滤改为按受众角色判断，成员/账号/课程索引校验仍用真实成员角色。M4 教师任务生成以教师身份校验、以 `STUDENT` 受众过滤为全课可见且隐藏内容已确认的资料；M3 课程问答不传该参数，行为不变。

### M5.3 权限隔离、内容安全与故障降级复测（#154）

- 自动化：`RagQaPostgresTest` 新增 `leaveRejoinRestoresOwnHistoryRechecksMaterialsAndQaWorksWhileAgentDisabled`（同名双课检索隔离、主动退课/邀请重入历史与权限、间接历史依赖收权遮罩、停用课程 AI 后 M3 问答/无命中拒答）与 `injectionMarkersStayInsideUntrustedEvidenceAndOutOfSystemPrompt`（系统提示与证据分区、资料注入无执行权、无工具/外呼、跨课/教师专用资料不入证据）；`CourseMaterialPostgresTest` 新增 `materialAuditFailuresRollBackMetadataAndKeepRevocationOutboxCompensation`（H29 审计/outbox 故障 503 回滚、收权/删除补偿重放、403 与可见性）。
- 真实模型与故障边界：真实 Embedding/Chat 双课隔离、注入防护（`modelIncidents=0`）与停用课程问答；本地 TCP/HTTP 边界代理验证 Redis/PG 不可用时鉴权 fail-closed 与恢复、Chat 超时/限流/并发/模型停用及课程开关；Web/H5 浏览器验证纯文本渲染与引用定位。脱敏断言、计数与未运行项见 [evidence/issue-154.json](evidence/issue-154.json)。
- 未改生产源码、配置、Flyway 迁移或前端；全量后端 `.\backend\mvnw.cmd -f backend/pom.xml test package` 在隔离环境通过（总 779 项、0 失败/错误/跳过；49 个 `*PostgresTest` 类 193 项）。

### M5.5A J03 检索投影优化与回归（#176）

- `RetrievalMapper.xml` 的 `searchTopK` 改为内层窄行有序 Top-K（`distance = e.embedding <=> query`，保留 `ORDER BY distance ASC, e.id ASC LIMIT #{limit}` 与全部课程/成员/角色/可见性/当前就绪版本/活跃切片集/空间维度过滤），外层按 `rag_document_chunk.id` 主键回连补齐引用列，以 `1 - q.distance AS similarity` 输出并按 `q.distance, q.embedding_id` 排序；`countReadyChunks`/`selectAuthorizedChunkIds`、Flyway 迁移、索引/近似/精度策略与配置均未变。
- 新增 `RetrievalOrderingPostgresTest`（3 项）：精确余弦距离排序与 embedding id 并列稳定序、完整引用字段投影、`searchTopK` SQL 只出现一次 `<=>` 距离表达式的红绿结构断言，以及成员资格/角色/停用账号/撤权/教师专用/隐藏内容确认/资料范围/空间维度/跨课隔离。红测 3 项 1 失败（出现 2 次），改后绿测 3/3 通过；隔离空临时库全量后端 `test package` 785 项、50 个 `*PostgresTest` 类 199 项全部通过、0 跳过，详见 [evidence/issue-176.json](evidence/issue-176.json)。
- 测量与限制见 [evidence/issue-176.json](evidence/issue-176.json)：30/30 guard 等价、全部 30 查询有序 Top-12 与引用字段一致、34/34 隔离对照一致；完整投影配对热态 P50/P95 约 -25%，本机原流程候选 P95 513.33–518.35 ms 但同环境基线也低于 1,500 ms 且未复现 #157 4E 的 2,761.76 ms，故保留 J03 历史未达标记录，不改写为达标。
