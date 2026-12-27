# Lessons learned

记录开发与验收过程中踩过的坑、返工原因与预防规则。修改对应端或编写验收脚本前，按需阅读相关分区。

## 记录格式

每条包含：**规则** → **原因** → **证据**（提交号 / 文件路径 / 报错片段）→ **出现次数（Seen）**。

同一条规则在 **3 个及以上不同日期** 出现时，迁入 [docs/code-standards.md](docs/code-standards.md)。

## 待晋升规则

### 后端 / PostgreSQL / Redis / Spring Boot

- **Spring Boot 4.1.2 + Springdoc 3.2.0 下仅引入 `knife4j-openapi3-ui`**：`knife4j-openapi3-jakarta-spring-boot-starter` 面向 Spring Boot 3 / 旧版 Springdoc，容易引发自动装配冲突；改为只引 `com.github.xiaoymin:knife4j-openapi3-ui:4.5.0` 静态资源包配合 `springdoc-openapi-starter-webmvc-ui:3.2.0`，`/v3/api-docs`、`/swagger-ui.html` 与 `/doc.html` 均可直接访问。（Seen: 1）
- **MyBatis-Plus 3.5.9+ 需显式引入 `mybatis-plus-jsqlparser`**：`PaginationInnerInterceptor` 已从主包拆分到 `com.baomidou:mybatis-plus-jsqlparser`，只引 `mybatis-plus-spring-boot4-starter` 会编译报错。（Seen: 1）
- **安全配置类需显式加 `@EnableWebSecurity`**：否则在 `@WebMvcTest` 等切片测试中不会自动注入 `HttpSecurity` Bean。（Seen: 1）
- **Redisson `4.8.0` 不要在 YAML 中写 `password: ${REDIS_PASSWORD:}` 或 `#{null}`**：空串和字面量 `#{null}` 都会触发 `AUTH` 命令，无密码 Redis 直接启动失败；默认 YAML 应省略 `password`，有密码时通过 `SPRING_DATA_REDIS_PASSWORD` 环境变量传入。（Seen: 1）
- **PostgreSQL `pgjdbc` 拒绝将 `TIMESTAMPTZ` 映射为 `java.time.LocalDateTime`**：所有与 `BaseEntity` / `LocalDateTime` 对应的 SQL 时间列应使用 `TIMESTAMP`（不带时区），否则查询时抛出 `PSQLException: Cannot convert the column of type TIMESTAMPTZ to requested type java.time.LocalDateTime`。（Seen: 1）
- **Spring Boot 多模块项目需在 `MybatisPlusConfig` 显式加 `@MapperScan("cn.learnloop.system.**.mapper")`**：启动类位于 `cn.learnloop.web`，MyBatis-Plus 默认只扫描启动类包路径，打包运行 JAR 时会因找不到 `learnloop-system` 下的 Mapper 而启动失败。（证据：`backend/learnloop-framework/src/main/java/cn/learnloop/framework/config/MybatisPlusConfig.java`，Seen: 1）
- **JUnit 5 跳过 Spring Boot 集成测试须用 `@EnabledIfEnvironmentVariable`，不要在 `@DynamicPropertySource` 中调用 `Assumptions.assumeTrue`**：后者在 Spring 上下文初始化阶段抛出异常会导致测试错误而非跳过。（证据：`backend/learnloop-admin/src/test/java/cn/learnloop/web/*PostgresTest.java`，Seen: 1）
- **Redisson `4.8.0` Lua 脚本返回整数须使用 `RScript.ReturnType.LONG`**：`RScript.ReturnType.INTEGER` 在该版本不存在。（证据：`backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/auth/AuthRateLimiter.java`，Seen: 1）
- **PostgreSQL `TIMESTAMP` 为微秒精度，与 Windows JDK 21 `Instant.now()` 100ns 精度比较前须 `truncatedTo(ChronoUnit.MICROS)`**：避免 `sessionExpiresAt` 入库前后字符串小数位不一致。（证据：`backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/auth/AuthServiceImpl.java`，Seen: 1）
- **访问令牌缓存命中时也须按 `access_token_hash` 核对 PostgreSQL 的 `rotated_at IS NULL` 与会话/凭据版本**：仅检查 `sys_session.revoked_at` 会导致轮换后的旧代令牌因缓存未删或并发回写而短暂复活。（证据：`backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/auth/DatabaseTokenAuthenticator.java`，Seen: 1）
- **同一事务内持锁后重读行记录须使用独立 `@Options(flushCache = TRUE)` 查询**：复用相同 Mapper 方法与参数会命中 MyBatis `SESSION` 一级缓存，返回加锁前的旧状态（如并发刷新时误读 `rotated_at == null`）。（证据：`backend/learnloop-system/src/main/java/cn/learnloop/system/system/mapper/SysSessionTokenMapper.java`、`TokenRotationPostgresTest.java`，Seen: 1）
- **不要在持有外层 `@Transactional` 数据库连接的方法内调用 `REQUIRES_NEW` 独立审计事务**：小容量连接池（如 Hikari `maximum-pool-size=2`）下并发登录失败会因嵌套抢占双连接而死锁超时，且审计异常不得阻断失败限流计次；应缩小事务边界至成功建会话路径。（证据：`backend/learnloop-system/src/main/java/cn/learnloop/system/system/service/auth/AuthServiceImpl.java`、`LoginTransactionPoolPostgresTest.java`，Seen: 1）
- **XLSX 预检与工作簿读取共用 ZIP 目录解析器**：JDK 21 的 `ZipInputStream` 读取 FastExcel 0.20.4 生成的模板时可能报 `invalid entry size`，导致有效文件被拒绝；#47 使用 FastExcel 已依赖的 Commons Compress `ZipFile` 做内存预检，按实际解压字节限制总量，并在 `SystemUserCreatePostgresTest.templateRequiresImportPermission` 中回传下载的空模板验证可读性。（Seen: 1）
- **PostgreSQL 业务表 `deleted` 列类型为 `BOOLEAN`，查询须用 `deleted = false` / `true`**：写 `deleted = 0` 会抛出 `operator does not exist: boolean = integer`。（证据：`#82` JAR 冒烟 SQL 校验，Seen: 1）
- **`GET /api/health` 在 `ApplicationRunner` 演示数据与基线补建完成前即返回 `200 UP`**：自动化冒烟或 E2E 脚本若仅轮询 `/api/health` 就开始校验行数或登录，会产生竞态；应等待对应初始化完成日志（如 `Demo teaching data initialization completed`）后再继续。（证据：`#82` JAR 双启冒烟与 E2E 脚本，Seen: 1）

