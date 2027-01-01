# LearnLoop

基于检索增强生成（RAG）与智能体（Agent）的课程智能教学辅助平台（本科毕业设计）。

围绕“**任务发布 — 学习执行 — 评价反馈 — 计划调整**”教学闭环，提供三端协作能力：

- **学生端（`mobile/`）**：`uni-app` + Vue 3 + TypeScript + Vite + UnoCSS + Pinia + WotUI（基于 `skiyee/unibest` 工程化脚手架搭建，对应后端 `/api/mobile/**`）。
- **教师与管理员端（`web/`）**：Vue 3 + Vite + TypeScript + `shadcn-vue`（对应后端 `/api/web/**`）。
- **统一后端（`backend/`）**：经典 RuoYi 四模块工程化底座（Spring Boot `4.1.2` + JDK `21` + PostgreSQL/`pgvector`）。

> **当前阶段**：各里程碑进度与迁移版本的单一事实来源见 [docs/subsystems/README.md](docs/subsystems/README.md)。M1–M4 以及 M5.1–M5.5（含 5B/5C/5D 与 5A 检索优化 #176）已完成并合入 `main`；**M5.6（#168）** 已按**已纳入 #176 合入后的 main 基线**（`a0c71c4cde3def4e5d7ced24e198823b6d2c9caf`）完成 6A 部署复现与 6B 三端回归、答辩验收归档，脱敏证据见 [docs/subsystems/evidence/issue-168.json](docs/subsystems/evidence/issue-168.json)。全仓迁移范围为 `sql/migrations/V001–V040`（共 40 个版本，由 Flyway 单一来源维护并打包进 JAR）。已移除全部预览认证与 `VITE_ENABLE_DEV_AUTH` 并完成生产环境隔离。
>
> **性能结论单列**：历史 J03 五万切片检索性能仍未达标（#157 4E 原流程 P95 = 2,761.76 ms > 1,500 ms），该历史记录保持不变；#176 仅将 `searchTopK` 调整为窄行有序 Top-K 后按主键回连引用列，并完成等价/隔离验证（未新增迁移、API 或索引变更），不改写 J03 历史结论。其余安全、人工确认、功能验收与本次 6A/6B 结果见 [evidence/issue-168.json](docs/subsystems/evidence/issue-168.json)。

## 技术栈

| 端 / 组件 | 选型 |
| --- | --- |
| JDK / 后端框架 | JDK `21 LTS` + Spring Boot `4.1.2`（经典 RuoYi 四模块） |
| ORM / 数据库 / 向量库 | MyBatis-Plus `3.5.18.1` + PostgreSQL `17` + `pgvector`（`sql/00_init_extensions.sql` 启用扩展，Flyway 管理 `sql/migrations/V001–V040`） |
| 缓存 / 认证 | Redis `7` + Redisson `4.8.0` + Spring Security（Opaque 双令牌、跨端隔离、原子轮换与重用检测，默认 fail-closed） |
| API 文档 | Springdoc OpenAPI `3.2.0` + Knife4j `4.5.0`（`prod` 锁定关闭） |
| AI / RAG | 官方 `org.springframework.ai` `2.0.4`（仅 OpenAI 兼容 Chat/Embedding 客户端，无 Starter/自动装配）+ `pgvector` 精确余弦检索 |
| 离线评测 | `evals/rag`、`evals/agent`：Python `3.11+`，仅标准库，无第三方依赖 |
| Web 端（`web/`） | Vue 3 + Vite + TypeScript + Pinia + Vue Router + Tailwind CSS v4 + `shadcn-vue` |
| 学生端（`mobile/`） | `unibest`（`uni-app` + Vue 3 + TypeScript + Vite 5 + UnoCSS + Pinia + WotUI v2；仅运行与验收 H5） |

## 目录结构

```text
learnloop/
├── README.md                 # 项目简介、部署复现、清理与验证入口
├── AGENTS.md                 # AI 协作代理入口与红线索引
├── CLAUDE.md                 # 指向 AGENTS.md 与 LESSONS.md
├── LESSONS.md                # 开发踩坑与经验沉淀（动态错题本）
├── GLOSSARY.md               # 领域术语表
├── sql/
│   ├── 00_init_extensions.sql  # 启用 pgvector 扩展与审计字段约定
│   └── migrations/             # Flyway 版本化迁移脚本 V001–V040
├── scripts/
│   └── smoke-jar.ps1         # 打包 JAR 冒烟（空库迁移、重复启动幂等、prod fail-fast、密钥扫描）
├── evals/
│   ├── rag/                  # M3 离线评测包与人工评分工作台（仅标准库）
│   └── agent/                # M4 离线 Agent/学习计划评测包（仅标准库）
├── docs/
│   ├── code-standards.md     # 编码规范、提交规范与验收清单
│   ├── adr/                  # 架构决策记录（ADR）
│   ├── agents/               # 协作代理约定（Issue、标签与领域文档）
│   └── subsystems/           # 子系统设计契约（单一事实来源）
│       ├── README.md
│       ├── evidence/         # 各阶段脱敏验收证据（不含凭据、原始对话或私人资料）
│       └── ...               # auth / course / rag / agent / m5 设计文档
├── backend/                  # 经典 RuoYi 四模块工程化底座
│   ├── pom.xml               # 父 POM：统一依赖版本与构建插件
│   ├── learnloop-common/     # CommonResult / ServiceException / ErrorCode / Page* / BaseEntity
│   ├── learnloop-framework/  # Web / Swagger / MyBatis-Plus / Redis / Security / 全局异常 / @ss
│   ├── learnloop-system/     # system（认证/会话/审计/初始化）、infra、course、ai（模型/索引/RAG/Agent）
│   └── learnloop-admin/      # LearnLoopApplication / HealthController / Web & Mobile 控制器
├── web/                      # 教师与管理员端（Vue 3 + Vite + TypeScript + shadcn-vue）
└── mobile/                   # 学生端 H5（unibest / uni-app + Vue 3 + UnoCSS + WotUI）
```

## 文档导航

