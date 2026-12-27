# M1 用户认证与权限管理交付与验收

> 八轮访谈已完成并冻结 M1 范围。**当前进度**：M1 全部 24 个子任务（#30–#53）已合并至 `main`（`95727e0`）并关闭，**已完成最终阶段验收（含 37 项基线矩阵与真实浏览器点击式 E2E，见文末），准备进入 M2 课程业务**。

## 交付顺序

每一阶段都应能独立演示。每个任务按用户可观察的行为贯通所需的数据库、后端、界面和测试。安全校验、撤销和审计写入随对应功能实现。

| 阶段 | 交付范围 | 演示与验收编号 |
| --- | --- | --- |
| M1.1 真实认证 | Flyway、必要表与初始管理员、基础 RBAC、双端真实登录、受限改密、当前用户、会话恢复及轮换、退出、密码规则、限流、CSRF 和审计 | 关闭预览登录，管理员和教师通过 Web、学生通过 H5 登录与退出。A01–A08、C01–C05、C08–C11、D01–D04、D07 |
| M1.2 用户与权限 | 用户查询、详情、创建、编辑、启停、改密与重置、角色分配、管理范围、最后一名独立管理员保护、路由菜单及按钮、个人资料 | 管理员创建师生账号，用户首次改密后登录，权限变更立即生效。B01–B02、B04–B09、C06–C07、D05，先验证 B10 的资料部分 |
| M1.3 管理与收尾 | Excel 导入与凭据交付、头像、个人及管理端会话管理、审计查询、定时清理、移除预览与配置、补齐测试和文档 | 演示批量开户、撤销设备会话及查看审计。B03、B10、D06、D08，最终回归全部场景 |

设计依据包括[身份与授权](auth-permission.md)、[数据模型与迁移](auth-database.md)、[API 契约](auth-api.md)和[安全与审计](auth-security.md)。验收编号标记阶段检查点，不能据此延迟已交付功能的安全措施。

### 范围边界

M1 不开放自主注册、手机或邮箱登录、验证码、MFA、自定义角色与权限编辑、动态菜单管理、组织架构与字典、账号物理删除、多租户或完整文件中心。移动端验收 H5，原生 App 和小程序专项适配后续评估。课程成员和课程数据授权从 M2 随业务落地，文件能力在 M3 按需扩展。M1 不预建课程、向量或 Agent 表，不扩展 RAG 和智能体功能。

### 界面

- Web 沿用 shadcn-vue、Tailwind CSS、主题与布局。提供登录、强制改密、工作台、用户管理（列表、详情、新增编辑、导入、角色分配）、在线会话、安全审计及个人中心。
- Mobile H5 沿用 WotUI v2、UnoCSS 和原有 Tab。提供登录、强制改密，在“我的”提供个人资料、修改密码、登录设备和退出入口。
- 两端处理加载、空数据、失败和无权限状态。危险操作二次确认。未实现的课程功能明确标记待开发，不展示虚构统计。

### 开发与答辩数据

独立于正式 Flyway 迁移，仅在开发和测试环境按需初始化虚构资料。重复执行不重复开户，不提交固定明文密码，生产环境不得自动加载。演示账号与部署初始化的管理员分开管理。

| 登录名示例 | 用途 |
| --- | --- |
| demo_admin | 独立管理员 |
| T10001 | 普通教师 |
| T10002 | 兼任管理员的教师 |
| T10003 | C2 负责人，非 C1 成员 |
| T10004 | C1 协作教师 |
| 0020231001、0020231101、0020231102 | 前导零学号学生 |
| 2023001004 | 未加入演示课的学生 |
| 2023001001、2023001002、2023001101–2023001128 | 正常演示学生（参与 C1/C2/C4 的成员与成绩样本） |
| 2023001003、2023001198、2023001199 | 禁用账号学生 |
| 2023001190、2023001191、2023001192 | 退课重入、已退课与新入课样本学生 |

演示账号共 45 个（1 名独立管理员、4 名教师、40 名学生），全部为虚构数据；学生账号按需加入 C1–C4 演示课程，密码只来自运行期 `LEARNLOOP_DEMO_PASSWORD`，不设固定默认值。

## 核心验收场景

### A 真实认证

| 编号 | 操作 | 预期结果 |
| --- | --- | --- |
| A01 | 教师登录 Web | 进入教师工作台 |
| A02 | 学生登录 Mobile H5 | 进入学生首页 |
| A03 | 学生登录 Web | 拒绝，不产生正常会话 |
| A04 | 教师登录 Mobile | 拒绝，不产生正常会话 |
| A05 | 输入错误密码 | 显示统一失败提示 |
| A06 | 使用禁用账号登录 | 拒绝且不暴露账号状态 |
| A07 | 首次使用临时密码 | 仅可改密或取消，不能访问普通业务 |
| A08 | 完成强制改密 | 原凭据失效，新密码可重新登录 |

### B 用户与权限

| 编号 | 操作 | 预期结果 |
| --- | --- | --- |
| B01 | 管理员创建师生账号 | 自动分配对应基础角色 |
| B02 | 创建重复登录名，含大小写变体 | 拒绝，原记录不变 |
| B03 | 导入含一条错误的数据 | 指明错误行，整批零写入 |
| B04 | 普通教师直接请求用户管理接口 | 返回 403 |
| B05 | 给教师授予管理员角色 | 旧会话失效，重新登录后获得授权功能 |
| B06 | 兼任管理员的教师管理其他管理员 | 拒绝并记录审计 |
| B07 | 尝试禁用最后一名独立管理员 | 拒绝 |
| B08 | 最后两名独立管理员并发尝试禁用对方 | 至少保留一名启用的独立管理员 |
| B09 | 学生尝试修改本人角色 | 拒绝，角色不变 |
| B10 | 用户修改个人资料和头像 | 保存成功，重新读取与界面展示一致 |

