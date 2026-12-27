# LearnLoop

基于检索增强生成（RAG）与智能体（Agent）的课程智能教学辅助平台（本科毕业设计）。

围绕“**任务发布 — 学习执行 — 评价反馈 — 计划调整**”教学闭环，提供三端协作能力：

- **学生端（`mobile/`）**：`uni-app` + Vue 3 + TypeScript + Vite + UnoCSS + Pinia + WotUI（基于 `skiyee/unibest` 工程化脚手架已搭建，对应后端 `/api/mobile/**`）。
- **教师与管理员端（`web/`）**：Vue 3 + Vite + TypeScript + `shadcn-vue`（工程化脚手架已搭建，对应后端 `/api/web/**`）。
- **统一后端（`backend/`）**：经典 RuoYi 四模块工程化底座（Spring Boot `4.1.2` + JDK `21` + PostgreSQL/`pgvector`）。

> **当前阶段**：各里程碑进度与迁移版本的单一事实来源见 [docs/subsystems/README.md](docs/subsystems/README.md)。**M1（用户认证与权限管理）** 与 **M2（课程管理、成员、知识点、任务、实时学情、归档快照、趋势、待关注线索与受控导出）** 已完成；**M3（课程级 RAG）** 已启动，E02 动态模型接入、密钥保护及调用记录（#96）落地模型迁移 `V023–V024`，全仓迁移范围 `sql/migrations/V001–V024`。已移除全部预览认证与 `VITE_ENABLE_DEV_AUTH` 并完成生产环境隔离。

## 技术栈

| 端 / 组件 | 选型 |
| --- | --- |
| JDK / 后端框架 | JDK `21 LTS` + Spring Boot `4.1.2`（经典 RuoYi 四模块） |
| ORM / 数据库 / 向量库 | MyBatis-Plus `3.5.18.1` + PostgreSQL + `pgvector`（`sql/00_init_extensions.sql` 启用扩展，Flyway 管理 `sql/migrations/V001–V024`） |
| 缓存 / 认证 | Redis + Redisson `4.8.0` + Spring Security（Opaque 双令牌、跨端隔离、原子轮换与重用检测，默认 fail-closed） |
| API 文档 | Springdoc OpenAPI `3.2.0` + Knife4j `4.5.0` |
| AI / RAG | 官方 `org.springframework.ai` `2.0.4`（仅 OpenAI 兼容 Chat/Embedding 客户端，无 Starter/自动装配）+ `pgvector` |
| Web 端（`web/`） | Vue 3 + Vite + TypeScript + Pinia + Vue Router + Tailwind CSS v4 + `shadcn-vue` |
| 学生端（`mobile/`） | `unibest`（`uni-app` + Vue 3 + TypeScript + Vite 5 + UnoCSS + Pinia + WotUI v2） |

## 目录结构

```text
learnloop/
├── README.md                 # 项目简介与导航
├── AGENTS.md                 # AI 协作代理入口与红线索引
├── CLAUDE.md                 # 指向 AGENTS.md 与 LESSONS.md
├── LESSONS.md                # 开发踩坑与经验沉淀（动态错题本）
├── GLOSSARY.md               # 领域术语表
├── sql/
│   ├── 00_init_extensions.sql  # 启用 pgvector 扩展与审计字段约定
│   └── migrations/             # Flyway 版本化迁移脚本（见 docs/subsystems/README.md）
├── docs/
│   ├── code-standards.md     # 编码规范、提交规范与验收清单
│   ├── adr/                  # 架构决策记录（ADR）
│   ├── agents/               # 协作代理约定（Issue、标签与领域文档）
│   └── subsystems/           # 子系统设计契约（单一事实来源）
│       ├── README.md
│       ├── auth-permission.md
│       ├── auth-database.md
│       ├── auth-api.md
│       ├── auth-security.md
│       ├── auth-acceptance.md
│       ├── course-loop.md
│       ├── rag-pipeline.md
│       ├── agent-workflow.md
│       └── api-contract.md
├── backend/                  # 经典 RuoYi 四模块工程化底座
│   ├── pom.xml               # 父 POM：统一依赖版本与构建插件
│   ├── learnloop-common/     # CommonResult / ServiceException / ErrorCode / Page* / BaseEntity
│   ├── learnloop-framework/  # Web / Swagger / MyBatis-Plus / Redis / Security / 全局异常 / @ss
│   ├── learnloop-system/     # system（M1 认证/会话/审计/初始化）、infra（头像）、course（M2 课程/成员/知识点/任务/学情/导出）及 ai 预留分层
│   └── learnloop-admin/      # LearnLoopApplication / HealthController / Web & Mobile 控制器
├── web/                      # 教师与管理员端脚手架（Vue 3 + Vite + TypeScript + shadcn-vue）
└── mobile/                   # 学生端脚手架（unibest / uni-app + Vue 3 + UnoCSS + WotUI）
```

