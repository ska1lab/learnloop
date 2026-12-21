# Notes for coding agents

`learnloop` 是面向《基于检索增强生成与智能体的课程智能教学辅助平台的设计与实现》的毕业设计项目。当前阶段只推进 `backend/` 与文档；未明确要求前不要创建或修改 `web/`、`mobile/`。

## 必读索引

- **子系统设计**：修改任一子系统前，先读 [docs/subsystems/README.md](docs/subsystems/README.md) 及对应设计文档，并核对源码实现。
- **编码与验收规范**：编写和审查代码遵循 [docs/code-standards.md](docs/code-standards.md)。
- **踩坑记录**：修改代码前先读 [LESSONS.md](LESSONS.md)，避免重复踩已知问题。

## 架构与命名铁律

1. **版本锁定**
   - JDK：`21`（本地为 `21.0.12.1 LTS`，`maven.compiler` 目标必须为 `21`）。
   - Spring Boot：`4.1.2`。
   - ORM：MyBatis-Plus `3.5.18.1`，数据库只用 **PostgreSQL + pgvector**（不引入 MySQL/Oracle/国产库驱动或多数据源）。
   - AI：后续统一接入官方 `org.springframework.ai`，**禁止引入 `cn.iocoder.spring-ai`**（其 JDK 25 预览包与 JDK 21 不兼容且带第三方标识）。
2. **零 `yudao` / `iocoder` 残留**
   - 仅借鉴 `yudao-boot-mini`（`master-jdk25`）的分层思想、`CommonResult` / `ServiceException`、`BaseDO`、双 Token 认证模型。
   - Maven `groupId`：`cn.learnloop`；根包名：`cn.learnloop`；配置前缀：`learnloop.*`；模块前缀：`learnloop-*`。
   - 不照搬多租户（`biz-tenant`）、数据权限插件（`biz-data-permission`）、IP 库、MQ、Job、Excel 等非毕设必需模块。
3. **三项毕设硬约束（不可绕过）**
   - **课程级 RAG 隔离**：向量检索**前**必须校验用户课程成员关系，并按 `course_id` 及资料权限元数据过滤；回答必须附原文出处（资料名、片段、位置），依据不足时拒答。
   - **师生 Agent 与人工确认**：区分 `TeacherAgent` 和 `StudentAgent`，工具调用受权限约束；教师生成的任务/反馈/学情摘要须教师确认，学生计划调整须学生确认或修改。
   - **双重权限模型**：RBAC 角色权限（`@PreAuthorize("@ss.hasPermission('...')")`）+ 课程成员关系校验缺一不可。

## 目标后端模块划分（`backend/`）

| 模块 | 职责 |
| --- | --- |
| `learnloop-dependencies` | BOM：统一管理依赖版本 |
| `learnloop-framework/learnloop-common` | `CommonResult`、`ServiceException`、`ErrorCode`、分页对象、通用工具 |
| `learnloop-framework/learnloop-starter-web` | 全局异常、CORS、Jackson、Springdoc/Knife4j |
| `learnloop-framework/learnloop-starter-mybatis` | MyBatis-Plus（PG 方言、分页、逻辑删除、`BaseDO`、自动填充） |
| `learnloop-framework/learnloop-starter-redis` | Redisson + `RedisTemplate` + Cache |
| `learnloop-framework/learnloop-starter-security` | `SecurityFilterChain`、`TokenAuthenticationFilter`、`LoginUser`、`@ss` |
| `learnloop-module-system` | 用户、院系、班级、角色菜单、双 Token 登录认证 |
| `learnloop-module-infra` | 文件存储、操作日志/异常访问审计、AI 模型配置 |
| `learnloop-module-course` | 课程、成员、知识点、资料、任务、作业、评价、笔记、错题、学习计划 |
| `learnloop-module-ai` | RAG 索引/检索/引用/拒答 + 师生 Agent + 人工确认留痕 |
| `learnloop-server` | 启动入口（`LearnLoopServerApplication`）与配置文件 |

## Git 提交规范

采用 `magpie` 风格（详细规则与 hook 启用见 [docs/code-standards.md](docs/code-standards.md)）：

- 格式：`<scope>: <concise summary>`（支持 `scope1, scope2:`、`scope(subscope):` 及末尾 `(#issue)`）。
- 直接使用模块/子系统小写名作 scope（如 `backend`、`system`、`auth`、`infra`、`course`、`rag`、`agent`、`docs`、`github`）；**禁止**使用 `feat:` / `fix:` / `chore:` / `refactor:` 等类型前缀。
- 标题结尾不加句号；较大改动须在正文写明已运行的验证命令和未运行项。