### C 会话与异常

| 编号 | 操作 | 预期结果 |
| --- | --- | --- |
| C01 | 访问令牌到期，刷新资格仍有效 | 自动续期，恢复访问 |
| C02 | 同一页面多个请求同时过期 | 共享一次刷新结果 |
| C03 | 多标签页同时刷新同一会话 | 避免重复轮换及误撤销 |
| C04 | 再次提交已消费的刷新令牌 | 撤销所属会话并审计 |
| C05 | 主动退出 | 原会话立即失去访问和刷新资格 |
| C06 | 管理员禁用用户 | 该用户全部会话立即失效 |
| C07 | 管理员核实身份并二次确认重置 | 一次性交付临时密码。全部旧会话、原密码及旧改密凭据失效，下一次登录进入 A07，完成 A08 后临时密码失效 |
| C08 | 超过会话上限 | 最早创建的会话被淘汰 |
| C09 | 接口返回 403 | 保留当前登录状态 |
| C10 | 同一浏览器同时登录 Web 和 Mobile H5 | 两端互不覆盖 |
| C11 | 新登录后旧会话延迟返回 401 | 新会话仍可正常使用 |

### D 安全与审计

| 编号 | 操作 | 预期结果 |
| --- | --- | --- |
| D01 | 连续登录失败达到阈值 | 临时限流，账号状态不变 |
| D02 | Redis 暂时不可用 | 已登录请求受控回源，依赖 Redis 的认证流程按规则暂停 |
| D03 | 缓存故障期间撤销会话，再恢复 Redis | 旧缓存不能恢复已撤销的访问权 |
| D04 | 不可信来源发起 Cookie 认证请求 | 拒绝，会话不变 |
| D05 | 模拟敏感操作审计写入失败 | 普通敏感变更回滚，紧急撤销与补偿事件同事务提交，恢复后重复补写仅一条正式日志 |
| D06 | 兼任管理员的教师查询受限审计 | 列表、筛选、总数、详情均不泄露受限信息 |
| D07 | 检查运行日志和审计记录 | 无密码、令牌、受限凭据及其摘要 |
| D08 | 检查生产构建 | 无预览登录入口和演示账号自动加载 |

## 验证与协作

- P0 自动化覆盖身份与角色组合、密码规则、真实 PostgreSQL 约束与迁移、Redis 故障、令牌轮换、并发撤销、401/403 和越权。Web Vitest 验证状态、路由、刷新与异常，Mobile Vitest 验证登录、退出、刷新及会话失效。
- P1 浏览器端到端覆盖管理员创建账号、师生登录与强制改密。辅助界面可人工验收。按关键行为核对证据，不设置固定覆盖率门槛。大规模压测留待后续评估。
- 每个 Issue 运行相关测试。阶段结束执行[编码与验收规范](../code-standards.md)中涉及端的完整检查，移动端另执行 `pnpm test:run`。M1 最终执行三端构建与测试，逐项记录场景编号、实际结果、证据和未运行项。
- 以 M1 规格为父 Issue，三个阶段分别组织可独立验收的子任务。按 [GitHub Issues 约定](../agents/issue-tracker.md)记录原生阻塞关系。独立工程准备工作可作为前置任务。
- 每个任务使用独立会话，通常对应一个功能分支及一个 Draft PR。先读规格和子系统文档，编写失败测试、实现行为、验证并审查，同步文档，遵循 magpie 提交规范。审查合并并关闭前置任务后解锁后续工作。

### #47 批量开户与初始凭据交付（B03、A07、A08）

- [SystemUserCreatePostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/SystemUserCreatePostgresTest.java) 使用独立 PG 数据库与 Redis 前缀。设置 `DB_PASSWORD` 后运行后端测试，确认用例未跳过。校验模板权限、伪装格式、500/501 行边界、混合错误、重复账号（含停用与软删除）、并发回滚、成功审计写入失败回滚及师生首登改密。
- [SystemUsersView.spec.ts](../../web/src/views/__tests__/SystemUsersView.spec.ts) 与 [userImport.spec.ts](../../web/src/api/__tests__/userImport.spec.ts) 覆盖二进制模板下载与续期、上传、错误行、凭据文件内容及一次性清除。人工联调时用模板填写普通师生，修复错误行后重试，下载凭据并分别登录 Web 和 H5。测试证据禁止附明文文件。

### #42 账号启停与独立管理员保护回归

- 配置 PostgreSQL、Redis 和 `DB_PASSWORD` 后运行 `.\backend\mvnw.cmd -f backend/pom.xml test package`。[SystemUserStatusServiceTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/system/service/user/SystemUserStatusServiceTest.java) 与 [SystemUserStatusPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/SystemUserStatusPostgresTest.java) 覆盖 B07 最后一名保护、B08 双独立管理员多轮并发互禁、C06 全会话与受限凭据撤销、D03 Redis 故障恢复不放行、D05 启用直写失败回滚 / 禁用 outbox 失败回滚 / 正式审计失败后并发及重复补写去重，以及 D07 脱敏。
- 在 `web/` 运行 `pnpm test:unit`。[SystemUsersView.spec.ts](../../web/src/views/__tests__/SystemUsersView.spec.ts) 验证启停按钮权限/范围/本人显隐、二次确认、取消、防重复提交、列表与详情刷新及 `400`/`403`/`101003` 错误处理。

### #43 教师兼任管理员及授权撤销回归

