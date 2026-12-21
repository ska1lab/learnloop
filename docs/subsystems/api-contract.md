# 统一 API 契约与错误码

> 状态：**Phase 1 基础契约已实现**（业务错误码与鉴权部分待 Phase 2/3 落地）

## 统一响应结构

所有 REST 接口统一返回 `CommonResult<T>`（参考 `yudao` 风格，包名 `cn.learnloop`）：

```json
{
  "code": 0,
  "data": {},
  "msg": ""
}
```

- `code == 0` 表示成功；非 `0` 表示业务或系统错误，`msg` 返回可读提示。
- `CommonResult<T>` 序列化同时包含便捷布尔字段 `success`（与 `code == 0` 等价）。
- 分页响应统一为 `PageResult<T>`：`{ "list": [], "total": 0 }`。
- 分页查询参数统一继承 `PageParam`：`pageNo`（默认 1）、`pageSize`（默认 10，上限 `100`）。

## 已落地源码位置

- `backend/learnloop-framework/learnloop-common/src/main/java/cn/learnloop/framework/common/pojo/CommonResult.java`
- `backend/learnloop-framework/learnloop-common/src/main/java/cn/learnloop/framework/common/pojo/PageParam.java`
- `backend/learnloop-framework/learnloop-common/src/main/java/cn/learnloop/framework/common/pojo/PageResult.java`
- `backend/learnloop-framework/learnloop-common/src/main/java/cn/learnloop/framework/common/exception/ErrorCode.java`
- `backend/learnloop-framework/learnloop-common/src/main/java/cn/learnloop/framework/common/exception/ServiceException.java`
- `backend/learnloop-framework/learnloop-common/src/main/java/cn/learnloop/framework/common/exception/enums/GlobalErrorCodeConstants.java`
- `backend/learnloop-framework/learnloop-starter-web/src/main/java/cn/learnloop/framework/web/core/handler/GlobalExceptionHandler.java`
- `backend/learnloop-server/src/main/java/cn/learnloop/server/controller/HealthController.java`

## 路由前缀规划

- `/api/health`：服务健康检查（已实现，返回 `CommonResult`）

- `/api/system/auth/login`、`POST /api/system/auth/refresh-token`：白名单免登录
- `/api/system/auth/logout`、`GET /api/system/auth/me`、`POST /api/system/auth/kickout/{userId}`：已实现
- `/api/system/users`、`/api/system/depts`、`/api/system/classes`、`/api/system/roles`：已实现（`@PreAuthorize("@ss.hasPermission('system:...')")`）
- `/api/system/**`：认证、用户、角色、菜单、院系、班级
- `/api/infra/files`（`POST /upload`、`GET /{id}`、`GET /{id}/download`、`DELETE /{id}`）：已实现
- `/api/infra/audit-logs`（`GET` 分页）：已实现（仅 `infra:audit:query`）
- `/api/infra/ai-models`（`GET` / `POST` / `DELETE /{id}`）：已实现（仅管理员，API Key 脱敏返回）
- `/api/infra/**`：文件上传/下载、操作日志、异常审计、模型配置
- `/api/course/courses`（创建、查询详情、成员管理）：已实现（课程成员校验）
- `/api/course/{courseId}/**`（知识点、资料、任务/发布、提交、评价/确认、笔记、错题、学习计划/调整确认）：已实现
- `/api/course/**`：课程、成员、知识点、资料、任务、作业、评价、笔记、错题、学习计划
- `/api/ai/courses/{courseId}/rag`（`POST /index`、`POST /ask`）：已实现
- `/api/ai/courses/{courseId}/agents`（`POST /teacher/drafts`、`POST /student/ask`、`POST /student/plan-adjustments`、`GET /drafts`、`POST /drafts/{draftId}/confirm`）：已实现
- `/api/ai/**`：课程 RAG 问答、索引状态、师生 Agent 对话、草案确认与记录

## 错误码分段规划

| 段位 | 范围 | 含义 |
| --- | --- | --- |
| 通用 | `0` / `400` / `401` / `403` / `404` / `500` | 成功 / 参数错误 / 未登录 / 无权限 / 不存在 / 系统异常 |
| `system` | `1_001_000_000` – `1_001_999_999` | 账号、认证、角色、院系、班级 |
| `infra` | `1_002_000_000` – `1_002_999_999` | 文件、配置、审计 |
| `course` | `1_003_000_000` – `1_003_999_999` | 课程、成员、任务、作业、计划 |
| `ai` | `1_004_000_000` – `1_004_999_999` | RAG 检索、模型调用、Agent、确认流转 |

## 鉴权与文档

- 除白名单接口（登录、刷新 Token、健康检查、OpenAPI 文档）外，请求头携带：
  `Authorization: Bearer <accessToken>`
- 接口文档由 Springdoc OpenAPI `3.2.0` + Knife4j UI `4.5.0`（`knife4j-openapi3-ui`）自动生成：
  - `/v3/api-docs`
  - `/swagger-ui.html`
  - `/doc.html`

## 关键约束

- 破坏性字段变更必须同步更新本文件及调用端说明。
- 错误信息不得泄漏堆栈、SQL 语句、内部密钥或他人课程数据。