- 编码规范与验收清单：[docs/code-standards.md](docs/code-standards.md)
- 子系统设计与里程碑进度：[docs/subsystems/README.md](docs/subsystems/README.md)
- 本次 M5.6 部署复现与回归证据：[docs/subsystems/evidence/issue-168.json](docs/subsystems/evidence/issue-168.json)
- AI 协作入口：[AGENTS.md](AGENTS.md)
- 踩坑记录：[LESSONS.md](LESSONS.md)

## 开发环境要求

| 工具 / 组件 | 要求说明 | 依据 |
| --- | --- | --- |
| JDK | `21`（强制目标版本，`maven.compiler` `source`/`target`/`release` 均为 `21`） | `backend/pom.xml` |
| Maven | 使用仓库内置 Maven Wrapper（`backend/mvnw.cmd` / `backend/mvnw`，自动下载 Maven `3.10.2`），无需全局预装 | `backend/.mvn/wrapper/maven-wrapper.properties` |
| Node.js | 后端独立运行不需要 Node；Web 端与学生端均支持 `^22.22.2 \|\| ^24.15.0 \|\| >=26.0.0`（推荐与 CI 一致使用 `24`） | `web/package.json`、`mobile/package.json`、`.github/workflows/web-ci.yml` |
| pnpm | `>=9`（Web 端锁定 `packageManager: pnpm@12.14.0`；学生端 `preinstall` 强制使用 pnpm） | `web/package.json`、`mobile/package.json` |
| Python | `3.11+`（仅运行 `evals/rag`、`evals/agent` 离线校验与单元测试时需要，无第三方依赖） | `evals/rag/README.md`、`evals/agent/README.md` |
| PostgreSQL + `pgvector` | 仓库 `docker-compose.yml` 与 CI 使用 `pgvector/pgvector:pg17`，需启用 `vector` 扩展 | `docker-compose.yml`、`sql/00_init_extensions.sql` |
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
- 共享环境（如答辩演示机或多人共用容器）请**为本轮验证新建独立数据库、独立 Redis 逻辑库与 key 前缀**，不要删除、重建或修改共享 `learnloop` 主库，也不要停止/重启其他任务正在使用的容器。

### 方式二：自备 PostgreSQL 与 Redis

若不使用 Docker Compose，请确保本地 PostgreSQL 已安装 `pgvector` 扩展并手动执行 `sql/00_init_extensions.sql`，同时启动 Redis，再通过下方环境变量覆盖连接地址与端口。

## 环境变量说明

根目录 `.env` 文件供 **Docker Compose** 自动读取；**Spring Boot 不会自动读取根目录 `.env`**，启动后端 JAR 时需通过 shell 环境变量或命令行参数传入。`.env.example` 仅保存占位值；**禁止提交真实数据库密码、模型密钥、演示密码、`.env.local`、原始对话或私人资料**到仓库、日志或证据文件。

> 本机使用的 `.env.local` 仅作为未提交的只读密码来源：加载到进程环境后立即丢弃，不打印、不复制到工作区或证据。`LEARNLOOP_AI_MASTER_KEYS` 缺失时系统按下方约定关闭凭据加解密能力，不阻止启动。

### 基础设施、存储与安全

| 变量名 | 默认值（实际来源） | 说明 |
| --- | --- | --- |
| `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD` / `POSTGRES_PORT` | `learnloop` / `learnloop` / `learnloop_dev_only` / `5434` | Docker Compose 首次初始化数据库使用；密码需与后端 `DB_PASSWORD` 一致 |
| `DB_URL` | `jdbc:postgresql://127.0.0.1:5434/learnloop` | Spring Boot JDBC 连接串；隔离验证可指向独立数据库 |
| `DB_USERNAME` | `learnloop` | 数据库用户名 |
| `DB_PASSWORD` | 空串（`application.yaml`）；`change_me_local_dev_only`（`.env.example`） | 数据库密码，无硬编码默认密码；`prod` 禁止占位值 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_DATABASE` | `127.0.0.1` / `6379` / `0` | Redis 连接与逻辑库；共享 Redis 时请设置独立逻辑库及 key 前缀 |
| `SPRING_DATA_REDIS_PASSWORD` | 未配置 | Redis 有密码时通过该环境变量传入（避免空串触发 Redisson `AUTH`） |
| `SERVER_PORT` | `8080` | 后端 HTTP 端口 |
| `SPRING_PROFILES_ACTIVE` | 默认无 profile | 生产部署必须为 `prod`（禁止与 `dev`/`test` 混配，否则拒绝启动） |
| `AVATAR_STORAGE_DIR` | `${user.home}/.learnloop/avatars` | 头像私有存储目录；服务账号独占可写，单机部署持久挂载并随库备份 |
| `MATERIAL_STORAGE_DIR` | `${user.home}/.learnloop/materials` | 课程资料私有存储目录；应使用独立可写目录并纳入备份与清理 |
| `SPRING_APPLICATION_JSON` | 未配置 | 可覆盖 `learnloop.redis.key-prefix`、`learnloop.auth.trusted-origins`、`learnloop.web.cors.allowed-origin-patterns` 等嵌套配置；隔离验证建议 key 前缀如 `ll:168:test:` |

### AI 模型、出站安全与留存

| 变量名 | 默认值 | 说明 |
| --- | --- | --- |
| `LEARNLOOP_AI_MASTER_KEYS` | 空 | 模型 API Key 主密钥环（`v2:<base64 32B>,v1:<base64 32B>`）。**缺失/非法只关闭凭据加解密能力**，不影响启动、非 AI 功能与已批准本地免密目标；带旧凭据 KEEP 或 `REPLACE + apiKey` 返回业务码 `300306` 且不落库。禁止写入日志、仓库或前端 |
| `LEARNLOOP_AI_ACTIVE_KEY_VERSION` | `v1` | 新加密使用的密钥版本，必须存在于主密钥环 |
| `LEARNLOOP_AI_APPROVED_TARGETS` | 空（拒绝所有模型目标） | 部署方批准的模型目标（origin + 可选路径前缀，逗号分隔）；保存、测试与外呼均校验。`prod` 仅允许 `https://` 非环回地址且禁止 `*`/userinfo/query/fragment |
| `LEARNLOOP_AI_ALLOW_LOCAL_TARGETS` | `false` | 仅非生产可设为 `true`，允许白名单内显式本地/私网目标使用 `http` 与免密。`prod` 强制 `false`，设为 `true` 拒绝启动 |
| `LEARNLOOP_AI_DRAIN_TIMEOUT` | `PT30S` | 模型热切换时旧客户端排空等待上限 |
| `LEARNLOOP_AI_RETENTION_ENABLED` / `LEARNLOOP_AI_RETENTION_CRON` / `LEARNLOOP_AI_RETENTION_ZONE` | `true` / `0 30 3 * * *` / `UTC` | AI 调用记录与索引任务留存清理开关、计划、时区 |
| `LEARNLOOP_AI_INVOCATION_LOG_RETENTION` / `LEARNLOOP_AI_INDEX_JOB_RETENTION` | `P90D` / `P90D` | 调用记录与索引任务保留时长 |
| `LEARNLOOP_AI_RETENTION_BATCH_SIZE` / `LEARNLOOP_AI_RETENTION_MAX_BATCHES_PER_RUN` | `100` / `20` | 每批数量与单次最多批数 |