## 文档导航

- 编码规范与验收清单：[docs/code-standards.md](docs/code-standards.md)
- 子系统设计参考：[docs/subsystems/README.md](docs/subsystems/README.md)
- AI 协作入口：[AGENTS.md](AGENTS.md)
- 踩坑记录：[LESSONS.md](LESSONS.md)

## 开发环境要求

| 工具 / 组件 | 要求说明 | 依据 |
| --- | --- | --- |
| JDK | `21`（强制目标版本，`maven.compiler` `source`/`target`/`release` 均为 `21`） | `backend/pom.xml` |
| Maven | 使用仓库内置 Maven Wrapper（`backend/mvnw.cmd` / `backend/mvnw`，自动下载 Maven `3.10.2`），无需全局预装 | `backend/.mvn/wrapper/maven-wrapper.properties` |
| Node.js | 后端独立运行不需要 Node；Web 端支持 `^22.22.2 || ^24.15.0 || >=26.0.0`（推荐与 CI 一致使用 `24`），学生端 `>=20` | `web/package.json`、`mobile/package.json`、`.github/workflows/web-ci.yml` |
| pnpm | `>=9`（Web 端锁定 `packageManager: pnpm@12.14.0`；学生端 `preinstall` 强制使用 pnpm） | `web/package.json`、`mobile/package.json` |
| PostgreSQL + `pgvector` | 仓库 `docker-compose.yml` 与 CI 使用 `pgvector/pgvector:pg17`；需启用 `vector` 扩展 | `docker-compose.yml`、`sql/00_init_extensions.sql` |
| Redis | 仓库 `docker-compose.yml` 与 CI 使用 `redis:7-alpine` | `docker-compose.yml`、`.github/workflows/backend-ci.yml` |
| Docker Compose | 可选，用于一键启动本地 PostgreSQL + `pgvector` 与 Redis | `docker-compose.yml` |

## 本地基础设施启动

### 方式一：使用 Docker Compose（推荐）

仓库根目录的 [docker-compose.yml](docker-compose.yml) 提供两个服务：

| 服务名 | 容器名 | 镜像 | 默认宿主端口 | 数据卷 |
| --- | --- | --- | --- | --- |
| `postgres` | `learnloop-postgres` | `pgvector/pgvector:pg17` | `5434`（映射容器 `5432`） | `learnloop-pgdata` |
| `redis` | `learnloop-redis` | `redis:7-alpine` | `6379`（映射容器 `6379`） | `learnloop-redisdata` |

```powershell
# 方式 A：默认配置启动（不创建 .env，docker-compose.yml 默认 POSTGRES_PASSWORD=learnloop_dev_only）
docker compose up -d

# 方式 B：自定义配置启动（先确认根目录尚无 .env，避免覆盖已有配置；修改其中的 POSTGRES_PASSWORD 等值后再启动）
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
docker compose up -d
```

- `sql/00_init_extensions.sql` 以只读方式挂载至 `/docker-entrypoint-initdb.d/00_init_extensions.sql:ro`，**仅在首次创建数据库数据卷时自动执行**（启用 `pgvector` 扩展）。
- 若数据库数据卷已存在或升级后需补执行扩展脚本，可手动运行：`psql -h 127.0.0.1 -p 5434 -U learnloop -d learnloop -f sql/00_init_extensions.sql`。

