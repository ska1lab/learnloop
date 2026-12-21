# Code standards

本文件沉淀编码红线、审查关注点与验收清单。子系统文档维护规范见 [subsystems/README.md](subsystems/README.md)。

## 变更原则

| 规则 | 审查关注点 |
| --- | --- |
| 一次改动只做目标所需的事 | 不混入无关重构、额外依赖或未经要求的 `web/`、`mobile/` 改动。 |
| 改动覆盖完整调用链 | 从 Controller 入参到 Service、Mapper、缓存、权限校验和日志留痕整条链路一致。 |
| 修复覆盖同类分支 | 改权限过滤、参数校验或异常处理时，检索所有同类接口/工具调用一起修复。 |
| 失败不等于“空” | 向量检索、文件解析、Redis 读取或鉴权失败时必须返回明确状态或拒绝访问，不得静默吞掉或放行。 |
| 权限失败默认关闭（fail-closed） | 课程成员关系或角色权限无法确认时，一律拒绝访问并记审计日志。 |

## 后端与命名规范

- **包名与坐标**：统一 `cn.learnloop`，配置文件前缀 `learnloop.*`，代码中禁止出现 `yudao` / `iocoder` 标识。
- **分层结构**：`controller -> service -> dal/mapper -> dal/dataobject`，DTO/VO 使用 MapStruct 转换，不直接把 DO 暴露给接口。
- **统一响应与异常**：接口统一返回 `CommonResult<T>`；业务错误抛 `ServiceException(ErrorCode)`；参数校验使用 Jakarta Validation。
- **数据库**：PostgreSQL 语义优先，逻辑删除与审计字段通过 `BaseDO` 和 MyBatis-Plus `MetaObjectHandler` 统一处理；SQL 脚本放入 `sql/` 并标注变更用途。
- **安全与隐私**：禁止硬编码 API Key、数据库密码或 JWT/Token 密钥；学习记录、作业、错题和评价按最小必要原则返回，敏感字段不进普通日志。
- **AI / RAG**：
  - 每次向量检索必须显式携带 `course_id` 与权限过滤条件。
  - 回答对象必须保留来源引用（`materialId`、`materialName`、片段位置、原文摘要）。
  - 低于置信阈值或无有效片段时明确拒答，不编造课程资料内容。
  - Agent 的写入型动作（发布任务、发送反馈、修改学习计划）必须经人工确认状态流转后才落库生效。

## Git 提交规范

参考 `magpie` 风格：

- 格式：`<scope>: <concise summary>`
- 示例：
  - `docs: initialize agent guides and subsystem references`
  - `backend: add maven parent and bom for spring boot 4.1.2`
  - `auth: cache access token in redis with ttl`
  - `rag: filter pgvector search by course membership`
- 标题保持简短、小写 scope、无结尾句号；较大改动在 commit body 写清验证方式和未验证项。

## 验收清单（Acceptance criteria）

每次完成功能或修复后，明确说明以下哪些已执行及结果，未执行的必须如实标注“未运行”：

1. **构建与编译**：后端执行 `mvn -DskipTests compile`（JDK 21 下通过）。
2. **测试验证**：核心逻辑与权限/越权场景提供单元测试或集成测试；修复 bug 时说明测试在旧代码上为何失败。
3. **契约同步**：若接口、状态流转、权限边界或表结构变化，已同步更新 `docs/subsystems/` 中对应文档。
4. **安全自查**：无硬编码密钥、无跨课程越权路径、无 `yudao`/`iocoder` 残留。