### 资料存储、索引与课程问答

| 变量名 | 默认值 | 说明 |
| --- | --- | --- |
| `LEARNLOOP_MATERIAL_DEFAULT_QUOTA_BYTES` | `2147483648` | 单门课程默认资料配额（2 GiB） |
| `LEARNLOOP_MATERIAL_TRASH_RETENTION` / `LEARNLOOP_MATERIAL_ORPHAN_RETENTION` / `LEARNLOOP_MATERIAL_ACCESS_LOG_RETENTION` / `LEARNLOOP_MATERIAL_IDEMPOTENCY_RETENTION` | `P30D` / `PT24H` / `P90D` / `PT24H` | 回收站、孤儿文件、访问日志与幂等记录保留时长 |
| `LEARNLOOP_MATERIAL_MAINTENANCE_ENABLED` / `LEARNLOOP_MATERIAL_MAINTENANCE_CRON` / `LEARNLOOP_MATERIAL_MAINTENANCE_ZONE` / `LEARNLOOP_MATERIAL_MAINTENANCE_BATCH_SIZE` / `LEARNLOOP_MATERIAL_MAINTENANCE_MAX_BATCHES_PER_RUN` | `true` / `0 15 3 * * *` / `UTC` / `100` / `20` | 资料维护清理开关、计划、时区与批量 |
| `LEARNLOOP_INDEXING_ENABLED` | `true` | 课程资料索引任务开关 |
| `LEARNLOOP_INDEXING_POLL_INTERVAL` / `LEARNLOOP_INDEXING_LEASE` / `LEARNLOOP_INDEXING_RENEW` / `LEARNLOOP_INDEXING_BUDGET` | `PT2S` / `PT120S` / `PT30S` / `PT30M` | 轮询、租约、续租与单任务预算 |
| `LEARNLOOP_INDEXING_GLOBAL_CONCURRENCY` / `LEARNLOOP_INDEXING_PER_COURSE_CONCURRENCY` / `LEARNLOOP_INDEXING_WORKER_POOL` | `2` / `1` / `4` | 全局并发、单课并发与工作池 |
| `LEARNLOOP_INDEXING_RETRY_DELAY_1` / `LEARNLOOP_INDEXING_RETRY_DELAY_2` / `LEARNLOOP_INDEXING_MAX_TASK_RETRIES` / `LEARNLOOP_INDEXING_BATCH_SIZE` | `PT30S` / `PT120S` / `2` / `16` | 重试退避、任务重试上限与向量批大小 |
| `LEARNLOOP_QA_ENABLED` / `LEARNLOOP_QA_POLL_INTERVAL` / `LEARNLOOP_QA_TURN_BUDGET` | `true` / `PT1S` / `PT180S` | 课程问答开关、轮询间隔与单轮预算 |
| `LEARNLOOP_QA_MAX_TURNS_PER_CONVERSATION` / `LEARNLOOP_QA_PER_USER_CONCURRENCY` / `LEARNLOOP_QA_PER_USER_PER_MINUTE` / `LEARNLOOP_QA_PER_USER_PER_DAY` | `50` / `2` / `10` / `100` | 会话轮数上限、单用户并发与限流 |
| `LEARNLOOP_QA_GLOBAL_QUEUE_CAPACITY` / `LEARNLOOP_QA_GLOBAL_CONCURRENCY` / `LEARNLOOP_QA_WORKER_POOL` | `200` / `8` / `8` | 全局队列、并发与工作池 |
| `LEARNLOOP_QA_DEFAULT_THRESHOLD` / `LEARNLOOP_QA_RETRIEVAL_TOP_K` / `LEARNLOOP_QA_MAX_EVIDENCE` / `LEARNLOOP_QA_MAX_EVIDENCE_PER_MATERIAL` / `LEARNLOOP_QA_SINGLE_MATERIAL_MAX_EVIDENCE` | `0.50` / `12` / `5` / `3` / `5` | 默认相似度阈值、候选与证据上限 |
| `LEARNLOOP_QA_EVIDENCE_TOKEN_BUDGET` / `LEARNLOOP_QA_MAX_HISTORY_TURNS` / `LEARNLOOP_QA_HISTORY_TOKEN_BUDGET` | `4000` / `3` / `1500` | 证据与历史上下文预算 |
| `LEARNLOOP_QA_DELETED_CONVERSATION_RETENTION` / `LEARNLOOP_QA_RETRIEVAL_DIAGNOSTIC_PER_MINUTE` | `P30D` / `20` | 已删除会话保留时长与诊断限流 |
| `LEARNLOOP_QA_MAINTENANCE_ENABLED` / `LEARNLOOP_QA_MAINTENANCE_CRON` / `LEARNLOOP_QA_MAINTENANCE_ZONE` / `LEARNLOOP_QA_MAINTENANCE_BATCH_SIZE` / `LEARNLOOP_QA_MAINTENANCE_MAX_BATCHES_PER_RUN` | `true` / `0 45 3 * * *` / `UTC` / `100` / `20` | 问答留存维护清理配置 |

