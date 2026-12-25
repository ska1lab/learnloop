# 统一 API 契约与错误码

> 状态：**工程化底座、M1.1 双端认证接口与 M1.2 全部接口（#39–#46）已实现**（`GET /api/health`、`/api/web/auth/**`、`/api/mobile/auth/**`、`GET/POST /api/web/system/users`、`GET/PATCH /api/web/system/users/{id}`、`PUT /api/web/system/users/{id}/status`、`POST /api/web/system/users/{id}/reset-password`、`GET /api/web/system/roles`、`PUT /api/web/system/users/{id}/roles`、`GET/PATCH /api/{web,mobile}/profile`、`POST /api/{web,mobile}/profile/change-password` 及 `100xxx`/`101001`/`101002`/`101003` 业务错误码已落地；M1.3 [批量开户、模板下载与受控头像](auth-api.md#导入与头像)已实现，课程/RAG/Agent 业务接口待实现）

## 业务接口通用约定（M1.1 起已遵循）

- 采用 REST 资源路径，资源名用复数，路径小写、单词用短横线分隔。GET 查询，POST 创建或执行独立动作，PUT 完整替换，PATCH 局部修改，DELETE 删除或撤销。JSON 字段使用 camelCase。
- 实体 ID 用十进制字符串，数量用数值。时间点使用 UTC ISO 8601（如 `2026-12-22T08:30:00Z`），日期用 `YYYY-MM-DD`，有效期按秒。数据库 TIMESTAMP 统一使用 UTC 语义，后端显式转换，客户端按本地时区展示。
- 空集合返回 `[]`，可选字段无值返回 `null`。PATCH 省略字段保持原值，显式 null 仅能清空可选字段。无数据成功仍返回完整响应，data 为 null。
- [M1 接口清单与认证错误处理](auth-api.md)描述目标行为，下文现有请求封装与异常处理说明描述当前底座。

## 统一响应结构

JSON 接口统一返回 `CommonResult<T>`（包名 `cn.learnloop.common.pojo`），前端对应类型定义见 [web/src/types/api.ts](../../web/src/types/api.ts) 与 [mobile/src/http/types.ts](../../mobile/src/http/types.ts)。文件下载成功时直接返回文件，失败仍返回 JSON 错误。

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

通用分页对象已落地（已由 `GET /api/web/system/users` 使用）：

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
- `/api/web/**`：教师 / 管理员 Web 端接口（`cn.learnloop.web.controller.web`，已实现 `/api/web/auth/**`、`GET/POST /api/web/system/users`、`GET/PATCH /api/web/system/users/{id}`、`PUT /api/web/system/users/{id}/status`、`POST /api/web/system/users/{id}/reset-password`、`GET /api/web/system/roles`、`PUT /api/web/system/users/{id}/roles` 与 `/api/web/profile{,/change-password}`，其余管理与业务接口待实现）。
- `/api/mobile/**`：学生 Mobile 端接口（`cn.learnloop.web.controller.mobile`，已实现 `/api/mobile/auth/**` 与 `/api/mobile/profile{,/change-password}`，其余个人中心与业务接口待实现）。
- 当前匿名访问白名单（定义于 `SecurityConfig` 与 `application.yaml`）：
  `/api/health`、`/api/{web,mobile}/auth/{login,logout,refresh,change-required-password,cancel-password-change}`。仅当 `learnloop.swagger.enabled=true`（非生产默认开启）时动态追加 `/v3/api-docs`、`/v3/api-docs/**`、`/swagger-ui.html`、`/swagger-ui/**`、`/doc.html`、`/webjars/**`；关闭时由 `ApiDocsDisabledFilter` 统一返回 HTTP `404`。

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
| `429` | `TOO_MANY_REQUESTS` | `请求过于频繁，请稍后重试` | 已实现（登录与刷新限流，返回 HTTP `429`） |
| `500` | `INTERNAL_SERVER_ERROR` | `系统异常` | 已实现（`GlobalExceptionHandler` 兜底 `Exception`） |
| `501` | `NOT_IMPLEMENTED` | `功能未实现或未开启` | 仅定义常量（暂无触发路径） |
| `503` | `SERVICE_UNAVAILABLE` | `服务暂不可用` | 已实现（Redis / PostgreSQL 故障降级，返回 HTTP `503`） |
| `999` | `UNKNOWN` | `未知错误` | 仅定义常量（暂无触发路径） |

## 业务错误码分段规划（`100xxx` 已落地）

| 段位 | 范围 | 含义 |
| --- | --- | --- |
| 认证 | `100xxx` | 登录、会话与凭据 |
| 用户 | `101xxx` | 用户管理 |
| 权限 | `102xxx` | 角色与授权 |
| 课程 | `200xxx` | 课程教学 |
| 资料 | `300xxx` | 教学资料与 RAG |
| 智能体 | `400xxx` | Agent 工作流 |

六位业务码沿用通用码之外的独立范围，已在 [ErrorCode.java](../../backend/learnloop-common/src/main/java/cn/learnloop/common/exception/ErrorCode.java) 注释、`AuthErrorCodeConstants`（含 `101001` `USERNAME_EXISTS`、`101002` `OLD_PASSWORD_WRONG`）与 `SystemErrorCodeConstants`（含 `101003` `USER_NOT_FOUND`）中落地。

## HTTP 状态码与业务错误码