### 方式二：自备 PostgreSQL 与 Redis

若不使用 Docker Compose，请确保本地 PostgreSQL 已安装 `pgvector` 扩展并手动执行 `sql/00_init_extensions.sql`，同时启动 Redis，再通过下方环境变量覆盖连接地址与端口。

## 环境变量说明

根目录 `.env` 文件供 **Docker Compose** 自动读取；**Spring Boot 不会自动读取根目录 `.env`**，启动后端 JAR 时需通过 shell 环境变量或命令行参数传入。

### 基础设施与后端变量

| 变量名 | 读取方 | 默认值（实际来源） | 说明 |
| --- | --- | --- | --- |
| `POSTGRES_DB` | Docker Compose | `learnloop` | 容器首次初始化数据库名 |
| `POSTGRES_USER` | Docker Compose | `learnloop` | 容器首次初始化用户名 |
| `POSTGRES_PASSWORD` | Docker Compose | `learnloop_dev_only`（`docker-compose.yml`）；`change_me_local_dev_only`（`.env.example`） | 容器首次初始化密码；需与后端 `DB_PASSWORD` 保持一致 |
| `POSTGRES_PORT` | Docker Compose | `5434` | 宿主机映射 PostgreSQL 端口 |
| `DB_URL` | Spring Boot | `jdbc:postgresql://127.0.0.1:5434/learnloop` | JDBC 连接串 |
| `DB_USERNAME` | Spring Boot | `learnloop` | 数据库用户名 |
| `DB_PASSWORD` | Spring Boot | 空串（`application.yaml`）；`change_me_local_dev_only`（`.env.example`） | 数据库密码，无硬编码默认密码 |
| `REDIS_HOST` | Spring Boot | `127.0.0.1` | Redis 主机 |
| `REDIS_PORT` | Docker Compose / Spring Boot | `6379` | Redis 端口 |
| `REDIS_DATABASE` | Spring Boot | `0` | Redis 逻辑库编号 |
| `SPRING_DATA_REDIS_PASSWORD` | Spring Boot | 未配置（省略） | Redis 有密码时通过该环境变量传入（避免在 YAML 写空串触发 Redisson `AUTH`） |
| `AVATAR_STORAGE_DIR` | Spring Boot | `${user.home}/.learnloop/avatars` | `learnloop.avatar.storage-dir`，服务账号独占的可写私有目录。单机部署时持久挂载，与数据库一同备份，不配置静态映射 |
| `SERVER_PORT` | Spring Boot | `8080` | 后端 HTTP 服务端口 |
| `LEARNLOOP_BOOTSTRAP_ADMIN_USERNAME` | Spring Boot | 未配置（按需） | 首次启动无正式独立管理员时初始化部署管理员用户名 |
| `LEARNLOOP_BOOTSTRAP_ADMIN_PASSWORD` | Spring Boot | 未配置（按需） | 首次启动部署管理员密码（须符合密码策略：>=15 字符、<=72 字节） |
| `LEARNLOOP_COURSE_INVITATION_SECRET` | Spring Boot | 开发占位值，生产必填 | [邀请码校验密钥](docs/subsystems/course-security.md#邀请码保护)，至少 32 字节，所有实例一致 |
| `LEARNLOOP_DEMO_ENABLED` | Spring Boot（仅 `dev`/`test` 且不含 `prod`） | `false` | 开发/测试环境可选加载虚构师生及 C1–C4 课程与成员；`prod` 强制为 `false`（开启直接拒绝启动） |
| `LEARNLOOP_DEMO_PASSWORD` | Spring Boot（仅 `dev`/`test` 且不含 `prod`） | 未配置（启用时必填） | 演示账号初始密码（无硬编码默认密码，须满足密码策略：>=15 字符、<=72 字节） |
| `LEARNLOOP_AUTH_COOKIE_SECURE` | Spring Boot | `false`（`prod` 锁定 `true`） | Refresh Cookie `Secure` 属性；`prod` 下设为 `false` 将拒绝启动 |
| `LEARNLOOP_AUTH_COOKIE_SAME_SITE` | Spring Boot | `Lax` | Refresh Cookie `SameSite` 属性 |
| `LEARNLOOP_REQUIRE_HTTPS` | Spring Boot | `false`（`prod` 锁定 `true`） | 是否强制 HTTPS（配合 `server.forward-headers-strategy: framework`）；`prod` 不可关闭 |
| `LEARNLOOP_SWAGGER_ENABLED` | Spring Boot | `true`（`prod` 锁定 `false`） | 是否开放 Swagger / Knife4j / `/v3/api-docs`；关闭时统一返回 HTTP `404` |
| `LEARNLOOP_TRUSTED_ORIGINS` | Spring Boot（`prod` 必填） | 开发态 `localhost:5173/9000`；`prod` 无默认值 | Cookie 会话可信 `Origin` 列表（逗号分隔，`prod` 必须为明确 `https://` 来源且禁 `*`/环回） |
| `LEARNLOOP_CORS_ALLOWED_ORIGINS` | Spring Boot（`prod` 必填） | 开发态 `localhost:5173/9000`；`prod` 无默认值 | CORS 允许来源列表（逗号分隔，`prod` 必须为明确 `https://` 来源且禁 `*`/环回） |
| `LEARNLOOP_AI_MASTER_KEYS` | Spring Boot | 空（未配置时关闭模型凭据加解密能力，不阻止启动） | 模型 API Key 主密钥环，`v2:<base64 32B>,v1:<base64 32B>` 逗号分隔；禁止写入日志、仓库或前端。缺失/非法只关闭模型凭据加解密能力（REPLACE 与带旧凭据 KEEP 返回 `300306`），不影响启动、非 AI 功能与已批准本地免密目标（CLEAR/免密 KEEP） |
| `LEARNLOOP_AI_ACTIVE_KEY_VERSION` | Spring Boot | `v1` | 新加密使用的密钥版本，必须存在于主密钥环 |
| `LEARNLOOP_AI_APPROVED_TARGETS` | Spring Boot | 空（拒绝所有模型目标） | 部署方批准的模型目标（规范化 origin + 可选路径前缀，逗号分隔），用于保存、测试与外呼校验；`prod` 仅允许 HTTPS 非环回地址且禁止 `*`/userinfo/query/fragment |
| `LEARNLOOP_AI_ALLOW_LOCAL_TARGETS` | Spring Boot | `false` | 仅非生产可设为 `true`，允许白名单内显式本地/私网目标使用 `http` 及免密；`prod` 强制为 `false`，设为 `true` 拒绝启动 |
| `LEARNLOOP_AI_DRAIN_TIMEOUT` | Spring Boot | `PT30S` | 模型热切换时旧客户端排空等待上限（ISO-8601 Duration），超时强制关闭并取消在途 |
| `SPRING_PROFILES_ACTIVE` | Spring Boot | 默认无 profile | 生产部署必须设为 `prod`（且禁止与 `dev`/`test` 混配） |

> **配置提示**：如需为后端配置 Redis 密码，请使用 `SPRING_DATA_REDIS_PASSWORD` 环境变量；同时注意 `.env.example` 中的数据库密码占位值与 `docker-compose.yml` 的回退默认值不同，本地启用 `.env` 时请确保 `POSTGRES_PASSWORD` 与 `DB_PASSWORD` 一致。

### 前端变量

| 变量名 | 适用端 | 说明 |
| --- | --- | --- |
| `VITE_API_BASE_URL` | `web/` | Axios 请求基础地址；留空时默认走 Vite 开发代理 `/api -> http://127.0.0.1:8080` |
| `VITE_SERVER_BASEURL` | `mobile/` | 非 H5 端或关闭代理时的后端基础地址；H5 开发态默认开启代理（`VITE_APP_PROXY_ENABLE=true`） |

> 预览登录开关 `VITE_ENABLE_DEV_AUTH` 及前端本地占位会话恢复逻辑已随 **#53** 彻底移除，所有环境（开发、测试、生产）均仅使用真实认证。

## 快速启动（后端）

Windows PowerShell：

```powershell
# 1. 编译、测试与打包
.\backend\mvnw.cmd -f backend/pom.xml test package

# 2. 传入数据库密码并启动服务（默认端口 8080）
#    - 若使用方式 A 默认配置启动：填写 learnloop_dev_only
#    - 若使用方式 B 自定义 .env 启动：填写 .env 中的 POSTGRES_PASSWORD（注意不要直接照抄占位值）
$env:DB_PASSWORD="learnloop_dev_only"
java -jar backend\learnloop-admin\target\learnloop-admin-1.0.0-SNAPSHOT.jar
```

Linux / macOS（`backend/mvnw` 在 Git 中权限为 `100644`，首次使用需添加执行权限）：

```sh
chmod +x backend/mvnw
./backend/mvnw -f backend/pom.xml test package
# 默认配置用 learnloop_dev_only；若使用自定义 .env，请替换为其中的 POSTGRES_PASSWORD
DB_PASSWORD="learnloop_dev_only" java -jar backend/learnloop-admin/target/learnloop-admin-1.0.0-SNAPSHOT.jar
```

启动后（开发态未激活 `prod` 时）可访问：
- 健康检查：`http://localhost:8080/api/health`
- OpenAPI JSON：`http://localhost:8080/v3/api-docs`
- Swagger UI：`http://localhost:8080/swagger-ui.html`
- Knife4j UI：`http://localhost:8080/doc.html`

> **生产模式启动（`--spring.profiles.active=prod`）**：必须传入 `LEARNLOOP_COURSE_INVITATION_SECRET`、强 `DB_PASSWORD`（禁止开发占位值）、HTTPS 域名 `LEARNLOOP_TRUSTED_ORIGINS` 与 `LEARNLOOP_CORS_ALLOWED_ORIGINS` 及按需初始化的 `LEARNLOOP_BOOTSTRAP_ADMIN_*`。生产部署**必须在可信反向代理处终结 TLS 并强制覆盖 `X-Forwarded-Proto`，后端端口不得直接暴露于公网**。生产环境默认强制 HTTPS（除 `/api/health` 探针外）、锁定 `Secure` Cookie、关闭 Swagger/Knife4j/webjars（统一返回 `404`）、关闭 SQL 调试日志（锁定 `NoLoggingImpl`）并禁止加载演示账号；违规配置会在连接数据库前 fail-fast 拒绝启动。
>
> **健康检查边界**：当前 `GET /api/health` 仅返回静态应用状态（`status: "UP"`、`service`、`timestamp`），只能证明 HTTP 服务可达，**不能**直接证明 PostgreSQL、`pgvector` 或 Redis 均工作正常。

## 快速启动（教师与管理员端 `web/`）

在 `web/` 目录下分别执行（`pnpm dev` 为常驻开发服务，请在独立终端运行）：

```powershell
# 1. 首次安装依赖
cd web
pnpm install

# 2. 启动开发服务（独立终端；默认 http://localhost:5173，代理 /api -> http://127.0.0.1:8080）
pnpm dev

# 3. 代码规范、格式检查、类型检查与单元测试
pnpm lint
pnpm format:check
pnpm type-check
pnpm test:unit

# 4. 生产构建（build 先执行 vue-tsc -b 再执行 vite build；build-only 仅执行打包）
pnpm build
pnpm build-only
```

> **真实认证说明**：后端已实现 `/api/web/auth/{login,refresh,logout,logout-all,me,change-required-password,cancel-password-change}`。Web 端已随 **#53** 移除全部本地预览登录、角色模拟与 `VITE_ENABLE_DEV_AUTH`，启动时无条件清理遗留的 `learnloop_web_access_token` 与 `learnloop_web_user`，仅使用内存态访问令牌与 HttpOnly Refresh Cookie 真实认证。

## 快速启动（学生端 `mobile/`）

在 `mobile/` 目录下分别执行（`pnpm dev:h5` 为常驻开发服务，请在独立终端运行）：

```powershell
# 1. 首次安装依赖
cd mobile
pnpm install

# 2. 启动 H5 开发服务（独立终端；默认 http://localhost:9000，代理 /api -> http://127.0.0.1:8080）
pnpm dev:h5

# 3. H5 生产构建（首次检出代码后须先执行一次以生成 src/types/*.d.ts、src/pages.json 与 src/manifest.json）
pnpm build:h5

# 4. 类型检查
pnpm type-check
```

> **真实认证说明**：后端已实现 `/api/mobile/auth/{login,refresh,logout,logout-all,me,change-required-password,cancel-password-change}`。学生端已随 **#53** 移除全部本地预览登录与 `VITE_ENABLE_DEV_AUTH`，启动时无条件清理遗留的 `learnloop_mobile_access_token` 与 `learnloop_mobile_user`，仅使用内存态访问令牌与 HttpOnly Refresh Cookie 真实认证。

## 当前状态

- [x] 开题报告与文献综述整理
- [x] 根目录文档与 `docs/` 骨架搭建
- [x] `backend/` 经典 RuoYi 四模块工程化底座（`common` / `framework` / `system` 空骨架 / `admin` 启动入口与健康检查）
- [x] `sql/00_init_extensions.sql` 启用 `pgvector` 扩展
- [x] `web/` 教师与管理员端脚手架与真实认证（M1.1）
- [x] `mobile/` 学生端脚手架与真实认证/H5 会话恢复（M1.1）
- [x] M1.1 数据库迁移与真实认证链路（Issues #30–#38，`sql/migrations/V001–V005`）
- [x] M1.2 用户与权限管理、个人资料（Issues #39–#46）
- [x] M1.3 批量开户、头像、会话/审计管理、清理与移除预览认证（Issues #47–#53，`V006`）
- [x] M2 课程业务（M2.1–M2.4，Issues #71–#81，`V007–V022`）：课程/成员/邀请码、知识点、任务/进度、实时学情、归档快照与升级补建、趋势、待关注线索与受控四表导出
- [ ] 后续 RAG 问答与师生 Agent 业务表结构及接口实现

### Web 工程化改进计划

以下任务承接 [Web 脚手架 #16](https://github.com/ska1lab/learnloop/issues/16)。优先处理 P0，P1 在业务页面大规模开发前完成，P2 随业务接入。当前可用命令见[验收清单](docs/code-standards.md#验收清单acceptance-criteria)。

| 任务 | 优先处理 | 后续工作 |
| --- | --- | --- |
| [#20 类型检查与持续集成](https://github.com/ska1lab/learnloop/issues/20)（已完成） | 已将 `type-check` 改为 `vue-tsc -b` 覆盖应用与 Vite/Vitest 配置 | 已补齐 ESLint/Prettier、`pre-commit`、Vitest 和 Web CI |
| [#21 预览登录与会话](https://github.com/ska1lab/learnloop/issues/21)（已完成，#53 已彻底移除预览） | 已统一 `session.ts` 会话存取与基于令牌比对的并发 401 去重处理 | #53 已彻底移除预览登录、角色模拟与 `VITE_ENABLE_DEV_AUTH`，仅保留真实认证与历史键启动清理 |
| [#22 API 契约与异常处理](https://github.com/ska1lab/learnloop/issues/22) | P0 校验响应结构、空值和健康检查数据 | P1 区分取消、超时、网络和业务错误 |
| [#23 路由与导航](https://github.com/ska1lab/learnloop/issues/23) | P1 统一路由元数据类型和导航入口 | P2 补齐 404 与权限、页面加载失败提示 |

M1 全部 24 个子任务（#30–#53，含双端真实认证、用户/权限管理、批量开户、受控头像、会话/审计管理、留存清理与移除预览认证）已按[认证契约](docs/subsystems/auth-permission.md)完成实现；M2 课程业务（M2.1–M2.4，Issues #71–#81）已按[课程子系统文档](docs/subsystems/README.md)实现并通过阶段验收，后续 RAG 与 Agent 业务待实现。新增业务接口时按领域组织 API 与类型，出现重复逻辑再提取组合式函数。

## 协作工作流

- 克隆仓库后启用提交信息校验 hook：`git config core.hooksPath .githooks`
- 开发流程遵循 **Issue → 功能分支 → PR**（模板位于 `.github/`），提交信息规范见 [docs/code-standards.md](docs/code-standards.md)。
