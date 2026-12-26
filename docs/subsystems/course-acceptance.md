# M2 交付与验收

> **M2.1（#71–#74）课程与成员、M2.2（#75–#76）知识点体系与 H5 学习导航、M2.3 T07（#77）任务草稿与发布、T08（#78）学生任务执行与个人进度已实现。** 见 [M2.1 汇总证据](#m21-汇总证据)、[M2.2 汇总证据](#m22-汇总证据)、[M2.3 T07 阶段证据](#m23-t07-阶段证据77) 与 [M2.3 T08 阶段证据](#m23-t08-阶段证据78)。同一阶段的 T09（#79）任务延期、撤回、复制与教师进度查询，以及 M2.4 学情统计与快照尚未验收。分期范围见[课程总览](course-loop.md#m2-交付范围)。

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
### M2.1 汇总证据

2026-12-25 在 `issue-74-course-invitation`（基线 `c9b9838`）复验 #71–#74。下表的通过范围仅限已交付的课程与成员能力。早期分支的逐项证据保留在[历史记录](#历史记录)。

| 编号 | 阶段结论与证据 | 后续复验 |
| --- | --- | --- |
| A01–A03 | 通过。[生命周期测试](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseLifecyclePostgresTest.java)覆盖建课、编号、负责人、重复开课边界、筹备课不可见及手动开课。 | 无 |
| A04–A05 | 课程与成员部分通过。归档拒写，保留成员，关闭邀请码。恢复后旧码仍为 `200201`。删除限空白筹备课，已开启或有其他成员时拒绝。 | 知识点、任务与资料删除保护，任务保留和归档快照 |
| B01–B04 | 通过。[教师团队与交接测试](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTeacherTeamHandoverPostgresTest.java)覆盖协作权限、正常转让、原负责人退出、禁用后异常交接、归档状态保持、兼管限制及冲突回滚。 | 无 |
| B05–B06 | 成员部分通过。[学生成员与导入测试](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseStudentMemberImportPostgresTest.java)与 #73 Web 证据覆盖前导零学号、改号、按内部 ID 保留资格、导入分类、重复导入与明细下载。 | B05 的学习进度保留 |
| B07–B08 | 通过。[邀请码 HTTP 测试](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseInvitationPostgresTest.java)与下方浏览器记录覆盖默认关闭、三种期限、单次返回、预览无权读详情、加入、主动退出重入、移除后拒绝预览和确认、教师明确恢复。 | 无 |
| B09 | 当前权限通过。#73 成员测试与 [H5 课程测试](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/MobileCoursePostgresTest.java)验证禁用失效、重启用及移除后资格。 | M2.3 启用时任务补分配 |
| G01 | 通过。[迁移测试](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/FlywayMigrationPostgresTest.java)覆盖空库 12 次、V001 后 11 次、V006 后 6 次、重跑 0 次及存量数据。管理员 14、教师 21、学生 5 项，管理员无课程权限。 | 后续新增迁移 |
| G02–G03 | 已交付接口通过。[访问控制测试](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseAccessSecurityPostgresTest.java)与 H02 覆盖操作权限、成员资格、跨课 403、移出单课保留会话和数据库故障 503。管理员访问邀请码接口被拒后核对课程审计事件 `COURSE_ACCESS_DENIED`。 | 知识点、任务和快照隔离 |
| G04 | 已交付并发场景通过。教师转让只保留一个负责人。邀请码 HTTP 测试用 PostgreSQL 用户行锁分别控制加入与重置、关闭、归档的提交顺序。六种组合中，加入先提交则保留成员，收权先提交则加入被拒。收权后再用旧码均被拒绝。 | 目录前置关系并发防环 |
| G05 | 未运行。 | M2.3–M2.4 发布、分配、完成与归档并发 |
| G06 | 通过。真实 Redis 分别核对账号与 IP 计数键的 10 分钟过期时间。预览与确认交替耗尽账号 10 次预算，7 个账号累计耗尽同 IP 60 次预算，下一次即使码有效也返回 429。注入 Redis 客户端故障，两入口 503，已入课列表仍有数据。捕获运行日志并核对审计、补偿载荷与成员事件，不含发放的完整码或对应校验值。 | 无 |
| G07 | 通过。开启和加入直写审计失败回滚，重置、关闭及归档关码补偿入库失败回滚。关码后重复补写仅一条。[审计补偿测试](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/AuditOutboxPostgresTest.java)覆盖失败重试、并发去重。 | 无 |
| G08 | 名单与 M1 上传限制通过，详见 #73 真实 HTTP 边界记录。 | M2.2 目录 500/501 行 |
| G09 | 通过。#71 时区矩阵与邀请码 UTC 可控时钟回归，恰到 `expiresAt` 即不可用，教师查询显示 `EXPIRED`。 | 无 |
| G10 | 通过。开发 JAR 两次启动的新增账号数为 10、0，新增课程数为 4、0。[同名账号回归](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/bootstrap/CourseDemoDataBootstrapServiceTest.java)验证非演示账号不会被加入虚构课程。生产隔离由 [ProductionIsolationTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/ProductionIsolationTest.java) 覆盖。 | 大样本、章节、任务和快照数据 |
| H01–H02 | 通过。下方为真实浏览器过程。组件回归见 [Web 弹窗](../../web/src/components/courses/__tests__/CourseInvitationDialog.spec.ts)、[H5 预览与确认](../../mobile/src/composables/__tests__/useCourseInvitationJoin.spec.ts) 与 #73 的课程切换测试。 | H03–H06 |