`SecurityConfig`、`SecurityExceptionHandler`、`TokenAuthenticationFilter` 与 `GlobalExceptionHandler` 对认证/权限/限流/服务不可用显式返回对应的 HTTP 状态码（`401` / `403` / `429` / `503`）；其余业务异常（如 `100010`、`100012`）与参数校验异常默认返回 **HTTP `200`** 搭配非 `0` 业务 `code`：

| 场景 | HTTP 状态码 | 响应体 `code` | 处理来源 |
| --- | --- | --- | --- |
| `GET /api/health` | `200` | `0` | `HealthController` |
| `POST /api/health` | `200` | `405` | `GlobalExceptionHandler#handleMethodNotSupported` |
| 匿名访问受保护路径 | `401` | `401` | `SecurityConfig` `authenticationEntryPoint` |
| 令牌过期/无效/撤销/受限凭据失效 | `401` | `100001`–`100005` | `TokenAuthenticationFilter` / `GlobalExceptionHandler` |
| 方法级 `@PreAuthorize` 或跨端令牌过滤链拒绝 | `403` | `403` | `SecurityExceptionHandler` / `ClientTypeEnforcementFilter` / `SecurityConfig` |
| 登录或刷新限流 | `429` | `429` | `GlobalExceptionHandler` |
| Redis / PostgreSQL 故障无法可靠鉴权或执行认证 | `503` | `503` | `TokenAuthenticationFilter` / `GlobalExceptionHandler` |
| 其他业务异常（如 `100010`、`100012`）及参数校验异常 | `200` | `400` / `404` / `500` 或业务码 | `GlobalExceptionHandler` |

> 调用端不得假设所有错误响应都会返回与业务 `code` 相同的 HTTP 状态码。HTTP 请求成功且响应结构合法时，统一以 `code === 0` 作为业务成功判定依据（`success` 为等价便捷字段）。

## 鉴权与前端请求约定

- 除白名单接口外，请求头携带：`Authorization: Bearer <accessToken>`。
- 未认证访问受保护路径返回 HTTP `401` 与 `{ "code": 401, "data": null, "msg": "账号未登录", "success": false }`。
- 双端认证接口（`/api/web/auth/**`、`/api/mobile/auth/**`）已按 [M1 认证与用户管理 API](auth-api.md) 实现。
- 前端请求封装现状：
  - Web 端 [web/src/utils/request.ts](../../web/src/utils/request.ts) 与 [web/src/types/api.ts](../../web/src/types/api.ts)：
    - **类型与空值语义**：`CommonResult<T>.data` 为 `T | null`；`HealthPayload` 精确约束为 `{ status: 'UP', service: 'learnloop-admin', timestamp: string }`（无任意索引签名或宽泛 `string` 兼容）。
    - **运行时校验**：将响应体视为未经验证的数据，严格校验普通对象结构、`data` 属性存在性（区分缺失 `data` 与合法 `data: null`）、`code`（整数）、`msg`（字符串）、`success`（布尔值）以及 `success === (code === 0)` 一致性；`GET /api/health` 在 [web/src/api/health.ts](../../web/src/api/health.ts) 边界通过 `isValidHealthPayload` 校验业务载荷，异常数据不会在工作台展示为“已连接”。
    - **返回语义**：`request<T>` 解包必需的业务数据，若 `data` 为 `null` 或 `undefined` 抛出 `invalid_response`；`requestRaw<T>` 保留完整 `CommonResult<T>`，允许合法 `data: null` 成功响应。原始 Axios 实例不再对外默认导出。
    - **异常分类（`ApiError`）**：通过 `kind` 区分 `business`、`unauthorized`、`forbidden`、`rate_limited`、`service_unavailable`、`network`、`timeout`、`canceled`、`invalid_response`、`http`，并保留 `httpStatus` / `businessCode`；无后端状态或业务码的错误（`network` / `timeout` / `canceled` / `invalid_response`）的 `code` 设为 `null`（不使用与业务成功冲突的 `0`）。异常信息不包含 Token、密码或敏感请求数据。
    - **认证联动**：通过 [web/src/utils/session.ts](../../web/src/utils/session.ts) / `setAccessTokenProvider` 附加有效 Bearer Token；HTTP `401` 或业务 `code === 401` 时携带本次请求发送的 Token 通知未登录回调（由 `stores/auth.ts` 统一去重清理，旧请求延迟 `401` 不影响新会话）；HTTP/业务 `403` 保留当前会话；主动取消（`AbortController`）归类为 `canceled`，不误报断网。
  - 移动端 [mobile/src/http/interceptor.ts](../../mobile/src/http/interceptor.ts) 与 [mobile/src/http/http.ts](../../mobile/src/http/http.ts)：克隆请求头后附加 Bearer Token 并记录 `_dispatchedToken`；`http<T>` 解包 `data`，`httpRaw<T>` 保留完整 `CommonResult<T>`；统一使用 `MobileApiError` 区分 `business`、`auth`、`rate_limited`、`service_unavailable`、`http`、`network`、`timeout`、`canceled`、`invalid_response`；仅在 `100001` 时触发单飞刷新与最多一次重试，`403`/`429`/`503`/网络异常保留会话，延迟 `401` 不会误清新会话。
- 接口文档由 Springdoc OpenAPI `3.2.0` + Knife4j UI `4.5.0`（`knife4j-openapi3-ui`）自动生成：`/v3/api-docs`、`/swagger-ui.html`、`/doc.html`（生产环境 `prod` 默认关闭且经 `ApiDocsDisabledFilter` 拦截返回 `404`）。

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