- 配置 PostgreSQL、Redis 和 `DB_PASSWORD` 后运行 `.\backend\mvnw.cmd -f backend/pom.xml test package`。[SystemUserRoleServiceTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/system/service/user/SystemUserRoleServiceTest.java) 与 [SystemUserRolePostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/SystemUserRolePostgresTest.java) 覆盖 B05 授/撤权前后会话失效与真实接口权限变化、B06 兼管教师越权拒绝、B09 学生/普通教师自改角色拒绝、非法角色组合与伪造请求拒绝、D03 缓存恢复不放行、D05 授权审计失败整事务回滚与收权 outbox 补偿重复去重，以及 D07 脱敏。
- 在 `web/` 运行 `pnpm test:unit`。[SystemUsersView.spec.ts](../../web/src/views/__tests__/SystemUsersView.spec.ts) 与 [navigation.spec.ts](../../web/src/config/__tests__/navigation.spec.ts) 验证角色入口范围、弹窗角色加载、基础角色锁定、完整集合提交、重登提示、刷新与授/撤权后菜单/快捷入口/身份标签同步。

### #44 重置密码回归

- 配置 PostgreSQL、Redis 和 `DB_PASSWORD` 后运行 `./backend/mvnw -f backend/pom.xml test package`。[SystemUserUpdatePostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/SystemUserUpdatePostgresTest.java) 验证越权、禁用账号、双会话撤销、重复重置、受限凭据与新密码登录，以及日志和审计脱敏。
- 在 `web/` 运行 `pnpm test:unit`。[SystemUsersView.spec.ts](../../web/src/views/__tests__/SystemUsersView.spec.ts) 验证入口权限、取消、确认、防重复提交、一次性交付、清除、详情刷新和失败提示。

### #50 在线会话查询及管理员强制下线回归

- 配置 PostgreSQL、Redis 和 `DB_PASSWORD` 后运行 `.\backend\mvnw.cmd -f backend/pom.xml test package`。[SystemSessionServiceTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/system/service/session/SystemSessionServiceTest.java) 与 [SystemSessionPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/SystemSessionPostgresTest.java) 覆盖独立管理员与兼管教师分页总数隔离、多条件筛选、查询/强退权限分离、兼管教师越权 `403` + `MANAGEMENT_SCOPE_DENIED` 且保留会话、并发升权锁内拦截、指定会话 vs 指定用户全部撤销差异、自保护 `400`、D03 陈旧缓存回注不放行，以及响应与审计零令牌/摘要/原始 IP 泄露。
- 在 `web/` 运行 `pnpm test:unit`。[SystemSessionsView.spec.ts](../../web/src/views/__tests__/SystemSessionsView.spec.ts)、[navigation.spec.ts](../../web/src/config/__tests__/navigation.spec.ts) 与 [guard.spec.ts](../../web/src/router/__tests__/guard.spec.ts) 覆盖路由守卫、菜单与快捷入口、`?userId=` 预填、时间区间校验、分页、只读/强退按钮权限分离、本人会话保护、二次确认弹窗与 `403` 保留会话。

### #52 历史令牌、会话及审计数据留存清理回归

- 配置 PostgreSQL、Redis 和 `DB_PASSWORD` 后运行 `.\backend\mvnw.cmd -f backend/pom.xml test package`。[DataRetentionServiceTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/system/service/retention/DataRetentionServiceTest.java)、[DataRetentionPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/DataRetentionPostgresTest.java) 与 [FlywayMigrationPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/FlywayMigrationPostgresTest.java)（含 `V006` 索引迁移校验）覆盖 `learnloop.retention.*` 参数校验与覆盖、可控 `Clock` 临界时刻（令牌窗口 `T+1s` vs `T`/`T-1s`、会话 30 天自然过期与提前撤销、极端 `revoked_at=T-31d` 且 `expires_at=T+1d` 窗口保护、审计 180 天）、C04 真实刷新令牌重放检测（清理后仍触发 `TOKEN_REUSE_DETECTED`）、外键删除顺序与 partial batch `NOT EXISTS` 兜底、多批次分批清理、D05 `sys_audit_outbox`（365 天）绝不误删且可继续补写，以及重复执行返回 `(0, 0, 0)` 幂等无副作用。

### #51 安全审计查询与管理范围隔离回归

- 配置 PostgreSQL、Redis 和 `DB_PASSWORD` 后运行 `.\backend\mvnw.cmd -f backend/pom.xml test package`。[SystemAuditServiceTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/system/service/audit/SystemAuditServiceTest.java) 与 [SystemAuditPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/SystemAuditPostgresTest.java) 覆盖 D06（独立管理员全平台查询/筛选/总数/降序/详情与 `404`、兼管教师严格三维度过滤/7 项白名单/排除升权后目标及自改/受限筛选返回 `list=[] total=0`/越权与不存在详情统一返 `403` 防探测并记 `MANAGEMENT_SCOPE_DENIED` 且保留会话、列表与详情权限分离、普通师生 `403` 保留会话）、D07（读取端二次白名单脱敏 `detail`、IPv4/IPv6 脱敏、零凭据/摘要/原始 IP 泄露、`no-store`）以及严格只读（写方法 `405`、无导出入口）。
- 在 `web/` 运行 `pnpm test:unit`。[SystemAuditView.spec.ts](../../web/src/views/__tests__/SystemAuditView.spec.ts) 与 [navigation.spec.ts](../../web/src/config/__tests__/navigation.spec.ts) 覆盖两类管理员范围徽章与事件类型选项差异、列表与详情权限分离、筛选校验、分页/空/失败/403 保留会话、详情抽屉脱敏展示与切换账号关闭，以及页面 DOM 不含编辑、删除、导出按钮。

### #49 个人登录设备查询及会话撤销回归

