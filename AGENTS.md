# Notes for coding agents

`learnloop` 是面向《基于检索增强生成与智能体的课程智能教学辅助平台的设计与实现》的毕业设计项目。

> **当前状态**：三端（`backend/`、`web/`、`mobile/`）已完成**工程化底座**、**M1.1 真实认证核心链路（#30–#38）**、**M1.2 第一批（#39 用户查询与权限入口控制、#45 双端个人资料）**、**M1.2 第二批（#40 创建师生及独立管理员账号、#46 双端主动修改密码）**、**M1.2 第三批 #41（管理员维护用户资料与登录名）、#44（管理员重置密码并撤销旧凭据）**及 **M1.2 第四批 #42（账号启停与独立管理员保护）**；M1.2 其余（#43）、M1.3（#47–#53）与课程/RAG/Agent 业务尚未开始。改动时只修改任务目标涉及的端，不要顺手改无关目录。

## 必读索引

- **子系统设计**：修改任一子系统前，先读 [docs/subsystems/README.md](docs/subsystems/README.md) 及对应设计文档，并核对源码实现。
- **编码与验收规范**：编写和审查代码遵循 [docs/code-standards.md](docs/code-standards.md)。
- **踩坑记录**：修改代码前先读 [LESSONS.md](LESSONS.md)，避免重复踩已知问题。

## Agent skills

### Issue tracker

需求与开发任务统一使用 GitHub Issues，见 [操作说明](docs/agents/issue-tracker.md)。

### Triage labels

使用五个默认分类标签，见 [标签映射](docs/agents/triage-labels.md)。

### Domain docs

三端共享单一领域上下文（single-context），见 [领域文档约定](docs/agents/domain.md)。

## 架构与命名铁律

1. **版本锁定**
   - JDK：`21`（`maven.compiler` `source`/`target`/`release` 必须为 `21`）。
   - Spring Boot：`4.1.2`。
   - ORM：MyBatis-Plus `3.5.18.1`，数据库只用 **PostgreSQL + pgvector**（不引入 MySQL/Oracle/国产库驱动或多数据源）。
   - AI：后续统一接入官方 `org.springframework.ai`。
2. **命名与模块精简原则**
   - Maven `groupId`：`cn.learnloop`；根包名：`cn.learnloop`；配置前缀：`learnloop.*`；模块前缀：`learnloop-*`。
   - 按毕设实际需求引入依赖，不堆砌非必需的企业级模块。
3. **三项毕设硬约束（不可绕过）**
   - **课程级 RAG 隔离**：向量检索**前**必须校验用户课程成员关系，并按 `course_id` 及资料权限元数据过滤；回答必须附原文出处（资料名、片段、位置），依据不足时拒答。
   - **师生 Agent 与人工确认**：区分 `TeacherAgent` 和 `StudentAgent`，工具调用受权限约束；教师生成的任务/反馈/学情摘要须教师确认，学生计划调整须学生确认或修改。
   - **双重权限模型**：RBAC 角色权限（`@PreAuthorize("@ss.hasPermission('...')")`）+ 课程成员关系校验缺一不可。

## 三端总览

| 目录 | 定位与技术栈 | 关键入口 / 请求封装 |
| --- | --- | --- |
| `backend/` | 统一后端：经典 RuoYi 四模块（JDK `21` + Spring Boot `4.1.2` + MyBatis-Plus `3.5.18.1` + PG/`pgvector` + Redis + Security） | `learnloop-admin`（`/api/health`、预留 `/api/web/**` 与 `/api/mobile/**`） |
| `web/` | 教师与管理员端：Vue 3 + Vite + TS + Pinia + Vue Router + Tailwind CSS v4 + `shadcn-vue` | `src/utils/request.ts`（`CommonResult<T>` / Bearer / `401` 自动续期）、`src/stores/auth.ts`（已接 `/api/web/auth/**`，内存态令牌 + 跨标签页会话锁，预览开关 `VITE_ENABLE_DEV_AUTH` 待 M1.3 #53 移除） |
| `mobile/` | 学生端：`unibest`（`uni-app` + Vue 3 + TS + Vite 5 + UnoCSS + Pinia + WotUI v2），**当前仅运行与验收 H5，App 与小程序暂不检查** | `src/http/http.ts`（`CommonResult<T>` / Bearer / `401` 自动续期）、`src/store/auth.ts`（已接 `/api/mobile/auth/**`，内存态令牌 + H5 冷启动恢复，预览开关 `VITE_ENABLE_DEV_AUTH` 待 M1.3 #53 移除） |

