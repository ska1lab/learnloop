# LearnLoop

基于检索增强生成（RAG）与智能体（Agent）的课程智能教学辅助平台（本科毕业设计）。

围绕“**任务发布 — 学习执行 — 评价反馈 — 计划调整**”教学闭环，提供三端协作能力：

- **学生端（`mobile/`）**：`uni-app` + Vue 3 + TypeScript + Vite + UnoCSS + Pinia + WotUI（基于 `skiyee/unibest` 工程化脚手架已搭建，对应后端 `/api/mobile/**`）。
- **教师与管理员端（`web/`）**：Vue 3 + Vite + TypeScript + `shadcn-vue`（工程化脚手架已搭建，对应后端 `/api/web/**`）。
- **统一后端（`backend/`）**：经典 RuoYi 四模块工程化底座（Spring Boot `4.1.2` + JDK `21` + PostgreSQL/`pgvector`）。

> **当前阶段**：三端（`backend/`、`web/`、`mobile/`）均已完成工程化底座搭建（尚无业务表 DDL、无业务接口实现）。

## 技术栈

| 端 / 组件 | 选型 |
| --- | --- |
| JDK / 后端框架 | JDK `21 LTS` + Spring Boot `4.1.2`（经典 RuoYi 四模块） |
| ORM / 数据库 / 向量库 | MyBatis-Plus `3.5.18.1` + PostgreSQL + `pgvector`（`sql/00_init_extensions.sql` 仅启用扩展） |
| 缓存 / 认证 | Redis + Redisson `4.8.0` + Spring Security（无状态 Bearer Token 骨架，默认 fail-closed） |
| API 文档 | Springdoc OpenAPI `3.2.0` + Knife4j `4.5.0` |
| AI / RAG（预留） | 官方 `org.springframework.ai` + `pgvector` |
| Web 端（`web/`） | Vue 3 + Vite + TypeScript + Pinia + Vue Router + Tailwind CSS v4 + `shadcn-vue` |
| 学生端（`mobile/`） | `unibest`（`uni-app` + Vue 3 + TypeScript + Vite 5 + UnoCSS + Pinia + WotUI v2） |

## 目录结构

```text
learnloop/
├── README.md                 # 项目简介与导航
├── AGENTS.md                 # AI 协作代理入口与红线索引
├── CLAUDE.md                 # 指向 AGENTS.md 与 LESSONS.md
├── LESSONS.md                # 开发踩坑与经验沉淀（动态错题本）
├── sql/
│   └── 00_init_extensions.sql  # 仅启用 pgvector 扩展与审计字段约定
├── docs/
│   ├── code-standards.md     # 编码规范、提交规范与验收清单
│   └── subsystems/           # 子系统设计契约（单一事实来源）
│       ├── README.md
│       ├── auth-permission.md
│       ├── course-loop.md
│       ├── rag-pipeline.md
│       ├── agent-workflow.md
│       └── api-contract.md
├── backend/                  # 经典 RuoYi 四模块工程化底座
│   ├── pom.xml               # 父 POM：统一依赖版本与构建插件
│   ├── learnloop-common/     # CommonResult / ServiceException / ErrorCode / Page* / BaseEntity
│   ├── learnloop-framework/  # Web / Swagger / MyBatis-Plus / Redis / Security / 全局异常 / @ss
│   ├── learnloop-system/     # system / infra / course / ai 空分层骨架（.gitkeep）
│   └── learnloop-admin/      # LearnLoopApplication / HealthController / web & mobile 控制器占位
├── web/                      # 教师与管理员端脚手架（Vue 3 + Vite + TypeScript + shadcn-vue）
└── mobile/                   # 学生端脚手架（unibest / uni-app + Vue 3 + UnoCSS + WotUI）
```

## 文档导航

- 编码规范与验收清单：[docs/code-standards.md](docs/code-standards.md)
- 子系统设计参考：[docs/subsystems/README.md](docs/subsystems/README.md)
- AI 协作入口：[AGENTS.md](AGENTS.md)
- 踩坑记录：[LESSONS.md](LESSONS.md)

## 快速启动（后端）

```powershell
# 1. 准备 PostgreSQL (含 pgvector，默认端口 5434) 与 Redis (6379)，执行 sql/00_init_extensions.sql
#    可通过环境变量 DB_URL / DB_USERNAME / DB_PASSWORD / REDIS_HOST / REDIS_PORT 覆盖

# 2. 编译、测试与打包
.\backend\mvnw.cmd -f backend/pom.xml test package

# 3. 通过环境变量启动服务（默认端口 8080，无硬编码密码）
$env:DB_PASSWORD="learnloop_dev_only"
java -jar backend\learnloop-admin\target\learnloop-admin-1.0.0-SNAPSHOT.jar
```

启动后可访问：
- 健康检查：`http://localhost:8080/api/health`
- OpenAPI JSON：`http://localhost:8080/v3/api-docs`
- Swagger UI：`http://localhost:8080/swagger-ui.html`
- Knife4j UI：`http://localhost:8080/doc.html`

## 快速启动（前端 `web/`）

```powershell
cd web
pnpm install
pnpm dev          # 默认 http://localhost:5173，代理 /api -> http://127.0.0.1:8080
pnpm type-check   # TypeScript 类型检查
pnpm build        # 生产构建
```

> 后端登录接口（`POST /api/web/auth/login`）尚待开发；开发态默认启用 `VITE_ENABLE_DEV_AUTH=true` 本地占位登录（见 `web/.env.example`），可预览登录、布局、明暗主题切换与 `/api/health` 连通性检测。

## 快速启动（学生端 `mobile/`）

```powershell
cd mobile
pnpm install
pnpm dev:h5       # 默认 http://localhost:9000，代理 /api -> http://127.0.0.1:8080
pnpm type-check   # TypeScript 类型检查
pnpm build:h5     # H5 生产构建
```

> 后端学生登录接口（`POST /api/mobile/auth/login`）尚待开发；开发态默认启用 `VITE_ENABLE_DEV_AUTH=true` 本地占位登录（见 `mobile/env/.env.example`），可预览登录、底部 4 Tab 布局与 `/api/health` 连通性检测。

## 当前状态

- [x] 开题报告与文献综述整理
- [x] 根目录文档与 `docs/` 骨架搭建
- [x] `backend/` 经典 RuoYi 四模块工程化底座（`common` / `framework` / `system` 空骨架 / `admin` 启动入口与健康检查）
- [x] `sql/00_init_extensions.sql` 启用 `pgvector` 扩展
- [x] `web/` 教师与管理员端基础脚手架（登录页、布局、请求封装、明暗主题）
- [x] `mobile/` 学生端最小工程化脚手架（基于 `skiyee/unibest`，登录页、4 Tab 布局、请求封装与 `/api/health` 检测）
- [ ] 业务表结构设计与 DDL 落地
- [ ] 业务接口实现（`/api/web/**`、`/api/mobile/**`）与三端业务联调

## 协作工作流

- 克隆仓库后启用提交信息校验 hook：`git config core.hooksPath .githooks`
- 开发流程遵循 **Issue → 功能分支 → PR**（模板位于 `.github/`），提交信息规范见 [docs/code-standards.md](docs/code-standards.md)。