- 配置 PostgreSQL、Redis 和 `DB_PASSWORD` 后运行 `.\backend\mvnw.cmd -f backend/pom.xml test package`。[SessionDisplaySanitizerTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/system/service/session/SessionDisplaySanitizerTest.java)、[MySessionServiceTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/system/service/session/MySessionServiceTest.java) 与 [MySessionPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/MySessionPostgresTest.java) 覆盖多设备识别当前设备、IP/UA 脱敏、跨用户及不存在 ID 拒绝（`403` + `ACCESS_DENIED`）、指定撤销不影响其他设备、重复撤销幂等、跨端令牌隔离、`logout-all` 递增 `credential_version` 失效全部旧会话/刷新 Cookie/受限凭据，以及响应与审计零泄露。
- 在 `web/` 运行 `pnpm test:unit`。[MyDevicesCard.spec.ts](../../web/src/components/profile/__tests__/MyDevicesCard.spec.ts) 与 [ProfileView.spec.ts](../../web/src/views/__tests__/ProfileView.spec.ts) 覆盖列表、当前设备标识、加载/空/错重试、指定退出（当前与非当前）、全部退出及失败保留会话（原预览模式隔离分支已随 #53 移除）。
- 在 `mobile/` 先运行 `pnpm build:h5` 再运行 `pnpm test:run`。[profile.spec.ts](../../mobile/src/api/__tests__/profile.spec.ts) 与 [useMobileDevices.spec.ts](../../mobile/src/composables/__tests__/useMobileDevices.spec.ts) 覆盖设备 API、`withCredentials`、指定/当前/全部退出及错误保留会话（原预览模式拦截分支已随 #53 移除）。

### M1.2 完整阶段验收记录（`main @ de2e5b8`，2026-12-25）

- **代码与迁移基线**：`#39–#46` 均已合并并关闭（`main` 与 `origin/main` 同步）；`sql/migrations/` 含 `V001–V005`（无 `V006`），本地 PostgreSQL `pgvector 1.0.0` 就绪，`flyway_schema_history` 五条均成功，打包 JAR `BOOT-INF/classes/db/migration/` 校验包含 `V001–V005`。
- **三端全量验证**：
  - Backend：`.\backend\mvnw.cmd -f backend/pom.xml test package` → `BUILD SUCCESS`（`common 4/4`、`framework 6/6`、`system 60/60`、`admin 58/58`，合计 **128/128**，`0 skipped`）；护栏检查通过（无禁用 JDBC 驱动、迁移脚本无用户凭据）。
  - Web（`web/`）：`pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（10 文件 **178/178**）、`pnpm build-only` → 全部通过。
  - Mobile H5（`mobile/`）：`pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（5 文件 **45/45**） → 全部通过。
- **打包 JAR 冒烟与实时 HTTP 联调**（隔离库 `learnloop_m12_accept` + 隔离 Redis 前缀 `learnloop:m12accept:`，验后已清理）：
  - `GET /api/health` → `200 / code=0 / status=UP`；`GET /v3/api-docs` → `200`；`GET /doc.html` → `200`；`GET /api/web/protected-check` → `401`。
  - 实时串联通过：B01/B02 开户与大小写变体冲突 `101001`、A07/A08 三类账号首次强制改密与受限凭据重用 `401/100005`、B04/B09 普通教师与学生 `403`、B10（资料部分）个人资料更新回显且不含 `remark`、B05 授予/撤销 `admin` 前后旧令牌与刷新 Cookie `401` 及重登权限变化、B06 兼管教师操作管理员/查角色/改角色 `403`、C06 禁用学生全会话失效/登录统一 `100010`/重启用须重登、C07 重置密码全会话与旧密码失效且重登须改密、B07 禁用最后管理员自保护 `400`；`sys_audit_log` 完整且 `sys_audit_outbox` 归零，D07 敏感信息扫描 `0` 泄漏。
- **未运行项**：Chrome 远程调试未开启（`DevToolsActivePort` 不存在），本次未执行真实浏览器 UI 点击 E2E。
- **结论**：可进入 M1.3（`#47–#53`）。

### B10 个人资料与受控头像（#45、#48）

- [头像入口](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/controller/common/AvatarController.java) 调用 [头像服务](../../backend/learnloop-system/src/main/java/cn/learnloop/system/infra/service/impl/AvatarServiceImpl.java)。在 PostgreSQL、Redis 可用时执行 `.\backend\mvnw.cmd -f backend/pom.xml test -Dtest=ProfilePostgresTest -Dsurefire.failIfNoSpecifiedTests=false`，覆盖资料白名单、图片校验、管理范围、审计和跨端回读。
- Web 执行 `pnpm test:unit src/views/__tests__/ProfileView.spec.ts src/views/__tests__/SystemUsersView.spec.ts`，Mobile H5 执行 `pnpm test:run src/http/__tests__/http.spec.ts`。
- 分别用 Web 管理员和 H5 学生进入个人资料。确认首字默认头像，保存邮箱，上传 PNG，刷新后确认邮箱和新头像仍显示。兼管教师只能维护范围内普通师生，越权请求返回 403 并记录审计，原会话仍可读取本人资料。

### #53 移除预览认证与生产环境隔离（D07、D08）