### Web 端（Vue / Vite / ESLint）

- **使用 TypeScript `references` 的项目不要直接运行 `vue-tsc --noEmit`**：当 `tsconfig.json` 采用 `"files": []` + `references` 结构时，`vue-tsc --noEmit` 会检查 0 个文件并误报通过；必须使用 `vue-tsc -b`。（`web/` 已在 Issue #20 将 `pnpm type-check` 改为 `vue-tsc -b`，`mobile/` 仍按需留意其 `tsconfig` 结构。证据：`web/package.json`、`web/tsconfig.json`，Seen: 1）
- **Windows 下 `core.autocrlf=true` 会导致 Prettier `endOfLine: "lf"` 全量误报**：Git 仓库存储 LF 但 Windows 工作区检出为 CRLF；应配合 `.editorconfig`（`end_of_line = lf`）并将 `web/.prettierrc.json` 设为 `"endOfLine": "auto"`，使本地与 Linux CI 均能稳定通过 `format:check`。（证据：`web/.prettierrc.json`、`.editorconfig`，Seen: 1）
- **Vue Router 测试中重复导航会静默跳过 `beforeEach` 守卫**：若 `beforeEach` 已停留在 `/login`，测试里再次 `router.push('/login')` 会返回 `NavigationFailureType.duplicated` 且不触发守卫，仅断言当前路由可能误通过；应使用不同完整路径（如 `/login?from=public-test`）并显式断言 `router.push()` 返回的 `NavigationFailure`。（证据：`web/src/router/__tests__/guard.spec.ts`，Seen: 1）
- **串行会话锁下的 `logout()` 须绑定 `loginEpoch` 而非锁前 `accessToken`/`sessionVersion` 快照**：否则同会话正常轮换（Token A → Token B）会让排队的主动退出误判为会话已变更而静默放弃；且 Web Locks 不可用时降级路径须维持页内 Promise 串行队列。（证据：`web/src/stores/auth.ts`、`mobile/src/store/auth.ts`、`web/src/utils/sessionSync.ts`、`mobile/src/utils/sessionSync.ts`，Seen: 1）
- **刷新接口与广播须携带非认证性稳定 `sessionId`（`sys_session.id` 字符串）判定会话归属**：仅靠前端 `user.id` 或登录广播在“共享 Cookie 已切换且广播丢失/乱序”时无法区分同会话轮换与同账号重登，会导致旧退出误撤销新会话。（证据：`LoginVO.java`、`AuthServiceImpl.java`、`web/src/stores/auth.ts`、`mobile/src/store/auth.ts`，Seen: 1）
- **刷新发现自身会话归属变化时仍应广播 `SESSION_REFRESHED` 而非 `SESSION_LOGGED_IN`**：发送方切换会话不代表所有接收方均发生新登录；若广播为 `SESSION_LOGGED_IN`，已持有目标 `sessionId` 的标签页会误推进 `loginEpoch` 并取消排队中的合法退出。（证据：`web/src/stores/auth.ts`、`mobile/src/store/auth.ts`，Seen: 1）
- **一次性密码面板卸载时主动清空输入框**：仅移除 DOM 节点后，持有原节点引用仍能读取 `input.value`。卸载前清除值和 `value` 属性，测试保留节点引用并验证关闭后为空。（证据：`web/src/components/users/TemporaryPasswordPanel.vue`、`web/src/views/__tests__/SystemUsersView.spec.ts`，Seen: 1）