### 课程导入、认证与 Agent

| 变量名 | 默认值 | 说明 |
| --- | --- | --- |
| `LEARNLOOP_COURSE_KNOWLEDGE_IMPORT_MAX_FILE_BYTES` / `LEARNLOOP_COURSE_KNOWLEDGE_IMPORT_MAX_ROWS` / `LEARNLOOP_COURSE_KNOWLEDGE_IMPORT_MAX_UNCOMPRESSED_BYTES` | `5242880` / `500` / `67108864` | 知识点导入限制 |
| `LEARNLOOP_COURSE_STUDENT_IMPORT_MAX_FILE_BYTES` / `LEARNLOOP_COURSE_STUDENT_IMPORT_MAX_ROWS` / `LEARNLOOP_COURSE_STUDENT_IMPORT_MAX_UNCOMPRESSED_BYTES` | `5242880` / `1000` / `67108864` | 学生名单导入限制 |
| `LEARNLOOP_COURSE_STUDENT_LOOKUP_MAX` / `LEARNLOOP_COURSE_STUDENT_LOOKUP_WINDOW` | `30` / `PT1M` | 学生查询限流 |
| `LEARNLOOP_COURSE_INVITATION_SECRET` | 内置开发占位值（仅非生产） | 邀请码 HMAC 密钥，至少 32 字节且所有实例一致；`prod` 必填 |
| `LEARNLOOP_COURSE_INVITATION_DEFAULT_VALID_SECONDS` | `604800` | 邀请码默认有效期（允许值固定 `86400`/`604800`/`2592000`） |
| `LEARNLOOP_COURSE_INVITATION_ACCOUNT_MAX_FAILURES` / `LEARNLOOP_COURSE_INVITATION_ACCOUNT_WINDOW` / `LEARNLOOP_COURSE_INVITATION_IP_MAX_FAILURES` / `LEARNLOOP_COURSE_INVITATION_IP_WINDOW` | `10` / `PT10M` / `60` / `PT10M` | 邀请码失败限流 |
| `LEARNLOOP_AUTH_COOKIE_SECURE` / `LEARNLOOP_AUTH_COOKIE_SAME_SITE` | `false` / `Lax` | Refresh Cookie 属性；`prod` 锁定 `Secure=true`，设为 `false` 拒绝启动 |
| `LEARNLOOP_TRUSTED_ORIGINS` / `LEARNLOOP_CORS_ALLOWED_ORIGINS` | 开发态默认 `localhost:5173/9000`；`prod` 无默认值，必填 | `application-prod.yaml` 引用的可信 Origin 与 CORS 来源（逗号分隔）；`prod` 必须为明确 `https://` 来源且禁 `*`/环回 |
| `LEARNLOOP_REQUIRE_HTTPS` | `false`（`prod` 锁定 `true`） | 是否强制 HTTPS（`/api/health` 豁免）；`prod` 不可关闭 |
| `LEARNLOOP_SWAGGER_ENABLED` | `true`（`prod` 锁定 `false`） | Swagger/Knife4j/`/v3/api-docs` 开关；关闭时统一返回 HTTP `404` |
| `LEARNLOOP_RETENTION_ENABLED` / `LEARNLOOP_RETENTION_CRON` / `LEARNLOOP_RETENTION_ZONE` / `LEARNLOOP_RETENTION_SESSION` / `LEARNLOOP_RETENTION_AUDIT_LOG` / `LEARNLOOP_RETENTION_BATCH_SIZE` / `LEARNLOOP_RETENTION_MAX_BATCHES_PER_RUN` | `true` / `0 30 3 * * *` / `UTC` / `P30D` / `P180D` / `500` / `20` | 会话与审计日志留存清理 |
| `LEARNLOOP_AGENT_ENABLED` | `true` | 师生 Agent 总开关（另有课程级 AI 设置） |
| `LEARNLOOP_AGENT_PER_USER_PER_MINUTE` / `LEARNLOOP_AGENT_PER_USER_CONCURRENCY` / `LEARNLOOP_AGENT_GLOBAL_CONCURRENCY` | `6` / `1` / `4` | Agent 限流与并发 |
| `LEARNLOOP_AGENT_RUN_TIMEOUT` / `LEARNLOOP_AGENT_MAX_TOOL_ROUNDS` / `LEARNLOOP_AGENT_MAX_TOOL_CALLS` / `LEARNLOOP_AGENT_MAX_EVIDENCE` / `LEARNLOOP_AGENT_DRAFT_TTL` / `LEARNLOOP_AGENT_MAX_REQUIREMENT_LENGTH` | `PT60S` / `3` / `4` / `8` / `PT24H` / `2000` | 单次运行、工具轮次/调用、证据、草案有效期与需求长度限制 |
| `LEARNLOOP_BOOTSTRAP_ADMIN_USERNAME` / `LEARNLOOP_BOOTSTRAP_ADMIN_PASSWORD` / `LEARNLOOP_BOOTSTRAP_ADMIN_REAL_NAME` / `LEARNLOOP_BOOTSTRAP_ADMIN_MUST_CHANGE_PASSWORD` | 空 / 空 / `平台管理员` / `false` | 首次启动无正式管理员时的部署管理员引导；密码须满足策略（>=15 字符、<=72 字节） |
| `LEARNLOOP_DEMO_ENABLED` / `LEARNLOOP_DEMO_PASSWORD` | `false` / 空 | 仅 `dev`/`test` 且不含 `prod` 时可加载虚构演示师生与 C1–C4 课程；`prod` 强制 `false`（开启直接拒绝启动）；启用时密码必填且无默认值 |

### 前端变量