- **代码与配置基线**：已移除 Web / Mobile H5 全部预览登录、角色模拟、历史本地会话兼容回退与 `VITE_ENABLE_DEV_AUTH`（含源码、`.env*`、类型声明、测试、CI 与文档），两端 Store 启动时无条件清除遗留 `learnloop_{web,mobile}_{access_token,user}`；后端新增 [application-prod.yaml](../../backend/learnloop-admin/src/main/resources/application-prod.yaml)、[ProductionEnvironmentGuard.java](../../backend/learnloop-admin/src/main/java/cn/learnloop/web/config/ProductionEnvironmentGuard.java)（`BeanFactoryPostProcessor` + `Binder`，在 DataSource/Flyway/Redisson 初始化前 fail-fast）、[ApiDocsDisabledFilter.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/ApiDocsDisabledFilter.java)（文档关闭时匿名/已登录均返回 `404`）、[HttpsEnforcementFilter.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/security/HttpsEnforcementFilter.java)（仅豁免 `/api/health`）与 [LogSanitizer.java](../../backend/learnloop-framework/src/main/java/cn/learnloop/framework/handler/LogSanitizer.java)；`BootstrapConfiguration` 演示数据 Runner 收紧为 `@Profile({"(dev | test) & !prod"})` 并校验密码策略；全环境关闭 `server.error.*` 堆栈与错误详情。
- **三端自动化与产物扫描**：
  - Backend：`.\backend\mvnw.cmd -f backend/pom.xml test package` → `BUILD SUCCESS`（`common 4/4`、`framework 9/9`、`system 87/87`、`admin 84/84`，合计 **184/184**，`0 skipped`），包含新增 `ProductionIsolationTest` 与增强的 `GlobalExceptionHandlerTest`；打包 JAR 内含 `application-prod.yaml`、`application.yaml` 与 `V001–V006`。
  - Web（`web/`）：`pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（14 文件 **184/184**）、`pnpm build-only` → 全部通过；`web/dist` 预览残留扫描 **0 命中**。
  - Mobile H5（`mobile/`）：`pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（6 文件 **55/55**） → 全部通过；`mobile/dist/build/h5` 预览残留扫描 **0 命中**。
  - 源码扫描：`VITE_ENABLE_DEV_AUTH` 在 `backend/`、`web/src/`、`mobile/src/`、`web/.env.example`、`mobile/env/`、`.env.example` **0 命中**（仅保留于 CI 反回归护栏与文档说明）；非测试源码预览认证符号 **0 命中**。
- **生产 `prod` 实机烟雾、三类真实登录联调与 D07 脱敏审计**（隔离库 `learnloop_t24_verify` + 独立 PG 角色 + 隔离 Redis 前缀，验后已清理）：
  - 5 项负向 fail-fast 全部在连接 PG/Flyway 前拒绝启动（占位 `DB_PASSWORD`、`LEARNLOOP_DEMO_ENABLED=true`、`prod,dev`、`LEARNLOOP_AUTH_COOKIE_SECURE=false`、`http://` 来源）。
  - 正向 `prod` 启动：`GET /api/health` → `200 UP`；匿名与已认证访问 `/v3/api-docs`、`/swagger-ui.html`、`/doc.html`、`/webjars/js/app.js` 全部返回 `404`；明文 HTTP `POST /api/web/auth/login` → `403`；`sys_user` 中演示账号计数 `demoCount=0`（`totalUsers=3`）。
  - 三类真实登录（经 `X-Forwarded-Proto: https`）：独立管理员登录 Web（`200`、`Secure; HttpOnly; SameSite=Lax; Path=/api/web/auth`、`HSTS`、`no-store`，登录 Mobile 返 `100010`）并开户教师与前导零学号学生；教师首登强制改密 → 正式登录 Web → `/system/users` 返 `403`；学生首登强制改密 → 正式登录 Mobile → 刷新轮换 `Secure` Cookie → 退出使旧令牌失效 → 伪造 `ll_mobile_refresh` 返 `401` 且 `Max-Age=0` 清除 → 登录 Web 返 `100010`。
  - 错误响应（`400`/`403`/`404`）不含 `stackTrace`/`trace`/`exception`/SQL；全量检查运行日志与审计表（`sys_audit_log=11`、`sys_audit_outbox=0`），16 项明文凭据/令牌及其 SHA-256 摘要 **0 泄漏**，且无 SQL 调试日志输出。
- **未运行项**：未执行真实浏览器 UI 点击 E2E 与移动端原生 App/小程序检查（按仓库约定当前仅验收 H5）；GitHub Actions CI 将在 Draft PR 推送后远程执行。

### M1 完整最终验收记录（`main @ 95727e0`，2026-12-25）

- **合并与同步基线**：PR `#69`（`#53`）已通过 CI 并 squash 合并至 `main`（`95727e0`）；本地 `main` 与 `origin/main` 同步（`0 / 0`）；M1.1（`#30–#38`，PR `#54`）、M1.2（`#39–#46`，PR `#55–#62`）、M1.3（`#47–#53`，PR `#63–#69`）全部子任务均为 `CLOSED`，仅父 Issue `#29` 保持开启等待收尾关闭。
- **三端自动化与护栏检查**：
  - 仓库护栏：无禁用 JDBC 驱动、`sql/migrations/` 无用户凭据、`VITE_ENABLE_DEV_AUTH` 在源码/env 配置 **0 命中**、非测试源码预览符号 **0 命中**、`application-prod.yaml` 强制 `NoLoggingImpl`。
  - Backend：`.\backend\mvnw.cmd -f backend/pom.xml test package` → `BUILD SUCCESS`（`common 4/4`、`framework 9/9`、`system 87/87`、`admin 84/84`，合计 **184/184**，`0 skipped`）。
  - Web（`web/`）：`pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（14 文件 **184/184**）、`pnpm build-only` → 全部通过；`web/dist` 扫描 **0 命中**。
  - Mobile H5（`mobile/`）：`pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（6 文件 **55/55**） → 全部通过；`mobile/dist/build/h5` 扫描 **0 命中**。
