# 统一 API 契约与错误码

> 状态：**工程化底座已实现**（仅实现 `GET /api/health` 与统一响应、分页对象、异常与安全骨架，**尚未进入业务表结构与业务接口开发**）

## 统一响应结构

所有 REST 接口统一返回 `CommonResult<T>`（包名 `cn.learnloop.common.pojo`），前端对应类型定义见 [web/src/types/api.ts](../../web/src/types/api.ts) 与 [mobile/src/http/types.ts](../../mobile/src/http/types.ts)。

成功响应示例：

```json
{
  "code": 0,
  "data": {},
  "msg": "",
  "success": true
}
```

失败响应示例：

```json
{
  "code": 401,
  "data": null,
  "msg": "账号未登录",
  "success": false
}
```

| 字段 | 类型 | 含义与约束 |
| --- | --- | --- |
| `code` | `Integer` | `0` 表示成功；非 `0` 表示业务或系统错误（`CommonResult.error` 拒绝传入 `0`） |
| `data` | `T \| null` | 业务数据；失败响应及无数据成功响应中可能为 `null` |
| `msg` | `String` | 成功时默认为空串 `""`；失败时返回可读提示 |
| `success` | `boolean` | 由 `CommonResult.isSuccess()` 序列化生成，与 `code == 0` 严格等价 |

## 分页契约

通用分页对象已落地（**业务分页接口尚未实现**）：

- **查询参数 `PageParam`**：
  - `pageNo`：`Integer`，默认 `1`，`@NotNull`，最小值 `1`。
  - `pageSize`：`Integer`，默认 `10`，`@NotNull`，最小值 `1`，最大值 `100`。
- **响应结果 `PageResult<T>`**：
  ```json
  {
    "list": [],
    "total": 0
  }
  ```
  - `list`：当前页数据列表（默认空集合 `[]`）。
  - `total`：总记录数（默认 `0`）。

## 路由前缀与白名单

- `GET /api/health`：服务健康检查（**已实现**，返回 `CommonResult`）。
- `/api/web/**`：教师 / 管理员 Web 端接口（预留目录 `cn.learnloop.web.controller.web`，**待实现**）。
- `/api/mobile/**`：学生 Mobile 端接口（预留目录 `cn.learnloop.web.controller.mobile`，**待实现**）。
- 当前匿名访问白名单（定义于 `SecurityConfig` 与 `application.yaml`）：
  `/api/health`、`/v3/api-docs/**`、`/swagger-ui.html`、`/swagger-ui/**`、`/doc.html`、`/webjars/**`。

## 健康检查接口

`GET /api/health` 实际响应示例：

```json
{
  "code": 0,
  "data": {
    "status": "UP",
    "service": "learnloop-admin",
    "timestamp": "2026-12-21T14:00:00Z"
  },
  "msg": "",
  "success": true
}
```

- `data` 包含 `status`（固定 `"UP"`）、`service`（固定 `"learnloop-admin"`）、`timestamp`（`Instant.now().toString()`）。
- **能力边界**：该接口当前仅证明后端 HTTP 服务可达，不检查 PostgreSQL、`pgvector` 或 Redis 的连通性。

## 通用错误码（`GlobalErrorCodeConstants`）

