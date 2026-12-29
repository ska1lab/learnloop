# M2 课程访问、安全与事务

> **M2.1、M2.2（#75–#76）、M2.3 T07–T09（#77–#79）、M2.4 T10（#80）实时学情与 T11（#81）归档快照/升级补建、趋势、待关注及受控导出均已实现**，覆盖双重权限、锁内复核、独立拒绝审计、上传限制、邀请码保护、知识点导入绑定预览、学生查看/完成/撤销、教师发布后受限编辑/延期/撤回/复制、只读任务进度、工作台事务、只读学情统计与本人概览、归档快照事务一致性及导出先审计后交付。接口见[课程 API](course-api.md)，约束见[数据模型](course-database.md)。

## 课程访问与资源归属

1. Web、Mobile 控制器分别使用正确终端的 `LoginUser`，通过 `@PreAuthorize("@ss.hasPermission('...')")` 检查具体操作权限。沿用 [SecurityFrameworkService](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/SecurityFrameworkService.java)。所有新增入口默认需要认证。
2. 在 `learnloop-system` 的 `course` 包内统一提供 [CourseAccessService](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/access/CourseAccessService.java)。从 PostgreSQL 查询当前课程、用户及[成员关系](course-members.md)，复核账号启用、有效成员、身份、负责人、[课程状态](course-loop.md#各状态允许的操作)及操作要求（写事务内按 `sys_user -> course -> course_member -> sys_session` 顺序加锁复核，越权抛 `CourseAccessDeniedInTxException` 释放连接后再独立审计 `COURSE_ACCESS_DENIED`）。M2 不缓存成员授权，不从前端菜单或会话内的旧课程列表推断资格。
3. 读写任务、知识点、学生进度、快照等均限定真实 `course_id`。个人资源还要限定本人。批量参数中的每个引用对象都要验归属。列表、搜索、总数、详情、导出和聚合在分页与统计**之前**应用相同的授权条件。成员资格与资源可见性不等价，例如筹备课程对学生不可见，草稿对学生不可见。
4. 无权限或跨课访问返回 403，保留会话，记录 `COURSE_ACCESS_DENIED`，不暴露其他课程、学生或对象是否存在。依赖故障导致无法判断时拒绝操作、返回 503，不使用旧授权或空结果。后续 RAG 在检索前复用该服务并叠加资料权限；Agent 工具每次重新授权，不接受提示词指定的操作者。

### 不能预先要求目标成员资格的入口

| 入口 | 允许范围 |
| --- | --- |
| 创建课程 | 仅获开课权限的启用教师；课程和负责人教师成员同时创建。 |
| 我的课程、教师工作台、学生首页 | 由当前用户出发查询满足身份、成员及状态要求的每门课程；不得先查全平台再过滤。 |
| 邀请码预览和加入 | 只允许启用的已登录学生；按[入课规则](course-members.md#学生凭邀请码加入)返回最少预览信息，确认时重新验证。预览不授予课程访问权。 |
| 负责人异常交接 | 仅独立管理员加专门权限，在[待交接范围](course-members.md#负责人异常交接)内操作，不得据此读取教学数据。 |

课程教师选人只允许完整学号或工号，按 M1 登录名规则匹配，保留前导零。核对目标的内部 ID、账号状态、身份及当前登录名，变更时要求重新核对。限制频繁查询并审计异常匹配，不开放平台用户列表。成员被移除时收回该课访问权，不使其他课程或当前会话失效。

## 写操作与并发

敏感操作先做授权和参数检查。将耗时的文件解析放在写事务外；事务内按统一次序锁定必要记录，再读当前会话、权限、成员、课程及相关对象，复核通过才能变更。锁后读取不能复用锁前的 MyBatis 一级缓存。业务行、必要事件和审计或补偿事件同事务提交。锁顺序须与 M1 账号启停兼容；多账号、多课程按各自 ID 排序加锁。实现时在集成测试中覆盖相反到达顺序。

| 操作 | 一致性要求 |
| --- | --- |
| 编辑课程、节点属性、任务 | 预期版本条件更新；版本不符拒绝覆盖。编辑已发布任务不能绕过字段限制。 |
| 转让、异常交接、团队变更 | 锁定课程复核原负责人、目标账号及成员，不能同时交给两人；异常交接不得把已归档课程恢复为进行中。 |
| 目录移动、排序、前置关系、整批导入 | 按课程串行校验受影响的树与前置关系，检查同级名称、深度和环，再整体写入。 |
| 入课、批量入课、重新启用、发布 | 按课程协调写入。后提交方基于已提交的另一方结果补齐分配；依赖唯一键防重。不得以首次登录代替账号启用时点。 |
| 兑码与重置、关闭、归档 | 先定位课程，课程锁后重新核对邀请码版本、有效期、当前码和成员状态。预览后发生的变更不能被旧确认覆盖。 |
| 完成、撤销、撤回、移除 | 复核当前有效分配与写资格。以目标状态更新，重复设置相同状态无新增事件，旧版本不得覆盖此后相反的操作。 |
| 作业提交与人工评价（MVP-02 #115） | 提交写事务经 `lockAndRequireAccessInTx` 锁定 `sys_user → course → course_member → sys_session`，再按 `course_task → course_task_assignment → course_task_progress` 加锁；核实本人有效分配、任务已发布作业型、课程进行中与当前截止时间，严格拒绝未知字段/冒名；`course_task_submission` 唯一约束与课程行锁保证并发只成功一次，提交、完成进度与 `COMPLETED` 事件共用同一 UTC 时间戳并原子提交，失败全回滚。教师列表/详情读取与发布/修正须 `course:task:grade` 且当前课程教师成员（服务层再查 DB 权限，fail-closed）；读允许 `ONGOING`/`ARCHIVED` 的已发布/已撤回作业型任务并返回只读，写仅 `ONGOING`+已发布，归档 `200002`、撤回 `200402`、跨课/错配/冒用 `403` 并写 `COURSE_ACCESS_DENIED`；版本冲突 `200901`；发布/修正审计不含作答/反馈正文，修改不改提交/完成时间与进度版本；AI 反馈确认同事务复核任务/提交/评价/证据状态并写评价与草案审计，任一失败整体回滚。 |
| 学生查看上报、完成/撤销（T08） | 写事务经 `lockAndRequireAccessInTx` 按 `sys_user → course → course_member → sys_session` 加锁复核，再按 `course_task → course_task_assignment → course_task_progress` 读取/加锁且锁后 `flushCache=true` 重读。课程行锁串行化完成/撤销、查看、归档、撤回、移除/退课与补分配；相同目标重复完成幂等（不递增版本、不追加事件），相反目标版本冲突返回 `200501`，`(course_id,task_id,student_id,progress_version)` 唯一键兜底。仅从登录会话确定学生，拒绝 `studentId` 等白名单外字段；查看/完成/撤销成功不写安全审计。 |
| 发布后受限编辑/延期、撤回、复制（T09） | 写事务按同一锁序 `sys_user → course → course_member → sys_session → course_task → course_task_assignment → course_task_progress` 加锁并 `flushCache=true` 重读；任务按 `(course_id, id)` 归属校验，跨课 ID 返回 `403` 并记 `COURSE_ACCESS_DENIED`。受限编辑/延期仅允许字段白名单（标题、说明、学习目标、预计时长、优先级、仅延长/保持的截止时间），冻结字段即使同值也拒 `200403`；撤回要求版本与原因，同事务写任务事件和 `COURSE_TASK_WITHDRAWN` 审计，已撤回不再重复写入；复制仅生成新草稿，不复制分配/进度/事件，可选幂等键防重。归档课程全部任务写入返回 `200002` 零写入，与撤回/延期/复制/学生进度并发由课程行锁串行，先提交者保留、后到者按已提交状态拒绝。 |
| 只读任务进度、教师工作台（T09） | `GET .../progress` 需 `course:task:progress` 与当前课程教师成员资格，仅允许 `ONGOING`/`ARCHIVED` 课程中 `PUBLISHED`/`WITHDRAWN` 任务（草稿 `200403`）；查询条件、总数、分页均先应用课程、任务与成员范围，绝不跨课聚合；只返回必要身份与学习进度事实，不提供修改/代标接口，成功查询不写安全审计。`GET /api/web/teaching-overview` 复用当前登录教师身份按有效教师成员范围聚合在授课程、真实草稿数、7 天窗口内任务截止与课程起止安排，不读取未授权课程，失败返回 `503`。 |
| 只读学情统计与个人概览（T10） | Web 5 项学情接口要求 `course:analytics:query`（仅 `teacher` 角色，负责人与协作教师仍须通过 `CourseAccessService` 的课程教师成员校验）；Mobile `GET .../analytics/me` 要求 `course:analytics:me`（仅 `student`）且学生身份仅取登录会话，不接受 `studentId` 等白名单外参数。查询在只读 `REPEATABLE READ` 事务中执行，同一请求取一次 `asOf`；所有 SQL 先按 `course_id`、当前有效学生（启用账号 + ACTIVE 学生成员）与当前有效任务（PUBLISHED 未删除，已撤回排除）过滤再聚合，分页总数、明细与个人范围一致。`ONGOING` 才能计算 `LIVE`；`PREPARING` 返回 `200002`；`ARCHIVED` 授权后返回 `200601`，绝不计算实时值冒充冻结快照；查询/数据库异常返回 `503`，不返回空列表或 `null` 比率。读取成功不写 `last_viewed_at`、进度、进度事件或安全审计；越权拒绝返回 `403`、保留会话并记录 `COURSE_ACCESS_DENIED`（筹备课学生直访亦记拒绝）。独立管理员无 `course:analytics:*` 权限且调用即 `403`；兼任管理员不扩大课程范围；不读取私人笔记、错题、问答或完整查看日志。 |
| 只读趋势与待关注（T11 P1） | 教师 `GET .../analytics/trend` 与 `GET .../analytics/attention` 要求 `course:analytics:query`；学生 `GET .../analytics/me/trend` 要求 `course:analytics:me` 且只从登录会话确定本人，不接受 `studentId`/`snapshotId`。授权、来源解析（实时/归档/升级补建/显式本课历史批次）与视图规则一致：先复核当前成员与账号资格，再校验批次归属；跨课批次 `403` 并记 `COURSE_ACCESS_DENIED`、不暴露存在性。只读查询，不写提醒、教学事件、查看时间、进度或安全审计（越权拒绝除外）；待关注仅为固定规则线索，不输出风险评分或能力预测且无 Mobile 接口。 |
| 受控学情导出（T11 P1） | `POST .../analytics/export` 同时要求 `course:analytics:export`（V022 仅授教师）与 `course:analytics:query`，服务层仍验当前课程教师成员资格与范围。严格请求体仅允许 `snapshotId`（正整数字符串或 `null`）与 `confirmed=true`，缺确认、未知字段、非法类型 `400` 且不落文件；跨课批次 `403` 并审计，本课不存在批次 `200601`，筹备 `200002`。在只读 `REPEATABLE READ` 事务取统一数据集，内存生成四表工作簿，再用独立 `REQUIRES_NEW` 事务写 `COURSE_ANALYTICS_EXPORTED` 严格审计并成功提交，之后控制器才设置 XLSX 响应头（含 `Cache-Control: no-store` 与 `nosniff`）并写字节；生成/审计任一步失败返回 JSON 错误且无 XLSX 头/字节、无残留审计，审计事务不与读事务嵌套。审计仅记白名单标识/来源/批次/范围/各表行数，不含任何表格内容；导出不产生教学事件、不改快照/进度/查看时间。 |
| 归档与教学写入（T11 P0） | 所有相关写入与归档以课程行锁为并发边界。归档在 `CourseServiceImpl.transitionStatus` 同一事务调用 `CourseArchiveHook` 写入 `ARCHIVE` 快照（与课程状态、关闭邀请码、归档审计一起提交）；先提交的完成/撤销/发布/撤回进入快照，归档先提交时迟到写入按 `200002` 拒绝且不产生快照内容。快照头、明细或审计任一步失败一律抛出回滚整个归档，不留半份快照、不以实时值兜底；空课程仍写快照头。快照两表由触发器拒绝 UPDATE/DELETE。升级补建每课独立事务，锁课程行后重查状态与无快照再写 `UPGRADE_BASELINE`，不推断原操作者/归档时间，失败只记脱敏日志并回滚该课，多实例由课程锁与唯一索引兜底。 |

状态转换按原状态与版本判定。已经成功的操作因网络重试不能重复生成分配、成员事件、快照或审计。创建、复制等不能仅靠目标状态去重的请求应绑定用户、课程、操作与请求标识，重试先核对既有结果；涉及一次性明文时不得重发。提交结果不明时客户端先刷新核实，不盲目重复导入或重置。M2 不引入分布式锁框架。

## 邀请码保护

[邀请码服务](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/invitation/CourseInvitationServiceImpl.java)在事务外校验学生资格和预算，按校验值定位候选课程。确认时依次锁定 `sys_user → course → course_member → sys_session → course_invitation`，复核账号、权限、会话、课程、成员、当前校验值和 UTC 到期边界。锁内失败先释放事务再记次数。教师写操作与[归档关码](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/invitation/CourseInvitationArchiveHook.java)共用课程锁。归档关码与归档共用操作标识，补偿入库失败时一起回滚。

[发码与校验](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/invitation/CourseInvitationCodeCodec.java)使用 `SecureRandom` 和带用途前缀的 HMAC-SHA256。所有实例须使用同一个 `LEARNLOOP_COURSE_INVITATION_SECRET`。生产启动拒绝空值、开发占位值及不足 32 字节的密钥。轮换密钥会使旧码无法校验，须同步重置仍需使用的邀请码。[限流器](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/invitation/CourseInvitationRateLimiter.java)读取 `learnloop.course.invitation` 下的 `account-max-failures`、`account-window`、`ip-max-failures`、`ip-window`。每个窗口从该维度首次失败起算，Redis Lua 同时更新两维。生产反向代理须覆盖客户端转发的来源地址。

- 生成规则及期限见[课程邀请码](course-members.md#学生凭邀请码加入)。使用安全随机源，输入统一大小写后校验。数据库只保存受保护的校验值、展示掩码与生命周期信息，不存可恢复的完整码。有效码唯一，碰撞时重新生成。有效期按实际经过时间判断，到期立即不可用。
- 仅开启或重置成功时返回一次完整码，响应 `Cache-Control: no-store`。关闭弹窗、切换课程或会话后清除明文。后续只能查掩码和有效期，丢失须重置。不放在 URL、持久化客户端存储、审计、日志或异常上下文中。
- 预览与加入共享失败预算。初始值为每账号 10 分钟最多 10 次、每 IP 10 分钟最多 60 次失败，任一耗尽后限制后续尝试并返回 429。使用 Redis 原子计数，按可信代理配置确定来源。不可用时相关验证返回 503，不跳过限流；不影响正常的已入课查询。无效、已关闭、过期均统一提示不可用。
- 以上限额和下文导入参数集中在 `learnloop.*` 配置。限流计数与审计相互独立，审计失败不放行、不丢失应计失败。

## 文件与导出

| 入口 | 单文件限制 | 行数与写入语义 |
| --- | --- | --- |
| M2 学生入课 | `.xlsx`，5 MiB | 最多 1000 条；合法行可成功，返回各类跳过和失败明细。 |
| M2 知识点 | `.xlsx`，5 MiB | 最多 500 条；先预览再确认，格式或层级冲突整批零写入。 |
| M1 批量开户与头像 | 各自仍为 2 MiB | 保持 [M1 导入与头像契约](auth-api.md#导入与头像)，开户仍最多 500 条且整批原子。 |

[现有 multipart 配置](../../backend/learnloop-admin/src/main/resources/application.yaml)为单文件 2 MB、请求 3 MB。实现 M2 导入时须协调代理、Servlet 单文件上限与总请求上限，为 5 MiB 文件和表单边界留足空间。**全局放宽不能替代接口独立校验**。回归真实 HTTP 上传，与直接调用业务服务分开验证。

- 限制单个 `file`，核对扩展名、实际格式、模板、工作表、压缩包条目及实际解压大小。参照 [M1 工作簿校验](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/user/UserImportWorkbook.java)，不执行公式、宏和外部链接。非法文件、越权、系统故障不能伪装成部分成功。所有路径及时清理临时文件。
- 知识点预览关联操作者、目标课、文件内容 SHA-256 及目录版本，正式写入时在课程行锁内复核。`previewVersion` 复用已受生产启动校验保护的 `LEARNLOOP_COURSE_INVITATION_SECRET`（`learnloop.course.invitation.verifier-secret`），以独立域分离前缀 `learnloop:kp-import-preview:v1|` 生成 HMAC-SHA256 并常量时间比对；轮换该密钥会使未提交的在途预览失效并要求重做预览。学生批量入课不创建新账号，错误明细只含本次提交所必需的信息。
- [学情导出](course-analytics.md#excel-学情导出)（T11 P1 已实现）前复核成员、范围、快照归属与二次确认，由后端纯类在内存生成四表工作簿；所有用户文本按字符串及 `@` 格式写入并中和 `=`/`+`/`-`/`@`/制表/回车/换行开头值，不生成公式、外链或宏，学号前导零原样保留；先成功提交独立审计事务再设置 XLSX 头并交付文件，生成或审计失败不返回文件。含个人信息的响应始终 `Cache-Control: no-store`，不得公共缓存。

## 业务历史与安全审计

业务事件解释教学过程；安全日志用于追查操作者与授权。不得从有留存期限的 `sys_audit_log` 反推分配资格或归档统计。

| 行为 | 业务记录 | 安全审计 |
| --- | --- | --- |
| 创建、开启、归档、恢复、删除课程 | 生命周期变更及归档批次 | 每次记录 |
| 转让、异常交接、师生加入退出和移除 | 成员事件，交接双方关联 | 每次记录 |
| 开启、重置、关闭邀请码 | 当前邀请状态与版本 | 每次记录，不含码或校验值 |
| 批量入课、知识点导入 | 实际成员变更或目录结果 | 每批汇总，不含文件内容 |
| 普通知识点编辑 | 节点及版本 | 不逐次记安全日志 |
| 发布、修改、延期、撤回任务 | 任务版本事件与必要变更内容 | 仅发布、撤回记安全日志（`COURSE_TASK_PUBLISHED`/`COURSE_TASK_WITHDRAWN`）；修改/延期不逐次记安全日志 |
| 撤回原因与安全审计 | `course_task_event.reason` 仅供课程教师追溯，不进入 `sys_audit_log` | `COURSE_TASK_WITHDRAWN` 仅记录课程/任务标识、`taskVersion`、`assignedCount`、`completedCount`、`action`、`operationId`，不含撤回原因正文、任务正文或学生明细 |
| 教师任务进度、复制草稿 | 只读核对或新草稿事件 | 成功不写安全审计；越权拒绝记 `COURSE_ACCESS_DENIED` |
| 学情统计、趋势、待关注、归档快照读取、学生本人学习概览（T10/T11） | 不生成教学事件，不写查看时间或进度；历史快照读取每次先复核当前教师成员资格与账号/角色，再校验批次归属，跨课批次 `403` 且不暴露存在性 | 成功不写安全审计（包括快照与升级基线读取）；越权拒绝记 `COURSE_ACCESS_DENIED` |
| 查看、完成、撤销完成 | 查看时间或个人进度事件 | 不逐次记安全日志（成功不写审计，越权拒绝仍记 `COURSE_ACCESS_DENIED`） |
| 学情导出、越权拒绝 | 不生成教学事件，不改快照/进度/查看时间 | 仅成功导出写一条独立严格审计 `COURSE_ANALYTICS_EXPORTED`（导出人、时间、课程、来源、快照/批次、固定范围与各表行数；白名单字段 `source/snapshotId/sequenceNo/metricVersion/scope/overviewRowCount/studentRowCount/taskRowCount/knowledgeRowCount/courseId/courseNo/action`，不含表格内容）；生成/审计失败无成功审计残留；越权记 `COURSE_ACCESS_DENIED` |

沿用 [AuditLogService](../../backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/auth/AuditLogService.java) 与 [M1 写入和查看边界](auth-security.md#写入与失败)。扩展事件枚举、详情读写白名单及对应测试，不扩大兼任管理员可查的账号审计范围。详情仅允许必要标识、动作、结果、范围和计数；不含教学正文、个人学习内容、邀请码、校验值、撤回原因正文或表格数据。任务发布与撤回分别使用 `COURSE_TASK_PUBLISHED`（既有）与 `COURSE_TASK_WITHDRAWN`；撤回审计白名单字段为 `courseId`、`courseNo`、`taskId`、`taskVersion`、`assignedCount`、`completedCount`、`action`、`operationId`，不记录学生个人行或任务说明。

- 普通敏感变更直写审计，失败回滚。发布与分配、导入与合法行写入不可拆开提交。
- 移除成员、关闭或重置旧码等紧急收权与 `sys_audit_outbox` 同事务。提交即收权，正式审计失败可按 `event_id` 幂等补写。补偿事件本身写入失败不得报告收权成功。归档引起的关码随整个归档事务一起提交或回滚。
- 拒绝访问时先退出持锁业务事务，再独立审计；小连接池下不嵌套抢占连接。审计不可用仍拒绝访问，并记录脱敏运行异常。
