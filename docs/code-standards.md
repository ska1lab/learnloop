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

- **包名与坐标**：统一 `cn.learnloop`，配置文件前缀 `learnloop.*`，按毕设实际需求引入依赖。
- **分层结构**：`controller (web / mobile) -> I*Service / *ServiceImpl -> *Mapper (+ XML) -> domain/entity`，入参使用 `BO`、出参使用 `VO`，对象转换可使用 MapStruct，不直接把 `Entity` 暴露给接口。
- **统一响应与异常**：接口统一返回 `CommonResult<T>`；业务错误抛 `ServiceException(ErrorCode)`；参数校验使用 Jakarta Validation。
- **数据库**：优先采用 PostgreSQL 语义。常规实体的逻辑删除与审计字段通过 `BaseEntity` 和 MyBatis-Plus `MetaObjectHandler` 统一处理。关联表、会话及令牌表、追加式日志按各自生命周期设计。SQL 脚本放入 `sql/` 并标注变更用途，业务迁移遵循[版本化迁移约定](subsystems/auth-database.md#迁移与验收)。
- **安全与隐私**：禁止硬编码 API Key、数据库密码或 JWT/Token 密钥；学习记录、作业、错题和评价按最小必要原则返回，敏感字段不进普通日志。
- **AI / RAG**：
  - 每次向量检索必须显式携带 `course_id` 与权限过滤条件。
  - 回答对象必须保留来源引用（`materialId`、`materialName`、片段位置、原文摘要）。
  - 低于置信阈值或无有效片段时明确拒答，不编造课程资料内容。
  - Agent 的写入型动作（发布任务、发送反馈、修改学习计划）必须经人工确认状态流转后才落库生效。

## 前端可测性与 AI 护栏分流

- **前端可测性约定（Web / Mobile H5）**：核心操作按钮、表单输入、Tab 页签与二次确认弹窗应优先补齐语义化 `data-testid`（尤其 `uni-app` H5 会将 `<button>` 编译为 `<uni-button>` 并包裹输入占位文本），避免 E2E 依赖脆性文案或 DOM 层级选择器。
- **M3+ AI / RAG / Agent 护栏分流**：
  - **CI 确定性检查**：禁止在源码与 YAML 中硬编码模型 API Key、禁止新增缺少 `course_id` 过滤条件的裸向量检索 SQL、校验 `sql/migrations/V*.sql` 与打包 JAR 内 Flyway 迁移集合及 SHA-256 一致、校验真实 PostgreSQL 集成测试（`*PostgresTest`）零跳过。
  - **`/code-review` 判断类审查**：检索或模型故障不得伪装为“无相关资料”、归档课程保持只读但允许 RAG 复习问答、历史引用展示必须受当前访问权限实时约束。

## Git 提交规范

采用 `magpie` 风格，**不使用** Conventional Commits 类型前缀：

- **格式**：`<scope>: <concise summary>`，支持：
  - 多范围：`<scope1>, <scope2>: <summary>`
  - 子范围：`<scope>(<subscope>): <summary>`
  - 关联 Issue/PR：`<scope>: <summary> (#123)`
- **Scope**：小写模块/子系统名，如 `backend`、`web`、`mobile`、`system`、`auth`、`infra`、`course`、`rag`、`agent`、`docs`、`github`、`repo`。
- **禁止前缀**：`feat:`、`fix:`、`chore:`、`refactor:`、`style:`、`perf:`。
- **标题**：英文简洁说明“改成了什么 / 修了什么行为”，末尾**不加句号**。
- **正文（Body）**：较大改动（如 >200~400 行）空一行后说明变更原因、实际运行的验证命令及未运行项。
- **示例**：
  - `docs: initialize agent guides and subsystem references`
  - `backend: bootstrap minimal runnable skeleton (#1)`
  - `auth, system: reject expired refresh token before lookup (#3)`
  - `ai(rag): filter pgvector search by course membership (#6)`

### 本地启用校验 hook

克隆仓库后执行一次即可启用 `.githooks/`（包含 `pre-commit` 与 `commit-msg`）：

```sh
git config core.hooksPath .githooks
```

- `pre-commit`：仅对暂存区中 `web/` 与 `mobile/` 下的文件基于暂存内容（index blob）运行检查——`web/` 执行 ESLint（`--max-warnings=0`）与 Prettier，`mobile/` 执行 ESLint——不触碰未暂存修改，也不影响纯后端提交。
- `commit-msg`：强制校验 `magpie` 提交信息格式。

## 验收清单（Acceptance criteria）

每次完成功能或修复后，明确说明以下哪些已执行及结果，未执行的必须如实标注“未运行”：

1. **构建与编译**：
   - 改动 `backend/`：执行 `.\backend\mvnw.cmd -f backend/pom.xml test package`（JDK 21；Linux/macOS 首次使用需先执行 `chmod +x backend/mvnw`，再运行 `./backend/mvnw -f backend/pom.xml test package`）。需要本地复验隔离库双启幂等与 `prod` fail-fast 时，可执行 `.\scripts\smoke-jar.ps1`。
   - 改动 `web/`：在 `web/` 执行 `pnpm lint`、`pnpm format:check`、`pnpm type-check`（`vue-tsc -b`，覆盖 `tsconfig.app.json` 与 `tsconfig.node.json`）、`pnpm test:unit` 与 `pnpm build`（CI 中在 `type-check` 之后执行 `pnpm build-only` 避免重复检查类型）。
   - 改动 `mobile/`：**当前仅运行与验收 H5**（原生 App 与小程序暂不构建、不检查），在 `mobile/` 执行 `pnpm build:h5`、`pnpm type-check`、`pnpm lint` 与 `pnpm test:run`。
     - *首次检出顺序*：`src/types/*.d.ts`、`src/pages.json` 与 `src/manifest.json` 均未纳入 Git 跟踪（见 `mobile/.gitignore`）。首次检出代码并 `pnpm install` 后，须**先执行 `pnpm build:h5`**（触发 `prebuild:h5` -> `scripts/create-base-files.js` 及 Vite 插件生成类型声明），再执行 `pnpm type-check`。上述文件已生成后的日常改动可直接运行 `pnpm type-check`。
2. **测试验证**：核心逻辑与权限/越权场景提供单元测试或集成测试；修复 bug 时说明测试在旧代码上为何失败。
3. **契约同步**：若接口、状态流转、权限边界或表结构变化，已同步更新 `docs/subsystems/` 中对应文档。
4. **安全自查**：无硬编码密钥、无跨课程越权路径。
