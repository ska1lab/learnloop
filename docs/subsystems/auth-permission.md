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

- [SecurityConfig.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/config/SecurityConfig.java)
- [SecurityExceptionHandler.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/handler/SecurityExceptionHandler.java)
- [LoginUser.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/LoginUser.java)
- [TokenAuthenticator.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/TokenAuthenticator.java)
- [TokenAuthenticationFilter.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/TokenAuthenticationFilter.java)
- [SecurityFrameworkService.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/SecurityFrameworkService.java)
- [SecurityFrameworkUtils.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/SecurityFrameworkUtils.java)
- [SecurityFrameworkServiceTest.java](../../backend/learnloop-framework/src/test/java/cn/learnloop/framework/security/SecurityFrameworkServiceTest.java)

## 验证命令

```powershell
# 运行底座单元测试与打包
.\backend\mvnw.cmd -f backend/pom.xml test package
```

## 待补充（业务开发落地后）

- `system` 认证与 RBAC 表 DDL、Service 与 `/api/web/auth/**`、`/api/mobile/auth/**` 接口路径。
- `course` 成员校验服务与越权集成测试场景。