| 变量名 | 适用端 | 说明 |
| --- | --- | --- |
| `VITE_API_BASE_URL` | `web/` | Axios 请求基础地址；留空时走 Vite 开发代理 `/api -> http://127.0.0.1:8080` |
| `VITE_APP_PORT` | `mobile/` | H5 开发服务端口（默认 `9000`）；隔离验收可使用独立端口 |
| `VITE_APP_PROXY_ENABLE` / `VITE_API_PROXY_TARGET` | `mobile/` | H5 开发态是否启用 `/api` 代理与目标后端（默认 `http://127.0.0.1:8080`） |
| `VITE_SERVER_BASEURL` | `mobile/` | 关闭代理或非 H5 端时的后端基础地址 |
| `VITE_APP_TITLE` / `VITE_APP_PROXY_PREFIX` / `VITE_DELETE_CONSOLE` / `VITE_SHOW_SOURCEMAP` | `mobile/` | 标题、代理前缀与构建开关 |

> 预览登录开关 `VITE_ENABLE_DEV_AUTH` 及前端本地占位会话恢复逻辑已随 **#53** 彻底移除，所有环境（开发、测试、生产）均仅使用真实认证。

## 模型配置与本地演示模型

模型配置**不在静态 YAML 中写死**，而是由管理员在 Web 端（`/system/ai-models`）或管理接口维护，按版本测试并激活；密钥使用主密钥环加密（免密本地演示目标可用 `CLEAR`）。

6A 部署复现使用的本地 OpenAI 兼容模型配置（仅非生产，回环地址）：

| 用途 | 模型配置关键字段 |
| --- | --- |
| Embedding | `modelType=EMBEDDING`、`provider=OPENAI_COMPATIBLE`、`baseUrl=http://127.0.0.1:11434/v1`、`modelName=qwen3-embedding:4b`、`credentialAction=CLEAR`、`dimensions=2560`、`maxInputLength=1024`、`maxBatchSize=16`、`outputDimensionsEnabled=false`、`inputProcessingVersion=v1`、`timeoutMs=30000`、`maxRetries=0` |
| Chat | `modelType=CHAT`、`provider=OPENAI_COMPATIBLE`、`baseUrl=http://127.0.0.1:3425/v1`、`modelName=opencode-go/deepseek-v4.1-flash`、`credentialAction=CLEAR`、`timeoutMs=45000`、`maxRetries=0`、`temperature=0`、`maxOutputTokens=1024`、`contextWindow=8192`、`streamEnabled=false`、`reasoningCompat=NONE` |

- 当前迁移中的向量列固定为 `2560` 维，Embedding 模型维度与输入处理版本必须与建库/索引一致；变更维度或处理版本需重新评审与重建索引，不能与既有切片混用。
- 使用本地/私网目标时，仅非生产环境设置 `LEARNLOOP_AI_ALLOW_LOCAL_TARGETS=true`，并把目标写入 `LEARNLOOP_AI_APPROVED_TARGETS`；`prod` 锁定禁用本地目标且仅允许 `https://` 目标。
- 缺少 `LEARNLOOP_AI_MASTER_KEYS` 时应用仍可启动：免密 `CLEAR` 配置可测试、激活并使用；任何 `REPLACE + apiKey` 或带旧凭据的 `KEEP` 返回 HTTP 200 / 业务码 `300306`，不落库、不回显密钥。
- 生产环境应通过管理员界面配置已批准的 `https://` 模型目标并使用正式密钥（由主密钥环管理）；`LEARNLOOP_AI_MASTER_KEYS` 等秘密只能通过环境变量或密钥管理注入。

## 从空库部署、演示准备与清理（可重复步骤）

> 以下步骤在隔离环境（独立数据库、Redis 逻辑库与端口）验证通过，适用于答辩演示或复现验收。请**不要**在共享 `learnloop` 主库上执行删除/重建操作。

### 1. 启动顺序

1. **PostgreSQL + `pgvector`**：`docker compose up -d`（或使用自备实例）；确认 `vector` 扩展版本可用。
2. **Redis**：与 PostgreSQL 同时启动；确认 `redis-cli ping` 返回 `PONG`。
3. **本地模型服务（仅本地演示）**：启动回环地址上的 Embedding（示例 `127.0.0.1:11434/v1`）与 Chat（示例 `127.0.0.1:3425/v1`）OpenAI 兼容服务；不使用付费业务模型或真实用户数据。
4. **后端 JAR**：先构建（`.\backend\mvnw.cmd -f backend\pom.xml test package`），再以独立端口启动；首次启动自动执行 Flyway `V001–V040`，开发态可按需加载演示数据。
5. **Web 与 Mobile H5**：待 `/api/health` 返回 `UP` 后启动 Vite 开发/预览服务，并让前端代理指向该后端端口。

### 2. 准备隔离数据库与 Redis 前缀

```powershell
# 只创建你自己的独立数据库（示例 learnloop_168；切勿替换共享 learnloop 主库）
# PGPASSWORD 从本机未提交的密钥来源读取到进程环境，不要打印或写入日志
docker exec -e PGPASSWORD learnloop-postgres psql -U learnloop -d postgres -v ON_ERROR_STOP=1 -c "CREATE DATABASE learnloop_168 OWNER learnloop;"
Get-Content sql\00_init_extensions.sql -Raw -Encoding UTF8 | docker exec -i -e PGPASSWORD learnloop-postgres psql -U learnloop -d learnloop_168 -v ON_ERROR_STOP=1 -q
```

- 为隔离实例指定独立 Redis 逻辑库（如 `REDIS_DATABASE=4`）与 key 前缀（如通过 `SPRING_APPLICATION_JSON` 设置 `learnloop.redis.key-prefix=ll:168:test:`），避免影响其他任务或共享缓存。
- 若验收端口不是默认 `5173`/`9000`，通过 `SPRING_APPLICATION_JSON` 覆盖 `learnloop.auth.trusted-origins` 与 `learnloop.web.cors.allowed-origin-patterns`（同时包含 Web 与 H5 的 `http://localhost:<port>` / `http://127.0.0.1:<port>`）；不要修改已提交的 Vite 配置，若临时需要本地代理覆盖文件，应在提交前删除且不得纳入 Git。

### 3. 启动后端（空库首次启动）