- **Flyway 迁移验证与打包 JAR 冒烟**（临时库 `learnloop_m1_empty`、`learnloop_m1_incr` 及隔离 Redis 前缀，验后已清理）：
  - **空库重建**：`pgvector` 扩展就绪，`flyway_schema_history` 6/6 成功（`V001–V006`），11 张核心表及 `idx_sys_*`（10 个，含 `V006` 索引 `idx_sys_audit_log_occurred_at_id` / `idx_sys_audit_log_target_time`）完整；默认启动冒烟 `GET /api/health` → `200 UP`、`/v3/api-docs` → `200`、`/doc.html` → `200`、`/api/web/protected-check` → `401`；同库重启幂等（`adminCnt=1`）。
  - **增量升级（`V005 → V006`）**：先以 `--spring.flyway.target=005` 启动（5 条迁移、`m1_admin` 入库），再无 `target` 重启应用 `006 - add audit and retention indexes`（0.026s），升级后 6/6 成功且既有 `m1_admin` 完整保留、跳过重复初始化。
- **实时 M1 全链路验收（`prod` 模式临时库 `learnloop_m1_final` + 独立 PG 角色，验后已清理）**：
  - D08/D04/B07：Swagger/Knife4j/webjars 返回 `404`、明文 HTTP 登录返回 `403`、不可信 Origin 返回 `403`、禁用最后独立管理员返回 `400`、`demoCount=0`。
  - A01–A08 / B01–B02 / B04–B06 / B09–B10 / C01 / C04 / C06–C07 / C09 / D01 / D06 及补充场景（改登录名保留前导零、个人设备列表、管理端在线会话查询与强退）全部通过。
  - D07 全量脱敏审计：`sys_audit_log=38`、`sys_audit_outbox=0`，26 项明文凭据/令牌及其 SHA-256 摘要在运行日志与审计表中 **0 泄漏**，无 SQL 调试日志。
- **未运行项**：内置浏览器 DevTools `localStorage` 现场注入与回读（当前环境不支持页面脚本直接读写 `localStorage`，已由 Web `auth.spec.ts` 与 Mobile `auth.spec.ts` 的启动无条件清除测试覆盖）；移动端原生 App 与微信小程序（按仓库约定当前仅验收 H5）。
- **结论**：M1 全部 37 项基线与补充验收场景均已完成验证，具备自动化测试、实机 `prod` 联调及真实浏览器点击式 E2E 证据，可关闭父 Issue `#29` 并进入 M2 课程业务。

#### 真实浏览器点击式 E2E 验收（2026-12-25，隔离库 `learnloop_m1_browser_e2e`，验后已清理）

- **环境**：基于 `main @ 95727e0` 打包 JAR（端口 `8080`，隔离 PG 库与 Redis 前缀 `learnloop:m1browser:`）、Web Vite 开发服务（`http://localhost:5173`）、Mobile H5 开发服务（`http://localhost:9000`），通过真实浏览器 UI 点击与输入完成四条主链路。
- **Flow 1 — Web 管理员登录与开户（PASS）**：`http://localhost:5173/login` 无预览登录/演示账号/角色模拟入口；`e2e_admin` 登录后跳转 `/dashboard`（显示 `独立管理员`）；进入 `/system/users`（菜单 `用户与角色`）分别创建教师 `T50001`（`张联调`，`计算机学院`）与前导零学号学生 `0020265001`（`李联调`，`计算机学院`），均一次性展示 20 位临时密码并在后续首登改密中一次生效，列表中 `0020265001` 前导零完整保留；退出后回到 `/login`。
- **Flow 2 — Web 教师首登改密、正式登录与 403 拦截（PASS）**：`T50001` 使用临时密码登录停留在 `/login` 并弹出强制改密表单，无法进入 `/dashboard`；改密完成后返回登录页并预填 `T50001`；使用新密码正式登录进入 `/dashboard`（显示 `教师`，侧边栏与卡片均无 `用户与角色`/`在线会话`/`安全审计` 等管理入口）；手动访问 `/system/users` 被重定向至 `/403?from=/system/users`（显示 `无权访问` / `403`）且会话未清除；返回 `/dashboard` 整页刷新仍保持登录。
- **Flow 3 — Mobile H5 跨端拒绝、学生首登改密与个人中心（PASS）**：`http://localhost:9000/#/pages/login/index` 无预览登录/演示账号/角色模拟入口；教师 `T50001` 尝试登录 H5（A04）被拒绝并统一提示 `账号或密码错误`；学生 `0020265001` 使用临时密码登录进入 `请先设置新密码` 界面，完成改密后提示 `密码已更新，请重新登录` 并预填学号；新密码正式登录跳转首页 `http://localhost:9000/#/`（`LearnLoop 学生端`、`李联调`），刷新保持登录；切换 `我的`（`/#/pages/profile/index`）正确展示 `李联调`、`学生`、`学号：0020265001`（前导零保留）与 `计算机学院`。
- **Flow 4 — 同浏览器双端隔离（C10）与 Web 学生拒绝（A03）（PASS）**：回到 `http://localhost:5173/dashboard` 刷新后教师 `T50001` 仍保持登录；退出 `T50001` 后尝试用学生 `0020265001` 登录 Web 被拒绝并统一提示 `账号或密码错误`；切回 `http://localhost:9000/#/pages/profile/index` 刷新后学生 `0020265001` 仍保持登录，不受 Web 退出与失败登录影响。
- **控制台、数据库与 D07 核验（PASS）**：除未登录打开登录页时预期的 `POST /api/{web,mobile}/auth/refresh -> 401` 探针外无控制台错误或异常网络失败；`sys_user` 含 3 条 `ENABLED` 账号（`e2e_admin` `credential_version=1`，`T50001` 与 `0020265001` `must_change_password=false`、`credential_version=2`）；`sys_audit_log` 共 11 条（`USER_CREATED=2`、`PASSWORD_CHANGED/REQUIRED_PASSWORD_CHANGE=2`、`LOGIN_FAILURE/CLIENT_NOT_ALLOWED=2`、`LOGIN_SUCCESS=3`、`LOGOUT=2`），`sys_audit_outbox=0`；后端日志与 `sys_audit_log.detail` 对全部测试明文密码扫描 **0 泄漏**。

