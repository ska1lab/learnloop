# M1 安全与审计

> **实施状态**：M1 全部安全审计与环境隔离能力（#31–#53）已实现：含密码策略、Redis Lua 原子限流、`Origin` + `X-LearnLoop-Request: 1` 防护、Redis/PG 故障降级与权威撤销校验、审计 outbox 定时幂等补偿、#51 审计查询范围隔离与只读脱敏、#52 历史令牌/会话/审计留存清理，以及 **#53 移除预览认证与生产环境隔离**。相关设计见[认证与权限](auth-permission.md)、[接口契约](auth-api.md)和[数据模型](auth-database.md)。

## 密码与登录

- 正式密码至少 15 个 Unicode 字符，UTF-8 编码最多 72 字节。前后端均提示两项限制，服务端拒绝超限输入，不截断。允许中文、空格、粘贴和密码管理器，不强制字符组合或定期修改。
- 拦截常见弱密码、与登录名完全相同的密码和与当前密码相同的新密码。泄露等安全事件触发强制重置。系统生成的临时密码为 20 位高强度随机字符。
- 管理员重置时，持锁复核目标范围后，同事务替换密码哈希、递增 `credential_version`、设置 `must_change_password`、撤销全部会话，并将 `PASSWORD_RESET` 与各会话的 `SESSION_REVOKED` 写入审计 outbox。重置事件详情只记录撤销数量。提交后尝试补写，失败由定时任务重试。禁止记录密码、令牌及摘要。
- 旧受限凭据即使在 Redis 中尚未过期，也不能再提交或取消改密（HTTP 401 / `100005`）。本人完成强制改密后才更新 `password_changed_at`，并再次递增凭据版本。
- M1 采用密码单因素登录、限流和审计，暂不接入图形验证码、短信、邮件验证、MFA 或第三方 OAuth 登录。
- 用户不存在、密码错误、账号禁用、终端不匹配统一返回“账号或密码错误”，保持对外响应行为一致。内部原因依次为 USER_NOT_FOUND、INVALID_PASSWORD、ACCOUNT_DISABLED、CLIENT_NOT_ALLOWED。强制改密属于独立登录结果。

## 可配置限流

| 维度 | 初始阈值 | 触发后 |
| --- | --- | --- |
| 规范化登录名 | 10 分钟内连续失败 5 次 | 限制 15 分钟 |
| 来源 IP | 1 分钟内失败 30 次 | 限制 5 分钟 |
| 修改密码验证 | 10 分钟内失败 5 次 | 限制 15 分钟 |
| 单会话刷新 | 1 分钟内超过 10 次 | 临时限流 |

