# 认证与双重权限

> 状态：**设计基线**（仅底座 Security 骨架已落地，业务认证、RBAC 表与课程成员校验待实现）

## 职责与边界

- 负责三类角色（`student` / `teacher` / `admin`）的登录认证、会话管理、角色权限校验和课程成员数据边界校验。
- 借鉴双 Token 模式，但**不包含**多租户（`tenantId`）和企业级数据权限插件。

## 单一事实来源

- Token 持久化（待实现）：PostgreSQL + Redis 缓存。
- 权限校验入口：`learnloop-framework` 中的 `TokenAuthenticationFilter` 与 `@ss`（`SecurityFrameworkService`）。
- 课程归属关系（待实现）：`learnloop-system` 下 `course` 子包的课程成员关系。

## 底座安全组件职责（已实现骨架）

| 组件 | 当前职责 | 状态 |
| --- | --- | --- |
| `LoginUser` | 当前登录用户上下文对象，包含 `userId`、`userType`（`student` / `teacher` / `admin`）、`deptId`，以及相互独立的 `roles` 与 `permissions` 集合 | 已实现 |
| `TokenAuthenticator` | Token 认证扩展点接口；**默认 Bean 返回 `Optional.empty()`（fail-closed）**，尚未实现真实身份认证 | 扩展点骨架（待实现真实校验） |
| `TokenAuthenticationFilter` | 提取 Bearer Token，调用 `TokenAuthenticator` 并将结果写入 `SecurityContext`；异常或无效 Token 时保持未认证状态 | 已实现 |
| `SecurityFrameworkService`（Bean `@ss`） | 方法级 RBAC 校验：`hasPermission` / `hasAnyPermissions` 检查 `permissions`，`hasRole` / `hasAnyRoles` 检查 `roles`；无用户或集合为空时一律返回 `false` | 已实现 |
| `SecurityConfig` | 无状态 Security 过滤链、`BCryptPasswordEncoder`、白名单放行、其余路径默认要求认证，未认证/无权限统一返回 HTTP `401` / `403` JSON | 已实现 |

## 主运行路径（设计基线）

1. **登录**：校验账号密码（BCrypt）→ 生成 `accessToken` + `refreshToken`（双 Token 方向）→ 写入 PG 并按 TTL 写入 Redis → 返回双 Token 与基础用户信息。
2. **请求鉴权**：
   `Authorization: Bearer <accessToken>` → `TokenAuthenticationFilter` 调用 `TokenAuthenticator`（未来读 Redis，未命中回源 PG）→ 校验未过期且未注销 → 构造 `LoginUser`（含独立 `roles` 与 `permissions`）→ 写入 `SecurityContext`。
3. **刷新与登出**：
   - 刷新：校验 `refreshToken` 有效 → 颁发新 `accessToken`（具体有效期与轮换策略待认证模块开发时确定）。
   - 登出 / 强制下线：同时使 Redis 缓存与 PG 对应记录失效，确保对应会话立即失效（具体 Token 失效策略留到认证模块开发时确定）。
4. **双重权限判定**：
   - 第一层（接口级）：`@PreAuthorize("@ss.hasPermission('...')")` 具体操作权限校验（角色校验可作为补充）。
   - 第二层（数据级）：凡涉及课程资料、任务、作业、笔记、错题、学情或 RAG 检索，均须校验当前用户是否为目标 `course_id` 的有效成员且角色匹配。

## 关键约束

- `LoginUser` 中 `roles` 与 `permissions` 是独立概念，不可混用。
- **双重权限缺一不可**：涉及课程数据时，接口级具体操作权限校验与课程成员关系校验缺一不可（角色校验可作为补充）；管理员身份本身也不得被默认解释为拥有全部课程资料的读取权限。
- 鉴权或成员校验异常时默认拒绝（fail-closed），不返回“空集合”代替 `403`。
- 异常访问（跨课程越权、高频失败登录、无权工具调用）必须写入审计日志。
- 学生只能读写本人笔记、错题、作业提交与学习计划；教师只能管理所授课程。