#### 37 项核心验收基线矩阵

| 编号 | 场景 | 验证方式 | 结果与证据 |
| --- | --- | --- | --- |
| A01 | 教师登录 Web | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#54`（`TeacherMultiRolePostgresTest`）、`prod` 联调、浏览器 Flow 2 |
| A02 | 学生登录 Mobile H5 | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#54`（`MobileAuthIsolationPostgresTest`）、`prod` 联调、浏览器 Flow 3 |
| A03 | 学生登录 Web 拒绝 | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#54`（`WebAuthPostgresTest`）、`prod` 联调（`100010`）、浏览器 Flow 4（`账号或密码错误` + `CLIENT_NOT_ALLOWED` 审计） |
| A04 | 教师登录 Mobile 拒绝 | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#54`（`MobileAuthIsolationPostgresTest`）、`prod` 联调（`100010`）、浏览器 Flow 3（`账号或密码错误` + `CLIENT_NOT_ALLOWED` 审计） |
| A05 | 输入错误密码统一提示 | 自动化 + `prod` 联调 | PASS — PR `#54`（`WebAuthPostgresTest` / `MobileAuthIsolationPostgresTest`）、`prod` 联调 |
| A06 | 禁用账号登录拒绝且不暴露状态 | 自动化 + `prod` 联调 | PASS — PR `#54`、`#61`（`SystemUserStatusPostgresTest`）、`prod` 联调（统一 `100010`） |
| A07 | 首次使用临时密码受限改密 | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#54`（`ForcedPasswordChangePostgresTest`）、`prod` 联调、浏览器 Flow 2/3 |
| A08 | 完成强制改密后原凭据失效、新密码可登录 | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#54`（`ForcedPasswordChangePostgresTest`）、`prod` 联调（`401/100005`）、浏览器 Flow 2/3（`credential_version=2`） |
| B01 | 管理员创建师生账号自动分配基础角色 | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#57`（`SystemUserCreatePostgresTest`、`SystemUserCreateServiceTest`）、浏览器 Flow 1 |
| B02 | 重复登录名（含大小写变体）拒绝 | 自动化 + `prod` 联调 | PASS — PR `#57`（`SystemUserCreatePostgresTest`）、M1.2/M1 `prod` 联调（`101001`） |
| B03 | Excel 导入含错整批零写入并指明错误行 | 自动化 | PASS — PR `#67`（`SystemUserCreatePostgresTest`、`SystemUsersView.spec.ts`、`userImport.spec.ts`） |
| B04 | 普通教师直接请求用户管理接口返 403 | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#55`（`SystemUserQueryPostgresTest`）、`prod` 联调（`403`）、浏览器 Flow 2（`/403`） |
| B05 | 教师授予管理员角色旧会话失效，重登生效 | 自动化 + `prod` 联调 | PASS — PR `#62`（`SystemUserRolePostgresTest`、`SystemUserRoleServiceTest`）、`prod` 联调 |
| B06 | 兼管教师管理其他管理员拒绝并审计 | 自动化 + `prod` 联调 | PASS — PR `#62`（`ManagementScopeGuardTest`、`SystemUserRolePostgresTest`）、`prod` 联调 |
| B07 | 尝试禁用最后一名独立管理员拒绝 | 自动化 + `prod` 联调 | PASS — PR `#61`（`SystemUserStatusPostgresTest`、`SystemUserStatusServiceTest`）、`prod` 联调（`400`） |
| B08 | 最后两名独立管理员并发互禁至少保留一名 | 自动化 | PASS — PR `#61`（`SystemUserStatusPostgresTest` 多轮并发互禁） |
| B09 | 学生尝试修改本人角色拒绝 | 自动化 + `prod` 联调 | PASS — PR `#62`（`SystemUserRolePostgresTest`）、`prod` 联调（`403`） |
| B10 | 修改个人资料和受控头像并一致回读 | 自动化 + `prod` 联调 | PASS — PR `#56`、`#68`（`ProfilePostgresTest`、`ProfileServiceImplTest`、`ProfileView.spec.ts`、`profile.spec.ts`）、`prod` 联调（邮箱 + PNG 头像） |
| C01 | 访问令牌到期自动续期 | 自动化 + `prod` 联调 | PASS — PR `#54`（`TokenRotationPostgresTest`、`request.spec.ts`、`http.spec.ts`）、`prod` 联调 |
| C02 | 同页多请求同时过期共享一次刷新 | 自动化 | PASS — PR `#54`（Web `request.spec.ts`、`auth.spec.ts`；Mobile `http.spec.ts`、`auth.spec.ts`） |
| C03 | 多标签页同时刷新避免重复轮换误撤销 | 自动化 | PASS — PR `#54`（Web `auth.spec.ts`、`request.spec.ts` 跨标签页锁） |
| C04 | 再次提交已消费刷新令牌撤销所属会话并审计 | 自动化 + `prod` 联调 | PASS — PR `#54`、`#66`（`TokenRotationPostgresTest`、`DataRetentionPostgresTest`）、`prod` 联调 |
| C05 | 主动退出立即失效访问和刷新资格 | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#54`（`WebAuthPostgresTest`、`MobileAuthIsolationPostgresTest`）、`prod` 联调、浏览器 Flow 1/4 |
| C06 | 管理员禁用用户全部会话立即失效 | 自动化 + `prod` 联调 | PASS — PR `#61`（`SystemUserStatusPostgresTest`）、`prod` 联调 |
| C07 | 管理员重置密码交付临时密码并撤销旧凭据 | 自动化 + `prod` 联调 | PASS — PR `#60`（`SystemUserUpdatePostgresTest`）、`prod` 联调 |
| C08 | 超过会话上限淘汰最早创建会话 | 自动化 | PASS — PR `#54`（`ConcurrentSessionLimitPostgresTest`） |
| C09 | 接口返回 403 保留当前登录状态 | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#54`、`#55`（`guard.spec.ts`、`request.spec.ts`、`http.spec.ts`）、`prod` 联调、浏览器 Flow 2 |
| C10 | 同浏览器同时登录 Web 与 Mobile H5 互不覆盖 | 自动化 + 浏览器 E2E | PASS — PR `#54`（双端独立 Cookie 与路径）、浏览器 Flow 4（Web/H5 并行保持） |
| C11 | 新登录后旧会话延迟返回 401 不影响新会话 | 自动化 | PASS — PR `#54`（Web `auth.spec.ts`、`request.spec.ts`；Mobile `auth.spec.ts`、`http.spec.ts` 会话世代保护） |
| D01 | 连续登录失败触发临时限流且账号状态不变 | 自动化 + `prod` 联调 | PASS — PR `#54`（`WebAuthPostgresTest`）、`prod` 联调（`429`，保持 `ENABLED`） |
| D02 | Redis 故障时已登录受控回源、依赖流程受控暂停 | 自动化 | PASS — PR `#54`（`RedisOutageConsistencyPostgresTest`、`DatabaseTokenAuthenticatorTest`） |
| D03 | 缓存故障期撤销会话，恢复后旧缓存不可放行 | 自动化 | PASS — PR `#54`、`#61`、`#62`、`#64`（`RedisOutageConsistencyPostgresTest` 等 PG 测试） |
| D04 | 不可信来源 Cookie 认证请求拒绝且会话不变 | 自动化 + `prod` 联调 | PASS — PR `#54`（`CookieRequestGuardTest`）、`prod` 联调（`403`） |
| D05 | 敏感操作审计失败回滚 / outbox 补偿重复去重 | 自动化 | PASS — PR `#54`、`#61`、`#62`、`#66`（`AuditOutboxPostgresTest`、`SystemUserStatusPostgresTest`、`SystemUserRolePostgresTest`、`DataRetentionPostgresTest`） |
| D06 | 兼管教师查询受限审计无泄露（列表/筛选/总数/详情） | 自动化 + `prod` 联调 | PASS — PR `#65`（`SystemAuditPostgresTest`、`SystemAuditServiceTest`、`SystemAuditView.spec.ts`）、`prod` 联调 |
| D07 | 运行日志与审计记录无密码/令牌/摘要泄露 | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#69`（`GlobalExceptionHandlerTest`）、`prod` 联调（26 项 + SHA-256 **0 泄漏**）、浏览器 E2E（**0 泄漏**） |
| D08 | 生产构建无预览登录入口和演示账号自动加载 | 自动化 + 产物扫描 + `prod` 联调 | PASS — PR `#69`（`ProductionIsolationTest`、`DemoDataBootstrapServiceTest`）、`web/dist` 与 `mobile/dist/build/h5` **0 命中**、`prod` 联调（`demoCount=0`、文档 `404`、HTTP `403`） |

