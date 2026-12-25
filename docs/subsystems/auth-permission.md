# 认证与双重权限

> 状态：**M1.1 真实认证核心链路已实现**（#30–#38，含 Code Review 整改）；**M1.2 全部 8 个子任务（#39–#46）已实现**（用户查询、创建、资料维护、启停保护、教师兼管角色分配与撤销、重置密码、个人资料及主动改密）；M1.3 已实现批量开户（#47）、受控头像（#48）、会话与审计管理及留存清理（#49–#52）。移除预览开关与 M2 课程成员校验待实现。

## 职责与边界

- 负责三类角色（`student` / `teacher` / `admin`）的登录认证、会话管理、角色权限校验和课程成员数据边界校验。
- 借鉴双 Token 模式，但**不包含**多租户（`tenantId`）和企业级数据权限插件。

## 单一事实来源

- 表结构、索引与迁移方案见 [M1 认证与权限数据模型](auth-database.md)。
- Token 持久化（M1.1 已实现）：PostgreSQL + Redis 缓存，见 [auth-database.md](auth-database.md)。
- 权限校验入口：`learnloop-framework` 中的 `TokenAuthenticationFilter` 与 `@ss`（`SecurityFrameworkService`）。
- 课程归属关系（待实现）：`learnloop-system` 下 `course` 子包的课程成员关系。

## 底座安全组件职责（已实现骨架）

| 组件 | 当前职责 | 状态 |
| --- | --- | --- |
| `LoginUser` | 当前登录用户上下文对象，包含 `userId`、`userType`（`student` / `teacher` / `admin`）、`deptId`，以及相互独立的 `roles` 与 `permissions` 集合 | 已实现 |
| `TokenAuthenticator` | Token 认证扩展点接口；`learnloop-system` 已提供真实实现 `DatabaseTokenAuthenticator`（基于 PG 权威状态 + Redis 缓存），未装配时默认 fail-closed 返回 `Optional.empty()` | 已实现 |
| `TokenAuthenticationFilter` | 提取 Bearer Token，调用 `TokenAuthenticator` 并将结果写入 `SecurityContext`；异常或无效 Token 时保持未认证状态 | 已实现 |
| `SecurityFrameworkService`（Bean `@ss`） | 方法级 RBAC 校验：`hasPermission` / `hasAnyPermissions` 检查 `permissions`，`hasRole` / `hasAnyRoles` 检查 `roles`；无用户或集合为空时一律返回 `false` | 已实现 |
| `SecurityConfig` | 无状态 Security 过滤链、`BCryptPasswordEncoder`、白名单放行、其余路径默认要求认证，未认证/无权限统一返回 HTTP `401` / `403` JSON | 已实现 |

## M1 账号与生命周期（访谈已确认；初始化/登录/强制改密已实现，用户管理待 M1.2/M1.3）

三端共用[平台账号与登录名](../../GLOSSARY.md)，登录名全局唯一，按字符串保留前导零。[业务身份与系统角色分离](../adr/0001-account-identity-and-roles.md)。业务身份创建后固定，学生和教师身份互斥。

### 开户与管理员保护

- 首次部署从环境变量读取初始管理员登录名和初始密码，凭据不得提交到 Git。初始化可重复执行，已有管理员时不得覆盖其密码。
- 关闭公开注册。管理员通过 Web 用户管理页面查询、筛选和手动创建账号，也可下载 Excel 模板批量导入师生。整批检查必填项、格式、表内及库内登录名重复情况。任一行失败则整批不写入，返回错误行和原因。
- 管理员不得禁用本人或移除自己的管理员角色。任何操作后至少保留一名启用的独立管理员，并发操作也须满足此约束。

### 资料维护

| 资料 | 维护规则 |
| --- | --- |
| 登录名、真实姓名 | 必填。管理员可纠错，修改登录名时保留用户 ID 并记录变更历史 |
| 头像、手机号、邮箱 | 选填。本人和管理员可维护，未设置头像时使用默认头像 |
| 学院、学生的专业与年级及行政班级、教师的职称 | 选填。管理员维护，M1 不建设组织架构管理 |
| 管理员备注 | 选填，仅授权范围内的管理员可查看和维护，个人中心不返回 |
| 系统角色、账号状态 | 管理员在授权范围内管理 |

