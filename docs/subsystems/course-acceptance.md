# M2 交付与验收

> **M2.1 T01（#71）、T02（#72）与 T03（#73）核心验收（A01–A05、B01–B06、B08 退课与移除恢复、B09、G01–G04 转让部分、G07 师生收权补偿、G08 5 MiB/1000 行 + M1 2 MiB 回归、G09、H02）已全部通过自动化单测、真实 PG/Redis HTTP 集成测试及 Web + Mobile H5 真实浏览器双端联调；T04（#74 邀请码）及 M2.2–M2.4 待实现。** 分期范围见[课程总览](course-loop.md#m2-交付范围)。按可独立验证的师生行为拆分任务，每项包含必要的迁移、接口、页面、测试和文档。权限、安全与隐私随功能一起交付。

## 阶段门槛

| 阶段 | 可独立演示的结果 | 主要场景 |
| --- | --- | --- |
| M2.1 | 教师建课、维护团队和学生，学生凭码加入；移出后仅该课立即不可用 | A、B、G、H01–H02 |
| M2.2 | 教师导入与调整目录和前置关系，学生在 H5 查阅 | C、G、H03 |
| M2.3 | 教师确认发布，学生查看、标记、撤销，教师核对分配与进度 | D、E、G、H04 |
| M2.4 P0 | 师生查看授权范围内学情，归档冻结、恢复实时统计 | F01–F08、G、H05 |
| M2.4 P1 | 完成趋势增强、待关注依据和受控导出 | F09–F11、G、H06 |