#### 开发数据与真实浏览器

仅在 `dev` 或 `test` 且未启用 `prod` 时配置 `LEARNLOOP_DEMO_ENABLED=true` 与临时 `LEARNLOOP_DEMO_PASSWORD`。先创建[虚构账号](auth-acceptance.md#开发与答辩数据)，再由[课程初始化服务](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/bootstrap/CourseDemoDataBootstrapService.java)按 `LL-DEMO-C1` 至 `LL-DEMO-C4` 初始化。C1 现有 4 名学生（含禁用和前导零学号），C2 与其共享一名学生，C3 由兼管教师负责，C4 已归档。上方 30–50 人及教学内容是后续目标。

Playwright 无头 Chromium 使用独立登录上下文，访问 Web 5173、H5 9000，经真实代理到 JDK 21 开发 JAR 8080，使用隔离 PostgreSQL 17.12 与 Redis。以下操作均使用虚构数据。

1. **H01**　T10001 创建“操作系统 · 联调班”，筹备中发码按钮禁用。手动开启后按默认 7 天发码，验证响应禁止缓存且剪贴板内容一致。关闭弹窗重开仅显示掩码。2023001004 在 H5 输入小写码，预览响应恰含五个约定字段，确认后进入对应课程详情。
2. **团队与入退课**　学生退课并再次预览，教师重置后旧预览确认返回 `200201`，凭新码重入成功。负责人添加 T10004，协作教师的课程设置只读，可移除学生。被移除学生凭码预览返回 `200102`，教师明确恢复后关码，旧码返回 `200201`。
3. **交接**　联调课与 C1、C2 分别正常转让给 T10004。兼管教师 T10002 看不到异常交接入口。独立管理员禁用 T10002 后填写原因，将 C3 交给 T10003，课程仍进行中。
4. **H02**　2023001001 查看 C1、C2。在浏览器暂缓 C1 的真实详情响应，切到 C2 后放行，仍只显示软件 2 班。教师从 C1 移除该生，原会话再进 C1 显示 403，返回列表仅余 C2，仍可查看详情。Web 分别查询两班成员，C1 显示移除，C2 仍在课。

审查补修后用新打包的 JAR 和独立空库复跑了邀请码主流程。T10001 在 C1 发码，2023001004 在 H5 预览。重置后关闭弹窗再打开只显示新码掩码，旧预览确认返回 `200201`，用小写新码重新预览、确认后进入 C1 详情。教师关码成功，开启和重置响应均为 `no-store`，运行日志未发现两次发放的完整码。团队、交接与同名课隔离沿用上方首次联调记录。

#### 完整检查

| 范围 | 2026-12-25 命令与结果 |
| --- | --- |
| 后端 | `.\backend\mvnw.cmd -f backend/pom.xml test package` 通过。四模块分别 4、11、140、126，共 281 项，0 失败，0 跳过。真实 PostgreSQL 与 Redis，邀请码 HTTP 测试 11 项。 |
| JAR | 解包比对 V001–V012 与仓库脚本一致。开发库重启无新增迁移。临时 pgvector 空库中启用 `prod`，缺少邀请码密钥或启用演示开关分别拒绝启动。配置随机密钥后健康检查 200，用户、课程与成员数均为 0，日志无该密钥。 |
| Web | `pnpm lint`（0 错误，9 条原有测试组件告警）、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（23 文件，221 项）、`pnpm build-only` 均通过。 |
| H5 | 依次执行 `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（10 文件，69 项），均通过。 |

M2.2–M2.4 的 C、D、E、F 组以及 G05、H03–H06 均未运行。移动端仅验收 H5，未运行 App 或小程序。

### M2.2 汇总证据

2026-12-26 在 `issue-76-knowledge-import-h5`（基于已包含 #75 的 `main @ 9440293`）完成 #75–#76 汇总验收：

| 编号 | 阶段结论与证据 | 后续复验 |
| --- | --- | --- |
| A05 | 目录删除保护通过（#75）。[KnowledgePointCourseDeletableChecker](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/knowledge/KnowledgePointCourseDeletableChecker.java) 与 [CourseKnowledgePointPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseKnowledgePointPostgresTest.java) 验证含章节/知识点的筹备课拒删 `200003`，节点逻辑删除后允许删除空白筹备课。 | 任务与资料删除保护待 T07（#77）及资料模块 |
| C01 | 通过（#75）。[KnowledgePointTreeRulesTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/knowledge/KnowledgePointTreeRulesTest.java)、[CourseKnowledgePointPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseKnowledgePointPostgresTest.java) 与 [WebKnowledgePointControllerTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/WebKnowledgePointControllerTest.java) 覆盖根层建点、最多三级、禁三层章节/四层/知识点下挂子、根层与非根层同级防重（`200301`）、教学属性、`Idempotency-Key` 与 `PATCH` 白名单拒绝。 | 无 |
| C02 | 通过（#75 + #76）。后端单测/PG 测试与 Web 拖拽/按钮重排测试均通过；H03 浏览器验证 Web 上移 `数据库导论` 后，H5 目录顺序与完整路径一致。 | 无 |
| C03 | 通过（#75 + #76）。后端并发与规则校验拒自环/直接环/三跳间接环/章节作前置；[MobileKnowledgePointPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/MobileKnowledgePointPostgresTest.java) 与 H03 浏览器验证 H5 展示“仅作学习建议，不锁定顺序”，学生可自由跳转同课前置与后继知识点。 | 无 |
| C04 | 节点与前置引用部分通过（#75）。覆盖空节点逻辑删、非空章与前置引用拒删（`200303`）、停用/恢复保留历史前置且禁新增停用关联、归档课程禁写（`200002`）及隐私安全 SPI。 | **任务草稿引用阻止删除与发布停用点复核留待 T07（#77）补齐** |
| C05 | 通过（#76）。[KnowledgePointImportWorkbookTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/knowledge/KnowledgePointImportWorkbookTest.java)、[KnowledgePointImportPlannerTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/knowledge/KnowledgePointImportPlannerTest.java)、[CourseKnowledgeImportPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseKnowledgeImportPostgresTest.java) 与 [KnowledgePointImportDialog.spec.ts](../../web/src/components/courses/__tests__/KnowledgePointImportDialog.spec.ts) 覆盖：标准 6 列模板下载与回传、预览零写库、冲突整批零写入（含待建章节）、预览后改目录/换文件/换操作者返 `200803` 须重预览、缺失章节自动补建、同路径已有节点（含 `ARCHIVED`）跳过不覆盖不自动恢复、批次审计 `COURSE_KNOWLEDGE_IMPORTED`（不含文件内容与节点名，审计失败整批回滚）。 | 无 |
| G01 | V013–V015 通过。[FlywayMigrationPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/FlywayMigrationPostgresTest.java) 验证空库 15 次、`V001 → V015` 14 次、`V006 → V015` 9 次、`V012 → V015` 3 次、重跑 0 次；精确授权 `admin`=14、`teacher`=30、`student`=7，无通配符，无提前建 `course_task`/`course_analytics_snapshot`；JAR 内核验完整包含 `V001–V015`。 | 后续迁移 |
| G02 | 知识点全部 Web/导入/H5 接口通过。覆盖缺权限、非成员、独立管理员、教师误访 Mobile、筹备课学生直访及跨课 `courseId`/`pointId` 访问均返 `403`、保会话并记 `COURSE_ACCESS_DENIED`；切课丢弃迟到响应。 | 任务与快照隔离待 M2.3/M2.4 |
| G04 | 并发反向前置通过（#75）。双线程并发提交 `A → B` 与 `B → A`，课程行锁串行下恰一方成功、另一方返 `200302`，数据库无环无残留。 | 无 |
| G08 | 知识点 5 MiB/500 行边界与 M1 2 MiB 回归全部通过。[CourseKnowledgeImportPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseKnowledgeImportPostgresTest.java) 真实 HTTP 验证 500 行通过、501 行 `200801`、精确 5 MiB（5,242,880 字节）有效工作簿通过且 Tomcat 临时目录零残留 `upload_*.tmp`、>5 MiB 与 >6 MiB `200801`；M1 `/api/web/system/users/import` 与 `/api/web/profile/avatar` 上传 >2 MiB 仍拒 `400`。 | 无 |
| H03 | 通过（#76 真实浏览器双端联调）。见下方演示记录；未接入的任务、资料与问答无假入口或虚构数量。 | **知识点详情中的关联任务与个人进度留待 T08（#78）接入** |

#### H03 真实浏览器双端演示（2026-12-26）

使用独立空库 `learnloop_h03_demo`（已初始化 C1–C4 虚构课程与账号，验证后销毁），通过真实代理访问 Web `http://localhost:5173`、Mobile H5 `http://localhost:9000` 与打包后端 JAR `http://localhost:8080`：

1. **Web 教师导入与维护（`T10001`）**：进入 C1「知识点」打开「导入 Excel」，弹窗核对课程 `数据库原理` / `软件1班`；上传 5 行 `.xlsx`（含 2 个同名节点 `索引`），解析预览显示 `新增章节 3`、`新增知识点 5`、`跳过 0`、`0 errors`；确认导入后目录渲染 `3 章 · 5 点`。为 `第二章 查询优化 / 存储与结构 / 索引` 配置前置 `第一章 数据库基础 / 索引`（保存至 `v2`），并按钮上移 `数据库导论`。
2. **H5 学生查阅与隔离（`2023001001`）**：课程列表仅展示进行中课程（C1、C2），进入 C1「知识点」展开全部可见 3 章 5 点及 `前置 1` 徽章；搜索 `索引` 命中 2 条并分别标注 `第一章 数据库基础 / 索引` 与 `第二章 查询优化 / 存储与结构 / 索引`。点击第二条进入详情，展示属性、`仅作学习建议，不锁定顺序` 与前置链接，且底部仅显示纯文本说明（无任务/资料/问答假入口）；点击前置可自由跳转至第一条详情并显示 `后续关联知识点`。切至「已归档」进入 C4「数据结构」知识点页签，展示只读提示。全程无 UI 错误与 JS 控制台报错。

#### 完整检查（#76）

| 范围 | 2026-12-26 命令与结果 |
| --- | --- |
| 后端 | `.\backend\mvnw.cmd -f backend/pom.xml test package`（真实 PostgreSQL 17 + Redis）：`learnloop-common` 4、`learnloop-framework` 11、`learnloop-system` 152、`learnloop-admin` 138，合计 305 项 0 失败 0 跳过；JAR 内确认含 `V001–V015`。 |
| Web | `pnpm lint`（0 错误，9 条原有测试组件告警）、`pnpm format:check`（格式化 2 个新增文件后通过）、`pnpm type-check`、`pnpm test:unit`（25 文件，231 项）、`pnpm build-only` 均通过。 |
| Mobile H5 | 依次执行 `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（11 文件，71 项）均通过。 |

> 任务草稿引用复核（T07 #77）与知识点详情个人进度、学生任务执行（T08 #78）见下方 M2.3 阶段证据；发布后受限编辑/延期/撤回/复制与教师任务进度（T09 #79）及 M2.4（F 组与归档快照）尚未实施与验收；移动端仅验收 H5，未运行原生 App 或小程序。

### M2.3 T07 阶段证据（#77）

2026-12-26 在 `issue-77-course-tasks`（基于 `main @ f8b6668`）完成 #77 交付并经双轴 `code-review` 补修：

| 编号 | 阶段结论与证据 | 后续复验 |
| --- | --- | --- |
| A05 | 任务删除保护通过。[TaskCourseDeletableChecker](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/TaskCourseDeletableChecker.java) 与 [CourseTaskDraftPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTaskDraftPostgresTest.java) 验证含任务草稿的筹备课拒删 `200003`，删除草稿后恢复可删。 | 资料模块删除保护 |
| C04 | 全部通过。[TaskKnowledgePointReferenceChecker](../../backend/learnloop-system/src/main/java/cn/learnloop/system/course/service/task/TaskKnowledgePointReferenceChecker.java)、[CourseTaskDraftPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTaskDraftPostgresTest.java) 与 [CourseTaskPublishPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTaskPublishPostgresTest.java) 覆盖任务引用拒删 `200303`、删草稿释放引用、教师详情展示关联摘要、发布前停用点阻断 `200401` 及发布后停用保留关联。 | 无 |
| D01–D03 | 通过。覆盖不完整草稿、`Idempotency-Key`、拒挂章节/跨课点、学生/外部教师/独立管理员 `403`、筹备课禁发 `200002`、停用点禁发 `200401`、双教师 `version` 冲突 `200901` 不覆盖、`PATCH` 显式 `null` 拒改 `priority`/`requirement`（`400`）、保留创建/修改/发布者、仅在课创建者或负责人可删草稿（退出协作教师拒删本人草稿 `403`）。 | D04–D05（T09 #79） |
| E01–E03 | 分配部分通过。[CourseTaskAssignmentPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTaskAssignmentPostgresTest.java) 以可控 UTC 时钟验证发布、单加、批量导入（真实 XLSX）、凭码加入、主动退课重入（保留原 `PUBLISH` 分配）及账号重新启用五入口补分配：按真实启用时点（而非首次登录）判定，已截止必做标 `HISTORICAL`（`required_for_student=false`），选做独立，已移除者不因启用而恢复分配。 | 学生自主标记/撤销与延期联动（T08 #78 / T09 #79） |
| G01 / G05 / G07 | 通过。[FlywayMigrationPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/FlywayMigrationPostgresTest.java) 验证空库 17 次、`V015 → V017` 2 次、重跑 0 次、`teacher`=36/`admin`=14/`student`=7 且无 M2.4 快照表；`CourseTaskPublishPostgresTest` 用真实 PG 触发器验证 `COURSE_TASK_PUBLISHED` 审计失败整事务回滚；`CourseTaskAssignmentPostgresTest` 验证发布 × 账号启用 × 单加及发布 × 批量导入并发无死锁、无重复、无漏配。 | 完成写入与归档并发（T08 / M2.4） |

| 范围 | 2026-12-26 命令与结果 |
| --- | --- |
| 后端 | `.\backend\mvnw.cmd -f backend/pom.xml test package`（真实 PostgreSQL 17 + Redis 7）：`learnloop-common` 4、`learnloop-framework` 11、`learnloop-system` 156、`learnloop-admin` 146，合计 317 项 0 失败 0 跳过。 |
| Web | `pnpm lint`（0 错误，9 条原有测试组件告警）、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（29 文件，236 项）、`pnpm build-only` 均通过。 |
| Mobile H5 | 本任务未修改 `mobile/`，按规范未运行。 |

> 真实浏览器双端联调（H04）已在 T08（#78）阶段证据中补验，见下。

### M2.3 T08 阶段证据（#78）

2026-12-26 在 `issue-78-student-tasks`（基于 `main @ 0d4f85b`）完成 #78 交付：学生任务执行、个人进度与学习首页。本阶段不包含 T09（#79）的延期、撤回、复制与教师任务进度查询，也不包含 M2.4 学情统计与归档快照。

| 编号 | 阶段结论与证据 | 后续复验 |
| --- | --- | --- |
| E01 | 通过。[MobileCourseTaskPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/MobileCourseTaskPostgresTest.java) 的 `todoListLifecycleBoundaryAndHistory` 以可控 UTC 时钟验证：晚于截止入课的历史补学任务不进待办、不增加 `overdueRequiredCount` 与必做口径，仅在课程任务列表的 `HISTORICAL` 范围出现；历史补学可完成、撤销并再次完成，状态在 `COMPLETED`/`INCOMPLETE` 间切换且恒不逾期；`rejoinAccountEnableKnowledgeLinkedTasksAndArchivedReadOnly` 覆盖重入与账号启用产生的历史补学。 | 无 |
| E02 | 通过。`rejoinAccountEnableKnowledgeLinkedTasksAndArchivedReadOnly` 验证学生退课后重入：先前分配、完成状态与进度事件保留，缺失任务（含有截止与无截止必做任务）按重入时点补分配并进入 `REQUIRED`，已截止者归入 `HISTORICAL` 且仍可查看原进度与历史。 | 无 |
| E03 | 通过。同一测试验证账号禁用期间发布的必做任务在启用时补分配：启用时已截止的一项为 `HISTORICAL`，未截止项仍为 `REQUIRED`，无截止必做任务同样补分配为 `REQUIRED`（`dueAt` 为空、`NOT_STARTED`）并进入待办；待办、列表计数与筛选按真实启用时点分类，不按首次登录。 | 无 |
| E04 | 通过。[StudentTaskRulesTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/service/task/StudentTaskRulesTest.java) 验证规则层北京时间截止分钟排他上界与状态重算；`todoListLifecycleBoundaryAndHistory` 验证 `15:59:59.999999Z`（北京时间 23:59:59.999999）完成判按时 `COMPLETED`，`16:00:00Z`（次日 00:00）起未完成判 `OVERDUE`、完成后判 `OVERDUE_COMPLETED`，历史事件保留。移动端 [beijingTime.spec.ts](../../mobile/src/utils/__tests__/beijingTime.spec.ts) 覆盖固定 UTC+8 展示不受设备时区影响。 | 无 |
| E05 | 通过。`todoListLifecycleBoundaryAndHistory` 验证详情 `GET`、列表加载与知识点关联任务均不写查看或进度；显式两次 `POST views` 首次查看时间不变、最近查看更新且不改变完成/版本；完成、重复完成、撤销、重复撤销、再次完成恰产生 3 条有效事件（完成 v2、撤销 v3、完成 v4，按倒序返回），重复同目标请求不新增事件或版本，同目标旧版本幂等成功，相反目标旧版本返回 `200501`，再次完成采用新完成时间且状态判 `OVERDUE_COMPLETED`。 | 无 |
| E06 | 归档与动态判逾期部分通过。[StudentTaskRulesTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/service/task/StudentTaskRulesTest.java) 覆盖完成是否逾期按当前截止与完成时间动态重算；`rejoinAccountEnableKnowledgeLinkedTasksAndArchivedReadOnly` 验证归档后详情只读可查、查看上报与完成/撤销均返回 `200002` 且零写入、进度事件保留、待办剔除归档课程；[mobileTasks.spec.ts](../../mobile/src/store/__tests__/mobileTasks.spec.ts) 验证归档详情不再上报查看。 | **逾期完成后教师延期的状态重算与完整 E06 留待 T09（#79）实现延期后复验** |
| G02 | 通过。`securityRejectsCrossUserTeacherAndRevokedEligibility` 真实 HTTP 验证：教师与独立管理员调用 Mobile 学生接口（含带 `studentId` 的代标尝试）均 `403`；跨课程 `taskId`、非成员课程、草稿、未分配任务、访问他人事件、移除任务权限、主动退课及被教师移除后的读取/查看/完成均 `403` 且无写入；越权写（跨课任务、草稿、未分配任务的查看/完成）逐次记录 `COURSE_ACCESS_DENIED`；移除查看/完成权限后同一会话写入立即 `403`，移除全部读取权限后新登录的待办/列表/详情/历史均因缺操作权限 `403`，恢复权限后原会话仍有效（`403` 不撤销会话）；待办、列表、知识点关联任务与事件仅含本人数据；不存在 Web 代标入口。 | 无 |
| G05 | 通过。`concurrentCompletionArchiveDuplicateAndRevokeAreConsistent` 用真实 PostgreSQL 行锁与并发线程屏障验证：完成先提交再归档保留进度与事件，归档先提交则完成/查看返回 `200002` 且零写入；并发完成 × 归档任一提交顺序结果自洽且无死锁；并发重复完成仅 1 条事件、版本递增一次；并发完成/撤销由课程行锁串行，仅成功或 `200501`，无重复覆盖；并发完成 × 教师移除或学生主动退课均无死锁，移除/退课先行则完成 `403` 且零写入，完成先行则保留既有进度，事后写入均 `403` 且不新增事件。 | 无 |
| G01 | 通过。[FlywayMigrationPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/FlywayMigrationPostgresTest.java) 验证空库 18 次、`V001 → V018` 17 次、`V006 → V018` 12 次、`V012 → V018` 6 次、`V015 → V018` 3 次、`V017 → V018` 1 次及重复启动 0 次；精确授权集合 `admin`=14、`teacher`=36、`student`=13（新增 6 项 `course:task:todo/view/complete/history/list/query`），无通配符、无提前创建 M2.4 快照表。[MigrationResourcesTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/MigrationResourcesTest.java) 与打包 JAR 核对 `V001–V018` 完整存在；V018 仅补充学生权限，无表结构变更。 | 无 |
| H04 | 通过。真实浏览器双端联调见下方记录：Web 发布任务后，H5 首页、任务列表/详情、知识点关联任务、完成/撤销/重做、筛选与滚动返回、归档只读及零查看/进度写入全部符合预期。 | 无（T09 延期/撤回/复制与教师任务进度除外） |

#### H04 真实浏览器双端演示（2026-12-26）

使用独立空库 `learnloop_h04_demo`（验证后已删除，Redis 隔离库已清空）与打包 JAR `backend/learnloop-admin/target/learnloop-admin-1.0.0-SNAPSHOT.jar`（`dev` profile，`8080`），Web 既有发布页面（`5173`，未改动 `web/`）与 Mobile H5（`9000`）经真实代理联调；移动端仅运行 H5。教师 T10001 在 C1「数据库原理 · 软件1班」通过既有 Web 任务发布 UI 发布 5 项必做与 2 项选做任务，全部关联知识点「索引原理」。为验证逾期态，在隔离库将任务「必做：索引原理预习」截止时间夹具设为 `2026-12-25 23:59`（北京时间）。学生 `2023001001` 的完整操作与核对：

1. **首页待办**：进入首页展示进行中课程 2、待完成 7、已逾期必做 1；必做列表按逾期优先、临近截止在前排序（首项「必做：索引原理预习」标已逾期），选做独立展示且历史补学不混入；首页加载不产生查看或完成请求。
2. **任务详情与知识点联动**：从首页打开逾期任务详情，仅先 `GET` 详情再显式上报一次查看，截止时间显示 `2026-12-25 23:59（北京时间）`、状态已逾期且仍显示「标记为已完成」；记录首次查看时间。点击「索引原理」进入知识点详情，展示 `共 7 项 · 展示本人进度`，该任务同步显示已逾期，加载与跳转均不写查看或完成。
3. **完成、二次确认撤销与重做**：从知识点关联任务进入「必做：SQL 查询练习」，先 `GET` 详情再上报一次查看，截止显示 `2026-12-28 18:00（北京时间）`。依次执行：标记完成（提交 `completed=true, progressVersion=1`，版本 2，显示完成时间）；查看记录见「版本 2」；点撤销弹出二次确认弹窗，确认前不提交，确认后提交 `completed=false, progressVersion=2`（版本 3）；再次标记完成提交 `progressVersion=3`（版本 4，取新完成时间）。展开历史倒序展示完成 v4、撤销 v3、完成 v2；后端事件与当前详情一致（恰 3 条有效事件，当前 `COMPLETED`、版本 4、完成时间等于最新事件时间）。
4. **多入口进度同步**：完成后再进知识点详情，关联任务同步显示已完成；从知识点再次进入逾期任务详情重新上报查看，首次查看时间保持不变；返回首页待办自动移除已完成任务且待完成计数 7→6、逾期必做仍为 1；课程概览「近期必做任务」排除已完成项。移动端自动化测试同时覆盖重复提交禁用与版本冲突刷新。
5. **课程任务页签与返回保留**：C1 任务页签显示 `必做 5`、`选做 2`、`历史补学 0`，完成项显示已完成且排序在未完成项之后。切换「有截止」筛选发出 `scope=REQUIRED&due=WITH_DUE` 请求，仅保留 4 项带截止任务且选中态正确；滚动到 111px 后进入任务详情再经 H5 导航栏返回，`onShow` 重新加载列表后仍保留「有截止」筛选、选中态、筛选结果与原滚动位置 111px，列表刷新显示最近查看后的状态。
6. **归档只读与零写入**：教师通过既有 API 归档 C1（Web 归档界面已由 M2.1 验收，本轮未重复点击）后，首页刷新显示「未完成 0 项」「暂无待办任务」，后端待办聚合变为进行中课程 1、待完成 0、逾期 0。直接进入归档课程详情与任务页签，显示归档只读提示且无查看/完成写入；进入任务详情仅 `GET` 读取，显示原截止时间与已逾期，不显示标记完成/撤销按钮，无任何 `POST views` 或 `PUT completion` 请求；核对归档只读访问前后首次/最近查看时间、进度版本与完成状态完全不变。全程浏览器控制台无报错（仅初始会话恢复的预期 `401` 刷新探测）。联调结束后已停止本轮启动的后端、Web 与 H5 开发服务并删除隔离库与临时凭据文件。

#### 完整检查（#78）

| 范围 | 2026-12-26 命令与结果 |
| --- | --- |
| 后端 | `.\backend\mvnw.cmd -f backend/pom.xml test package`（真实 PostgreSQL 17 + Redis 7）：`learnloop-common` 4、`learnloop-framework` 11、`learnloop-system` 163、`learnloop-admin` 152，合计 330 项，0 失败 0 错误 0 跳过；打包 JAR 内确认含 `V001–V018`。 |
| Mobile H5 | 依次执行 `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（14 文件，89 项）均通过。仅验收 H5，未运行原生 App 或微信小程序。 |
| Web / 浏览器 | 未修改 `web/`，未运行 Web 检查；H04 使用既有 Web 开发页面完成真实发布联调。 |

> 未运行项：T09（#79）任务延期、撤回、复制与教师任务进度查询；E06 中「逾期完成后教师延期」联动待 T09 实现后复验（当前 PG 集成测试仅以直接落库验证已撤回 `200402` 语义）；M2.4 学情统计、归档快照与 H05–H06。移动端未运行原生 App 或小程序。

### 历史记录

以下各行的待验项指当时分支的范围。当前状态以本页 M2.1 汇总为准。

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
