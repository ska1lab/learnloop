# Notes for coding agents

`learnloop` 是面向《基于检索增强生成与智能体的课程智能教学辅助平台的设计与实现》的毕业设计项目。

> **里程碑进度与迁移版本单一事实来源**：见 [docs/subsystems/README.md](docs/subsystems/README.md)。改动时只修改任务目标涉及的端，不要顺手改无关目录。

## 必读索引

- **子系统设计**：修改任一子系统前，先读 [docs/subsystems/README.md](docs/subsystems/README.md) 及对应设计文档，并核对源码实现。
- **编码与验收规范**：编写、验证和审查代码遵循 [docs/code-standards.md](docs/code-standards.md)（含三端完整检查命令与 Git 提交规范）。
- **踩坑记录**：修改后端/PG/Redis、Web、Mobile H5 或编写 Windows 验收脚本前，按需阅读 [LESSONS.md](LESSONS.md) 对应分区。
- **并行开发**：分配并行 Issue、使用 Git Worktree、在同一任务内分派子 Agent 或集成并行成果前，先读 [并行开发规则](docs/agents/parallel-development.md)。
- **Orca 自动开发**：处理已授权的 Issue 队列、接收 Worker 任务或恢复 PR 时，先读[主控与执行分工](docs/agents/claude-code.md#2-主控与开发终端)和[自动交付与合并门槛](docs/agents/claude-code.md#自动交付与合并门槛)。主控派只读子 Agent 规划，执行者接计划跑 `learnloop-implement`，主控负责审查、CI 与合入。仅审查或仅规划保持只读。

## Agent skills

- **Issue tracker**：需求与开发任务统一使用 GitHub Issues，见 [操作说明](docs/agents/issue-tracker.md)。
- **Triage labels**：使用五个默认分类标签，见 [标签映射](docs/agents/triage-labels.md)。
- **Domain docs**：三端共享单一领域上下文（single-context），见 [领域文档约定](docs/agents/domain.md)。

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

## 三端与模块总览

| 目录 | 定位与技术栈 | 关键入口 / 请求封装 |
| --- | --- | --- |
| `backend/` | 统一后端：经典 RuoYi 四模块（`learnloop-common` / `learnloop-framework` / `learnloop-system` / `learnloop-admin`） | `LearnLoopApplication`；`/api/health`、`/api/web/**`、`/api/mobile/**` |
| `web/` | 教师与管理员端：Vue 3 + Vite + TS + Pinia + Vue Router + Tailwind CSS v4 + `shadcn-vue` | `src/utils/request.ts`、`src/stores/auth.ts`（仅真实认证，内存态令牌 + 跨标签页锁） |
| `mobile/` | 学生端：`unibest`（`uni-app` + Vue 3 + TS + Vite 5 + UnoCSS + Pinia + WotUI v2），**仅运行与验收 H5** | `src/http/http.ts`、`src/store/auth.ts`（仅真实认证，内存态令牌 + H5 冷启动恢复） |

## 仓库入口与约束

- **环境变量与本地启动**：见 [README.md](README.md)。
- **三端检查命令与验收清单**：见 [docs/code-standards.md](docs/code-standards.md#验收清单acceptance-criteria)。
- **CI 门禁**：[PR Gate](.github/workflows/pr-gate.yml) 按[改动路径](.github/scripts/pr_gate.py)调用[后端](.github/workflows/backend-ci.yml)、[Web](.github/workflows/web-ci.yml)、[Mobile H5](.github/workflows/mobile-ci.yml)、[文档与 Agent 工作流](.github/workflows/agent-workflow-ci.yml)。
- **本地忽略项**：`paper/` 目录存放开题报告与文献综述，已被 `.gitignore` 忽略，不要提交。

## Git 提交规范

采用 `magpie` 风格（完整规则与 `.githooks/` 启用见 [docs/code-standards.md](docs/code-standards.md#git-提交规范)）：

- 格式：`<scope>: <concise summary>`（支持 `scope1, scope2:`、`scope(subscope):` 及末尾 `(#issue)`）。
- 直接使用模块/子系统小写名作 scope（如 `backend`、`web`、`mobile`、`system`、`auth`、`infra`、`course`、`rag`、`agent`、`docs`、`github`）；**禁止**使用 `feat:` / `fix:` / `chore:` / `refactor:` 等类型前缀；标题结尾不加句号。