Redis 计数随窗口过期。登录成功清除对应账号失败计数。临时限制不修改账号状态，到期自动解除。监测校园共享出口误限及恶意反复锁定风险。响应行为见[客户端动作](auth-api.md#失败响应与客户端动作)。

## 浏览器会话

登录、刷新、退出等改变 Cookie 会话的请求**严格校验 `Origin` 请求头（不回退读取 `Referer`；缺失、空值、`"null"` 或非白名单来源均返回 `403` 并记录 `ACCESS_DENIED` 审计）**，同时强制携带受控自定义请求头 `X-LearnLoop-Request: 1`。CORS 仅允许明确配置的可信来源，凭据请求不得使用任意来源。Cookie 默认仅当前主机，名称、路径及属性见[终端隔离](auth-api.md#cookie-与刷新)。普通 Bearer 接口维持无状态认证。

## Redis 不可用

| 场景 | 行为 |
| --- | --- |
| 已登录访问 | 回源 PostgreSQL 确认会话及权限，无法确认则拒绝 |
| 密码登录、刷新、受限改密 | 暂停并返回 503，恢复后重新登录获取受限凭据 |
| 主动改密 | 无法完成必要安全校验时暂停 |
| 退出、禁用、角色变更 | 通过 PostgreSQL 持久化撤销，恢复后不得通过陈旧缓存重新获得访问权 |

验收时需模拟缓存故障前已命中、故障期间撤销和恢复后访问三个连续阶段。客户端收到服务不可用响应时保留现有会话状态，不自动重放刷新请求。

## 审计事件

| 范围 | 事件 |
| --- | --- |
| 认证与会话 | LOGIN_SUCCESS、LOGIN_FAILURE、LOGIN_RATE_LIMITED、LOGOUT、SESSION_REVOKED、TOKEN_REUSE_DETECTED |
| 用户管理 | USER_CREATED、USER_IMPORTED、USER_UPDATED、USERNAME_CHANGED、USER_ENABLED、USER_DISABLED |
| 凭据与授权 | PASSWORD_CHANGED、PASSWORD_RESET、ROLE_GRANTED、ROLE_REVOKED |
| 授权拒绝 | ACCESS_DENIED、MANAGEMENT_SCOPE_DENIED |
| 后续模块 | M2 按[课程安全设计](course-security.md#业务历史与安全审计)接入 COURSE_ACCESS_DENIED，Agent 模块接入 AGENT_TOOL_DENIED |

正常刷新与普通查询无需逐次写入审计表。所有环境禁止在普通日志和审计详情中记录密码、令牌、受限凭据及其摘要。审计扩展字段按白名单筛选并脱敏。

### 批量开户（#47）

`USER_IMPORTED` 每批记录一次汇总，目标用户 ID 为空。详情仅含 `total`、`successCount`、`errorCount`、`studentCount`、`teacherCount`。成功审计与账号、扩展资料、基础角色同事务。解析及行校验失败单独记录，写入冲突先退出事务再查重并记录失败。权限拒绝沿用安全链。上传容器提前拒绝的超限请求不会进入业务服务。

临时密码沿用单用户开户规则，成功响应使用 `Cache-Control: no-store`。服务端不生成凭据文件。Web 仅在当前弹窗内存中暂存，下载后清除并释放对象 URL，关闭、退出或会话切换均丢弃。下载失败可在弹窗内重试生成，不重提开户。

### 写入与失败

- 创建用户、授予角色等敏感业务变更与审计同事务，写入失败则回滚。
- 登录失败和越权拒绝使用独立事务记录；**登录流程不将外层查询/失败判定包入长事务**，避免失败写入（`REQUIRES_NEW`）在小容量数据库连接池下与外层连接形成嵌套死锁，且审计异常不得阻断失败计数与限流。审计不可用仍拒绝访问，并记录脱敏运行异常。
- 紧急禁用、撤销会话等收权动作与[待补偿事件](auth-database.md#sys_audit_outbox)在同一 PostgreSQL 事务内持久化。提交后撤销立即生效，不等待正式日志写入，并通过 `AuditLogService.scheduleOutboxFlushAfterCommit` 在事务提交后合并触发一次尽力补写。定时任务按 `event_id` 幂等补写，失败保留待处理记录并更新重试次数和时间。已写入后重复投递不得产生第二条日志。M1 不引入消息队列或独立日志平台。
- 启用账号（`USER_ENABLED`）及授予管理员角色（`ROLE_GRANTED`）等非紧急收权操作直写 `sys_audit_log`，写入失败整事务回滚；撤销管理员角色（`ROLE_REVOKED`）与禁用账号（`USER_DISABLED`）同属紧急收权，走 `sys_audit_outbox` 与合并补写。
- 数据库或补偿写入故障导致事务无法提交时，不得报告撤销成功。无法确认访问有效性时拒绝访问，不能依赖旧缓存放行。

### 查看范围

独立管理员可查询全平台安全事件。兼任管理员的教师仅可查看授权范围内普通师生的账号管理日志，须同时过滤以下三个维度（已随 #51 落地）：

- **操作者维度**：`actor_user_id = 当前兼管教师 ID`（排除独立管理员、其他兼管教师及匿名/系统事件）。
- **事件类型白名单（7 项）**：仅允许 `USER_CREATED`、`USER_IMPORTED`、`USER_UPDATED`、`USERNAME_CHANGED`、`USER_ENABLED`、`USER_DISABLED`、`PASSWORD_RESET`；`SESSION_REVOKED`、管理员授权变化（`ROLE_GRANTED` / `ROLE_REVOKED`）、登录事件与全平台安全异常均不可见。
- **目标用户维度**：目标须为未删除且不持有 `admin` 角色的普通师生（自动排除本人及后续升权为兼管者的教师）；仅对 `USER_IMPORTED` 兼容 `target_user_id IS NULL`（批次汇总）。

筛选、分页总数和详情执行相同限制。兼管教师直接查询越权或不存在的事件 ID 均统一返回 HTTP `403`（事务外记录 `MANAGEMENT_SCOPE_DENIED`，不泄露 `targetUserId`，保留会话）以防存在性探测；独立管理员查不存在 ID 返回业务码 `404`。读取端再次经白名单过滤 `detail` 并复用 `SessionDisplaySanitizer.maskIp` 脱敏 IP。普通教师与学生仅可查看本人有效会话，无审计查询权限。M1 严格只读，不提供编辑、任意删除或审计导出。

## 留存与环境

- 受限凭据保留 10 分钟。轮换及撤销令牌摘要保留至所属会话绝对到期（`sys_session.expires_at <= nowUtc` 方可清理，守护 C04 重用检测窗口）。历史会话默认失效 30 天后清理（同时要求 `expires_at <= nowUtc`、`LEAST(COALESCE(revoked_at, expires_at), expires_at) <= nowUtc - sessionRetention` 且 `NOT EXISTS` 子令牌记录），安全审计日志默认保留 180 天，待补偿事件 `sys_audit_outbox` **永不由留存任务清理**（守护 D05）。
- 已随 #52 通过 [DataRetentionScheduler.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/retention/DataRetentionScheduler.java) 与 [DataRetentionServiceImpl.java](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/retention/DataRetentionServiceImpl.java) 实现：严格按 **`sys_session_token` → `sys_session` → `sys_audit_log`** 三阶段分批删除（每批独立 `REQUIRES_NEW` 短事务 + PostgreSQL `FOR UPDATE SKIP LOCKED`），重复执行幂等无额外副作用；配置项统一使用 `learnloop.retention.*` 前缀（`enabled` 默认 `true`、`cron` 默认 `0 30 3 * * *`、`zone` 默认 `UTC`、`session-retention` 默认 `P30D`、`audit-log-retention` 默认 `P180D`、`batch-size` 默认 `500` 范围 `1..5000`、`max-batches-per-run` 默认 `20`）。审计记录仅允许通过该受控留存任务清理。
- 两端预览登录路径、角色模拟、历史本地会话兼容及 `VITE_ENABLE_DEV_AUTH` 配置已随 **#53** 全部移除。所有环境均使用真实认证；全环境通过 `server.error.*` 禁止默认 `/error` 堆栈与错误详情，[GlobalExceptionHandler.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/handler/GlobalExceptionHandler.java) 仅返回通用错误响应并配合 [LogSanitizer.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/handler/LogSanitizer.java) 脱敏运行日志中的凭据、令牌、Cookie 与 64 位摘要。
- 开发和测试环境允许通过 `@Profile({"(dev | test) & !prod"})` + `LEARNLOOP_DEMO_ENABLED=true` + 合规 `LEARNLOOP_DEMO_PASSWORD` 显式初始化演示数据。开发环境默认开放接口文档（`LEARNLOOP_SWAGGER_ENABLED=true`），测试环境按需开关。
- 生产环境（[application-prod.yaml](../../backend/learnloop-admin/src/main/resources/application-prod.yaml) + [ProductionEnvironmentGuard.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/config/ProductionEnvironmentGuard.java)）执行 fail-fast 启动校验（在 DataSource/Flyway/Redisson 建立连接前）：禁止与 `dev`/`test` 混配、禁止空或占位 `DB_PASSWORD`、禁止 `learnloop.demo.enabled=true`、强制关闭 Swagger/Knife4j/webjars（缺失配置按 fail-closed 视为违规，运行时由 [ApiDocsDisabledFilter.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/ApiDocsDisabledFilter.java) 对匿名与已认证请求统一返 `404`）、锁定 MyBatis-Plus `NoLoggingImpl` 并禁止 SQL 相关 logger 设 `DEBUG`/`TRACE`、强制 HTTPS（[HttpsEnforcementFilter.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/HttpsEnforcementFilter.java) + `server.forward-headers-strategy: framework`，仅豁免 `/api/health`）与 `Secure` Cookie、强制显式裸 `https://` Origin（禁 `*`/环回/userinfo/path/query）与 CORS 来源，并开启 HSTS、`X-Content-Type-Options: nosniff` 与 `X-Frame-Options: DENY`。生产部署**必须在可信反向代理处终结 TLS 并强制覆盖 `X-Forwarded-Proto`，后端端口不对公网直露**，防止客户端伪造请求头绕过 HTTPS 校验。

## 受控头像（#48）

头像目录不向静态资源服务器开放。服务端只以随机 UUID 定位当前文件，拒绝外链和客户端文件路径，读取不跟随文件符号链接。图片解码前限制尺寸，使用 ImageIO 与 TwelveMonkeys WebP 解码后重新编码，丢弃原始元数据。详见[头像接口](auth-api.md#导入与头像)。

写入前复核会话与权限并锁定用户，更新引用与 `USER_UPDATED` 审计同事务提交，仅记录变更字段。回滚清除新文件，提交后删除旧文件。进程意外退出可能留下孤立文件，备份或清理时对照数据库引用。管理范围拒绝返回 HTTP 403，独立记录 `MANAGEMENT_SCOPE_DENIED`，保留会话。
