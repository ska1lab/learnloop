# 认证与双重权限

> 状态：**Phase 4b 双重权限已完整落地**（RBAC + 课程成员关系校验 + 越权审计日志均已实现）

## 职责与边界

- 负责三类角色（`student` / `teacher` / `admin`）的登录认证、会话管理、角色权限校验和课程成员数据边界校验。
- 对齐 `yudao` 的双 Token 模式，但**不包含**多租户（`tenantId`）和企业级数据权限插件。

## 单一事实来源

- Token 持久化：PostgreSQL（`system_oauth2_access_token` / `system_oauth2_refresh_token` 精简表）+ Redis 缓存。
- 权限校验入口：`learnloop-starter-security` 中的 `TokenAuthenticationFilter` 与 `@ss` 权限服务。
- 课程归属关系：`learnloop-module-course` 的课程成员表。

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

## 已落地关键类路径

- `backend/learnloop-framework/learnloop-starter-security/src/main/java/cn/learnloop/framework/security/config/LearnLoopSecurityAutoConfiguration.java`
- `backend/learnloop-framework/learnloop-starter-security/src/main/java/cn/learnloop/framework/security/config/LearnLoopSecurityProperties.java`
- `backend/learnloop-framework/learnloop-starter-security/src/main/java/cn/learnloop/framework/security/core/LoginUser.java`
- `backend/learnloop-framework/learnloop-starter-security/src/main/java/cn/learnloop/framework/security/core/SecurityFrameworkUtils.java`
- `backend/learnloop-framework/learnloop-starter-security/src/main/java/cn/learnloop/framework/security/core/filter/TokenAuthenticationFilter.java`
- `backend/learnloop-framework/learnloop-starter-security/src/main/java/cn/learnloop/framework/security/core/service/TokenAuthenticator.java`
- `backend/learnloop-framework/learnloop-starter-security/src/main/java/cn/learnloop/framework/security/core/service/SecurityFrameworkService.java`
- `backend/learnloop-framework/learnloop-starter-mybatis/src/main/java/cn/learnloop/framework/mybatis/core/dataobject/BaseDO.java`
- `backend/learnloop-framework/learnloop-starter-mybatis/src/main/java/cn/learnloop/framework/mybatis/core/handler/DefaultDBFieldHandler.java`
- `backend/learnloop-framework/learnloop-starter-redis/src/main/java/cn/learnloop/framework/redis/config/LearnLoopRedisAutoConfiguration.java`
- `sql/00_init_extensions.sql`
- `sql/01_system_schema.sql`（9 张 `system_*` 表与 `admin`/`teacher`/`student` 基础角色及权限种子数据）
- `backend/learnloop-module-system/src/main/java/cn/learnloop/module/system/config/LearnLoopSystemAutoConfiguration.java`
- `backend/learnloop-module-system/src/main/java/cn/learnloop/module/system/service/auth/AuthServiceImpl.java`
- `backend/learnloop-module-system/src/main/java/cn/learnloop/module/system/service/auth/RedisPgTokenAuthenticator.java`
- `backend/learnloop-module-system/src/main/java/cn/learnloop/module/system/service/permission/PermissionServiceImpl.java`
- `backend/learnloop-module-system/src/main/java/cn/learnloop/module/system/dal/redis/OAuth2TokenRedisDAO.java`
- `backend/learnloop-module-system/src/main/java/cn/learnloop/module/system/controller/admin/auth/AuthController.java`
- `backend/learnloop-module-system/src/main/java/cn/learnloop/module/system/controller/admin/user/UserController.java`
- `backend/learnloop-module-system/src/main/java/cn/learnloop/module/system/controller/admin/dept/DeptController.java`
- `backend/learnloop-module-system/src/main/java/cn/learnloop/module/system/controller/admin/dept/SchoolClassController.java`
- `backend/learnloop-module-system/src/main/java/cn/learnloop/module/system/controller/admin/role/RoleController.java`
- `backend/learnloop-framework/learnloop-starter-security/src/main/java/cn/learnloop/framework/security/core/handler/SecurityExceptionHandler.java`
- `backend/learnloop-module-course/src/main/java/cn/learnloop/module/course/service/member/CourseMembershipService.java`（第二层课程成员/授课教师/本人所有权/资料可见性校验 + 越权审计日志）
- `sql/03_course_schema.sql`

## 验证命令

```powershell
# 启动本地 PostgreSQL（含 pgvector）与 Redis
docker compose up -d --wait

# 运行单元测试与打包（含 401/白名单测试、审计自动填充测试、@ss fail-closed 测试）
.\backend\mvnw.cmd -f backend/pom.xml test package
```

## 已验证越权场景

- 非课程成员访问课程资源 → HTTP `403` + `COURSE_ACCESS_DENIED` 审计日志（`CourseMembershipServiceTest`）。
- 学生访问教师写操作或 `teacher_only` 资料 → HTTP `403` + `COURSE_TEACHER_DENIED` 审计日志。
- 学生访问他人笔记/错题/计划确认 → HTTP `403` + `COURSE_OWNER_DENIED` 审计日志。
- 教师访问非本人授课课程 → HTTP `403` + `COURSE_TEACHER_DENIED` 审计日志。