#### 补充场景验收矩阵

| 场景 | 验证方式 | 结果与证据 |
| --- | --- | --- |
| 初始管理员与演示数据隔离 | 自动化 + 空库重启幂等 + `prod` 联调 | PASS — PR `#54`、`#69`（`AdminBootstrapServiceTest`、`DemoDataBootstrapServiceTest`）；同库重启 `adminCnt=1`、`prod` 演示账号 `0` |
| 维护用户资料与登录名（保留前导零） | 自动化 + `prod` 联调 + 浏览器 E2E | PASS — PR `#59`（`SystemUserUpdatePostgresTest`、`SystemUserUpdateServiceTest`）；`prod` 改名 `0020260099 → 0020260100`、浏览器 Flow 1/3 `0020265001` 完整保留 |
| 用户验证原密码主动改密 | 自动化 | PASS — PR `#58`（`ChangePasswordPostgresTest`、`ChangePasswordServiceTest`、`ProfileView.spec.ts`、`profile.spec.ts`） |
| 个人登录设备查询与撤销（含 `logout-all`） | 自动化 + `prod` 联调 | PASS — PR `#63`（`MySessionPostgresTest`、`MySessionServiceTest`、`SessionDisplaySanitizerTest`、`MyDevicesCard.spec.ts`、`useMobileDevices.spec.ts`）、`prod` 联调 |
| 在线会话查询与管理员强制下线 | 自动化 + `prod` 联调 | PASS — PR `#64`（`SystemSessionPostgresTest`、`SystemSessionServiceTest`、`SystemSessionsView.spec.ts`）、`prod` 联调 |
| 历史令牌/会话/审计留存清理与 `V006` 增量迁移 | 自动化 + 空库/增量升级 | PASS — PR `#66`（`DataRetentionPostgresTest`、`DataRetentionServiceTest`、`FlywayMigrationPostgresTest`）；`V005 → V006` 升级 0.026s 且数据无损 |
| Excel 批量开户模板与一次性凭据交付 | 自动化 | PASS — PR `#67`（`SystemUserCreatePostgresTest`、`SystemUsersView.spec.ts`、`userImport.spec.ts`） |
| 遗留本地预览会话键启动无条件清除 | 自动化 | PASS — PR `#69`（Web `auth.spec.ts`、Mobile `auth.spec.ts`；DevTools 现场注入回读未运行） |