```powershell
# 以下 "<...>" 为占位符，请替换为本机实际值且不要提交或打印
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:5434/learnloop_168'
$env:DB_USERNAME = 'learnloop'
$env:DB_PASSWORD = '<from-local-ignored-secret-store>'
$env:REDIS_HOST = '127.0.0.1'
$env:REDIS_PORT = '6379'
$env:REDIS_DATABASE = '4'
$env:SERVER_PORT = '18090'
$env:SPRING_PROFILES_ACTIVE = 'dev'
$env:LEARNLOOP_DEMO_ENABLED = 'true'
$env:LEARNLOOP_DEMO_PASSWORD = '<demo-password-from-secret-store>'
$env:LEARNLOOP_AI_ALLOW_LOCAL_TARGETS = 'true'          # 仅非生产本地演示
$env:LEARNLOOP_AI_APPROVED_TARGETS = 'http://127.0.0.1:11434/v1,http://127.0.0.1:3425/v1'
$env:MATERIAL_STORAGE_DIR = "$env:TEMP\learnloop-168\materials"
$env:AVATAR_STORAGE_DIR = "$env:TEMP\learnloop-168\avatars"
# 若端口/前缀非默认，设置 SPRING_APPLICATION_JSON（不打印任何密钥）
$env:SPRING_APPLICATION_JSON = '{"learnloop":{"redis":{"key-prefix":"ll:168:test:"},"auth":{"trusted-origins":["http://localhost:15175","http://127.0.0.1:15175","http://localhost:19005","http://127.0.0.1:19005"]},"web":{"cors":{"allowed-origin-patterns":["http://localhost:15175","http://127.0.0.1:15175","http://localhost:19005","http://127.0.0.1:19005"]}}}}'

# 启动（请先在独立终端构建；JAR 位于 backend\learnloop-admin\target\）
java -jar backend\learnloop-admin\target\learnloop-admin-1.0.0-SNAPSHOT.jar --server.port=18090
```

空库首次启动核对点（日志中不得包含密码或密钥）：

- Flyway 输出 `Successfully applied 40 migrations ... now at version v040`（`V001–V040`）。
- 演示数据仅在 `dev`/`test` 且 `LEARNLOOP_DEMO_ENABLED=true` 时加载；空库首次加载后基线计数为：`flyway_schema_history=40`、`sys_user=45`、`course=4`、`course_member=54`、`knowledge_point=56`、`course_task=24`、`course_analytics_snapshot=1`。
- 健康检查：`Invoke-RestMethod http://127.0.0.1:18090/api/health` 返回 `status: UP`（仅表示 HTTP 可达，不代表数据库/模型可用）。

### 4. 再次启动（幂等核对）

停止自己启动的后端进程后重复上一步启动命令。预期：

- Flyway 输出 `Schema "public" is up to date. No migration necessary.`。
- 不重复创建演示数据（`created=0`），上述基线计数保持不变。
- 说明：重复启动不删除已有资料、会话或演示数据；若需重新从空库验证，请按第 7 节清理后重建。

### 5. 配置模型、准备两门隔离课程与演示账号

1. 以管理员登录 Web（`/login`），进入 `/system/ai-models`，分别创建并按“测试 → 激活”流程启用 Embedding 与 Chat 配置（字段见上节“模型配置与本地演示模型”）。无主密钥时请使用 `CLEAR` 免密配置；`REPLACE + apiKey` 预期返回业务码 `300306` 且不落库。
2. 教师账号准备两门隔离课程资料：本次 6A 使用演示数据自带 `LL-DEMO-C1`（C1，负责教师 `T10001`）与 `LL-DEMO-C2`（C2，负责教师 `T10003`），分别上传**同名但内容不同**的脱敏资料（如 `[168脱敏] 数据库原理隔离演示资料`），将可见性设为全课程并等待索引完成。预期两条 `rag_index_job` 为 `SUCCEEDED`，两门课各自产生 2560 维 `rag_chunk_embedding`，且 `material_id` 不同。
3. 真实登录验证：管理员 `demo_admin`（不应能访问 C1/C2 教学数据）；教师 `T10001`/`T10003`；学生 `2023001001`（同时属于 C1 与 C2）与 `2023001002`（属于 C1 与 C3、不在 C2）。演示密码由部署时的 `LEARNLOOP_DEMO_PASSWORD` 指定，无默认密码，禁止写入仓库或证据。演示数据中的其他账号与课程（含归档课程 C4）以实际演示初始化结果为准。
4. 学生登录 Mobile H5（`/pages/qa/chat?courseId=1` 与 `?courseId=2`）：分别提出可由本课资料回答的问题，核对回答只包含本课标记、引用按钮指向本课资料，引用原文显示资料名、当前位置与原文片段；提出与资料无关的问题，预期返回 `当前课程资料依据不足`、不产生引用、不调用 Chat 模型。

### 6. 启动 Web 与 Mobile H5

见下方“快速启动（教师与管理员端 `web/`）”与“快速启动（学生端 `mobile/`）”。本次 6A/6B 使用 Web 开发服务 `15175`、H5 开发服务 `19005` 指向隔离后端 `18090`，不使用已提交的默认代理端口。

### 7. 清理步骤

```powershell
# 1) 停止你自己启动的后端、Web、H5 进程（按 PID 或端口精确停止，不影响其他任务）
#    例如：Stop-Process -Id <your-pid>；若使用了临时未跟踪 Vite 配置，删除该本地文件

# 2) 删除本次创建的隔离数据库（仅在确认不是共享 learnloop 主库后执行）
docker exec -e PGPASSWORD learnloop-postgres psql -U learnloop -d postgres -v ON_ERROR_STOP=1 -c "DROP DATABASE IF EXISTS learnloop_168 WITH (FORCE);"

# 3) 只删除本次隔离 Redis 逻辑库/前缀下的键（先列出确认，再删除）
docker exec learnloop-redis redis-cli -n 4 --scan --pattern 'll:168:test:*'
#    确认列表只包含本次隔离键后：
docker exec learnloop-redis redis-cli -n 4 --scan --pattern 'll:168:test:*' | ForEach-Object { docker exec learnloop-redis redis-cli -n 4 DEL $_ }

# 4) 若设置了隔离存储目录，确认路径无误后删除
#    Remove-Item -Recurse -Force "$env:TEMP\learnloop-168"

# 5) 清理本机临时脚本、日志、截图与原始模型响应（不要放进仓库）
# 6) 校验仓库未遗留凭据、截图、原始对话或临时配置
git status --short
```

