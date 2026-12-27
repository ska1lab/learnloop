# M3 技术调研：Spring AI 2.0 + pgvector 课程级 RAG 与动态模型接入

> - **调研日期**：`2026-12-27`
> - **项目基线**：JDK `21`、Spring Boot `4.1.2`、PostgreSQL `17`（镜像 `pgvector/pgvector:pg17`）、MyBatis-Plus `3.5.18.1`（`mybatis-plus-spring-boot4-starter`）、Flyway（`validate-on-migrate: true`）。依据：[backend/pom.xml](../../backend/pom.xml)、[docker-compose.yml](../../docker-compose.yml)、[sql/00_init_extensions.sql](../../sql/00_init_extensions.sql)、[application.yaml](../../backend/learnloop-admin/src/main/resources/application.yaml)。
> - **对应子系统设计基线**：[rag-pipeline.md](../subsystems/rag-pipeline.md)
> - **范围**：M3 选型调研，业务尚未实现。框架行为固定到 Spring AI `v2.0.4` 和 OpenAI Java SDK `4.101.0`。SQL、表名、策略和参数是 LearnLoop 建议。第 5 节列出本次独立验证和待验收项。

## 结论速览

| 问题 | 核查结果与建议 |
| --- | --- |
| Boot 4.1.2 选哪个版本 | 官方对应 **Spring AI 2.0.x**。五个 GA 中，`2.0.2` 的 Starter 声明 Boot `4.1.2`，`2.0.4` 是这条线的最新 GA。建议先用 **2.0.4** 验证，保留项目 Boot 锁。 |
| 如何保证课程隔离 | 原生 Filter 能表达四项条件，漏传时会省略过滤。选 **Flyway + 自定义表 + MyBatis-Plus XML**，在 SQL 中关联当前成员、资料、已就绪版本和向量空间。 |
| 如何保留原文位置 | 先用 PDF 页、PPTX 幻灯片、DOCX/Markdown 标题路径、TXT 行段确定位置，再在单元内分块。引用取自原文，中文按句界与实际模型 token 预算切分。 |
| 如何动态换模型 | 直接使用 `spring-ai-openai` 和 `spring-ai-client-chat`。管理员分开发布 Chat 与 Embedding 配置，按配置版本切换客户端。向量空间变更后按课程重建。 |

## 1. Spring AI 兼容版本、BOM / Starter 坐标与已知限制

### 1.1 官方版本兼容矩阵