## 当前已落地底座路径

### 后端底座

- [SecurityConfig.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/config/SecurityConfig.java)
- [SecurityExceptionHandler.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/handler/SecurityExceptionHandler.java)
- [LoginUser.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/LoginUser.java)
- [TokenAuthenticator.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/TokenAuthenticator.java)
- [TokenAuthenticationFilter.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/TokenAuthenticationFilter.java)
- [SecurityFrameworkService.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/SecurityFrameworkService.java)
- [SecurityFrameworkUtils.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/SecurityFrameworkUtils.java)
- [SecurityFrameworkServiceTest.java](../../backend/learnloop-framework/src/test/java/cn/learnloop/framework/security/SecurityFrameworkServiceTest.java)

### Web 端会话与开发预览隔离（已实现）

- [session.ts](../../web/src/utils/session.ts)：会话存储单一事实来源（Key、读写、校验、按 Token 归属清理）、`dev-preview` 与 `standard` 会话类型区分、`isDevAuthEnabled()` 开关判定（委托 `resolveDevAuthEnabled` 并在生产态静态关闭）及 `sanitizeRedirectPath()` 站内重定向校验。
- [auth.ts](../../web/src/stores/auth.ts)：Pinia Setup Store，负责响应式会话状态、`sessionVersion` 与 `invalidateSession(requestAccessToken)`；**仅在 `import.meta.env.DEV === true && VITE_ENABLE_DEV_AUTH === 'true'` 时允许本地占位预览登录**，禁用时清理历史 `dev-local-*` 会话；`logout()` 与 `invalidateSession()` 清理共享 `localStorage` 前会比对当前持久化 Token 是否仍属于待清理会话，避免跨标签页误删新会话。
- [request.ts](../../web/src/utils/request.ts)：仅通过 `setAccessTokenProvider` 读取当前有效 Token 并随请求携带 Bearer；遇到 HTTP `401` 或业务 `code === 401` 时携带该次请求实际发送的 Token 通知 `unauthorizedHandler`，不直接清理存储；HTTP/业务 `403` 保留当前会话。
- [main.ts](../../web/src/main.ts)：接线 Token 提供器与单次失效跳转（同一会话并发 401 只清理与跳转一次；旧请求延迟 401 不清理新会话；登录页不重复跳转）。
- [LoginView.vue](../../web/src/views/LoginView.vue)：禁用预览时不展示演示账号、预填密码与预览角色选择器，明确提示后端登录接口暂不可用。
- 测试：[auth.spec.ts](../../web/src/stores/__tests__/auth.spec.ts)、[request.spec.ts](../../web/src/utils/__tests__/request.spec.ts)、[guard.spec.ts](../../web/src/router/__tests__/guard.spec.ts)。
- 路由类型、导航与 404 兜底：[router.d.ts](../../web/src/types/router.d.ts)（Vue Router `RouteMeta` 官方模块增强）、[pages.ts](../../web/src/config/pages.ts)（页面标识与共同元数据单一来源）、[navigation.ts](../../web/src/config/navigation.ts)（侧边栏与工作台快捷入口命名路由引用）、[router/index.ts](../../web/src/router/index.ts)（默认受保护、懒加载与 `document.title` 同步）、[NotFoundView.vue](../../web/src/views/NotFoundView.vue)（已登录访问未知地址展示 404 与返回工作台入口，不静默重定向）。

> 前端预览角色仅用于 UI 布局预览，**不得**作为正式授权依据；未来正式认证须接入 `POST /api/web/auth/login` 并严格执行后端 RBAC + 课程成员关系双重校验。

## 验证命令

```powershell
# 运行底座单元测试与打包
.\backend\mvnw.cmd -f backend/pom.xml test package
```

## 待补充（业务开发落地后）

- `system` 认证与 RBAC 表 DDL、Service 与 `/api/web/auth/**`、`/api/mobile/auth/**` 接口路径。
- `course` 成员校验服务与越权集成测试场景。