### 密码与停用

- 手动创建和导入账号时，系统生成随机临时密码，仅在成功后提供一次，由管理员安全交付。数据库只保存密码哈希。首次登录须先修改密码，完成前不得访问其他业务。
- 各端提供个人信息和修改密码功能。本人主动改密须验证原密码。忘记密码时由管理员核实身份后重置，记录审计日志并立即使全部旧会话失效，下次登录须改密。管理员不能查看原密码，M1 不提供短信或邮件找回。
- 账号创建后为启用状态。禁用时立即使全部会话失效并拒绝登录，保留登录名和历史教学记录。重新启用后须重新登录。M1 不开放账号删除。

## M1 系统角色与授权（访谈已确认；基础 RBAC 种子已实现，授权管理待 M1.2）

数据库通过初始化 SQL 预置角色、权限和角色权限关系。用户只通过角色获得操作权限，多角色取并集。M1 仅开放合法的角色分配，不提供自定义角色、权限编辑、角色继承、个人授权或通配权限。

| 业务身份 | 不可移除的基础角色 | 可附加角色 |
| --- | --- | --- |
| 学生 | `student` | 无 |
| 教师 | `teacher` | `admin` |
| 管理人员 | `admin` | 无 |

### 管理范围

- 后端先校验具体操作权限，再校验操作者的业务身份、目标账号及变更后的角色组合。仅检查 `admin` 无法区分[两类管理员](../../GLOSSARY.md)。
- 两类管理员均可管理普通师生账号。只有独立管理员可以创建独立管理员、管理其他管理员账号、授予或撤销教师的管理员角色。兼任管理员的教师不得通过导入、资料修改、重置密码等途径绕过限制。
- 管理员角色仅授予明确的平台管理权限。独立管理员无教学权限。教师兼任管理员后仍按课程成员关系和资源可见性访问教学数据。

### 操作权限与 Web 展示

权限标识采用 `模块:资源:操作`。M1 操作权限及其接口映射统一维护在 [M1 API 契约](auth-api.md)。

Web 使用统一工作台，登录时无需选择角色。前端定义静态路由与菜单，依据后端返回的有效权限控制导航、页面和按钮，结合管理范围限制目标操作。M1 不建动态菜单表。后端独立校验每次请求。

## M1 认证与会话（访谈已确认；核心链路已随 M1.1 实现，在线会话管理待 M1.3）

### 登录与鉴权

- BCrypt 校验通过后，须改密的用户仅获得 10 分钟有效的受限凭据，仅可改密或取消，不可刷新或访问普通业务。改密成功立即撤销受限凭据，用户重新登录。
- 正常登录创建独立会话，签发[随机不透明双令牌](../adr/0002-opaque-session-tokens.md)，服务端持久化令牌摘要。访问令牌有效期 30 分钟。刷新令牌有效期及会话绝对上限均为 Web 7 天、Mobile 14 天，轮换不得延长绝对上限。时限及会话数量上限通过 `learnloop.*` 配置。
- `Authorization: Bearer <accessToken>` → `TokenAuthenticationFilter` 调用 `TokenAuthenticator` → 确认令牌与会话有效、账号启用 → 构造 `LoginUser`（含独立的角色和权限集合）写入 `SecurityContext`。
- PostgreSQL 是会话有效性的最终依据。Redis 按有效期缓存，未命中或不可用时受控回源。撤销须立即生效，缓存命中也不得凭陈旧授权放行。无法可靠确认时拒绝访问并记录异常。

### 刷新与客户端