| code | 常量名 | 默认 `msg` | 当前状态 |
| --- | --- | --- | --- |
| `0` | `SUCCESS` | `成功` | 已实现（`CommonResult.success`） |
| `400` | `BAD_REQUEST` | `请求参数不正确` | 已实现（`GlobalExceptionHandler` 参数校验/缺失/类型错误） |
| `401` | `UNAUTHORIZED` | `账号未登录` | 已实现（`SecurityConfig` `authenticationEntryPoint`） |
| `403` | `FORBIDDEN` | `没有该操作权限` | 已实现（`SecurityExceptionHandler` / `accessDeniedHandler`） |
| `404` | `NOT_FOUND` | `请求未找到` | 已实现（`GlobalExceptionHandler` `NoResourceFoundException`） |
| `405` | `METHOD_NOT_ALLOWED` | `请求方法不正确` | 已实现（`GlobalExceptionHandler` `HttpRequestMethodNotSupportedException`） |
| `429` | `TOO_MANY_REQUESTS` | `请求过于频繁，请稍后重试` | 仅定义常量（暂无触发路径） |
| `500` | `INTERNAL_SERVER_ERROR` | `系统异常` | 已实现（`GlobalExceptionHandler` 兜底 `Exception`） |
| `501` | `NOT_IMPLEMENTED` | `功能未实现或未开启` | 仅定义常量（暂无触发路径） |
| `503` | `SERVICE_UNAVAILABLE` | `服务暂不可用` | 仅定义常量（暂无触发路径） |
| `999` | `UNKNOWN` | `未知错误` | 仅定义常量（暂无触发路径） |

## 业务错误码分段规划（待实现）

| 段位 | 范围 | 含义 |
| --- | --- | --- |
| `system` | `1_001_000_000` – `1_001_999_999` | 账号、认证、角色、院系、班级 |
| `infra` | `1_002_000_000` – `1_002_999_999` | 文件、配置、审计 |
| `course` | `1_003_000_000` – `1_003_999_999` | 课程、成员、任务、作业、计划 |
| `ai` | `1_004_000_000` – `1_004_999_999` | RAG 检索、模型调用、Agent、确认流转 |

## HTTP 状态码与业务错误码

当前 `SecurityConfig` 与 `SecurityExceptionHandler` 会显式设置 HTTP `401` / `403`，而 `GlobalExceptionHandler` 未标注 `@ResponseStatus`，因此由其处理的异常默认返回 **HTTP `200`** 搭配非 `0` 业务 `code`：

| 场景 | HTTP 状态码 | 响应体 `code` | 处理来源 |
| --- | --- | --- | --- |
| `GET /api/health` | `200` | `0` | `HealthController` |
| `POST /api/health` | `200` | `405` | `GlobalExceptionHandler#handleMethodNotSupported` |
| 匿名访问受保护路径 | `401` | `401` | `SecurityConfig` `authenticationEntryPoint` |
| 方法级 `@PreAuthorize` 或过滤链拒绝 | `403` | `403` | `SecurityExceptionHandler` / `SecurityConfig` `accessDeniedHandler` |
| 其他由 `GlobalExceptionHandler` 捕获的异常 | `200` | `400` / `404` / `500` 或业务码 | `GlobalExceptionHandler` |

> 调用端不得假设所有错误响应都会返回与业务 `code` 相同的 HTTP 状态码。HTTP 请求成功且响应结构合法时，统一以 `code === 0` 作为业务成功判定依据（`success` 为等价便捷字段）。

## 鉴权与前端请求约定

