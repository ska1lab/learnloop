# 用自定义强类型向量表替代 Spring AI PgVectorStore

[Spring AI 的 PgVectorStore](../research/m3-spring-ai-rag.md) 允许省略过滤条件，默认单表查询也不会核对当前课程成员、资料权限和生效版本。LearnLoop 使用 Spring AI 处理模型调用，由 Flyway 管理 PostgreSQL 17 上的自定义表，MyBatis-Plus 负责常规读写，Mapper XML 显式关联授权数据，使用 `com.pgvector:pgvector` 和自定义 TypeHandler 绑定向量。代价是项目自行维护检索 SQL 和类型映射。

## 将原文切片与向量分表保存

调研中的单表 SQL 仅演示过滤条件。最终方案将原文、位置、偏移以及知识点关联保留在切片一侧，向量表按切片和[向量空间](0008-runtime-openai-client-registry-and-embedding-isolation.md)分别存储。单纯切换模型时复用原切片 ID，只重新生成向量。分块规则变化时建立新切片集合，保留历史引用依赖的旧切片及证据关系。多一次关联查询可以避免复制原文和破坏[旧版引用](0009-atomic-material-version-switch-and-masked-historical-citations.md)。

使用不固定维度的 `vector` 列，另存空间标识及维度。数据库校验实际向量维度与记录一致，应用在模型启用时限定 128–4096 维，写入前拒绝空向量、零向量和非有限数值。查询同时匹配空间与维度。切换模型无需动态修改表结构。

## 先授权，再精确计算距离

检索前执行角色权限及课程成员校验。检索 SQL 关联有效成员、资料、版本、切片与向量，限定课程、可访问的资料及可见性、当前版本、就绪且有效的切片集合、未删除状态、向量空间与维度。有知识点范围时继续收窄结果。按[问答基线](../subsystems/rag-pipeline.md)复核命中，控制器和 Agent 均只使用课程检索服务。

首版通过 B-tree 缩小授权范围，再以精确余弦距离排序取前 K。记录候选规模、查询耗时并离线评测召回质量。接受大集合下计算成本较高的代价，待实测有需要时再对比 HNSW 的性能与强过滤下的召回损失。

M3 暂不启用 PostgreSQL RLS。统一入口、CI 检查和真实 PostgreSQL 越权测试用于防止遗漏条件。持有底表读取权限的其他 SQL 仍可能绕开该入口，新增检索路径须接受同等审查。