- 每次刷新原子轮换双令牌。已消费的刷新令牌再次使用即撤销对应会话并记审计，不设宽限期。响应丢失按[客户端规则](auth-api.md#cookie-与刷新)处理。故障降级与审计范围见[安全与审计](auth-security.md)。
- M1 验收 Web 和 Mobile H5。访问令牌、用户信息与权限仅存内存，刷新令牌通过 HttpOnly Cookie 传递。生产环境设置 Secure、合适的 SameSite 与路径范围，并保护 Cookie 接口免受 CSRF。页面重载后通过刷新恢复会话。原生 App 和小程序按后续交付范围另行适配。
- 仅在访问令牌过期时自动续期。并发请求共享刷新结果，浏览器多标签页协调刷新，刷新接口不递归刷新。原请求最多自动重试一次，写请求须确认未执行或具备幂等保障。旧响应不得覆盖或清除新会话。
- 会话失效时清理并跳转登录，403 保留会话，网络错误提示可恢复，不能据此判定账号失效。

### 会话管理与撤销

- 独立管理员和兼任管理员的教师最多各 2 个并发会话，普通教师和学生各 3 个。同一浏览器共享会话的标签页只计一次。超限撤销最早创建的会话。
- 本人可退出当前、指定或全部会话。管理员可在授权范围内按用户查询有效会话、强制下线指定或全部会话。展示必要的账号、终端、客户端、登录时间、最近活动时间、到期时间和脱敏 IP，列表不返回令牌或摘要。
- 退出或强制下线立即使目标会话的访问和刷新资格失效。账号禁用、重置密码、主动改密、角色授予或撤销、登录名变更均撤销全部会话。普通资料更新保留会话。移出课程仅立即收回相应课程访问权。

### 双重权限判定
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
- [auth.ts](../../web/src/stores/auth.ts)（Mobile 对应 [auth.ts](../../mobile/src/store/auth.ts)）：Pinia Setup Store，真实会话访问令牌、`sessionId` 与身份信息**仅存内存**（不落 `localStorage` / `uni` 存储），通过统一跨标签页锁协调登录、刷新与退出并附带单调 `syncOrder` 与 `sessionId`；依据服务端返回的非认证性 `sessionId`（双方缺省时才以身份字段兜底，单边缺省保守判定为新会话）区分“同一次登录内的正常轮换”与“新登录/账号切换/同账号重登（含丢广播）”：本地刷新或广播刷新发现归属变更时原子更新状态并推进 `loginEpoch`，同时返回 `invalid` 阻止旧业务请求重放，并使旧退出返回 `false`（UI 不误跳登录页）。仅在 `import.meta.env.DEV === true && VITE_ENABLE_DEV_AUTH === 'true'` 时允许本地占位预览登录（待 M1.3 #53 移除），禁用时清理历史 `dev-local-*` 会话。
- [sessionSync.ts](../../web/src/utils/sessionSync.ts)（Mobile 对应 [sessionSync.ts](../../mobile/src/utils/sessionSync.ts)）：支持 Web Locks API 时提供跨标签页互斥锁；不支持时降级为**独立页内 Promise 串行队列**（保证当前页面内登录、刷新、退出严格串行，异常不阻塞后续队列且不重放任务，但不保证多个独立标签页之间具有强互斥能力）。
- [request.ts](../../web/src/utils/request.ts)：通过 `setAccessTokenProvider` 读取当前内存 Token 携带 Bearer；遇到 `401 / 100001` 时触发单飞自动续期并在确认身份未切换后最多重试一次；`403`、`429`、`503` 及网络异常保留当前会话。
- [main.ts](../../web/src/main.ts)：接线 Token 提供器、身份提供器、启动期会话恢复与失效处理（旧请求延迟 `401` 不清理新会话；登录页不重复跳转）。
- [LoginView.vue](../../web/src/views/LoginView.vue)：真实登录与强制改密表单；禁用预览时不展示演示账号、预填密码与预览角色选择器；受限凭据过期（`100005`）回到常规登录表单。
- 测试：[auth.spec.ts](../../web/src/stores/__tests__/auth.spec.ts)、[request.spec.ts](../../web/src/utils/__tests__/request.spec.ts)、[guard.spec.ts](../../web/src/router/__tests__/guard.spec.ts)。
- 路由类型、导航与 404 兜底：[router.d.ts](../../web/src/types/router.d.ts)（Vue Router `RouteMeta` 官方模块增强）、[pages.ts](../../web/src/config/pages.ts)（页面标识与共同元数据单一来源）、[navigation.ts](../../web/src/config/navigation.ts)（侧边栏与工作台快捷入口命名路由引用）、[router/index.ts](../../web/src/router/index.ts)（默认受保护、懒加载与 `document.title` 同步）、[NotFoundView.vue](../../web/src/views/NotFoundView.vue)（已登录访问未知地址展示 404 与返回工作台入口，不静默重定向）。

> 前端预览角色仅用于开发 UI 布局预览（待 M1.3 #53 移除），**不得**作为正式授权依据；正式认证已接入 `/api/web/auth/**` 与 `/api/mobile/auth/**`，业务接口须严格执行后端 RBAC + 课程成员关系双重校验。

## 验证命令

```powershell
# 运行底座单元测试与打包
.\backend\mvnw.cmd -f backend/pom.xml test package
```

## 待补充（M1.2 后续 / M1.3 与业务落地后）

- **已落地（M1.2 #39）**：
  - 后端管理范围校验与审计：[ManagementScope.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/ManagementScope.java)、[ManagementScopeGuard.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/ManagementScopeGuard.java)、[SystemUserServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/SystemUserServiceImpl.java)、[SysUserMapper.xml](../../backend/learnloop-system/src/main/resources/mapper/system/SysUserMapper.xml)、[WebSystemUserController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemUserController.java)。
  - Web 统一路由权限守卫、403 页与用户查询界面：[pages.ts](../../web/src/config/pages.ts)、[router/index.ts](../../web/src/router/index.ts)、[usePermission.ts](../../web/src/composables/usePermission.ts)、[ForbiddenView.vue](../../web/src/views/ForbiddenView.vue)、[SystemUsersView.vue](../../web/src/views/SystemUsersView.vue)。
- **已落地（M1.2 #40）**：
  - 后端创建账号、临时密码生成与复用校验：[TemporaryPasswordGenerator.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/auth/TemporaryPasswordGenerator.java)、[ContactFieldValidator.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/ContactFieldValidator.java)、[UsernameNormalizer.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/UsernameNormalizer.java)、[CreateUserBO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/bo/CreateUserBO.java)、[CreateUserVO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/vo/CreateUserVO.java)、[SystemUserServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/SystemUserServiceImpl.java)、[ManagementScopeGuard.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/ManagementScopeGuard.java)、[WebSystemUserController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemUserController.java)。
  - Web 端开户抽屉与一次性密码交付：[CreateUserSheet.vue](../../web/src/components/users/CreateUserSheet.vue)、[SystemUsersView.vue](../../web/src/views/SystemUsersView.vue)。
- **已落地（M1.2 #45）**：
  - 后端双端共享个人中心：[UpdateProfileBO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/bo/UpdateProfileBO.java)、[UserProfileVO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/vo/UserProfileVO.java)、[ProfileServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/profile/ProfileServiceImpl.java)、[ProfileControllerSupport.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/common/ProfileControllerSupport.java)、[WebProfileController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebProfileController.java)、[MobileProfileController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/mobile/MobileProfileController.java)。
  - Web 个人中心：[profile.ts](../../web/src/api/profile.ts)、[ProfileView.vue](../../web/src/views/ProfileView.vue)。
  - Mobile H5 个人中心：[profile.ts](../../mobile/src/api/profile.ts)、[pages/profile/index.vue](../../mobile/src/pages/profile/index.vue)、[pages/profile/info.vue](../../mobile/src/pages/profile/info.vue)。
- **已落地（M1.2 #46）**：
  - 后端主动改密、限流与统一会话撤销：[ChangePasswordBO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/bo/ChangePasswordBO.java)、[UserSessionRevocationService.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/auth/UserSessionRevocationService.java)、[AuthRateLimiter.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/auth/AuthRateLimiter.java)、[ProfileServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/profile/ProfileServiceImpl.java)、[ProfileControllerSupport.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/common/ProfileControllerSupport.java)。
  - Web 端主动改密与密码策略：[passwordPolicy.ts](../../web/src/utils/passwordPolicy.ts)、[ChangePasswordCard.vue](../../web/src/components/profile/ChangePasswordCard.vue)、[ProfileView.vue](../../web/src/views/ProfileView.vue)、[LoginView.vue](../../web/src/views/LoginView.vue)。
  - Mobile H5 主动改密与密码策略：[passwordPolicy.ts](../../mobile/src/utils/passwordPolicy.ts)、[pages/profile/password.vue](../../mobile/src/pages/profile/password.vue)、[pages/profile/index.vue](../../mobile/src/pages/profile/index.vue)、[pages/login/index.vue](../../mobile/src/pages/login/index.vue)。
- **已落地（M1.2 #41）**：
  - 后端管理员局部维护资料与登录名：[UpdateUserBO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/bo/UpdateUserBO.java)、[SysUserMapper.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/mapper/SysUserMapper.java)、[SysStudentProfileMapper.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/mapper/SysStudentProfileMapper.java)、[SysTeacherProfileMapper.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/mapper/SysTeacherProfileMapper.java)、[SystemUserServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/SystemUserServiceImpl.java)、[WebSystemUserController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemUserController.java)。
  - Web 端编辑用户抽屉与公共校验：[EditUserSheet.vue](../../web/src/components/users/EditUserSheet.vue)、[validation.ts](../../web/src/utils/validation.ts)、[SystemUsersView.vue](../../web/src/views/SystemUsersView.vue)。
- **已落地（M1.2 #42）**：
  - 后端账号启停与并发独立管理员保护：[UpdateUserStatusBO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/bo/UpdateUserStatusBO.java)、[SysUserMapper.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/mapper/SysUserMapper.java)（`pg_advisory_xact_lock` + `countEnabledIndependentAdmins` 绕过一级缓存 + 禁用递增 `credential_version`）、[AuditLogService.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/auth/AuditLogService.java)（统一 `scheduleOutboxFlushAfterCommit` 与状态/角色脱敏键）、[SystemUserServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/SystemUserServiceImpl.java)、[WebSystemUserController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemUserController.java)。
  - Web 端启停二次确认弹窗与权限显隐：[ToggleUserStatusDialog.vue](../../web/src/components/users/ToggleUserStatusDialog.vue)、[SystemUsersView.vue](../../web/src/views/SystemUsersView.vue)。
- **已落地（M1.2 #43）**：
  - 后端独立管理员专属范围校验、可分配角色查询与教师兼管授权/撤销：[ManagementScopeGuard.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/ManagementScopeGuard.java)（`requireIndependentAdminScope`）、[UpdateUserRolesBO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/bo/UpdateUserRolesBO.java)、[RoleVO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/vo/RoleVO.java)、[SysRoleMapper.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/mapper/SysRoleMapper.java)、[SystemUserServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/SystemUserServiceImpl.java)、[WebSystemRoleController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemRoleController.java)、[WebSystemUserController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemUserController.java)。
  - Web 端角色分配弹窗与权限显隐：[AssignRoleDialog.vue](../../web/src/components/users/AssignRoleDialog.vue)、[SystemUsersView.vue](../../web/src/views/SystemUsersView.vue)。
- **已落地（M1.2 #44）** 由 [SystemUserServiceImpl.resetPassword](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/SystemUserServiceImpl.java) 校验管理范围。兼管教师不得重置任何管理员（含本人），越权记 `MANAGEMENT_SCOPE_DENIED` 并保留操作者会话。独立管理员本人须通过个人中心验证旧密码。Web 通过 [ResetPasswordDialog.vue](../../web/src/components/users/ResetPasswordDialog.vue) 二次确认，并与开户共用 [TemporaryPasswordPanel.vue](../../web/src/components/users/TemporaryPasswordPanel.vue)。
- **已落地（M1.3 #49）**：
  - 后端个人设备脱敏与撤销闭环：[SessionDisplaySanitizer.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/session/SessionDisplaySanitizer.java)（IPv4/IPv6 脱敏与 UA 摘要，供 #50 复用）、[MySessionVO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/vo/MySessionVO.java)、[MySessionServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/session/MySessionServiceImpl.java)、[AuthServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/auth/AuthServiceImpl.java)（`logoutAll` 递增 `credential_version` 并全会话撤销）、[AuthControllerSupport.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/common/AuthControllerSupport.java)、[ProfileControllerSupport.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/common/ProfileControllerSupport.java)。
  - Web 端设备管理：[session.ts](../../web/src/types/session.ts)、[MyDevicesCard.vue](../../web/src/components/profile/MyDevicesCard.vue)、[ProfileView.vue](../../web/src/views/ProfileView.vue)、[LoginView.vue](../../web/src/views/LoginView.vue)。
  - Mobile H5 端设备管理：[useMobileDevices.ts](../../mobile/src/composables/useMobileDevices.ts)、[pages/profile/devices.vue](../../mobile/src/pages/profile/devices.vue)、[pages/profile/index.vue](../../mobile/src/pages/profile/index.vue)、[pages/login/index.vue](../../mobile/src/pages/login/index.vue)。
- **已落地（M1.3 #50）**：
  - 后端管理端在线会话与强制下线：[SessionPageQueryBO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/bo/SessionPageQueryBO.java)、[SystemSessionVO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/vo/SystemSessionVO.java)、[SysSessionMapper.xml](../../backend/learnloop-system/src/main/resources/mapper/system/SysSessionMapper.xml)、[SystemSessionServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/session/SystemSessionServiceImpl.java)、[WebSystemSessionController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemSessionController.java)、[WebSystemUserController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemUserController.java)（`DELETE /{id}/sessions`）。
  - Web 端在线会话管理页：[sessions.ts](../../web/src/api/sessions.ts)、[ForceLogoutDialog.vue](../../web/src/components/sessions/ForceLogoutDialog.vue)、[SystemSessionsView.vue](../../web/src/views/SystemSessionsView.vue)、[pages.ts](../../web/src/config/pages.ts)、[navigation.ts](../../web/src/config/navigation.ts)、[router/index.ts](../../web/src/router/index.ts)。
- **已落地（M1.3 #51）**：
  - 后端安全审计只读查询与三维范围隔离：[AuditLogPageQueryBO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/bo/AuditLogPageQueryBO.java)、[AuditLogPageFilter.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/bo/AuditLogPageFilter.java)、[AuditLogSummaryVO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/vo/AuditLogSummaryVO.java)、[AuditLogDetailVO.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/domain/vo/AuditLogDetailVO.java)、[SysAuditMapper.xml](../../backend/learnloop-system/src/main/resources/mapper/system/SysAuditMapper.xml)、[SystemAuditServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/audit/SystemAuditServiceImpl.java)、[WebSystemAuditController.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemAuditController.java)。
  - Web 端审计日志只读页面与详情抽屉：[audit.ts](../../web/src/types/audit.ts)、[api/audit.ts](../../web/src/api/audit.ts)、[AuditLogDetailSheet.vue](../../web/src/components/audit/AuditLogDetailSheet.vue)、[SystemAuditView.vue](../../web/src/views/SystemAuditView.vue)、[pages.ts](../../web/src/config/pages.ts)、[navigation.ts](../../web/src/config/navigation.ts)、[router/index.ts](../../web/src/router/index.ts)。
- **批量开户（#47）**：[SystemUserImportServiceImpl](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/SystemUserImportServiceImpl.java) 与模板下载均要求 `system:user:import` 和有效管理范围。独立管理员与兼管教师只能批量创建普通师生。计算密码哈希后，写入事务锁定并复核操作者、会话及权限。详见[导入契约](auth-api.md#导入与头像)。
- **头像（#48）**  本人凭当前会话读写，管理入口分别要求查询与更新权限，并经 ManagementScopeGuard 校验目标。兼管教师通过管理路径不能读写任何管理员头像，含自身。详见[头像契约](auth-api.md#导入与头像)。
- **待补充**：`course` 成员校验服务与越权集成测试场景。