## 当前后端模块划分（经典 RuoYi 四模块，`backend/`）

| 模块 | 职责 |
| --- | --- |
| `learnloop-common` | `CommonResult`、`ServiceException`、`ErrorCode`、`GlobalErrorCodeConstants`、`PageParam`、`PageResult`、`BaseEntity`（包名 `cn.learnloop.common.*`） |
| `learnloop-framework` | `WebConfig`、`SwaggerConfig`、`MybatisPlusConfig`（PG）、`RedisConfig`、`SecurityConfig`、`GlobalExceptionHandler`、`SecurityExceptionHandler`、`DefaultDBFieldHandler`、`LoginUser`、`TokenAuthenticator`、`TokenAuthenticationFilter`、`@ss`（包名 `cn.learnloop.framework.*`） |
| `learnloop-system` | 业务分层：`system` 已实现 M1.1 认证/会话/限流/审计/初始化，`infra` / `course` / `ai` 预留 `domain/{entity,bo,vo}`、`service/impl`、`mapper` 及 `resources/mapper/<domain>/` 占位 |
| `learnloop-admin` | 启动入口（`cn.learnloop.web.LearnLoopApplication`）、`application.yaml`、`HealthController`（`/api/health`）、`controller/web/WebAuthController`（`/api/web/auth/**`）、`controller/mobile/MobileAuthController`（`/api/mobile/auth/**`）及共享 `controller/common/` |

## 常用命令与仓库约定

- 后端构建与测试：`.\backend\mvnw.cmd -f backend/pom.xml test package`（Linux/macOS 首次执行前需 `chmod +x backend/mvnw`，再运行 `./backend/mvnw -f backend/pom.xml test package`）。
- Web 端（`web/`）：`pnpm install --frozen-lockfile`、`pnpm dev`（`5173`，代理 `/api -> 127.0.0.1:8080`）、`pnpm lint`、`pnpm format:check`、`pnpm type-check`（`vue-tsc -b`）、`pnpm test:unit`、`pnpm build-only`、`pnpm build`。
- 移动端（`mobile/`）：**当前仅运行与验收 H5**（`pnpm install`、`pnpm dev:h5` 默认端口 `9000` 代理 `/api -> 127.0.0.1:8080`；原生 App 与微信小程序暂不构建、不适配、不作为检查或阻塞项）。检查命令：`pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（首次检出须先 `pnpm build:h5` 生成类型与页面配置再 `pnpm type-check`，详见 [docs/code-standards.md](docs/code-standards.md)）。
- 后端环境变量：`DB_URL`（默认 `jdbc:postgresql://127.0.0.1:5434/learnloop`）、`DB_USERNAME`、`DB_PASSWORD`、`REDIS_HOST`、`REDIS_PORT`、`REDIS_DATABASE`、`SPRING_DATA_REDIS_PASSWORD`、`SERVER_PORT`（完整说明见 [README.md](README.md)）。
- CI 入口：[.github/workflows/backend-ci.yml](.github/workflows/backend-ci.yml)（护栏检查、PG/`pgvector` + Redis 初始化、单测打包与 JAR 冒烟测试）与 [.github/workflows/web-ci.yml](.github/workflows/web-ci.yml)（`web/` 依赖锁定安装、ESLint、Prettier、`vue-tsc -b`、Vitest 与 `build-only`）。
- 本地 `paper/` 目录存放开题报告与文献综述，已被 `.gitignore` 忽略，不要提交。

## Git 提交规范

采用 `magpie` 风格（详细规则与 hook 启用见 [docs/code-standards.md](docs/code-standards.md)）：

- 格式：`<scope>: <concise summary>`（支持 `scope1, scope2:`、`scope(subscope):` 及末尾 `(#issue)`）。
- 直接使用模块/子系统小写名作 scope（如 `backend`、`web`、`mobile`、`system`、`auth`、`infra`、`course`、`rag`、`agent`、`docs`、`github`）；**禁止**使用 `feat:` / `fix:` / `chore:` / `refactor:` 等类型前缀。
- 标题结尾不加句号；较大改动须在正文写明已运行的验证命令和未运行项。
