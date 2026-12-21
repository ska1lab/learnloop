# LearnLoop

基于检索增强生成（RAG）与智能体（Agent）的课程智能教学辅助平台（本科毕业设计）。

围绕“**任务发布 — 学习执行 — 评价反馈 — 计划调整**”教学闭环，提供三端协作能力：

- **学生端（`mobile/`）**：UniApp，承载课程查看、任务执行、作业提交、课程资料答疑（附原文引用）、笔记错题整理、学习计划与调整确认、进度统计。
- **教师与管理员端（`web/`）**：Vue，教师管理课程/资料/任务/批改/反馈确认/课程 Agent/班级学情；管理员管理用户、院系、班级、角色权限、模型配置与运行日志。
- **统一后端（`backend/`）**：Spring Boot + Spring AI，承载业务服务、课程级 RAG 知识库与师生 Agent 工作流。

## 技术栈（当前已定：后端）

| 组件 | 选型 |
| --- | --- |
| JDK | 21 LTS |
| 框架 | Spring Boot `4.1.2`（与 `yudao-boot-mini` `master-jdk25` 对齐） |
| ORM | MyBatis-Plus `3.5.18.1` |
| 数据库 / 向量库 | PostgreSQL + `pgvector`（业务数据与向量索引一体存储） |
| 缓存 / Token 存储 | Redis + Redisson `4.8.0` |
| 认证鉴权 | Spring Security + Redis/PG 双 Token（Access/Refresh Token） |
| API 文档 | Springdoc OpenAPI `3.2.0` + Knife4j `4.5.0` |
| AI / RAG（预留） | 官方 `org.springframework.ai` + `pgvector`（不使用 `cn.iocoder.spring-ai`） |

> `web/` 和 `mobile/` 技术细节待后端脚手架完成后补充。

## 目录结构

```text
learnloop/
├── README.md                 # 项目简介与导航
├── AGENTS.md                 # AI 协作代理入口与红线索引
├── CLAUDE.md                 # 指向 AGENTS.md 与 LESSONS.md
├── LESSONS.md                # 开发踩坑与经验沉淀（动态错题本）
├── docs/
│   ├── code-standards.md     # 编码规范、提交规范与验收清单
│   └── subsystems/           # 子系统设计契约（单一事实来源）
│       ├── README.md
│       ├── auth-permission.md
│       ├── course-loop.md
│       ├── rag-pipeline.md
│       ├── agent-workflow.md
│       └── api-contract.md
├── paper/                    # 开题报告与文献综述（本地资料）
└── backend/                  # Maven 多模块后端（Phase 1 已落地）
```

## 文档导航

- 编码规范与验收清单：[docs/code-standards.md](docs/code-standards.md)
- 子系统设计参考：[docs/subsystems/README.md](docs/subsystems/README.md)
- AI 协作入口：[AGENTS.md](AGENTS.md)
- 踩坑记录：[LESSONS.md](LESSONS.md)

## 快速启动（后端）

```powershell
# 1. 启动 PostgreSQL (pgvector，默认宿主机端口 5434) 与 Redis (6379)
docker compose up -d --wait

# 2. 编译、测试与打包
.\backend\mvnw.cmd -f backend/pom.xml test package

# 3. 通过环境变量启动服务（默认端口 8080，无硬编码密码）
$env:DB_PASSWORD="learnloop_dev_only"
java -jar backend\learnloop-server\target\learnloop-server-1.0.0-SNAPSHOT.jar
```

启动后可访问：
- 健康检查：`http://localhost:8080/api/health`
- OpenAPI JSON：`http://localhost:8080/v3/api-docs`
- Swagger UI：`http://localhost:8080/swagger-ui.html`
- Knife4j UI：`http://localhost:8080/doc.html`

## 当前状态

- [x] 开题报告与文献综述整理
- [x] 根目录文档与 `docs/` 骨架搭建
- [x] `backend/` Phase 1：最小可启动骨架（`pom.xml`、`dependencies`、`common`、`starter-web`、`server`）
- [x] `backend/` Phase 2：PostgreSQL/pgvector、MyBatis-Plus、Redis、Spring Security 底座
- [x] `backend/` Phase 3：`system` 认证与权限模块
- [ ] `backend/` Phase 4：`infra`（已完成）、`course`（已完成）、`ai` 业务模块
- [ ] `web/` 与 `mobile/` 端联调