[Spring AI 2.0.4 入门文档](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-docs/src/main/antora/modules/ROOT/pages/getting-started.adoc)列出 Boot 4.0.x 和 4.1.x。[官方仓库矩阵](https://github.com/spring-projects/spring-ai#readme)给 4.1.x 指定 2.0.x，而 [2.1 入门文档](https://docs.spring.io/spring-ai/reference/2.1/getting-started.html)要求 Boot 4.2.x。按 [BOM 元数据](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-bom/maven-metadata.xml)和[官方发布记录](https://github.com/spring-projects/spring-ai/releases)排除 M、RC 和 SNAPSHOT 后，结果如下。表中版本号链接指向已发布的 OpenAI Starter POM。

| Spring AI 正式版 | POM 中的 Boot Starter 版本 | 对 LearnLoop 的含义 |
| --- | --- | --- |
| [`2.0.0`](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-starter-model-openai/2.0.0/spring-ai-starter-model-openai-2.0.0.pom)、[`2.0.1`](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-starter-model-openai/2.0.1/spring-ai-starter-model-openai-2.0.1.pom) | 分别为 `4.1.0`、`4.1.1` | 属于官方匹配线，补丁较早 |
| [`2.0.2`](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-starter-model-openai/2.0.2/spring-ai-starter-model-openai-2.0.2.pom) | `4.1.2` | 精确对齐的对照组，未包含 2.0.3 的 Tika 默认提取上限 |
| [`2.0.3`](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-starter-model-openai/2.0.3/spring-ai-starter-model-openai-2.0.3.pom)、[`2.0.4`](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-starter-model-openai/2.0.4/spring-ai-starter-model-openai-2.0.4.pom) | 分别为 `4.1.3`、`4.1.4` | 首选 [2.0.4](https://github.com/spring-projects/spring-ai/releases/tag/v2.0.4)，需要验证受项目 BOM 仲裁后的组合 |
| `2.1.x`（含 [`2.1.1`](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-starter-model-openai/2.1.1/spring-ai-starter-model-openai-2.1.1.pom)）、`1.1.x` | 官方分别面向 Boot `4.2.x`、`3.5.x` | 均不属于 Boot 4.1.x 的官方匹配线 |

[2.0.4 根 POM](https://github.com/spring-projects/spring-ai/blob/v2.0.4/pom.xml)声明 Java 17、Boot 4.1.4，JDK 21 满足 Java 基线。官方给出的是版本线支持，未见对 LearnLoop 的 MyBatis-Plus、Flyway、JDBC 和 pgvector 扩展补丁组合逐项认证。Starter 的依赖版本也不能直接当作最低兼容补丁号。

### 1.2 核心 BOM 与 Starter / 模块坐标

在[现有父 POM](../../backend/pom.xml)中合并以下片段，保留 Boot BOM 在前，只新增 AI 属性和 import。Maven 对重复导入的管理项优先采用先声明者，本项目直接声明的管理项优先。正式版在 Maven Central 可用。[Maven 依赖管理](https://maven.apache.org/guides/introduction/introduction-to-dependency-mechanism.html) · [2.0.4 BOM](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-bom/2.0.4/spring-ai-bom-2.0.4.pom)

```xml
<properties>
    <spring-ai.version>2.0.4</spring-ai.version>
</properties>

<dependencyManagement>
    <dependencies>
        <!-- Spring Boot BOM 保持在前面 -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-dependencies</artifactId>
            <version>${spring-boot.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>

        <!-- Spring AI 2.0.4 BOM 放在 Boot BOM 之后 -->
        <dependency>
            <groupId>org.springframework.ai</groupId>
            <artifactId>spring-ai-bom</artifactId>
            <version>${spring-ai.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

| 分层 | Maven 坐标 | 依赖或作用（发布 POM，详见文末） | M3 建议 |
| --- | --- | --- | --- |
| **模型层（精简，推荐）** | `org.springframework.ai:spring-ai-openai` | `spring-ai-model`、`com.openai:openai-java-core:4.101.0`、`com.squareup.okhttp3:okhttp:4.12.0`、`micrometer-core`、`context-propagation`、`spring-context-support` | 配合第 4 节的模型注册表，避免引入 OpenAI Starter 的自动装配。 |
| **ChatClient 层（精简，推荐）** | `org.springframework.ai:spring-ai-client-chat` | `ChatClient`、`Advisors`、结构化输出等 | 与 `spring-ai-openai` 搭配使用。 |
| 模型层（完整 Starter） | `org.springframework.ai:spring-ai-starter-model-openai` | 传递引入 `spring-ai-openai`、`spring-ai-autoconfigure-model-openai`、`spring-ai-client-chat`、`spring-ai-autoconfigure-model-chat-client`、`spring-ai-autoconfigure-model-chat-memory`、`spring-boot-starter-restclient`、`spring-boot-starter-webclient`、`org.jetbrains.kotlin:kotlin-reflect` | 需要自动装配时选用。手工管理模型时注意默认 Bean，见第 4 节。 |
| **向量驱动（自定义表，推荐）** | `com.pgvector:pgvector:0.1.6` | 需单独管理版本，AI BOM 未管理此坐标。JDBC `PGvector` 类型包装（复用 PostgreSQL JDBC） | 配合第 2 节的自定义向量表与 Mapper。 |
| 向量库（内置 Starter） | `org.springframework.ai:spring-ai-starter-vector-store-pgvector` | `spring-boot-starter-jdbc`、`spring-ai-pgvector-store`、`spring-ai-autoconfigure-vector-store-pgvector`、`spring-ai-autoconfigure-vector-store-observation`、`com.pgvector:pgvector:0.1.6` | 若不采纳自定义表方案才使用；编译依赖 `postgresql:42.7.15`。 |
| 可选 RAG 抽象 | `org.springframework.ai:spring-ai-rag`<br>`org.springframework.ai:spring-ai-vector-store-advisor` | 模块化 RAG 抽象（如 `DocumentRetriever`）与 Advisor（**注意**：2.0.x 坐标为 `spring-ai-vector-store-advisor`） | 按需在编排层或 M4 Agent 复用时引入。 |
| **PDF 读取器** | `org.springframework.ai:spring-ai-pdf-document-reader` | `spring-ai-commons:2.0.4`、`org.apache.pdfbox:pdfbox:3.0.7` | **推荐**用于 PDF 按页解析。 |
| Markdown 读取器 | `org.springframework.ai:spring-ai-markdown-document-reader` | `spring-ai-commons:2.0.4`、`org.commonmark:commonmark:0.22.0` | 若仅需底层 CommonMark，也可直接引入 `commonmark` + `commonmark-ext-gfm-tables`（见第 3 节）。 |
| Tika 读取器 | `org.springframework.ai:spring-ai-tika-document-reader` | `spring-ai-commons:2.0.4`、`tika-core:3.3.1`、`tika-parsers-standard-package:3.3.1`（体积大） | **不推荐**作为 PPTX/DOCX 主解析器（丢失位置信息，见第 3 节）。 |
| 通用工具 | `org.springframework.ai:spring-ai-commons` | 已被各 reader/model 传递引入；含 `TextReader`、`TokenTextSplitter`（`jtokkit:1.1.0`）、`JsonHelper` | 复用基础契约（`Document`、`TextSplitter`、`TextReader`）。 |

### 1.3 已知兼容性限制

- **依赖仲裁**。[OpenAI 模块](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-openai/2.0.4/spring-ai-openai-2.0.4.pom)与 [pgvector 模块](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-pgvector-store/2.0.4/spring-ai-pgvector-store-2.0.4.pom)声明的 Spring 组件版本为 `7.0.12`，后者声明 JDBC `42.7.15`。第 5 节验证工程得到 Spring `7.0.10`、JDBC `42.7.5`。这是待回归的差异，无需据此擅改项目锁。接入后检查 `dependency:tree`、应用上下文、向量类型绑定和真实迁移。
- **Jackson 与 Kotlin**。Spring AI 使用 Jackson 3，OpenAI SDK 反序列化仍需要 Jackson 2。保留两个包空间及 SDK 的 Kotlin 运行时，避免为消除版本差异全局排除依赖。见 [OpenAiChatModel](https://github.com/spring-projects/spring-ai/blob/v2.0.4/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/OpenAiChatModel.java) 和[升级说明](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-docs/src/main/antora/modules/ROOT/pages/upgrade-notes.adoc)。
- **1.x 代码迁移**。OpenAI 集成改用官方 Java SDK。旧 `OpenAiApi.mutate()` 和通用 `spring.ai.retry.*` 方案不能直接套用。Options 为不可变对象，直接调用 ChatModel 并传入 Prompt 选项时要提供完整选项。工具循环迁至 ChatClient 的 ToolCallingAdvisor，2.0.1 起 OpenAI 工具 schema 默认不强制 strict。详见[升级说明](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-docs/src/main/antora/modules/ROOT/pages/upgrade-notes.adoc)和第 4 节。
- **数据库职责**。[当前持久层](../../backend/learnloop-framework/pom.xml)已使用 Boot 4 版 MyBatis-Plus Starter、JDBC、Flyway Starter 与 `flyway-database-postgresql`。共用同一 PostgreSQL 数据源。Spring AI 的 JdbcTemplate 查询和自写 Mapper XML 都要显式处理删除及权限条件，不能依赖实体逻辑删除配置补齐 SQL。

## 2. pgvector 元数据过滤机制与表结构选型评估

### 2.1 Spring AI `PgVectorStore` 原生过滤实现（源码核实）

实现依据为 `v2.0.4` 的 [`PgVectorStore.java`](https://github.com/spring-projects/spring-ai/blob/v2.0.4/vector-stores/spring-ai-pgvector-store/src/main/java/org/springframework/ai/vectorstore/pgvector/PgVectorStore.java)、[`PgVectorFilterExpressionConverter.java`](https://github.com/spring-projects/spring-ai/blob/v2.0.4/vector-stores/spring-ai-pgvector-store/src/main/java/org/springframework/ai/vectorstore/pgvector/PgVectorFilterExpressionConverter.java)、[`PgVectorStoreProperties.java`](https://github.com/spring-projects/spring-ai/blob/v2.0.4/auto-configurations/vector-stores/spring-ai-autoconfigure-vector-store-pgvector/src/main/java/org/springframework/ai/vectorstore/pgvector/autoconfigure/PgVectorStoreProperties.java) 与 [`pgvector.adoc`](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-docs/src/main/antora/modules/ROOT/pages/api/vectordbs/pgvector.adoc)。

**调用方必须提供 Filter，PgVectorStore 才会在 SQL 中追加元数据条件。** `SearchRequest` 接受类型化表达式或字符串。下例使用服务端从当前用户可见范围中选出的单份资料及其版本，JSON 中 ID 与版本按数字存储。以 [FilterExpressionBuilder](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-vector-store/src/main/java/org/springframework/ai/vectorstore/filter/FilterExpressionBuilder.java) 和 [SearchRequest](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-vector-store/src/main/java/org/springframework/ai/vectorstore/SearchRequest.java) 构造请求后，调用 `store.similaritySearch(request)`。

```java
var b = new FilterExpressionBuilder();
var filter = b.and(b.eq("course_id", courseId),
        b.and(b.eq("material_id", materialId),
        b.and(b.eq("visibility", visibility),
        b.and(b.eq("version", version), b.eq("embedding_model_id", embeddingModelId))))).build();
var request = SearchRequest.builder().query(question).topK(topK)
        .filterExpression(filter).build();
```

第 5 节使用课程 101、资料 202、全课可见、第 2 版、向量空间 7 实测，转换结果如下。余弦检索把它拼入 `WHERE embedding <=> ? < ? AND …`，距离上界为 `1 - similarityThreshold`，再按距离排序并限制条数。原生实现用严格小于，恰好等于阈值的结果会被排除。

```sql
metadata::jsonb @@ '$."course_id" == 101 && $."material_id" == 202 && $."visibility" == "ALL_MEMBERS" && $."version" == 2 && $."embedding_model_id" == 7'::jsonpath
```

- 多资料时，用 `course AND model AND ((material=A AND version=2 AND visibility=…) OR (material=B AND version=5 AND visibility=…))`。在 DSL 中用 `group(...)` 明确括号。分开写两个 `IN` 会放行 A 的第 5 版。空授权集直接停止，禁止接收前端、提示词或 Agent 提供的过滤字符串。
- 默认 SQL 从单表读取 `id/content/metadata json/embedding vector(n)`。维度优先取显式配置，再取模型维度，1536 是回退值。未传 Filter 会省略元数据谓词。内置查询不会关联资料和成员表，JSON 快照可能滞后。按 Filter 删除是物理删除，不能直接用于淘汰仍被历史问答引用的版本。
- [官方 pgvector 集成说明](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-docs/src/main/antora/modules/ROOT/pages/api/vectordbs/pgvector.adoc)中 `spring.ai.vectorstore.pgvector.initialize-schema` 默认 `false`，Flyway 可以预建兼容表。开启初始化会尝试创建 vector、hstore，UUID 主键还涉及 uuid-ossp。项目的[初始化脚本](../../sql/00_init_extensions.sql)只启用 vector。保留关闭状态，勿启用删除已有表选项。[Boot 建议只用一套 schema 管理机制](https://docs.spring.io/spring-boot/how-to/data-initialization.html)。

### 2.2 推荐的隔离与版本切换

选 **Flyway + 自定义强类型表 + MyBatis-Plus XML**，主要理由是检索能在一条 SQL 里核对资料归属、当前权限和版本。沿用 [M3 设计](../subsystems/rag-pipeline.md) 和[课程成员表](../../sql/migrations/V007__create_course_core_tables.sql)。以下均为示意，迁移编号以[子系统索引](../subsystems/README.md)和实际合入顺序为准。

1. **检索前**。先检查 `@PreAuthorize("@ss.hasPermission('…')")`，再用 [CourseAccessService.requireAccess](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/access/CourseAccessService.java) 直查有效课程成员、角色及课程状态，归档课只允许复习问答。独立管理员的配置权限不授予课程阅读权限。由服务端生成可见资料 ID 集合，与用户指定范围求交。鉴权失败立即拒绝，空集不请求模型。
2. **写入**。资料主表保留 `course_id/id/current_version/visibility/deleted`，版本表以 `(course_id, material_id, version)` 唯一，记录该版资料名与索引状态。用复合外键约束切片归属。切片保存 `id/chunk_index/page_or_section/content`、资料名、可见性快照、向量空间、维度和启用状态。唯一键包含课程、资料、版本、向量空间与块序号。约束 `embedding NOT NULL` 和 `CHECK (vector_dims(embedding) = embedding_dim)`，拒绝非有限值和余弦零向量。
3. **切换**。新版本从 `PENDING` 到 `INDEXING` 时切片不可检索，旧版保持服务。校验全量切片、维度与模型标识后，短事务锁定资料并核对预期旧版本及任务代次，置新版 `READY`，更新当前指针、新旧切片启用标志。失败标记新版 `FAILED`，防止迟到任务覆盖更新。可见性以主表为准，删除或收窄权限不等待重算。
4. **返回前**。送入 Chat 前和向用户交付前复核成员、权限、版本、资料状态。SQL 只保证[查询快照](https://www.postgresql.org/docs/17/transaction-iso.html)中的状态。复核失败丢弃相关上下文及受影响答案。把模型给出的编号限定在本次命中集合，服务端从真实切片生成 `materialId/materialName/location/snippet`，留存 `chunkId/version`。历史回看按原版本定位、按当前权限授权，删除或撤权时仅显示引用序号和版本号，同时防止答案正文、缓存和下载链接泄露原文。
5. **失败分流**。无合格证据或证据不能支撑回答，返回“当前课程资料依据不足”。数据库、解析和模型故障分别记录失败或不可用，新向量空间未建好则提示索引未就绪。审计留存受控的问答记录、命中 ID、引用映射、模型版本、耗时与失败类别，普通日志不写原文。

### 2.3 受控检索 SQL 与索引

建议先以**精确检索**建立召回基准。示例按 [MyBatis 参数绑定](https://mybatis.org/mybatis-3/sqlmap-xml.html)书写，`allowedMaterialIds` 由服务端绑定为 JDBC `bigint[]`，空数组不匹配。向量参数可使用 [pgvector-java](https://github.com/pgvector/pgvector-java#jdbc) 的 `PreparedStatement.setObject(i, new PGvector(values))` 封装成 TypeHandler。XML 中 `<=>` 需用 CDATA 或转义，禁止用 `${...}` 插入外部值。

```sql
WITH eligible AS MATERIALIZED (
    SELECT c.id, c.material_id, v.material_name, c.material_version,
           c.chunk_index, c.page_or_section, c.content, c.embedding
    FROM rag_material_chunk c
    JOIN rag_course_material m
      ON (m.course_id, m.id) = (c.course_id, c.material_id)
    JOIN rag_material_version v
      ON (v.course_id, v.material_id, v.version) =
         (c.course_id, c.material_id, c.material_version)
    JOIN course_member cm
      ON cm.course_id = c.course_id AND cm.user_id = #{actorId}
    WHERE c.course_id = #{courseId}
      AND c.material_id = ANY(#{allowedMaterialIds})
      AND cm.member_status = 'ACTIVE'
      AND (m.visibility = 'ALL_MEMBERS'
           OR (m.visibility = 'TEACHER_ONLY' AND cm.member_role = 'TEACHER'))
      AND c.material_version = m.current_version AND v.index_status = 'READY'
      AND c.is_active AND NOT c.deleted AND NOT m.deleted
      AND c.embedding_model_id = #{embeddingModelId}
      AND c.embedding_dim = #{embeddingDim}
), candidates AS MATERIALIZED (
    SELECT id, material_id, material_name, material_version, chunk_index,
           page_or_section, content, embedding <=> #{queryVector} AS distance
    FROM eligible
    ORDER BY distance, id
    LIMIT #{topK}
)
SELECT *, 1 - distance AS score FROM candidates
WHERE 1 - distance >= #{similarityThreshold}
ORDER BY distance, id;
```

- **权限边界**。所有检索路径（含关键词回退、知识点筛选、重排和 Agent 工具）复用同一授权范围。知识点只能缩小范围。Mapper 集中管理和 CI 检查能防漏写，但持有底表 SELECT 权限的其他查询仍可绕过。若要求数据库独立兜底，可另评估 [PostgreSQL 17 RLS](https://www.postgresql.org/docs/17/ddl-rowsecurity.html)，由服务端在事务内绑定可信用户与课程，缺失上下文默认拒绝。运行角色不得为超级用户或拥有 BYPASSRLS，注意表所有者默认豁免及连接池上下文清理。
- **规模与召回**。先建课程、向量空间、资料及版本的 B-tree 索引。上例先物化授权集合，再算距离，无法借底表 HNSW 加速排序。数据增长后可把上述 JOIN 和全部权限条件放进同一个候选查询，直接在底表上按距离升序取前 K，再在物化 CTE 外过滤距离。近似索引可能先扫描再过滤，结果少于 K 时与精确基准比较，必要时在相同权限范围内回退精确检索。[pgvector Filtering](https://github.com/pgvector/pgvector#filtering)
- **扩展版本**。`pg17` 是 PostgreSQL 主版本标签。先查 `SELECT extversion FROM pg_extension WHERE extname = 'vector';`。0.8.x 可在同一查询事务中用 `SET LOCAL hnsw.iterative_scan = strict_order;`，1.0.0 起 HNSW 默认启用迭代扫描。不要对旧版本假设该选项存在。[pgvector 变更记录](https://github.com/pgvector/pgvector/blob/v1.0.0/CHANGELOG.md)
- **多维度**。固定模型可用 `vector(n)`，多维并存可用无固定维度的 `vector`，按维度创建部分表达式索引。例中查询也要写 `embedding_dim = 1536` 和相同的类型转换，按受信维度选预定义 SQL，并始终过滤模型 ID。参数化通用计划未必能推导部分索引谓词，需用 `EXPLAIN (ANALYZE, BUFFERS)` 核验。HNSW 的 vector 索引上限 2,000 维，halfvec 为 4,000 维，超限可先用精确检索。[pgvector 不同维度方案](https://github.com/pgvector/pgvector#can-i-store-vectors-with-different-dimensions-in-the-same-column) · [HNSW](https://github.com/pgvector/pgvector#hnsw) · [PG 17 部分索引](https://www.postgresql.org/docs/17/indexes-partial.html)

```sql
CREATE INDEX idx_rag_chunk_emb_1536 ON rag_material_chunk
USING hnsw ((embedding::vector(1536)) vector_cosine_ops)
WHERE is_active AND NOT deleted AND embedding_dim = 1536;
```

## 3. 文档解析（保留 `page_or_section`）与中文分块注意点

### 3.1 五类格式解析方案对比

统一先输出带位置的逻辑单元，再切成可检索片段。除展示用 `page_or_section` 外，保留源文件版本、页号或标题路径、行段范围及单元内起止偏移。同名章节也能回到准确位置。表中提取 API 来自上游，位置格式和失败处理由 LearnLoop 约定。

| 格式 | 读取方式与官方依据 | 定位规则与限制 |
| --- | --- | --- |
| PDF | [PagePdfDocumentReader](https://github.com/spring-projects/spring-ai/blob/v2.0.4/document-readers/spring-ai-pdf-document-reader/src/main/java/org/springframework/ai/reader/pdf/PagePdfDocumentReader.java)（PDFBox），[配置默认每份 Document 一页](https://github.com/spring-projects/spring-ai/blob/v2.0.4/document-readers/spring-ai-pdf-document-reader/src/main/java/org/springframework/ai/reader/pdf/config/PdfDocumentReaderConfig.java#L108-L116)。 | 按 `page_number` 输出“第 7 页”。跨页才有 `end_page_number`，有文件名才有 `file_name`。空白页可能跳过，不能按结果下标重新编号。可裁掉重复页眉页脚。扫描件无有效文字时进入独立 OCR 流程或明确失败，禁止空索引上线。 |
| PPTX | Apache POI `org.apache.poi:poi-ooxml`，用 `XMLSlideShow.getSlides()` 遍历 [XSLFSlide](https://github.com/apache/poi/blob/REL_5_5_1/poi-ooxml/src/main/java/org/apache/poi/xslf/usermodel/XSLFSlide.java)。 | 取 `getSlideNumber()` 与可空的 `getTitle()`，按原顺序输出“第 8 张 · 事务隔离”，提取文本框、组合图形中的文本及表格。默认排除 `isHidden()` 页和演讲者备注，避免教师私有内容进入学生索引。 |
| DOCX | POI [XWPFDocument.getBodyElements()](https://github.com/apache/poi/blob/REL_5_5_1/poi-ooxml/src/main/java/org/apache/poi/xwpf/usermodel/XWPFDocument.java) 按正文顺序处理段落和表格。 | 解析样式 ID、对应名称及大纲级别，维护标题栈，输出“第 3 章 › 3.2 索引 › 段 4”或“表 2 第 3 行”。无标题时回退正文段号。流式排版页码受字体和渲染器影响，不推算 Word 页码。 |
| TXT | [TextReader](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-commons/src/main/java/org/springframework/ai/reader/TextReader.java) 默认 UTF-8，可 `setCharset`，返回一个带 charset、source 的 Document。 | 先处理 BOM 并严格校验编码，必要时按已知编码如 GBK 解码。原始行从 1 计，按空行或 `^第[一二三四五六七八九十百零〇0-9]+(?:章\|节\|部分)` 识别层次，回退“第 42–51 行”。 |
| Markdown | [MarkdownDocumentReader](https://github.com/spring-projects/spring-ai/blob/v2.0.4/document-readers/spring-ai-markdown-document-reader/src/main/java/org/springframework/ai/reader/markdown/MarkdownDocumentReader.java) 可给出 `category=header_N` 与 `title`，未维护多级标题栈，内联格式也可能让标题不全。改用 [CommonMark Parser](https://github.com/commonmark/commonmark-java/blob/commonmark-parent-0.22.0/commonmark/src/main/java/org/commonmark/parser/Parser.java#L183-L196)。 | 遍历 AST，按级别出栈再入栈，收集标题的内联节点。启用 `includeSourceSpans(IncludeSourceSpans.BLOCKS)`，将 [SourceSpan](https://github.com/commonmark/commonmark-java/blob/commonmark-parent-0.22.0/commonmark/src/main/java/org/commonmark/node/SourceSpan.java) 的零基行号加 1，输出“索引 › B+ 树 · 第 32–47 行”。用 `commonmark-ext-gfm-tables` 扩展处理表格。 |

**依赖选择与解析边界**。POI 示例链接固定到 5.5.1 源码，[Apache POI 已发布 6.0.1](https://poi.apache.org/)。选定版本后核对项目的 commons-compress 和样本回归。CommonMark 可与 Reader 使用同一版 `org.commonmark:commonmark:0.22.0` 和同版表格扩展。[Spring AI TikaDocumentReader](https://github.com/spring-projects/spring-ai/blob/v2.0.4/document-readers/spring-ai-tika-document-reader/src/main/java/org/springframework/ai/reader/tika/TikaDocumentReader.java) 默认把正文汇总为一个 Document，无法直接提供上述页段映射。2.0.3 起默认提取上限为 1,000 万字符，超限抛出 `IllegalStateException`。这一限制属于该 Reader。

按 [POI 安全说明](https://poi.apache.org/security.html)和 [ZipSecureFile](https://github.com/apache/poi/blob/REL_5_5_1/poi-ooxml/src/main/java/org/apache/poi/openxml4j/util/ZipSecureFile.java) 配置防护。全局静态阈值在启动时统一设置。另行限制格式、魔数、文件字节数、条目数、累计解压量、解析时间和提取字符数。错误、截断或无有效正文的版本不得自动变为 READY。

### 3.2 中文分块

[TokenTextSplitter](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-commons/src/main/java/org/springframework/ai/transformer/splitter/TokenTextSplitter.java) 默认 `CL100K_BASE`、800 tokens，标点表为 `.`、`?`、`!` 和换行，可通过 `withPunctuationMarks` 修改。仅在剩余 token 超过目标长度且最后标点的 Java 字符串索引大于 `minChunkSizeChars`（默认 350）时才按标点回退。汉字、UTF-16 长度与 token 数不存在固定换算。缩小 token 窗口时要一起调低字符门槛。

- **完整性**。默认去空白后长度不超过 5 的片段会被跳过，达到最大块数时余文可能整段追加。实现没有滑窗重叠。切分后逐块复验长度和原文覆盖率，特别检查短定义、公式和尾段。多字节字符可能横跨 token 边界，优先从原文按句或字素边界截取，检查异常替代字符。参见 [jtokkit 源码包](https://repo.maven.apache.org/maven2/com/knuddels/jtokkit/1.1.0/jtokkit-1.1.0-sources.jar)和 [JDK 21 字符串解码](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/String.html#%3Cinit%3E(byte%5B%5D,java.nio.charset.Charset))。
- **分块策略**。在单页或单节内按段落、换行、`。！？；`、逗号递归切分，避免拆开定义与例题、代码块和表格。超长表格按行组切并保留表头。可从 400–600 汉字、重叠 60–100 字试验，短标题随正文，短而独立的定义保留。最终以所选 Embedding 分词器和输入上限为准，计入前缀并另算 Chat 上下文预算。用中文评测集比较召回率、引用定位准确率、拒答率与成本。
- **引用**。[TextSplitter](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-commons/src/main/java/org/springframework/ai/transformer/splitter/TextSplitter.java#L88-L133) 继承父元数据，并为单个父 Document 生成从 0 开始的局部 `chunk_index`。自定义 DocumentTransformer 可携带逐块原文偏移，入库时按整份资料版本重新编号。检索用文本可带资料名和章节前缀，返回的 snippet 必须从未加前缀的原文按偏移截取。

## 4. 运行时动态模型配置

### 4.1 客户端和请求参数的边界

构建入口见 `v2.0.4` 的 [`OpenAiSetup.java`](https://github.com/spring-projects/spring-ai/blob/v2.0.4/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/setup/OpenAiSetup.java)、[`AbstractOpenAiOptions.java`](https://github.com/spring-projects/spring-ai/blob/v2.0.4/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/AbstractOpenAiOptions.java)、[`OpenAiChatModel.java`](https://github.com/spring-projects/spring-ai/blob/v2.0.4/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/OpenAiChatModel.java)、[`OpenAiEmbeddingModel.java`](https://github.com/spring-projects/spring-ai/blob/v2.0.4/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/OpenAiEmbeddingModel.java) 与 [`SpringAiOpenAiHttpClient.java`](https://github.com/spring-projects/spring-ai/blob/v2.0.4/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/http/okhttp/SpringAiOpenAiHttpClient.java)。

| 参数 | Spring AI 2.0.4 行为 | LearnLoop 建议 |
| --- | --- | --- |
| 端点、凭据、代理、请求头、`maxRetries` | `OpenAiSetup` 在构造 SDK ClientOptions 时绑定。普通 OpenAI 兼容端点使用提供的 base URL，null 可能读取环境，空字符串密钥可进入免认证模式。 | 显式保存服务商 API 根路径（例如含 `/v1`），不填完整操作路径。校验必填字段，换地址或密钥时重建客户端。 |
| `timeout` | Spring AI 自建客户端缺省回退到 60 秒。Chat 和 Embedding 还会将非空请求超时传给 SDK RequestOptions。 | 配置按毫秒校验为有界正数，转为 Duration。限制整个问答的总耗时，单次请求超时不能覆盖多次重试和退避。 |
| 重试 | Spring AI 默认 `maxRetries=3`，直接使用 SDK 的默认值为 2。SDK 对连接故障及通常的 408、409、429、5xx 等做有限重试，响应头可影响判断。 | 显式传入配置。1 次重试最多 2 次尝试，0 表示关闭。避免再叠加外层自动重试，流式输出开始后禁止无条件重放。 |
| 模型与选项 | Chat 可指定 model、temperature 等。Embedding 可指定 model、dimensions，后者仅在服务商支持时传入。 | 应用内部可覆盖获准的生成参数。学生、教师或模型输出不得覆盖端点、凭据、向量模型或权限过滤条件。 |

重试及共享资源依据为 [OpenAI Java SDK 说明](https://github.com/openai/openai-java#retries)及 [4.101.0 源码包](https://repo.maven.apache.org/maven2/com/openai/openai-java-core/4.101.0/openai-java-core-4.101.0-sources.jar) 的 `RetryingHttpClient.kt`、`OpenAIClientImpl.kt` 和 `ClientOptions.kt`。维度见 [OpenAiEmbeddingOptions](https://github.com/spring-projects/spring-ai/blob/v2.0.4/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/OpenAiEmbeddingOptions.java)。

**自动装配**。优先只引入模型模块与 ChatClient 模块，由业务注册表提供模型，无需在 YAML 中保存模型地址或密钥。如果还引入完整 Starter，[Chat 自动配置](https://github.com/spring-projects/spring-ai/blob/v2.0.4/auto-configurations/models/spring-ai-autoconfigure-model-openai/src/main/java/org/springframework/ai/model/openai/autoconfigure/OpenAiChatAutoConfiguration.java)和 [Embedding 自动配置](https://github.com/spring-projects/spring-ai/blob/v2.0.4/auto-configurations/models/spring-ai-autoconfigure-model-openai/src/main/java/org/springframework/ai/model/openai/autoconfigure/OpenAiEmbeddingAutoConfiguration.java)在未指定提供方时也可能匹配。手工托管全部模型时，可用以下开关禁用对应提供方，并核对其他依赖是否要求默认 ChatModel。属性名见 [SpringAIModelProperties](https://github.com/spring-projects/spring-ai/blob/v2.0.4/spring-ai-model/src/main/java/org/springframework/ai/model/SpringAIModelProperties.java)。

```yaml
spring:
  ai:
    model:
      chat: none
      embedding: none
      image: none
      moderation: none
      audio:
        speech: none
        transcription: none
```

### 4.2 编程式构造示例（Java 21）

以下为同一工厂内的方法。Chat 与 Embedding 各自用自己的 Config 和解密后的 key 调用 `connect`。示例以空定制器和 NOOP 观测注册表验证 API，生产接入必须使用受限的网络出口，并传入受控的 HTTP 定制器。使用 `MetadataMode.NONE` 避免自动把权限元数据拼入外发文本，显式构造允许发送的输入。

示例使用 `com.openai.client.OpenAIClient`、`org.springframework.ai.openai.setup.OpenAiSetup`、`org.springframework.ai.openai` 下的模型与选项、`org.springframework.ai.chat.client.ChatClient`、`org.springframework.ai.document.MetadataMode` 和 `io.micrometer.observation.ObservationRegistry`。

```java
record Config(String baseUrl, String model, Duration timeout, int retries, Integer dimensions) {}
static OpenAIClient connect(Config cfg, String key) {
    return OpenAiSetup.setupSyncClient(cfg.baseUrl(), key, null, null, null, null,
            false, false, cfg.model(), cfg.timeout(), cfg.retries(),
            null, Map.of(), ObservationRegistry.NOOP, null, List.of());
}
static ChatClient chat(Config cfg, OpenAIClient client) {
    var options = OpenAiChatOptions.builder()
            .model(cfg.model()).timeout(cfg.timeout()).build();
    var model = OpenAiChatModel.builder().openAiClient(client)
            .openAiClientAsync(client.async()).options(options).build();
    return ChatClient.builder(model).build();
}
static OpenAiEmbeddingModel embedding(Config cfg, OpenAIClient client) {
    var options = OpenAiEmbeddingOptions.builder().model(cfg.model())
            .dimensions(cfg.dimensions()).timeout(cfg.timeout()).build();
    return OpenAiEmbeddingModel.builder().openAiClient(client)
            .metadataMode(MetadataMode.NONE).options(options).build();
}
```

这里显式注入同步客户端及其 `async()` 视图，二者共享 ClientOptions。每个拥有资源的客户端只关闭一次。也可分别使用 `setupSyncClient` 和 `setupAsyncClient`，这时需分别管理资源。SDK 4.101.0 的 `OpenAIClient` 提供 `close()`，未实现 AutoCloseable，可由业务持有者实现 AutoCloseable，在构造失败、探测结束、淘汰和停机时释放。勿在每次问答中新建连接池。Spring AI HTTP 客户端关闭时会清空连接池，并关闭自己拥有的调度执行器。

### 4.3 管理后台、热更新与索引一致性

以下由 LearnLoop 实现，Spring AI 提供模型构造和调用能力。

1. **配置与保密**。按[领域术语](../../GLOSSARY.md)，仅独立管理员可维护全平台各一套生效的 CHAT、EMBEDDING 配置。记录 `config_id/config_version/model_type/base_url/model_name/secret_ref/timeout_ms/max_retries/dimensions/enabled`，参数按模型白名单校验。优先存密钥管理器引用，必须落库时用受管密钥做认证加密（如 AES-GCM），主密钥与数据库分离。接口只返回掩码，日志、异常、审计及观测均不记录凭据、完整提示或敏感片段。记录操作者、配置版本和切换结果。[OWASP 密钥管理](https://cheatsheetseries.owasp.org/cheatsheets/Secrets_Management_Cheat_Sheet.html)
2. **校验与探测**。生产只允许批准的 HTTPS 主机、端口与路径，禁用自动重定向，连接时复核 DNS 解析的 IPv4/IPv6，阻断未授权内网、回环和云元数据地址。变更目标地址时重新授权对应密钥。使用短超时、零重试和无课程数据的最小探针分别验证 Chat Completions 与 Embeddings，检查返回结构、维度、有限值、流式需求和可选参数。兼容 OpenAI 协议的服务商能力会有差异。[OWASP SSRF 防护](https://cheatsheetseries.owasp.org/cheatsheets/Server_Side_Request_Forgery_Prevention_Cheat_Sheet.html)
3. **发布与回收**。草稿通过探测后，事务内校验预期版本并原子切换生效记录。按 `(modelType, configId, configVersion)` 缓存有界客户端实例，提交后广播失效并定期核对数据库版本。请求固定使用已取得的实例，旧实例停止接收新请求，待在途请求及流完成或取消后关闭，设置排空上限并在停机时清理。探测失败保留原配置，密钥被撤销时禁止回退到旧凭据。
4. **区分配置版本和向量空间**。Chat 更新无需重算。仅轮换密钥或改超时可沿用原向量空间。Embedding 模型、实际模型修订、输出维度或输入处理策略发生影响向量语义的变化时分配新的不可变 `embedding_model_id`，即使维度相同也不得混搜。查询向量、切片和索引任务绑定同一空间。切换后未重建课程提示“索引未就绪”，由获授权人员按课程触发重建，避免自动产生全平台费用。发布前再次核对任务绑定的资料版本及模型标识。

## 5. 验证范围与接入清单

### 5.1 本次独立验证（2026-12-27）

在仓库外建立临时 Maven 工程，按第 1 节顺序导入 Boot 4.1.2 与 AI 2.0.4 BOM。直接依赖 `spring-ai-openai`、`spring-ai-client-chat`、`spring-ai-pgvector-store`（用于测试转换器）、MyBatis-Plus Boot 4 Starter 3.5.18.1、PostgreSQL JDBC 42.7.5、Boot Flyway Starter 及 flyway-database-postgresql。未改动 LearnLoop 构建或业务代码。

| 检查 | 结果 |
| --- | --- |
| Maven `dependency:build-classpath` | 成功。解析到 Boot 4.1.2、Spring Core 7.0.10、Flyway 12.4.0、pgvector-java 0.1.6、OpenAI Java Core 4.101.0、Jackson Databind 3.1.7 与 2.21.7。 |
| `javac --release 21` 与过滤器 | 工厂、ChatClient、Embedding 和 SearchRequest 示例编译通过。转换器输出与第 2 节 JSONPath 一致，未在数据库执行检索。 |
| 本地 HTTP 模拟服务 | 以临时随机凭据校验 Bearer 请求头和模型名。Chat 配置 1 次重试，`/v1/chat/completions` 首次 429、第二次 200，得到预期文本。Embedding 配置 0 次重试，`/v1/embeddings` 返回 200，解析出预设 3 维向量。 |
| 超时和零重试 | 另建 Embedding 客户端，配置 300 毫秒超时、0 次重试。模拟服务延迟 1,200 毫秒，服务端只收到一次请求，客户端抛出 `OpenAIIoException`，异常链包含 `SocketTimeoutException`。测试结束显式关闭客户端。 |

**尚未验证**完整应用启动、真实供应商、流式取消、端到端超时预算、真实 PostgreSQL 17 迁移与检索、文档样本和中文召回质量。接入 M3 时按[编码与验收规范](../code-standards.md)补做以下检查。

- 在真实 PG 上验证空授权、跨课程同名资料、学生访问教师资料、成员移除、删除、归档、版本并发切换与历史引用脱敏。对照精确结果检查 HNSW 强过滤召回。
- 用含空白页和扫描页的 PDF、带隐藏页和备注的 PPTX、无标题及含表格的 DOCX、混合编码 TXT、重名标题和代码块的 Markdown 验证位置与原文一致性。
- 验证配置并发发布、密钥轮换、无效端点、超时及重试上限、在途流回收、同维不同模型隔离、索引未就绪、无依据拒答和真实服务故障分流。

### 5.2 补充一手来源

正文已就近链接版本矩阵、API 和数据库文档。以下发布文件供复核表中传递依赖。

- [spring-ai-starter-model-openai](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-starter-model-openai/2.0.4/spring-ai-starter-model-openai-2.0.4.pom) · [spring-ai-starter-vector-store-pgvector](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-starter-vector-store-pgvector/2.0.4/spring-ai-starter-vector-store-pgvector-2.0.4.pom)
- [spring-ai-pdf-document-reader](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-pdf-document-reader/2.0.4/spring-ai-pdf-document-reader-2.0.4.pom) · [spring-ai-markdown-document-reader](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-markdown-document-reader/2.0.4/spring-ai-markdown-document-reader-2.0.4.pom)
- [spring-ai-tika-document-reader](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-tika-document-reader/2.0.4/spring-ai-tika-document-reader-2.0.4.pom) · [spring-ai-commons](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-commons/2.0.4/spring-ai-commons-2.0.4.pom)
- Maven Central `pgvector-java` 与 Apache POI POM：[`com/pgvector/pgvector/maven-metadata.xml`](https://repo.maven.apache.org/maven2/com/pgvector/pgvector/maven-metadata.xml)、[`poi-ooxml-5.5.1.pom`](https://repo.maven.apache.org/maven2/org/apache/poi/poi-ooxml/5.5.1/poi-ooxml-5.5.1.pom)、[`poi-ooxml-6.0.1.pom`](https://repo.maven.apache.org/maven2/org/apache/poi/poi-ooxml/6.0.1/poi-ooxml-6.0.1.pom)
- [OpenAI 自动配置源码包](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-autoconfigure-model-openai/2.0.4/spring-ai-autoconfigure-model-openai-2.0.4-sources.jar) · [Spring AI OpenAI 源码包](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-openai/2.0.4/spring-ai-openai-2.0.4-sources.jar) · [向量抽象源码包](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-vector-store/2.0.4/spring-ai-vector-store-2.0.4-sources.jar)