### Mobile H5 端（uni-app / unibest）

- **移动端首次检出后直接执行 `pnpm type-check` 缺少生成文件**：`src/types/*.d.ts`（自动导入、页面、布局、组件与 Vite 宏类型）以及 `src/pages.json`、`src/manifest.json` 均被 `.gitignore` 忽略且未入库；首次验收须先执行 `pnpm build:h5`（触发基础文件与构建期类型生成），再执行 `pnpm type-check`。注意 `vite-plugin-define-types-dts` 默认仅在 `serve` 模式执行，因此 `pnpm build:h5` 不会生成全部类型声明文件。（证据：`mobile/.gitignore`、`mobile/package.json`、`mobile/vite.config.ts`、`mobile/scripts/create-base-files.js`，Seen: 1）
- **`uni-app` H5 会将 `<button>` 编译为 `<uni-button>` 且在自定义输入包裹外层渲染占位文本**：Playwright 端到端测试若依赖原生 `button` 标签或 HTML `placeholder` 属性容易定位失败；核心交互元素应优先补齐语义化 `data-testid`。（证据：`#82` H01–H06 E2E 验收，Seen: 1）

### Windows PowerShell / 验收脚本

- **PowerShell 5.1 下传递 `-Dkey=value` 含点号需加引号**：例如 `-Dmaven=3.10.2` 会被拆分为 `-Dmaven` 和生命周期阶段 `.10.2` 导致报错，必须写作 `"-Dmaven=3.10.2"`。（Seen: 1）
- **PowerShell 通过 `Get-CimInstance Win32_Process` 清理后台后端进程时必须限定 `$_.Name -eq 'java.exe'`**：仅按 `CommandLine` 匹配 JAR 名或关键字可能同时命中正在执行该命令的 PowerShell 进程自身并导致自杀。（证据：`#82` JAR 冒烟脚本，Seen: 1）

## 已迁入 `docs/code-standards.md`

- （暂无）