G 组随相关能力逐阶段执行，H 组覆盖 Web 与 Mobile H5，不要求原生 App 或小程序。P1 在核心闭环通过后实施，仍属于 M2 全量验收。阶段结束运行涉及端的[完整检查](../code-standards.md#验收清单acceptance-criteria)，M2 结束回归 A–H 和受影响的 [M1 基线](auth-acceptance.md)。

## 可复用数据

沿用 [M1 虚构账号](auth-acceptance.md#开发与答辩数据)，独立于正式 Flyway 迁移，仅在开发、测试环境按需初始化。按固定演示标识重复执行不重复插入，不覆盖真实账号与课程，不提交固定密码。测试使用可控时钟；演示可相对当天安排截止日期。

| 代号 | 负责人及课程 | 用途 |
| --- | --- | --- |
| C1 | T10001，数据库原理 · 软件1班 | 主演示课；1 名负责人、1 名协作教师、30–50 名学生、5–8 章、20–40 个知识点、10–15 项任务，覆盖必做、选做、按时、逾期与未完成 |
| C2 | T10003，数据库原理 · 软件2班 | 与 C1 同名，T10003 不是 C1 成员，用于隔离验证 |
| C3 | T10002，Java 程序设计 | 教师兼任管理员，验证两类权限分离 |
| C4 | T10001，数据结构 | 归档课程、快照和历史导出 |

另备独立管理员、启用协作教师、账号含前导零的学生、非成员、在两课均有资格的学生与禁用学生。下列场景各自建立所需初态，不依赖上一项留下的数据。A–H 后的两位数字是验收编号；C1–C4 是演示课程代号。小样本计算用隔离课程，不混入主演示数据。

## A 课程生命周期

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| A01 | 启用教师填写名称、教学班和学期后创建课程 | 生成唯一编号，进入筹备中，创建者是唯一负责人及本课教师 | API + PG |
| A02 | 同一负责人重复创建同学期同名同班课程，再切换学期、班级或负责人 | 完全重复被拒，归档仍占用；其他组合可分别创建，数据独立 | PG |
| A03 | 筹备课预加学生，越过预计开课日后手动开启，再越过结课日 | 日期只提醒；开启前学生不可见，开启后可见，不自动归档或退回筹备 | API + 时钟 |
| A04 | 归档有学生、邀请码和任务的课程，再恢复 | 归档保留成员与内容，师生只读，关闭入课；恢复后旧码不复活 | API + PG |
| A05 | 负责人删除空白筹备课，再尝试删除有成员、内容或已开启的课程 | 仅空白筹备课可逻辑删除；保留事件和审计；管理员无直接删除权 | PG + Web |

## B 成员与权限

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| B01 | 负责人按完整工号添加协作教师，协作教师管理学生并尝试修改课程信息 | 允许日常教学，拒绝负责人专属动作；不开放平台账号列表 | API |
| B02 | 负责人直接退出，再转让给有效协作教师 | 退出被拒；转让后双方身份对调，原负责人可主动退出 | PG |
| B03 | 禁用负责人，独立管理员填写原因并交接已归档课程 | 不阻止禁用，归档状态不变，原负责人为禁用协作教师，启用不自动复位 | API + PG |
| B04 | 正常转让和异常交接分别造成重复开课；兼管教师另尝试异常交接 | 冲突不改双方关系；兼管教师不能使用异常交接入口 | API + PG |
| B05 | 教师精确添加前导零学号，管理员修改其学号与行政班级 | 仅返回核对字段；同一内部用户仍保留课程资格与进度 | API |
| B06 | 同一名单含有效、重复、已在课、已移除、姓名不符及禁用学生，重复导入 | 仅合法行新入课；跳过与错误分别计数，失败明细可下载，重导不重复 | PG + Web |
| B07 | 进行中课程开启邀请码，学生预览、确认加入，再重置、关闭或等待到期 | 预览不授予教学数据权；仅有效码可入课；旧码统一不可用 | API + 时钟 |
| B08 | 学生主动退课后凭码重入，再被移除并尝试凭码、批量和单个添加 | 主动退出可重入；教师移除后仅明确单个添加可恢复；保留各次事件 | PG |
| B09 | 禁用在课学生，其中一人禁用期间被移除，之后分别启用 | 禁用即失去会话；重新登录后仅仍在课者恢复权限 | API + PG |

## C 知识点体系

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| C01 | 在根层创建知识点、章节和三级目录，尝试第四层、同级重名与知识点下挂节点 | 合法层级成功，三类非法变更均无写入，根层同样防重 | PG |
| C02 | 调整同级顺序、跨章节移动和重命名，再移向自身后代或另一门课 | 标识、引用与顺序正确，拒绝成环、超深或跨课，原树不变 | PG + Web |
| C03 | 设 A 为 B 前置、B 为 C 前置，再尝试让 C 成为 A 前置 | 拒绝间接环和自引用，不强制学生按前置顺序浏览 | PG + H5 |
| C04 | 删除空节点、非空章节和已被任务引用的知识点；停用再恢复 | 空节点可逻辑删除；其余拒绝。停用保留旧引用，不能新增引用 | PG |
| C05 | 模板导入含已有路径、缺失章节及一条冲突；修正后预览再改目录 | 首次整批不写；目录变化须重做预览，最终只补缺失节点，不覆盖原值 | PG + Web |

## D 教学任务

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| D01 | 保存不完整草稿，学生查询；补齐并在筹备课尝试发布 | 草稿仅教师可见，缺字段或课程未开启均不能发布 | API |
| D02 | 草稿关联两点，发布前停用其中一个；移除该点后再发布 | 有一个停用点也拒绝，修正后发布成功；发布后停用不破坏既有关联 | PG |
| D03 | 两名教师并发编辑同一版本，协作教师发布另一教师的草稿 | 旧版本冲突不覆盖；保留创建、修改与发布人，非创建协作教师不能删除草稿 | API + PG |
| D04 | 已发布任务纠错、延期，再尝试缩短期限、换课、换知识点和改变完成要求 | 允许变更可追溯且保留进度；其他变更被拒 | PG |
| D05 | 教师撤回已有完成记录的任务，再复制为新草稿发布 | 原任务学生不可见、退出当前统计，教师可追溯；新任务不继承个人完成记录 | API + PG |

## E 分配与个人进度

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| E01 | 任务 5 日截止、学生 8 日首次加入、10 日教师延期至 15 日 | 原分配仍为历史补学，允许标记与撤销，不进待办、逾期或必做分子分母 | 时钟 + PG |
| E02 | 学生退课期间发布有截止和无截止任务，重入时部分已截止 | 恢复先前责任与完成记录；仅对缺失任务按重入时点补分配 | PG |
| E03 | 学生禁用期间发布三项必做，启用时一项已截止、一项未截止、一项无截止；首次登录晚于第二项截止 | 一项历史补学，另两项纳入必做；按启用时刻而非登录时刻判断。保留原分配，已移除者不补 | 时钟 + PG |
| E04 | 北京时间 23:59 截止，分别在 23:59:59.999999、次日 00:00 完成 | 前者按时、后者逾期；跨日趋势分别计入两天，不受设备时区影响 | 时钟 + PG |
| E05 | 列表加载后两次打开详情，标记、重复提交、撤销、再次完成 | 仅详情更新首次与最近查看；有效进度事件恰为三条，按最后一次完成时间判断 | API + PG |
| E06 | 逾期完成后教师延期，随后归档课程并尝试撤销 | 当前状态可重算为按时完成；历史不改写；归档禁止进度与查看时间写入 | PG |

## F 学情统计与隐私

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| F01 | 设置三人必做完成情况为 2/2、1/2、0/1，另建零分母课程 | 总体为 3/5 即 60.0%，不取个人百分比平均；零分母显示暂无数据 | 单元 + PG |
| F02 | 100 个到期人次中按时 70、逾期完成 10、逾期未完成 20，另加未截止与无截止任务 | 四项到期指标依次为 70%、10%、20%、80%；人数与人次分别去重 | 单元 + PG |
| F03 | 同一任务关联同章三个知识点，一人完成 | 三点各计一次，章和课各计一次，不产生掌握度评分 | PG |
| F04 | 在课学生退课、禁用、重入；另有选做、历史补学和撤回任务 | 当前分子分母同步更新，历史独立，选做单列，历史补学和撤回不混入必做 | PG |
| F05 | 教师、学生、独立管理员分别读取同一课程统计及个人明细 | 教师仅见必要字段，学生仅见本人，管理员无教学数据权限；结果无私人学习内容 | API |
| F06 | 归档后禁用部分学生，再恢复、修改任务并重新归档 | 原快照不变，恢复使用实时值，再归档产生新批次；历史读取仍受当前权限约束 | PG |
| F07 | 模拟快照写入失败，再对空课程正常归档 | 失败时课程、邀请码及快照一起回滚；空课程有快照头、零计数且无伪造比率 | PG |
| F08 | 从已有归档课程的 M2.3 升级到 M2.4，重复启动 | 幂等补建，明确标注升级来源和采集时间，不伪造原始归档数据 | PG |
| F09 | 同一进度完成后撤销并跨日重做，切换趋势时间区间 | 仅当前有效完成日计一次，切换区间不改变整体完成率 | PG + Web |
| F10 | 分别构造 1/3 项逾期、已截止 4/5 项、完成率恰为或低于 60%、入课和分配未满或已满 7 天 | 按[待关注规则](course-analytics.md#待关注学生)展示可核对依据，不提前触发，不向学生发警告 | 单元 + 时钟 |
| F11 | 导出进行中与归档课程，含前导零学号及可能被解释为公式的文本 | 四张工作表与授权查询一致，文本不执行，归档取对应快照，存在导出审计 | API + 文件 |

## G 安全、迁移与并发

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| G01 | 空库、V006 存量库分别升级并重启，核对 JAR 资源及默认授权 | 版本有序、再次迁移零新增；保留 M1 数据，不给管理员默认教学权限 | PG + JAR |
| G02 | 对同一资源分别缺操作权限、缺成员资格，再用 C1 访问 C2 资源或快照 | 均 403、保留会话、课程拒绝有审计；列表、总数和文件无跨课内容 | API + PG |
| G03 | 移出一门课程后使用原会话查询两门课；模拟数据库不可用 | 仅失去被移出课程；依赖不可用返回 503，不回退到旧权限或空列表 | API |
| G04 | 同一负责人并发转让；目录并发添加相反前置关系 | 始终只有一个负责人，知识点关系无环，失败事务无残留事件 | 并发 PG |
| G05 | 批量入课、重新启用分别与发布并发；标记完成与归档分别先后提交 | 分配不重不漏；快照只包含归档前提交的进度，迟到写入拒绝 | 并发 PG |
| G06 | 预览后重置或关闭邀请码再加入；验证两维失败预算和 Redis 故障 | 旧码不能加入；预算耗尽后 429，限流不可用 503；响应及日志不重复展示完整码 | API + Redis |
| G07 | 模拟普通审计失败、紧急收权后补写失败、重复补写与补偿入库失败 | 普通变更回滚；收权提交后立即生效，补写仅一条；补偿也失败不得报成功 | PG |
| G08 | 真实 multipart 上传 5 MiB/超限、1000/1001 行名单、500/501 行目录及无效工作簿 | 合法边界可达，超限和非法文件无写入；M1 头像及开户仍拒绝超过 2 MiB | HTTP + 文件 |
| G09 | 不同 JVM 与数据库会话时区重复创建、更新时间字段并读回 M1 旧数据 | 新写入 UTC 含义一致，旧数据不被误平移，M1 会话及审计时间回归通过 | PG + 时钟 |
| G10 | 在开发环境重复初始化演示数据，生产环境尝试启用 | 开发无重复，生产禁止加载，不包含固定登录凭据 | 启动测试 |

## H 双端联调

| 编号 | 前置与操作 | 预期结果 | 验证 |
| --- | --- | --- | --- |
| H01 | 教师 Web 建筹备课、开启、展示邀请码；学生 H5 预览并确认 | 两端均显示正确教学班，课程列表刷新，关闭弹窗后仅见掩码 | 浏览器 |
| H02 | 切换同名课程，旧请求延迟返回，随后移除成员 | 不展示原课数据，失效课程入口清理，不误退出当前会话 | Vitest + 浏览器 |
| H03 | 教师导入目录并移动节点；学生展开、搜索、查看前置关系 | 预览和保存一致，H5 路径与同名节点可区分 | 浏览器 |
| H04 | 从全局入口选课发布；学生从待办打开任务、跳转知识点、完成并撤销 | 发布确认明确班级；列表、详情及知识点个人进度同步 | 浏览器 |
| H05 | 教师查看四个视图，学生查看本人进度，再归档并恢复 | 数据符合计算样本，学生无同学名单，归档只读、恢复后权限重新判定 | 浏览器 |
| H06 | 教师切换趋势范围、追溯关注原因、确认导出 | 统计范围清晰，导出与页面一致，失败有明确反馈 | 浏览器 |

## 验证与证据

- 后端单测覆盖规则、时间与统计计算。API 使用真实授权上下文验证外部行为。PG、Redis 采用隔离数据库与键前缀，按 [M1 集成测试](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/FlywayMigrationPostgresTest.java) 的运行条件准备 `DB_PASSWORD` 等环境，检查跳过数。并发测试控制提交次序，不靠固定等待。
- Web 与 H5 Vitest 覆盖状态、课程切换、失败与权限变化。浏览器使用真实登录、后台和数据库联调。只记录脱敏日志、测试报告、截图或文件核对结果。自动化与真实浏览器证据分开，不能互相冒充。
- `#71` 已验证的编号及真实证据如下（基线 `656fe35`，分支 `issue-71-course-lifecycle`）；其余编号（B/C/D/E/F/G03–G06/G08/G10/H）当前仍为**未运行：对应子任务尚未实现**。

| 场景编号 | 环境与提交 | 对应测试或操作 | 实际结果 | 证据链接 | 未运行项及原因 |
| --- | --- | --- | --- | --- | --- |
| A01 | PG 17.12 + Redis 7 + JDK 21 / `issue-71-course-lifecycle` | `CourseLifecyclePostgresTest`、`CoursesView.spec.ts` | 通过（教师与兼管教师建课、唯一编号、负责人与正常教师成员原子落库、幂等重放与冲突；学生与独立管理员 403） | [CourseLifecyclePostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseLifecyclePostgresTest.java)、[CoursesView.spec.ts](../../web/src/views/__tests__/CoursesView.spec.ts) | 真实浏览器联调未运行（留待 M2.1 T04 阶段联调） |
| A02 | PG 17.12 + Redis 7 + JDK 21 / `issue-71-course-lifecycle` | `CourseLifecyclePostgresTest`、`FlywayMigrationPostgresTest`、`CoursesView.spec.ts` | 通过（同负责人同学期同名同班拒建 `200001`、归档占用 `200004`；跨学期/班级/负责人可建） | [CourseLifecyclePostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseLifecyclePostgresTest.java) | 无 |
| A03 | PG 17.12 + Redis 7 + JDK 21 / `issue-71-course-lifecycle` | `CourseRulesTest`、`CourseLifecyclePostgresTest`、`CourseWorkspace.spec.ts` | 通过（北京时间日期提醒不自动改状态，手动开启后不可退回筹备 `200002`） | [CourseRulesTest.java](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/CourseRulesTest.java)、[CourseWorkspace.spec.ts](../../web/src/views/__tests__/CourseWorkspace.spec.ts) | 学生可见性部分待 `#73`（T03）复验 |
| A04 | PG 17.12 + Redis 7 + JDK 21 / `issue-71-course-lifecycle` | `CourseLifecyclePostgresTest`、`CourseWorkspace.spec.ts` | 通过（归档只读拒绝编辑 `200002`，恢复保留历史与版本） | [CourseLifecyclePostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseLifecyclePostgresTest.java) | 邀请码、任务与归档快照部分待 `#74`、`#77`、`#81` 复验 |
| A05 | PG 17.12 + Redis 7 + JDK 21 / `issue-71-course-lifecycle` | `CourseLifecyclePostgresTest`、`CourseAccessSecurityPostgresTest`、`CourseWorkspace.spec.ts` | 通过（仅空白筹备课可逻辑删除并释放开课槽位；含其他成员 `200003`、已开启/归档 `200002`、独立管理员 `403`） | [CourseLifecyclePostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseLifecyclePostgresTest.java) | 知识点/任务/资料资源删除保护待 `#75`/`#77` 扩充 `CourseDeletableChecker` |
| G01 | PG 17.12 + JAR 双启（`18073`/`18074`） / `issue-71-course-lifecycle` | `FlywayMigrationPostgresTest`、JAR 包资源检查与双启冒烟（`learnloop_i71`） | 通过（空库 8 迁移至 `v008`、重迁 0、二启 `up to date`；`V006 -> V008` 保留 M1 数据；`admin` 仅 12 项、`teacher` 仅 9 项课程权限、`student` 0 项；JAR 含 `V001–V008`） | [FlywayMigrationPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/FlywayMigrationPostgresTest.java) | 无 |
| G02 | PG 17.12 + Redis 7 + JDK 21 / `issue-71-course-lifecycle` | `CourseAccessSecurityPostgresTest`、`courseContext.spec.ts`、`guard.spec.ts` | 通过（缺权限/非成员/跨课/协作教师调用负责人专属操作均 403 且保会话，写 `COURSE_ACCESS_DENIED`；DB 故障 503；兼管教师审计查询仍限 M1 7 项） | [CourseAccessSecurityPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseAccessSecurityPostgresTest.java)、[courseContext.spec.ts](../../web/src/stores/__tests__/courseContext.spec.ts) | 跨课知识点/快照防越权待 `#75`/`#80` 复验 |
| G07 | PG 17.12 + Hikari `maxPool=2` / `issue-71-course-lifecycle` | `CourseAccessSecurityPostgresTest` | 通过（普通敏感变更审计失败整笔回滚；403 独立审计在小连接池下无嵌套锁死） | [CourseAccessSecurityPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseAccessSecurityPostgresTest.java) | 紧急收权与 `sys_audit_outbox` 补偿部分待 `#72`/`#73`/`#74` 复验 |
| G09 | PG 17.12 + 多 JVM/PG 时区矩阵 / `issue-71-course-lifecycle` | `DefaultDBFieldHandlerTest`、`TimeZoneSemanticsPostgresTest` | 通过（M1 存量时间 3×3 时区矩阵零漂移；`DefaultDBFieldHandler` 与 `updateAvatar` 新增写入统一 UTC 微秒精度；未平移存量数据） | [DefaultDBFieldHandlerTest.java](../../backend/learnloop-framework/src/test/java/cn/learnloop/framework/handler/DefaultDBFieldHandlerTest.java)、[TimeZoneSemanticsPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/TimeZoneSemanticsPostgresTest.java) | 无 |
| B01 | PG 17.12 + Redis 7 + JDK 21 + 真实浏览器（Web `5173`） / `issue-72-course-team` + `issue-73-course-students` | `CourseTeacherTeamHandoverPostgresTest`、`CourseStudentMemberImportPostgresTest`（B01 协作教师增删学生与拒改课/拒删负责人）、`WebCourseMemberControllerTest`、浏览器实测 | 通过（完整工号精确匹配添加协作教师；协作教师可精确添加/移除学生，拒移除负责人与修改课程 403；不开放平台目录） | [CourseTeacherTeamHandoverPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTeacherTeamHandoverPostgresTest.java)、[CourseStudentMemberImportPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseStudentMemberImportPostgresTest.java) | 无 |
| B02 | PG 17.12 + Redis 7 + 真实浏览器（Web `5173`） / `issue-72-course-team` | `CourseTeacherTeamHandoverPostgresTest`、浏览器实测 `T10001 -> T10003` 转让 | 通过（负责人直退拒 `200102`；转让后双方身份对调、原负责人界面自动切只读并可主动退出、退出后即刻 403） | [CourseTeacherTeamHandoverPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTeacherTeamHandoverPostgresTest.java)、[CourseOwnerTransferCard.vue](../../web/src/components/courses/CourseOwnerTransferCard.vue) | 无 |
| B03 | PG 17.12 + Redis 7 + 真实浏览器（Web `5173`） / `issue-72-course-team` | `CourseTeacherTeamHandoverPostgresTest`、`CourseHandoverServiceImplTest`、`SystemCourseHandoversView.spec.ts`、浏览器实测 `admin` 工作台与交接页 | 通过（禁用负责人不阻塞；独立管理员填原因交接已归档课，归档状态不变、原负责人为禁用协作教师、重启用不自动复位、管理员无教学数据权 403） | [CourseTeacherTeamHandoverPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTeacherTeamHandoverPostgresTest.java)、[CourseHandoverServiceImplTest.java](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/team/CourseHandoverServiceImplTest.java) | 无 |
| B04 | PG 17.12 + Redis 7 + 真实浏览器（Web `5173`） / `issue-72-course-team` | `CourseTeacherTeamHandoverPostgresTest`、`CourseHandoverServiceImplTest`、`guard.spec.ts`、浏览器实测 `T10002` 访问 `/system/course-handovers` | 通过（正常转让冲突拒 `200001`、异常交接冲突拒 `200702`，均零部分写入；兼管教师侧栏无入口且直访跳 `/403`、后端 403 + `MANAGEMENT_SCOPE_DENIED`） | [CourseTeacherTeamHandoverPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTeacherTeamHandoverPostgresTest.java)、[guard.spec.ts](../../web/src/router/__tests__/guard.spec.ts) | 无 |
| G01（V009–V010） | PG 17.12 + JDK 21 / `issue-73-course-students`（基于 `main @ 7bab842`） | `FlywayMigrationPostgresTest`、`mvnw test package`（0 skipped） | 通过（空库 10 迁移至 `v010`、`V006 -> V010` 增量 4 迁移；`admin`=14 无 `course:*`、`teacher`=17 无 `system:*`、`student`=3；JAR 含 `V001–V010`） | [FlywayMigrationPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/FlywayMigrationPostgresTest.java)、[V009__seed_course_team_and_handover_permissions.sql](../../sql/migrations/V009__seed_course_team_and_handover_permissions.sql)、[V010__seed_course_student_and_mobile_permissions.sql](../../sql/migrations/V010__seed_course_student_and_mobile_permissions.sql) | `course_invitation` 表待 `#74` |
| G03 / G04 / G07（#72） | PG 17.12 + Redis 7 / `issue-72-course-team` | `CourseTeacherTeamHandoverPostgresTest`、`CourseTeacherTeamServiceImplTest`、`CourseHandoverServiceImplTest` | 通过（移出单课不影响他课与会话；双线程并发转让仅一方成功且事件恰为 2 条；交接与重启用竞态无死锁；移除/退出写 `sys_audit_outbox` 且幂等补写仅 1 条；失效管理员会话先于版本检查返 403） | [CourseTeacherTeamHandoverPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTeacherTeamHandoverPostgresTest.java) | 目录并发由 T05 覆盖 |
| A03（学生可见性） | PG 17.12 + Redis 7 + 真实浏览器（Web `5173` + H5 `9000`） / `issue-73-course-students` | `MobileCoursePostgresTest`、浏览器实测筹备课开启后 H5 展示 | 通过（筹备课对已入课学生列表隐藏、直访详情与退课均 403 + `COURSE_ACCESS_DENIED`；开启后 H5 立即可见；归档只读） | [MobileCoursePostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/MobileCoursePostgresTest.java) | 无 |
| B05 | PG 17.12 + Redis 7 + 真实浏览器（Web `5173`） / `issue-73-course-students` | `CourseStudentMemberImportPostgresTest`、浏览器实测精确匹配 `2023001001`/`2023001002` 与变更记录 | 通过（前导零学号精确匹配、仅返最小核对字段不含联系方式；改学号后仍按内部 `user_id` 保留资格与记录；成员变更记录不含 IP/会话） | [CourseStudentMemberImportPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseStudentMemberImportPostgresTest.java)、[CourseStudentMembersPanel.vue](../../web/src/components/courses/CourseStudentMembersPanel.vue) | 无 |
| B06 | PG 17.12 + Redis 7 / `issue-73-course-students` | `CourseStudentMemberImportPostgresTest`、`StudentImportWorkbookTest`、`CourseStudentMembersPanel.spec.ts` | 通过（混合名单有效/文件内重复/已在课/曾被教师移除/禁用/缺失分类统计且和等于总数，重复导入不产生重复行，失败明细支持防公式注入本地导出） | [CourseStudentMemberImportPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseStudentMemberImportPostgresTest.java)、[StudentImportWorkbookTest.java](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/service/student/StudentImportWorkbookTest.java) | 无 |
| B08 / B09 | PG 17.12 + Redis 7 + 真实浏览器（H5 `9000`） / `issue-73-course-students` | `CourseStudentMemberImportPostgresTest`、`MobileCoursePostgresTest`、浏览器实测 H5 主动退课 | 通过（进行中可二次确认退课、归档拒 `200002`；教师移除后未确认恢复拒 `200102`、`confirmRestore=true` 恢复写 `STUDENT_RESTORED`；禁用期间被移除者启用后无权访问、未移除者保留访问） | [CourseStudentMemberImportPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseStudentMemberImportPostgresTest.java)、[MobileCoursePostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/MobileCoursePostgresTest.java) | 凭邀请码重入部分留待 `#74`（T04）联调 |
| G02 / G03 / G07（#73） | PG 17.12 + Redis 7 + 真实浏览器（H5 `9000`） / `issue-73-course-students` | `MobileCoursePostgresTest`、`CourseStudentMemberImportPostgresTest`、`WebCourseMemberControllerTest` | 通过（统一 `WebCourseMemberController` 师生全分支与防跨课 403；H5 详情仅返教师团队零暴露同学信息；退课/移除立即 403 且不影响其他课程与登录会话，与 `sys_audit_outbox` 同事务提交；DB/Redis 故障 fail-closed 503） | [MobileCoursePostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/MobileCoursePostgresTest.java)、[WebCourseMemberControllerTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/WebCourseMemberControllerTest.java) | 无 |
| G08（学生名单 + M1 回归） | PG 17.12 + 真实 HTTP `RANDOM_PORT` / `issue-73-course-students` | `CourseStudentMemberImportPostgresTest`、`GlobalExceptionHandlerTest`、`StudentImportWorkbookTest`、`mvnw test package`（0 skipped） | 通过（真实 HTTP 上传 2.5 MiB 合法 `.xlsx` 与 1000 行成功；1001 行、>5 MiB、>6 MiB 均拒 `200801` 零写入；M1 批量开户、Web/Mobile 头像上传 2.1 MiB 均仍拒 `400`） | [CourseStudentMemberImportPostgresTest.java](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseStudentMemberImportPostgresTest.java)、[GlobalExceptionHandlerTest.java](../../backend/learnloop-framework/src/test/java/cn/learnloop/framework/handler/GlobalExceptionHandlerTest.java) | 知识点 500 行边界待 M2.2（`#76`）验证 |
| H02 | Vitest（Web + H5 62/62）+ 真实浏览器（Web `5173` + H5 `9000`） / `issue-73-course-students` | `mobileCourse.spec.ts`、`CourseStudentMembersPanel.spec.ts`、`CourseMemberEventsPanel.spec.ts`、浏览器双端实测 | 通过（切换课程/页签立即清空旧数据并忽略迟到响应；退课/403 立即移除失效课程入口且保留当前登录态） | [mobileCourse.spec.ts](../../mobile/src/store/__tests__/mobileCourse.spec.ts)、[CourseStudentMembersPanel.spec.ts](../../web/src/components/courses/__tests__/CourseStudentMembersPanel.spec.ts) | 无 |