- 若使用 `docker compose up -d` 启动本地容器：仅在确认没有其他任务使用时可 `docker compose down`（保留数据卷）；`down -v` 会删除数据卷，仅用于你独占的一次性环境。
- **禁止提交**：真实密码/API Key/主密钥、`.env`/`.env.local`、原始对话/模型回答、私人资料、未脱敏截图、临时脚本与日志。公开证据只保留脱敏计数、结构断言与材料哈希。

## 快速启动（后端）

Windows PowerShell：

```powershell
# 1. 编译、测试与打包（JDK 21）
.\backend\mvnw.cmd -f backend\pom.xml test package

# 2. 传入数据库密码并启动服务（默认端口 8080）
#    - 若使用方式 A 默认配置启动：填写 learnloop_dev_only（仅本地开发）
#    - 若使用方式 B 自定义 .env 启动：填写 .env 中的 POSTGRES_PASSWORD（不要照抄占位值）
$env:DB_PASSWORD = 'learnloop_dev_only'
java -jar backend\learnloop-admin\target\learnloop-admin-1.0.0-SNAPSHOT.jar
```

Linux / macOS（`backend/mvnw` 在 Git 中权限为 `100644`，首次使用需添加执行权限）：

```sh
chmod +x backend/mvnw
./backend/mvnw -f backend/pom.xml test package
DB_PASSWORD="learnloop_dev_only" java -jar backend/learnloop-admin/target/learnloop-admin-1.0.0-SNAPSHOT.jar
```

启动后（开发态未激活 `prod` 时）可访问：

- 健康检查：`http://localhost:8080/api/health`
- OpenAPI JSON：`http://localhost:8080/v3/api-docs`
- Swagger UI：`http://localhost:8080/swagger-ui.html`
- Knife4j UI：`http://localhost:8080/doc.html`

> **生产模式启动（`--spring.profiles.active=prod`）**：必须传入 `LEARNLOOP_COURSE_INVITATION_SECRET`、强 `DB_PASSWORD`（禁止开发占位值）、HTTPS 域名 `LEARNLOOP_TRUSTED_ORIGINS` 与 `LEARNLOOP_CORS_ALLOWED_ORIGINS` 及按需初始化的 `LEARNLOOP_BOOTSTRAP_ADMIN_*`。生产环境默认强制 HTTPS（除 `/api/health` 探针外）、锁定 `Secure` Cookie、关闭 Swagger/Knife4j/webjars（统一返回 `404`）、关闭 SQL 调试日志（`NoLoggingImpl`）、锁定 `learnloop.ai.outbound.allow-local-targets=false`、禁止演示账号，且只允许 `https://` 模型目标；违规配置会在连接数据库前 fail-fast 拒绝启动（实测 7/7 负向用例均以退出码 1 失败并给出明确原因，见 [evidence/issue-168.json](docs/subsystems/evidence/issue-168.json)）。生产部署**必须在可信反向代理处终结 TLS 并强制覆盖 `X-Forwarded-Proto`，后端端口不得直接暴露于公网**。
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
>
> 若后端不在 `8080` 或前端不在 `5173`，请通过环境变量（含 `VITE_API_BASE_URL`/本地未跟踪代理配置）调整，并同步后端的 `trusted-origins` 与 CORS 允许来源；提交前删除临时配置。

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

# 4. 类型检查与规范检查
pnpm type-check
pnpm lint

# 5. 单元测试（H5）
pnpm test:run
```

**隔离验收可选覆盖**（仅当后端运行在 `http://127.0.0.1:18090` 时使用；若后端为默认 `8080`，不要设置以下变量，避免误连）：

```powershell
$env:VITE_APP_PORT = '19005'
$env:VITE_APP_PROXY_ENABLE = 'true'
$env:VITE_API_PROXY_TARGET = 'http://127.0.0.1:18090'
pnpm dev:h5
```

> **真实认证说明**：后端已实现 `/api/mobile/auth/{login,refresh,logout,logout-all,me,change-required-password,cancel-password-change}`。学生端已随 **#53** 移除全部本地预览登录与 `VITE_ENABLE_DEV_AUTH`，启动时无条件清理遗留的 `learnloop_mobile_access_token` 与 `learnloop_mobile_user`，仅使用内存态访问令牌与 HttpOnly Refresh Cookie 真实认证。

## 验证命令与 6B 回归范围

按 [docs/code-standards.md](docs/code-standards.md) 执行：

```powershell
# 后端测试、打包与 JAR 冒烟（冒烟使用独立临时库、端口 18084–18086 与 Redis DB 15，结束后删除临时库）
.\backend\mvnw.cmd -f backend\pom.xml test package
.\scripts\smoke-jar.ps1

# Web 全套
cd web
pnpm lint
pnpm format:check
pnpm type-check
pnpm test:unit
pnpm build

# Mobile H5 全套
cd ..\mobile
pnpm build:h5
pnpm type-check
pnpm lint
pnpm test:run

# 离线双组测试（无第三方依赖）
cd ..\evals\rag
python -B -m unittest discover -s tests -t .
cd ..\evals\agent
python -B -m unittest discover -s tests -t .
```

- 后端 CI 另含护栏（无禁用 JDBC 驱动、迁移无用户凭据、无硬编码模型密钥、无未按 `course_id` 过滤的裸向量查询、`*PostgresTest` 零跳过、JAR 内 40 个迁移与 `sql/migrations` 逐字节一致），见 [.github/workflows/backend-ci.yml](.github/workflows/backend-ci.yml)。
- 6B 真实双端走查覆盖：两课隔离、引用与拒答、任务确认再发布、提交与批改、错题与计划调整、计划进度共享撤销、课程 AI 停用与手动接管，并回归已合入的 P1（5B 教师待批改、5C 学生近期反馈、5D 知识点学习记录）。本轮实测结果、计数与未运行项见 [evidence/issue-168.json](docs/subsystems/evidence/issue-168.json)。

