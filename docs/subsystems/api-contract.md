# 统一 API 契约与错误码

> 状态：**工程化底座已落地**（仅实现 `GET /api/health` 与统一响应/异常/安全骨架，**尚未进入业务表结构与业务接口开发**）

## 统一响应结构

所有 REST 接口统一返回 `CommonResult<T>`（包名 `cn.learnloop.common.pojo`）：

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

## 已落地源码位置（RuoYi 四模块底座）

- `backend/learnloop-common/src/main/java/cn/learnloop/common/pojo/CommonResult.java`
- `backend/learnloop-common/src/main/java/cn/learnloop/common/pojo/PageParam.java`
- `backend/learnloop-common/src/main/java/cn/learnloop/common/pojo/PageResult.java`
- `backend/learnloop-common/src/main/java/cn/learnloop/common/domain/BaseEntity.java`
- `backend/learnloop-common/src/main/java/cn/learnloop/common/exception/ErrorCode.java`
- `backend/learnloop-common/src/main/java/cn/learnloop/common/exception/ServiceException.java`
- `backend/learnloop-common/src/main/java/cn/learnloop/common/exception/enums/GlobalErrorCodeConstants.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/config/`（`WebConfig`、`SwaggerConfig`、`MybatisPlusConfig`、`RedisConfig`、`SecurityConfig`）
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/handler/`（`GlobalExceptionHandler`、`SecurityExceptionHandler`、`CurrentUserIdSupplier`、`DefaultDBFieldHandler`）
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/`（`LoginUser`、`TokenAuthenticator`、`TokenAuthenticationFilter`、`SecurityFrameworkUtils`、`SecurityFrameworkService`）
- `backend/learnloop-admin/src/main/java/cn/learnloop/web/LearnLoopApplication.java`
- `backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/common/HealthController.java`

## 路由前缀规划

- `/api/health`：服务健康检查（**已实现**，返回 `CommonResult`）
- `/api/web/**`：教师 / 管理员 Web 端接口（预留目录 `cn.learnloop.web.controller.web`，**待开发**）
- `/api/mobile/**`：学生 Mobile 端接口（预留目录 `cn.learnloop.web.controller.mobile`，**待开发**）
- 公共白名单：`/api/health`、`/v3/api-docs/**`、`/swagger-ui.html`、`/swagger-ui/**`、`/doc.html`、`/webjars/**`

## 错误码分段规划

| 段位 | 范围 | 含义 |
| --- | --- | --- |
| 通用 | `0` / `400` / `401` / `403` / `404` / `500` | 成功 / 参数错误 / 未登录 / 无权限 / 不存在 / 系统异常 |
| `system` | `1_001_000_000` – `1_001_999_999` | 账号、认证、角色、院系、班级 |
| `infra` | `1_002_000_000` – `1_002_999_999` | 文件、配置、审计 |
| `course` | `1_003_000_000` – `1_003_999_999` | 课程、成员、任务、作业、计划 |
| `ai` | `1_004_000_000` – `1_004_999_999` | RAG 检索、模型调用、Agent、确认流转 |

## 鉴权与文档

- 除白名单接口外，请求头携带：
  `Authorization: Bearer <accessToken>`
- 未认证访问受保护路径统一返回 HTTP `401` 与 `{ "code": 401, "data": null, "msg": "账号未登录", "success": false }`。
- 接口文档由 Springdoc OpenAPI `3.2.0` + Knife4j UI `4.5.0`（`knife4j-openapi3-ui`）自动生成：
  - `/v3/api-docs`
  - `/swagger-ui.html`
  - `/doc.html`

## 关键约束

- 破坏性字段变更必须同步更新本文件及调用端说明。
- 错误信息不得泄漏堆栈、SQL 语句、内部密钥或他人课程数据。
