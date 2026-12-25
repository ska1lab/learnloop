# M1 认证与用户管理 API

> **实施状态**：双端认证接口（`/auth/login`、`/auth/refresh`、`/auth/logout`、`/auth/logout-all`、`/auth/me`、`/auth/change-required-password`、`/auth/cancel-password-change`）已随 **M1.1（#31–#36）与 M1.3（#49）实现**；Web 用户管理、角色、在线会话与安全审计查询接口（`GET/POST /system/users`、`GET/PATCH /system/users/{id}`、`PUT /system/users/{id}/status`、`POST /system/users/{id}/reset-password`、`GET /system/roles`、`PUT /system/users/{id}/roles`、`GET /system/sessions`、`DELETE /system/sessions/{id}`、`DELETE /system/users/{id}/sessions`、`GET /system/audit-logs`、`GET /system/audit-logs/{id}`）及双端个人中心接口（`GET/PATCH /profile`、`POST /profile/change-password`、`GET /profile/sessions`、`DELETE /profile/sessions/{id}`）已随 **M1.2（#39–#46）与 M1.3（#49–#51）实现**。Web 批量开户已随 #47 实现，受控头像已随 #48 实现。当前底座行为见[统一 API 契约](api-contract.md)。字段示例用于说明结构，敏感值均为占位符。

## 调用约定

Web 与 Mobile 使用独立 Controller，共享业务服务。下表相对路径分别拼接 `/api/web` 和 `/api/mobile`。仅 Web 的管理接口不能从 Mobile 调用。服务端根据入口校验账号身份与会话终端，不接受客户端声明的角色、终端或登录身份。

