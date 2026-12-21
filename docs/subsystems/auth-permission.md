# 认证与双重权限

> 状态：**Phase 2 安全底座已实现**（登录与双 Token 持久化待 Phase 3 `learnloop-module-system` 落地）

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

## 验证命令

```powershell
# 启动本地 PostgreSQL（含 pgvector）与 Redis
docker compose up -d --wait

# 运行单元测试与打包（含 401/白名单测试、审计自动填充测试、@ss fail-closed 测试）
.\backend\mvnw.cmd -f backend/pom.xml test package
```

## 待补充（Phase 3 落地后）

- 双 Token 表 DDL 与 `TokenAuthenticator` Redis/PG 实现类路径。
- 跨课程越权与 Token 失效集成测试。