## 当前状态

- [x] 开题报告与文献综述整理
- [x] 根目录文档与 `docs/` 骨架搭建
- [x] `backend/` 经典 RuoYi 四模块工程化底座（`common` / `framework` / `system` / `admin` 启动入口与健康检查）
- [x] `sql/00_init_extensions.sql` 启用 `pgvector` 扩展
- [x] `web/` 教师与管理员端脚手架与真实认证（M1.1）
- [x] `mobile/` 学生端脚手架与真实认证/H5 会话恢复（M1.1）
- [x] M1 认证与权限管理（M1.1–M1.3，Issues #30–#53，`V001–V006`）：真实双令牌认证、用户/权限/角色、批量开户、受控头像、会话/审计、留存清理与移除预览认证
- [x] M2 课程业务（M2.1–M2.4，Issues #71–#82，`V007–V022`）：课程/成员/邀请码、知识点、任务/进度、实时学情、归档快照与升级补建、趋势、待关注线索与受控四表导出
- [x] M3 课程级 RAG（E02–E11，Issues #96–#105，`V023–V032`）：动态模型接入与密钥保护、课程资料索引、带引用课程问答、拒答与课程级隔离、离线评测资产与验收归档；**历史 J03 五万切片 P95 = 2,761.76 ms > 1,500 ms，未达标**（[issue-157-4e.json](docs/subsystems/evidence/issue-157-4e.json)）
- [x] M4 师生 Agent 与教学闭环（MVP-01–06，Issues #113–#128，`V033–V040`）：教师任务生成/反馈/班级摘要、学生笔记/错题/学习计划/作业提交、人工确认与课程开关；48 例真实模型实验主实验通过 44/48、安全拦截 11/12、零副作用 12/12（[issue-157-4f.json](docs/subsystems/evidence/issue-157-4f.json)）
- [x] M5.1–M5.4（#150/#152/#154/#157）：双端入口、错题与计划闭环、权限隔离/内容安全/故障降级复测、人工封存与正式实验归档；4F 计划 A/B 规则通过 A 10/12、B 12/12，理由事实匹配均为 10/12；方案 A 专项 T05/C04 通过、部分依据题 6/6、忠实度 19/24（仍低于 95%）
- [x] M5.5（#163、#176）：5B 教师待批改、5C 学生近期反馈、5D 知识点学习记录已合入并纳入回归；5A 将 `searchTopK` 改为窄行有序 Top-K 后按主键回连引用列（#176 合入 `main` `a0c71c4`），30/30 guard、全部 30 查询有序 Top-12 与引用字段、34/34 隔离对照一致；原流程候选 P95 513.33–518.35 ms，但 4E 历史 2,761.76 ms 未复现，历史 J03 未达标结论保留（[issue-176.json](docs/subsystems/evidence/issue-176.json)）
- [x] M5.6（#168）：在已纳入 #176 合入后的 main 基线（`a0c71c4`）完成 6A 空库部署复现、二次启动幂等、缺密钥/违规配置 fail-fast、真实账号/两课隔离资料/引用/拒答、可重复部署与清理步骤，以及 6B 三端回归、JAR 冒烟、离线双组测试、真实双端走查与答辩验收归档（[issue-168.json](docs/subsystems/evidence/issue-168.json)）
- [ ] 父规格 #149 由维护者审阅遗留项后关闭

> 6B 回归范围说明：本轮未修改生产代码、权限、事务、检索逻辑或迁移（`V001–V040` 不变）；已合入 P1（5B/5C/5D）纳入回归；性能未达标项（J03 历史 2,761.76 ms）单列，不与功能/安全验收混同。

### Web 工程化改进计划

以下任务承接 [Web 脚手架 #16](https://github.com/ska1lab/learnloop/issues/16)。优先处理 P0，P1 在业务页面大规模开发前完成，P2 随业务接入。当前可用命令见[验收清单](docs/code-standards.md#验收清单acceptance-criteria)。

| 任务 | 优先处理 | 后续工作 |
| --- | --- | --- |
| [#20 类型检查与持续集成](https://github.com/ska1lab/learnloop/issues/20)（已完成） | 已将 `type-check` 改为 `vue-tsc -b` 覆盖应用与 Vite/Vitest 配置 | 已补齐 ESLint/Prettier、`pre-commit`、Vitest 和 Web CI |
| [#21 预览登录与会话](https://github.com/ska1lab/learnloop/issues/21)（已完成，#53 已彻底移除预览） | 已统一 `session.ts` 会话存取与基于令牌比对的并发 401 去重处理 | #53 已彻底移除预览登录、角色模拟与 `VITE_ENABLE_DEV_AUTH`，仅保留真实认证与历史键启动清理 |
| [#22 API 契约与异常处理](https://github.com/ska1lab/learnloop/issues/22) | P0 校验响应结构、空值和健康检查数据 | P1 区分取消、超时、网络和业务错误 |
| [#23 路由与导航](https://github.com/ska1lab/learnloop/issues/23) | P1 统一路由元数据类型和导航入口 | P2 补齐 404 与权限、页面加载失败提示 |

M1 全部 24 个子任务（#30–#53，含双端真实认证、用户/权限管理、批量开户、受控头像、会话/审计管理、留存清理与移除预览认证）已按[认证契约](docs/subsystems/auth-permission.md)完成实现；M2 课程业务（M2.1–M2.4，Issues #71–#82）已按[课程子系统文档](docs/subsystems/README.md)实现并通过阶段验收；M3–M4 及 M5.1–M5.6 已按相应子系统契约与证据归档实现并复验，后续新增能力按领域组织 API 与类型，出现重复逻辑再提取组合式函数。

## 协作工作流

- 克隆仓库后启用提交信息校验 hook：`git config core.hooksPath .githooks`
- 开发流程遵循 **Issue → 功能分支 → PR**（模板位于 `.github/`），提交信息规范见 [docs/code-standards.md](docs/code-standards.md)。
