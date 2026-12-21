# 认证与双重权限

> 状态：**设计基线**（仅底座 Security 骨架已落地，业务认证、RBAC 表与课程成员校验待实现）

## 职责与边界

- 负责三类角色（`student` / `teacher` / `admin`）的登录认证、会话管理、角色权限校验和课程成员数据边界校验。
- 借鉴双 Token 模式，但**不包含**多租户（`tenantId`）和企业级数据权限插件。

## 单一事实来源

- Token 持久化（待实现）：PostgreSQL + Redis 缓存。
- 权限校验入口：`learnloop-framework` 中的 `TokenAuthenticationFilter` 与 `@ss` 权限服务。
- 课程归属关系（待实现）：`learnloop-system` 下 `course` 子包的课程成员表。

## 主运行路径

1. **登录**：校验账号密码（BCrypt）→ 生成 `accessToken` + `refreshToken` → 写入 PG 并按 TTL 写入 Redis → 返回双 Token 与基础用户信息。
2. **请求鉴权**：
   `Authorization: Bearer <accessToken>` → `TokenAuthenticationFilter` 读 Redis（未命中回源 PG）→ 校验未过期且未注销 → 构造 `LoginUser(userId, userType, deptId, roles)` → 写入 `SecurityContext`。
3. **刷新与登出**：
   - 刷新：校验 `refreshToken` 有效 → 颁发新 `accessToken`（旧 Token 按策略失效或等待过期）。
   - 登出 / 强制下线：同时删除 Redis 缓存与 PG 对应记录，立即生效。
4. **双重权限判定**：
   - 第一层（接口级）：`@PreAuthorize("@ss.hasPermission('...')")` 或角色校验。
   - 第二层（数据级）：凡涉及课程资料、任务、作业、笔记、错题、学情或 RAG 检索，均须校验当前用户是否为目标 `course_id` 的有效成员且角色匹配。

## 关键约束

- 鉴权或成员校验异常时默认拒绝（fail-closed），不返回“空集合”代替 `403`。
- 异常访问（跨课程越权、高频失败登录、无权工具调用）必须写入审计日志。
- 学生只能读写本人笔记、错题、作业提交与学习计划；教师只能管理所授课程。

## 当前已落地底座路径

- `backend/learnloop-common/src/main/java/cn/learnloop/common/domain/BaseEntity.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/config/SecurityConfig.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/config/MybatisPlusConfig.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/config/RedisConfig.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/handler/DefaultDBFieldHandler.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/handler/SecurityExceptionHandler.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/LoginUser.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/SecurityFrameworkUtils.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/TokenAuthenticationFilter.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/TokenAuthenticator.java`
- `backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/SecurityFrameworkService.java`
- `sql/00_init_extensions.sql`

## 验证命令

```powershell
# 运行底座单元测试与打包
.\backend\mvnw.cmd -f backend/pom.xml test package
```

## 待补充（业务开发落地后）

- `system` 认证与 RBAC 表 DDL、Service 与 `/api/web/auth/**`、`/api/mobile/auth/**` 接口路径。
- `course` 成员校验服务与越权集成测试场景。