下表响应列表示 CommonResult 的 data。空成功为 null，分页为 {list, total}。除明确列出的特殊凭据流程外，使用 Bearer 访问令牌，模板下载也须鉴权。个人操作只面向登录本人，禁止传入目标用户 ID。管理接口须同时检查操作权限和[目标管理范围](auth-permission.md#管理范围)，列表与详情同样受限。

- 受限凭据使用 `X-Password-Change-Token`。登录、刷新、退出等 Cookie 会话操作须携带 `X-LearnLoop-Request: 1` 并严格校验来源。凭据响应统一设置 `Cache-Control: no-store`。
- 列表默认按创建或事件发生时间降序、ID 降序排列。会话按登录时间降序、ID 降序排列。详情按资料与管理范围返回，排除密码和令牌相关字段。个人中心不返回管理员备注。

## 两端认证

| 方法 | 路径 | 请求与凭据 | 成功结果 |
| --- | --- | --- | --- |
| POST | /auth/login | JSON 仅 username、password | 正常登录或强制改密，见下文 |
| POST | /auth/refresh | 当前终端刷新 Cookie | 新访问令牌及剩余时限，轮换 Cookie |
| POST | /auth/logout | 当前会话凭据 | null，撤销当前会话并清对应 Cookie，重复退出成功，不影响后续新会话 |
| POST | /auth/logout-all | 访问令牌（`no-store`，不进匿名白名单） | null（已实现 #49：锁用户行、递增 `credential_version` 使未过期受限凭据立即失效、经 `UserSessionRevocationService` 撤销本人全部活跃会话并清当前终端刷新 Cookie，写入汇总 `LOGOUT` / `SESSION_REVOKED` outbox 审计） |
| GET | /auth/me | 访问令牌 | 当前用户身份、角色和权限 |
| POST | /auth/change-required-password | 请求头携带受限凭据，正文 newPassword | null，凭据失效，重新登录 |
| POST | /auth/cancel-password-change | 请求头携带受限凭据 | null，取消本次流程，仍须改密 |

登录请求示例

```json
{"username":"T10086","password":"<用户输入>"}
```

正常登录示例。刷新令牌只通过 Set-Cookie 下发；`sessionId` 为来自 `sys_session.id` 的可选十进制字符串（向后兼容，同一次登录轮换期间保持不变，新登录或同账号重登必变更，不具备独立认证能力）。

```json
{"code":0,"data":{"loginState":"AUTHENTICATED","accessToken":"<访问令牌>","expiresIn":1800,"sessionExpiresAt":"2026-12-29T08:00:00Z","sessionId":"1001"},"msg":"","success":true}
```

强制改密示例。受限凭据不能调用普通接口或刷新。

```json
{"code":0,"data":{"loginState":"PASSWORD_CHANGE_REQUIRED","changePasswordToken":"<受限凭据>","expiresIn":600},"msg":"","success":true}
```

GET /auth/me 的 data 示例，权限集合已简化。

```json
{"id":"10001","username":"T10086","realName":"张老师","userType":"teacher","avatarUrl":null,"roles":["teacher","admin"],"permissions":["system:user:list","system:user:create"]}
```

### Cookie 与刷新

| 入口 | 刷新 Cookie | Path |
| --- | --- | --- |
| Web | ll_web_refresh | /api/web/auth |
| Mobile H5 | ll_mobile_refresh | /api/mobile/auth |

两端各自通过统一的终端级跨标签页锁（Web Locks API）串行协调登录、刷新和退出，并通过 `BroadcastChannel` 附带单调 `syncOrder` 与 `sessionId` 同步完整身份状态，防止旧请求/旧响应或延迟广播覆盖新会话。`SESSION_LOGGED_IN` 仅表示真实新登录；刷新接口完成令牌轮换（含发送方首次发现会话归属变化）统一广播 `SESSION_REFRESHED`，由各接收方按自身 `sessionId` 独立判定归属：同会话轮换不推进登录代际，排队中的主动退出继续读取最新有效访问令牌执行；跨账号或新 `sessionId` 会立即推进登录代际并更新归属，使旧退出和旧业务请求重试全部失效（旧退出返回 `false`，UI 不误跳登录页）。缺乏 Web Locks 时显式告警并降级为页内 Promise 串行队列（详见[认证与双重权限](auth-permission.md#web-与-mobile-会话与纯真实认证53-已移除预览认证)），缺乏 BroadcastChannel 时退化为单标签页模式。使用 HttpOnly、默认 SameSite=Lax、生产 Secure，按部署域名复核，Cookie 认证接口须防 CSRF。退出按对应名称及路径清除。访问令牌、身份信息与 `sessionId` 只存内存。页面重载主动刷新恢复，正常登录或恢复后通过 /auth/me 获取最新身份。

刷新请求禁止自动重试。响应丢失后无法安全恢复则提示重新登录。服务端按 `sys_session -> sys_session_token` 顺序加行锁并在加锁后绕过 MyBatis 一级缓存重读权威令牌状态；重复提交已使用的刷新令牌在普通刷新限流前即触发会话撤销与 `TOKEN_REUSE_DETECTED` 审计。来源校验、限流及审计可见范围见[安全与审计](auth-security.md)。

## 两端个人中心

| 方法 | 路径 | 请求 | 成功结果 |
| --- | --- | --- | --- |
| GET | /profile | 无 | 本人可见的公共资料与身份资料（已实现 #45，排除 `remark` 与敏感凭据） |
| PATCH | /profile | mobile、email 中的变更字段 | null（已实现 #45，严格白名单，禁止未知/受限字段及指定用户查询参数，均返回 `400`；显式 `null` 或空白串清空可选字段；不撤销当前会话并记录脱敏 `USER_UPDATED` 审计） |
| POST | /profile/change-password | oldPassword、newPassword | null（已实现 #46，严格白名单、禁指定用户参数、`no-store`；原密码错误返回 `101002` 并按 `userId` 限流 `5 次/10 分钟 → 15 分钟 429`；新密码策略不合格返回 `100012` 且不计入失败次数；成功后递增 `credential_version`、撤销全部活跃会话及旧受限凭据、清除当前终端刷新 Cookie、记录脱敏 `PASSWORD_CHANGED`/`SESSION_REVOKED` 审计） |
| GET | /profile/sessions | 无 | 本人有效会话数组（已实现 #49：`MySessionVO[]`，按 `login_at DESC, id DESC` 排序，含 `id`/`clientType`/`deviceInfo`/`maskedIp`/`loginAt`/`lastActiveAt`/`expiresAt`/`current`，禁止指定用户参数与 `no-store`，IPv4 脱敏为 `a.b.*.*`、IPv6 脱敏为 `g0:g1:*:*` 或 `::*`，`deviceInfo` 为可读浏览器/系统摘要，不含真实令牌、摘要或原始 UA） |
| DELETE | /profile/sessions/{id} | 本人会话 ID | null（已实现 #49：禁止指定用户参数与 `no-store`；本人有效会话撤销后未选中设备保持有效，撤销当前会话时顺带清除刷新 Cookie 并记 `LOGOUT`，撤销其他本人会话记 `SESSION_REVOKED` / `USER_REVOKE_SESSION`；本人已撤销或已过期会话幂等返回 `200 / data: null`；他人或不存在会话 ID 统一返 HTTP `403` 并事务外独立记录 `ACCESS_DENIED` / `SESSION_OWNER_MISMATCH`） |
| GET | /profile/avatar | 可选版本 v | PNG 二进制 |
| POST | /profile/avatar | 图片文件 | `{"avatarUrl":"..."}` |

`GET /profile` 的 `data` 示例（学生端；教师端 `studentProfile` 为 `null` 并返回 `teacherProfile`，独立管理员两者均为 `null`；绝不包含 `remark` 或任何凭据字段）：

```json
{"id":"10002","username":"2023001001","realName":"张三","userType":"student","avatarUrl":null,"mobile":"13800138000","email":"stu@example.edu.cn","college":"计算机学院","roles":["student"],"studentProfile":{"major":"软件工程","grade":"2023","className":"一班"},"teacherProfile":null,"lastLoginAt":"2026-12-24T08:00:00Z","passwordChangedAt":null,"createTime":"2026-12-20T08:00:00Z"}
```

会话展示仅需会话 ID、终端、设备或客户端摘要、脱敏 IP、登录时间、最近活动时间、到期时间及当前会话标识。管理列表还需用户标识、姓名和登录名。不返回真实凭据或摘要。

## Web 用户与角色管理

| 方法 | 路径 | 权限 | 请求 → 成功结果 |
| --- | --- | --- | --- |
| GET | /system/users | system:user:list | 分页及筛选 → 用户摘要分页 |
| GET | /system/users/{id} | system:user:query | 用户 ID → 管理范围内的资料、角色与状态 |
| POST | /system/users | system:user:create | 开户资料 → id、username、temporaryPassword |
| PATCH | /system/users/{id} | system:user:update | 可维护资料的变更字段 → null |
| PUT | /system/users/{id}/status | system:user:change-status | status → null |
| POST | /system/users/{id}/reset-password | system:user:reset-password | 用户 ID → 一次性临时密码 |
| PUT | /system/users/{id}/roles | system:user:assign-role | 完整 roles 集合 → null |
| GET | /system/users/import-template | system:user:import | 无 → XLSX 模板文件 |
| POST | /system/users/import | system:user:import | XLSX 文件 → 整批导入结果 |
| GET | /system/roles | system:user:assign-role | 无 → 可分配角色集合 |
| GET | /system/users/{id}/avatar | system:user:query | 可选版本 v → PNG 二进制 |
| POST | /system/users/{id}/avatar | system:user:update | 图片文件 → `{"avatarUrl":"..."}` |

查询支持 `pageNo`、`pageSize`、`keyword`（登录名或姓名，`ILIKE` 转义包含）、`userType`、`status`、`roleCode`、`college`、`major`（学生专业，#39 补充）、`grade`、`className`、`professionalTitle`（教师职称，#39 补充）。`GET /system/users` 返回最小必要列表字段（`UserSummaryVO`，不含 `mobile`/`email`/`remark`）；`GET /system/users/{id}` 返回授权范围内的详情（含 `mobile`/`email`/`remark`）。两接口严格先执行[管理范围](auth-permission.md#管理范围)隔离（独立管理员查询全平台，兼任管理员的教师仅查询未担任 `admin` 角色的普通师生，含排除自身）再统计总数与返回详情；超范围或无管理范围调用返回 HTTP `403` 并记录 `MANAGEMENT_SCOPE_DENIED` 审计，授权范围内用户不存在返回 `101003`（`USER_NOT_FOUND`）。资料字段与[资料维护规则](auth-permission.md#资料维护)一致。普通编辑不能写入密码、身份、状态、角色或外部头像 URL。教师资料使用 teacherProfile.professionalTitle。创建学生示例及对应响应如下。

```json
{"username":"2023001001","realName":"张三","userType":"student","college":"计算机学院","studentProfile":{"major":"软件工程","grade":"2023","className":"一班"}}
```

```json
{"code":0,"data":{"id":"10002","username":"2023001001","temporaryPassword":"<临时密码>"},"msg":"","success":true}
```

`POST /system/users` 已实现（#40）：必填 `username`（去除首尾空白、保留前导零与原大小写，长度 3–64，仅允许 `A-Za-z0-9._-` 且不能全为点，按 `lower(btrim(username))` 全局唯一；重复含大小写变体及并发唯一冲突均返回 `101001`）、`realName`、`userType`（`student`/`teacher`/`admin`）；选填 `college`、`mobile`、`email`、`remark` 及对应身份专属资料（`studentProfile` / `teacherProfile`，全空时不建子表行）。拒绝未知/受限字段（如 `password`、`status`、`roles`、`avatarUrl`、`mustChangePassword`）及身份资料错配（均返回 `400`）。仅独立管理员可创建独立管理员，兼任管理员的教师创建 `admin` 返回 `403` 并记录 `MANAGEMENT_SCOPE_DENIED`。系统通过 `SecureRandom` 生成 20 位无歧义随机临时密码（排除 `0/O/o`、`1/I/l`，至少含大小写字母与数字），仅成功响应一次性返回并设置 `Cache-Control: no-store`，禁止写入日志与审计表；新建账号 `status=ENABLED`、`must_change_password=true`、`credential_version=1`，同事务写入唯一基础角色与 `USER_CREATED` 审计（失败整事务回滚）。

`PATCH /system/users/{id}` 已实现（#41）：需要 `system:user:update` 权限与目标[管理范围](auth-permission.md#管理范围)（兼任管理员的教师编辑任何管理员含自身返回 `403` 并记 `MANAGEMENT_SCOPE_DENIED`；授权范围内用户不存在返回 `101003`）。严格白名单仅允许 `username`、`realName`、`college`、`mobile`、`email`、`remark`、`studentProfile`（`major`/`grade`/`className`）、`teacherProfile`（`professionalTitle`），拒绝任何未知/受限字段（如 `userType`、`password`、`roles`、`status`、`avatarUrl`）及身份资料错配（含对不匹配身份传 `null` 或 `{}`，均返回 `400`）。严格遵循 PATCH 语义：省略字段保持原值；必填字段（`username`/`realName`）显式 `null` 或空白返 `400`；可选字段显式 `null` 或空白清空为 `NULL`（匹配身份传 `studentProfile: null` / `teacherProfile: null` 清空子表全部可选字段）。修改 `username` 复用规范化规则与 `uk_sys_user_username_norm` 唯一性校验（重复含大小写变体及禁用账号占用、并发 `23505` 冲突均返回 `101001`），仅在存储值实际改变时保留内部 `id` 及既有子表/角色关联，同事务经 `UserSessionRevocationService` 撤销目标用户全部会话并写入 `USERNAME_CHANGED`（`oldUsername`/`newUsername`/`count`）审计；仅修改普通资料时保留全部会话并写入仅含字段名的脱敏 `USER_UPDATED` 审计（审计写入失败整事务回滚）。响应设置 `Cache-Control: no-store`，成功 `data: null`。

`PUT /system/users/{id}/status` 已实现（#42）：需要 `system:user:change-status` 权限与目标[管理范围](auth-permission.md#管理范围)（兼任管理员的教师操作任何管理员含本人返回 HTTP `403` 并记 `MANAGEMENT_SCOPE_DENIED`，保留操作者会话；授权范围内目标不存在返回 `101003`；禁止修改本人状态返回业务码 `400`）。请求体严格白名单仅接受 `status`（`ENABLED` / `DISABLED`），未知字段或非法状态返回业务码 `400`。针对独立管理员的禁用在事务内先获取 PostgreSQL 事务级咨询锁 `pg_advisory_xact_lock` 再锁目标用户行并绕过 MyBatis 一级缓存重查启用独立管理员数，`<= 1` 时拒绝（业务码 `400`），确保并发互禁仍至少保留一名启用独立管理员（B07/B08）。禁用分支同事务递增 `credential_version`（立即失效受限改密凭据）、调用 `UserSessionRevocationService` 撤销全部活跃会话、将 `USER_DISABLED` 与各会话 `SESSION_REVOKED` 写入 `sys_audit_outbox`（事务或补偿写入失败则返回 `503` 并回滚，不报成功），提交后驱逐 Redis 缓存并尽力合并补写（正式审计失败留待定时任务按 `event_id` 幂等补写）；保留资料、登录名与历史记录，禁用账号登录仍统一返回 `100010`。启用分支不恢复旧会话（须重新登录），同事务直写 `USER_ENABLED` 审计（失败整事务回滚）。响应设置 `Cache-Control: no-store`，成功 `data: null`。

`GET /system/roles` 与 `PUT /system/users/{id}/roles` 已实现（#43）：两接口均标注 `@PreAuthorize("@ss.hasPermission('system:user:assign-role')")` 并设置 `Cache-Control: no-store`，且在服务层通过 `ManagementScopeGuard.requireIndependentAdminScope` 强制限定仅独立管理员可调用（兼任管理员的教师、普通教师与学生调用均返回 HTTP `403` 并记录 `MANAGEMENT_SCOPE_DENIED` 或 `ACCESS_DENIED`，保留操作者会话与目标角色）。`PUT` 入参严格白名单仅接受完整 `roles` 数组（拒绝未知/重复/空白/非法角色码及空集合，均返业务码 `400`），禁止修改本人角色（业务码 `400`），目标不存在返 `101003`；校验身份—角色组合：`student` 仅允许 `["student"]`、`admin` 仅允许 `["admin"]`、`teacher` 仅允许 `["teacher"]` 或 `["teacher","admin"]`（基础角色不可撤销，学生不能获 `admin`）。变更时同事务锁用户行并绕过一级缓存重读当前角色，集合无变化幂等返回；授予或撤销 `admin` 均刷新 `updater/update_time` 并调用 `UserSessionRevocationService` 立即撤销全部旧会话（`ROLE_CHANGED`），重新登录后菜单、按钮与真实接口权限同步变化。授予 `admin` 直写 `ROLE_GRANTED` 审计（失败整事务回滚）；撤销 `admin` 与 `ROLE_REVOKED` 补偿事件同事务写入 `sys_audit_outbox` 并复用合并补写与定时幂等补写（事务/outbox 失败返 `503` 并回滚）。

`POST /system/users/{id}/reset-password`（#44）无需请求体。Web 先确认目标身份和退出影响。后端要求 `system:user:reset-password` 和目标[管理范围](auth-permission.md#管理范围)。越权返回 HTTP 403，独立管理员重置本人或 ID 非法返回业务码 `400`，目标不存在返回 `101003`。

仅成功响应的 `data` 含字符串 `id`、`username`、`temporaryPassword`。沿用开户的 20 位随机密码规则，设置 `Cache-Control: no-store` 和 `Pragma: no-cache`。关闭结果即清除，详情不可再次读取。重复重置仅最后一次提交的密码有效，禁用状态保持不变。

### 导入与头像

Excel 与头像均使用 `multipart/form-data`，文件字段名为 `file`。

**批量开户（#47）** 由 [WebSystemUserImportController](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/web/WebSystemUserImportController.java) 提供。模板下载成功返回 XLSX 附件，失败返回统一 JSON。导入使用同步请求，Web 超时 180 秒，超时后先核对用户列表与审计，禁止自动重放。

| 固定表头顺序 | 填写规则 |
| --- | --- |
| 登录名、姓名、用户类型 | 必填。登录名用文本保存，保留前导零。用户类型填 `student` 或 `teacher` |
| 学院 | 师生均可选填 |
| 专业、年级、行政班级 | 仅学生选填 |
| 职称 | 仅教师选填 |

使用一个工作表，首行为表头，跳过全空行。只接受 1–500 行数据的 `.xlsx`，文件最大 2 MiB，压缩包最多 256 项，解压合计最多 32 MiB。禁止公式、宏和模板外数据。字段长度和账号规则同单用户创建。表内及库内按规范化登录名查重，停用和软删除账号仍占用登录名。

数据库不可用或事务失败按统一契约返回 HTTP 与业务码 `503`。文件或表头无效、行数超限返回业务码 `400`。行校验失败或并发唯一冲突返回以下结构，客户端须检查 `imported`。整批零开户，无 `credentials`。错误中的 `row` 为 Excel 实际行号，`field` 为列对应的字段名。

```json
{"code":0,"data":{"imported":false,"total":60,"successCount":0,"errors":[{"row":5,"field":"username","message":"登录名已存在"}]},"msg":"","success":true}
```

成功时 `imported=true`，`successCount=total`，`errors=[]`。`credentials` 按原始行序返回，每项包含 `row`、`username`、`realName`、`userType` 和 `temporaryPassword`。仅当次成功响应交付初始凭据，由 Web 在本地生成 XLSX 供一次性下载，服务端不留存明文文件。丢失后通过重置恢复。开户、导入或重置的凭据响应禁止缓存与日志记录。无法解析文件、权限不足和系统异常按失败处理。

#### 受控头像（#48）

- 本人使用 `/api/{web|mobile}/profile/avatar`，目标取自会话。Web 管理入口使用 `/api/web/system/users/{id}/avatar`，读写均校验目标管理范围。两个资料 PATCH 接口拒绝写入 `avatarUrl`。
- POST 仅接收一个名为 `file` 的文件。仅支持 JPG/JPEG、PNG、WebP 静态图片，最大 2 MiB，单边不超过 8192 像素，总像素不超过 1600 万。扩展名、MIME、容器和实际解码必须一致，失败返回业务码 400。服务端等比缩小至最长边不超过 512 像素并重编码为 PNG。
- 成功返回 `CommonResult`，例如 `data = {"avatarUrl":"/api/web/profile/avatar?v=<uuid>"}`。本人资料及 `/auth/me` 使用本人路径，用户列表和详情使用管理路径，未设置时为 null。GET 必须带 Bearer，成功返回 `image/png`，禁止缓存，版本过期或文件不存在返回 HTTP 404。客户端仅用鉴权请求取得 Blob，加载失败回退首字头像，替换或卸载时释放对象 URL。
- `learnloop.avatar.storage-dir` 由 `AVATAR_STORAGE_DIR` 覆盖，默认 `${user.home}/.learnloop/avatars`。私有目录仅供服务进程读写。复用 `sys_user.avatar_url`，无需迁移。

## Web 会话与审计

会话按用户、终端、登录时间范围筛选。审计按操作者、目标用户、事件类型、结果和时间范围筛选。先限定[可见范围](auth-security.md#查看范围)，再统计、排序和分页。

| 方法 | 路径 | 权限 | 请求 → 成功结果 |
| --- | --- | --- | --- |
| GET | /system/sessions | system:session:list | 分页及用户筛选 → 有效会话分页（已实现 #50：支持 `userId`/`keyword`/`clientType`/`loginFrom`/`loginTo` UTC 筛选，先按管理范围过滤再分页统计；兼管教师排除含 `admin` 角色账号；复用 `SessionDisplaySanitizer` 脱敏 IP 与设备摘要，不含令牌或摘要，`no-store`） |
| DELETE | /system/sessions/{id} | system:session:revoke | 会话 ID → null（已实现 #50：与查询权限分离；先校验管理范围，兼管教师操作任何管理员会话含已失效会话均返 HTTP `403` + 事务外 `MANAGEMENT_SCOPE_DENIED`；独立管理员操作本人返 `400`；不存在返 `404`；已失效幂等成功；有效撤销记 `SESSION_REVOKED` / `ADMIN_FORCE_LOGOUT` 并驱动缓存失效，`no-store`） |
| DELETE | /system/users/{id}/sessions | system:session:revoke | 用户 ID → null（已实现 #50：先校验管理范围，目标不存在返 `101003`；独立管理员操作本人返 `400`；事务内锁用户行并复核范围，批量撤销该用户全部有效会话并记 `SESSION_REVOKED` / `ADMIN_FORCE_LOGOUT_ALL`，不影响其他用户，`no-store`） |
| GET | /system/audit-logs | system:audit:list | 分页及事件筛选 → 审计摘要分页（已实现 #51：支持 `actorUserId`/`actorKeyword`/`targetUserId`/`targetKeyword`/`eventType`/`result`/`occurredFrom`/`occurredTo` UTC 筛选，先按操作者/目标/事件类型三维度过滤再统计总数与分页，默认 `occurred_at DESC, id DESC`；不返回 `detail`、原始 IP 或凭据摘要，`no-store`） |
| GET | /system/audit-logs/{id} | system:audit:query | 事件 ID → 脱敏审计详情（已实现 #51：与列表权限分离，复用同一三维可见范围校验；独立管理员查不存在返业务码 `404`；兼管教师查超范围或不存在统一返 HTTP `403` + 事务外 `MANAGEMENT_SCOPE_DENIED` 且不泄露 `targetUserId` 并保留会话；读取端二次白名单脱敏 `detail` 与 `maskedIp`，`no-store`） |

## 失败响应与客户端动作

失败响应示例

```json
{"code":100001,"data":null,"msg":"访问令牌已过期","success":false}
```

| HTTP | code | 含义与处理 |
| --- | --- | --- |
| 401 | 401 | 未登录，进入登录页 |
| 401 | 100001 | 访问令牌过期，仅此错误触发自动刷新 |
| 401 | 100002 | 访问令牌无效，清除对应会话 |
| 401 | 100003 | 会话已撤销，清除对应会话 |
| 401 | 100004 | 刷新令牌失效，重新登录 |
| 401 | 100005 | 受限凭据失效，返回登录 |
| 403 | 403 | 无权限，保留会话 |
| 429 | 429 | 请求受限，提示稍后重试，不自动重复提交 |
| 503 | 503 | 服务暂不可用，保留当前会话 |
| 200 | 100010 | 登录凭据错误，统一提示登录失败 |
| 200 | 100011 | 须先修改密码后登录 |
| 200 | 100012 | 新密码不符合策略要求 |
| 200 | 101001 | 登录名已存在，表单提示 |
| 200 | 101002 | 原密码错误，表单提示 |
| 200 | 101003 | 用户不存在，详情页提示 |

两端须先识别业务码再处理 HTTP 401，旧响应不得清理新会话。并发刷新、写请求重试及断网处理遵循[会话规则](auth-permission.md#刷新与客户端)。Web 无数据响应使用允许 null 的请求封装，Mobile 响应类型须容纳 null。缺少 data 字段仍视为异常。