- 除白名单接口外，请求头携带：`Authorization: Bearer <accessToken>`。
- 未认证访问受保护路径返回 HTTP `401` 与 `{ "code": 401, "data": null, "msg": "账号未登录", "success": false }`。
- 真实登录接口（预留 `/api/web/auth/login`、`/api/mobile/auth/login`）与 Token 刷新接口**尚未实现**；请求体与响应体字段待认证模块开发时确定。
- 前端请求封装现状：
  - Web 端 [web/src/utils/request.ts](../../web/src/utils/request.ts) 与 [web/src/types/api.ts](../../web/src/types/api.ts)：
    - **类型与空值语义**：`CommonResult<T>.data` 为 `T | null`；`HealthPayload` 精确约束为 `{ status: 'UP', service: 'learnloop-admin', timestamp: string }`（无任意索引签名或宽泛 `string` 兼容）。
    - **运行时校验**：将响应体视为未经验证的数据，严格校验普通对象结构、`data` 属性存在性（区分缺失 `data` 与合法 `data: null`）、`code`（整数）、`msg`（字符串）、`success`（布尔值）以及 `success === (code === 0)` 一致性；`GET /api/health` 在 [web/src/api/health.ts](../../web/src/api/health.ts) 边界通过 `isValidHealthPayload` 校验业务载荷，异常数据不会在工作台展示为“已连接”。
    - **返回语义**：`request<T>` 解包必需的业务数据，若 `data` 为 `null` 或 `undefined` 抛出 `invalid_response`；`requestRaw<T>` 保留完整 `CommonResult<T>`，允许合法 `data: null` 成功响应。原始 Axios 实例不再对外默认导出。
    - **异常分类（`ApiError`）**：通过 `kind` 区分 `business`、`unauthorized`、`forbidden`、`network`、`timeout`、`canceled`、`invalid_response`、`http`，并保留 `httpStatus` / `businessCode`；无后端状态或业务码的错误（`network` / `timeout` / `canceled` / `invalid_response`）的 `code` 设为 `null`（不使用与业务成功冲突的 `0`）。异常信息不包含 Token、密码或敏感请求数据。
    - **认证联动**：通过 [web/src/utils/session.ts](../../web/src/utils/session.ts) / `setAccessTokenProvider` 附加有效 Bearer Token；HTTP `401` 或业务 `code === 401` 时携带本次请求发送的 Token 通知未登录回调（由 `stores/auth.ts` 统一去重清理，旧请求延迟 `401` 不影响新会话）；HTTP/业务 `403` 保留当前会话；主动取消（`AbortController`）归类为 `canceled`，不误报断网。
  - 移动端 [mobile/src/http/interceptor.ts](../../mobile/src/http/interceptor.ts) 与 [mobile/src/http/http.ts](../../mobile/src/http/http.ts)：自动附加 Bearer Token；`http<T>` 解包 `data`，`httpRaw<T>` 保留完整 `CommonResult<T>`；HTTP `401` 或业务 `code === 401` 时清理本地会话并默认跳转登录页（可通过 `skipAuthRedirect` 跳过）。
- 接口文档由 Springdoc OpenAPI `3.2.0` + Knife4j UI `4.5.0`（`knife4j-openapi3-ui`）自动生成：`/v3/api-docs`、`/swagger-ui.html`、`/doc.html`。

## 关键源码与测试

- 通用契约：[CommonResult.java](../../backend/learnloop-common/src/main/java/cn/learnloop/common/pojo/CommonResult.java)、[PageParam.java](../../backend/learnloop-common/src/main/java/cn/learnloop/common/pojo/PageParam.java)、[PageResult.java](../../backend/learnloop-common/src/main/java/cn/learnloop/common/pojo/PageResult.java)、[GlobalErrorCodeConstants.java](../../backend/learnloop-common/src/main/java/cn/learnloop/common/exception/enums/GlobalErrorCodeConstants.java)、[ServiceException.java](../../backend/learnloop-common/src/main/java/cn/learnloop/common/exception/ServiceException.java)
- 框架处理：[SecurityConfig.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/config/SecurityConfig.java)、[GlobalExceptionHandler.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/handler/GlobalExceptionHandler.java)、[SecurityExceptionHandler.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/handler/SecurityExceptionHandler.java)
- 健康检查：[HealthController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/common/HealthController.java)
- 现有测试：[CommonResultTest.java](../../backend/learnloop-common/src/test/java/cn/learnloop/common/pojo/CommonResultTest.java)、[HealthControllerTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/HealthControllerTest.java)、[DefaultDBFieldHandlerTest.java](../../backend/learnloop-framework/src/test/java/cn/learnloop/framework/handler/DefaultDBFieldHandlerTest.java)、[SecurityFrameworkServiceTest.java](../../backend/learnloop-framework/src/test/java/cn/learnloop/framework/security/SecurityFrameworkServiceTest.java)

验证命令：

```powershell
.\backend\mvnw.cmd -f backend/pom.xml test package
```

## 关键约束

- 破坏性字段变更必须同步更新本文件及调用端说明。
- 错误信息不得泄漏堆栈、SQL 语句、内部密钥或他人课程数据。
