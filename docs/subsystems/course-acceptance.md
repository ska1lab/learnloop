# M2 交付与验收

> **M2.1–M2.4（#71–#81）全部业务能力已实现，且 M2 最终全量验收（#82 / T12，基线 `main @ 67df4d1`，2026-12-27）已通过**：涵盖基线/演示数据隔离/Flyway 双启与生产 fail-fast 守卫、三端串行全量检查、57 项验收矩阵（A01–H06）与受影响 M1 回归核验，以及本机 Chromium 1248 真实浏览器 H01–H06 单轮全绿实测。见 [M2 最终全量验收汇总（#82 / T12，2026-12-27）](#m2-最终全量验收汇总82--t122026-12-27)。分期证据保留在下方各阶段章节及[历史记录](#历史记录)。

## 阶段门槛

| 阶段 | 可独立演示的结果 | 主要场景 |
| --- | --- | --- |
| M2.1 | 教师建课、维护团队和学生，学生凭码加入；移出后仅该课立即不可用 | A、B、G、H01–H02 |
| M2.2 | 教师导入与调整目录和前置关系，学生在 H5 查阅 | C、G、H03 |
| M2.3 | 教师确认发布，学生查看、标记、撤销，教师核对分配与进度、受限纠错/延期、撤回与复制新草稿 | D、E、G、H04 |
| M2.4 P0 | 师生查看授权范围内学情，归档冻结、恢复实时统计 | F01–F08、G、H05 |
| P0→P1 硬门槛 | 补齐虚构教学数据并完成真实浏览器核心闭环联调 | G10、H01–H05 |
| M2.4 P1 | 完成趋势增强、待关注依据和受控导出 | F09–F11、G、H06 |

G 组随相关能力逐阶段执行，H 组覆盖 Web 与 Mobile H5，不要求原生 App 或小程序。P1 在核心闭环通过后实施，仍属于 M2 全量验收。阶段结束运行涉及端的[完整检查](../code-standards.md#验收清单acceptance-criteria)，M2 结束回归 A–H 和受影响的 [M1 基线](auth-acceptance.md)。

## 可复用数据

沿用 [M1 虚构账号](auth-acceptance.md#开发与答辩数据)，独立于正式 Flyway 迁移，仅在开发、测试环境按需初始化。按固定演示标识重复执行不重复插入，不覆盖真实账号与课程，不提交固定密码。测试使用可控时钟；演示可相对当天安排截止日期。

当前演示数据实际包含 45 个虚构账号（1 名独立管理员、4 名教师与 40 名学生）和 C1–C4 四门课程：C1 有 39 条学生成员（35 名启用且在课、3 名停用账号、1 名已退课）、6 章 22 个知识点（共 28 个节点、4 条前置关系）、12 项任务（11 项必做、1 项选做），覆盖按时/逾期完成、逾期未完成、无截止、历史补学、撤销重做与选做参与样本；C2 与 C1 同名不同班并共享学生 `2023001101`；C3 由兼管教师 `T10002` 负责；C4 为归档课程，含 7 条学生成员（5 名当前计入、2 名停用或退课历史样本）、28 个知识点节点、12 项任务，并生成 1 条 `UPGRADE_BASELINE` 快照（47 条明细）。

| 代号 | 负责人及课程 | 用途 |
| --- | --- | --- |
| C1 | T10001，数据库原理 · 软件1班 | 主演示课；1 名负责人、1 名协作教师、35 名启用且在课学生、6 章 22 个知识点、12 项任务，覆盖必做、选做、按时、逾期与未完成 |
| C2 | T10003，数据库原理 · 软件2班 | 与 C1 同名，T10003 不是 C1 成员，用于隔离验证 |
| C3 | T10002，Java 程序设计 | 教师兼任管理员，验证两类权限分离 |
| C4 | T10001，数据结构 | 归档课程、升级补建基线、快照和历史导出 |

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
| F10 | 分别构造 1/3 项逾期、已截止 4/5 项、完成率恰为或低于 60%、入课和分配未满或已满 7 天 | 按[待关注规则](course-analytics.md)展示可核对依据，不提前触发，不向学生发警告 | 单元 + 时钟 |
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

> 任务草稿引用复核（T07 #77）、学生任务执行（T08 #78）及延期/撤回/复制/教师任务进度（T09 #79）见下方 M2.3 阶段证据；M2.4（F 组、完整统计排除与归档快照）尚未实施与验收。移动端仅验收 H5，未运行原生 App 或小程序。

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
| E06 | 归档与动态判逾期部分通过。[StudentTaskRulesTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/service/task/StudentTaskRulesTest.java) 覆盖完成是否逾期按当前截止与完成时间动态重算；`rejoinAccountEnableKnowledgeLinkedTasksAndArchivedReadOnly` 验证归档后详情只读可查、查看上报与完成/撤销均返回 `200002` 且零写入、进度事件保留、待办剔除归档课程；[mobileTasks.spec.ts](../../mobile/src/store/__tests__/mobileTasks.spec.ts) 验证归档详情不再上报查看。 | 逾期完成后教师延期的状态重算与撤回/撤销竞态已由 T09（#79）复验，见下方 T09 证据；归档快照留待 T10 |
| G02 | 通过。`securityRejectsCrossUserTeacherAndRevokedEligibility` 真实 HTTP 验证：教师与独立管理员调用 Mobile 学生接口（含带 `studentId` 的代标尝试）均 `403`；跨课程 `taskId`、非成员课程、草稿、未分配任务、访问他人事件、移除任务权限、主动退课及被教师移除后的读取/查看/完成均 `403` 且无写入；越权写（跨课任务、草稿、未分配任务的查看/完成）逐次记录 `COURSE_ACCESS_DENIED`；移除查看/完成权限后同一会话写入立即 `403`，移除全部读取权限后新登录的待办/列表/详情/历史均因缺操作权限 `403`，恢复权限后原会话仍有效（`403` 不撤销会话）；待办、列表、知识点关联任务与事件仅含本人数据；不存在 Web 代标入口。 | 无 |
| G05 | 通过。`concurrentCompletionArchiveDuplicateAndRevokeAreConsistent` 用真实 PostgreSQL 行锁与并发线程屏障验证：完成先提交再归档保留进度与事件，归档先提交则完成/查看返回 `200002` 且零写入；并发完成 × 归档任一提交顺序结果自洽且无死锁；并发重复完成仅 1 条事件、版本递增一次；并发完成/撤销由课程行锁串行，仅成功或 `200501`，无重复覆盖；并发完成 × 教师移除或学生主动退课均无死锁，移除/退课先行则完成 `403` 且零写入，完成先行则保留既有进度，事后写入均 `403` 且不新增事件。 | 无 |
| G01 | 通过。[FlywayMigrationPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/FlywayMigrationPostgresTest.java) 验证空库 18 次、`V001 → V018` 17 次、`V006 → V018` 12 次、`V012 → V018` 6 次、`V015 → V018` 3 次、`V017 → V018` 1 次及重复启动 0 次；精确授权集合 `admin`=14、`teacher`=36、`student`=13（新增 6 项 `course:task:todo/view/complete/history/list/query`），无通配符、无提前创建 M2.4 快照表。[MigrationResourcesTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/MigrationResourcesTest.java) 与打包 JAR 核对 `V001–V018` 完整存在；V018 仅补充学生权限，无表结构变更。 | 无 |
| H04 | 通过。真实浏览器双端联调见下方记录：Web 发布任务后，H5 首页、任务列表/详情、知识点关联任务、完成/撤销/重做、筛选与滚动返回、归档只读及零查看/进度写入全部符合预期。 | T09 的延期/撤回/复制、教师进度与 H5 更新提示/撤回清缓存/归档只读已由 T09（#79）浏览器复验，见下方 T09 证据；M2.4 H05–H06 |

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

> 未运行项：T09 的延期后动态状态重算、撤回/撤销竞态与双端更新/撤回/归档浏览器验证已由 T09（#79）补齐，见下方 T09 证据；M2.4 学情统计、归档快照与 H05–H06 尚未运行。移动端未运行原生 App 或小程序。

### M2.3 T09 阶段证据（#79）

2026-12-27 在 `issue-79-task-tracking-sync`（基于 `main @ e5842f2`）完成 #79 交付：新增 V019 教师权限种子（`course:task:withdraw`、`course:task:progress`）、已发布任务受限修改/延期、撤回、复制为新草稿、只读教师任务进度与真实教师工作台，以及 Web/Mobile H5 更新提示与失效缓存清理。不包含 M2.4 学情统计、归档快照与完整统计排除（T10 #80）。

| 编号 | 阶段结论与证据 | 后续复验 |
| --- | --- | --- |
| A04 | 归档写保护与并发一致性通过。[CourseTaskTrackingPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseTaskTrackingPostgresTest.java) 的 `progressPagingFiltersCrossCourseIsolationArchiveAndTeachingOverview` 验证归档后已发布任务 `PATCH`/撤回/复制均返回 `200002` 且零写入（任务保持 `PUBLISHED` v2），教师进度仍可只读追溯（`readOnly=true`、`courseStatus=ARCHIVED`、`completedCount=1`）；[CourseLifecyclePostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/CourseLifecyclePostgresTest.java) 补充归档后拒撤回回归。`concurrentWithdrawExtensionCopyArchiveAndProgressRemainConsistent` 以课程行锁控制撤回 × 归档、延期 × 归档、复制 × 归档：归档先提交则写方 `200002` 且无事件/草稿/分配残留，写方先提交则归档成功并保留其变更。 | 归档快照仍待 M2.4 T10（#80）；恢复后旧邀请码不复活沿用 M2.1 证据 |
| D01–D03 | #77 已通过，本轮回归通过。`CourseTaskDraftPostgresTest`、`CourseTaskPublishPostgresTest`、`CourseTaskRulesTest` 与 `WebCourseTaskControllerTest` 随完整后端通过；新增延期/撤回/复制未放宽草稿校验、停用点发布阻断 `200401`、版本冲突 `200901` 或创建/修改/发布者保留。 | 无 |
| D04 | 通过。`postPublishRestrictedUpdateExtensionRecalculatesStateAndRejectsFrozenFields` 验证已发布任务可纠错标题/说明/目标/时长/优先级并延后截止；冻结字段 `taskType`/`requirement`/`pointIds` 即使传原值也返回 `200403`，未知字段 `400`，缩短或清空截止 `200403`，旧版本 `200901`；无实际差异不递增版本、不追加事件。实际变更递增版本并写一条 `UPDATED`/`DUE_EXTENDED` 事件，`before_data`/`after_data` 仅含变化字段的规范化前后值并记录操作者与 UTC 时间；分配快照（`required_for_student=true`、`due_at_assignment` 保持原值）与进度事实不变，已发布任务状态按当前截止动态重算。`CourseTaskRulesTest` 验证 `classifyDeadlineChange`（含无截止禁止新增截止，`INVALID`）与撤回原因规范化。`CourseTaskEditorView.spec.ts`、`CourseTasksView.spec.ts` 与下方 H04 浏览器验证 Web 只读冻结字段、历史抽屉展示前后值与操作者。 | 无 |
| D05 | 通过（任务与工作台当前口径；完整统计口径留待 T10）。`withdrawHidesFromStudentAllowsTeacherProgressAndCopyCreatesCleanIndependentDraft` 验证撤回原因去空白后 501 字符 `400`、原始前后带空白共 506 字符但去空白后 500 字符可接受并按去空白值保存；撤回前进度汇总给出完成人数、缺原因 `400`/旧版本 `200901`/草稿 `200403`/未知字段 `400`；撤回成功写 `WITHDRAWN` 版本与 `withdrawn_at`、`WITHDRAWN` 事件（`before_data` 含 `PUBLISHED`/空撤回时间/完成与分配人数，`after_data` 含 `WITHDRAWN`/撤回时间/人数，`reason` 单独保存）及同事务安全审计 `COURSE_TASK_WITHDRAWN`（仅任务/版本/计数，不含标题或原因正文）；撤回后学生列表不可见、详情/查看/完成/撤销/事件均 `200402` 且计数不变，教师进度只读可追溯，编辑 `200403`、直接重发/再次撤回 `200402`。复制生成全新 `DRAFT` v1，保留内容与知识点但不继承分配/进度/进度事件/任务事件/发布元数据，学生不可见；`Idempotency-Key` 同键同源重放原草稿、同键异源 `200902`；`concurrentCopyWithSameIdempotencyKeyReplaysSingleDraft` 用课程行锁并发验证同键同参复制两次均成功且返回同一草稿，仅 1 条草稿、0 分配与 0 事件；可从已撤回、草稿及已发布源复制。`copyPublishedTaskInheritsArchivedPointBlocksPublishUntilRemoved` 验证从已发布源复制继承停用知识点关联，发布被 `200401` 阻止且零写入，草稿移除停用点后可发布并生成学生分配。Web `TaskWithdrawDialog.vue`（原因输入去空白后最多 500 字符，提示仅教师可在任务事件中查看）/`TaskHistoryDrawer.vue`/相关 Vitest 与下方 H04 浏览器验证完成人数展示、须填原因二次确认、撤回后动作收敛及复制入口。 | M2.4 完整统计分母/分子中撤回排除由 T10（#80）验收 |
| E01 | #78 基础与 #79 延期回归通过。`MobileCourseTaskPostgresTest` 的历史补学用例随完整后端通过；本轮延期测试确认修改截止时间不改写 `course_task_assignment` 的分配快照与原截止，不扩大任何学生必做范围或历史补学范围。 | 无 |
| E02–E03 | #78 已通过，本轮回归通过（`MobileCourseTaskPostgresTest`、`CourseTaskAssignmentPostgresTest`），延期不改写既有分配与重入/启用补分配语义。 | 无 |
| E04–E05 | #78 已通过，本轮回归通过（`StudentTaskRulesTest`、`MobileCourseTaskPostgresTest`）；延期后进度版本、完成时间与有效进度事件数保持原值，不伪造新完成事件。 | 无 |
| E06 | 通过（任务、个人进度与双端展示侧；归档快照留待 T10）。`postPublishRestrictedUpdateExtensionRecalculatesStateAndRejectsFrozenFields` 构造学生 `2026-12-28T16:00:00Z`（北京时间次日 00:00，超过原 `15:59` 截止）完成后教师延至 `2026-12-29T15:59:00Z`：完成时间、进度版本 2 与恰 1 条进度事件不变，学生详情/列表动态重算为 `COMPLETED` 且 `overdue=false`，`taskVersion=3`、`updatedAfterPublish=true`、`latestUpdateAt` 更新。归档后查看/完成/撤销/撤回/编辑/复制均被拒且零写入已在 T08 与本轮测试覆盖；`concurrentWithdrawExtensionCopyArchiveAndProgressRemainConsistent` 验证撤回 × 完成/撤销由课程行锁串行（撤回先提交则后续完成/撤销 `200402` 零写入；完成/撤销先提交则保留结果）；H04 浏览器验证 H5 刷新显示「任务已更新」与新截止并保留已完成记录。 | 归档快照 T10（#80） |
| F04 | 仅底层事实与任务/进度侧预备，**未验收完整统计**。已验证撤回任务退出学生可见/工作台近期截止口径，教师只读进度保留历史与筛选（`completion`/`scope`）；完整当前分子分母、选做单列、历史补学与撤回排除、快照口径留待 T10（#80），本阶段不将其标为通过。 | T10（#80） |
| F05 | 教师进度与工作台最小字段预备通过（非完整学情明细验收）。`/progress` 返回受权课程任务的最小学生身份、分配快照与进度事实，不含任务说明正文、私人笔记、问答或完整查看日志，无修改/代标字段；仅教师读权限且独立管理员/其他教师/跨课任务均 `403`；工作台仅聚合当前教师可读课程。完整学情统计与个人明细权限待 T10（#80）。 | T10（#80） |
| G01 | 通过。新增 `V019__seed_course_task_withdraw_progress_permissions.sql` 仅为 `teacher` 授予 `course:task:withdraw`、`course:task:progress`，不改 V001–V018。[FlywayMigrationPostgresTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/FlywayMigrationPostgresTest.java) 验证空库 19 次、`V001` 基线增量 18 次、`V006 → V019` 13 次、`V012 → V019` 7 次、`V015 → V019` 4 次、`V017 → V019` 2 次及重跑 0 次；精确权限集合 `admin`=14、`teacher`=38、`student`=13，无通配符、不提前建 M2.4 快照表；[MigrationResourcesTest](../../backend/learnloop-admin/src/test/java/cn/learnloop/web/MigrationResourcesTest.java) 与打包 JAR 核对 `V001–V019` 完整存在。 | 后续迁移 T10 |
| G02 | 通过。`WebCourseTaskControllerTest` 验证撤回/复制/进度接口显式 `@PreAuthorize` 与 `no-store`；`progressPagingFiltersCrossCourseIsolationArchiveAndTeachingOverview` 以真实 HTTP 验证独立管理员、非成员/其他教师、跨课 `courseId` 及跨课 `taskId` 的进度查询、撤回、复制、修改全部 `403` 且保会话，并记录至少 8 条 `COURSE_ACCESS_DENIED` 审计；任务列表/进度/工作台无跨课内容。`withdraw...` 返回学生均不可见/`200402`，无教师代标入口。 | 无 |
| G05 | 通过。`concurrentWithdrawExtensionCopyArchiveAndProgressRemainConsistent` 用真实 PostgreSQL 课程行锁与并发线程验证 5 组竞态：撤回 × 归档、延期 × 归档、复制 × 归档、撤回 × 完成、撤回 × 撤销；任一提交顺序下最终状态、版本、事件与审计自洽，无部分写入、无死锁。结合 T08 的完成 × 归档/重复完成/移除/退课并发覆盖，M2.3 任务写与归档/进度互斥一致。 | M2.4 快照并发待 T10 |
| G07 | 审计写入部分验证。撤回在业务同事务内产生 1 条 `COURSE_TASK_WITHDRAWN` 安全审计（含 `taskId`/`taskVersion`/`completedCount`/`assignedCount`，不含任务标题、撤回原因正文或学生列表），发布敏感审计失败回滚沿用 T07 证据；T09 未单独注入撤回审计失败触发器。 | 如需补充 T10 前可加撤回归滚故障注入 |
| G09 | 通过（UTC 存储/窗口语义与北京时间展示）。`CourseTaskRulesTest` 与 `progressPaging...` 验证工作台 7 天窗口按服务器 UTC 分钟判定（含当前分钟当分钟截止、精确 7 天边界，已逾期/超窗/已撤回/归档/草稿排除）及 `TASK_DUE`/`COURSE_START`/`COURSE_END` 时间升序。`TimeZoneSemanticsPostgresTest.courseTaskDueExtensionWithdrawAndEventsUseUtcAcrossTimeZones` 以 3 个 JVM 时区（`UTC`/`Asia/Shanghai`/`America/New_York`）× 3 个 PostgreSQL 会话时区（`UTC`/`Asia/Shanghai`/`America/Los_Angeles`）写入并读取 T09 已发布任务延期 `due_at`、撤回 `withdrawn_at`、任务 `update_time` 及 `DUE_EXTENDED`/`WITHDRAWN` 事件 `occurred_at`，断言各组合与 UTC 字面量及 `UtcTimeUtils.formatUtc` 输出一致；H5 展示沿用既有北京时间工具与浏览器联调验证。 | 无 |
| H04 | 通过。真实浏览器双端联调见下方 T09 记录：Web 工作台真实草稿/近期截止/安排、已发布任务受限编辑与延期历史、撤回二次确认、只读教师进度、复制新草稿；H5 更新提示、延期后动态状态与完成记录保留、撤回后详情/列表清除任务、归档只读零写入。 | M2.4 H05–H06 尚未运行 |

#### H04 真实浏览器双端演示（2026-12-27，T09）

使用独立空库 `learnloop_t09_demo`（验证后已销毁）与打包 JAR `backend/learnloop-admin/target/learnloop-admin-1.0.0-SNAPSHOT.jar`（`dev` profile + 演示数据初始化，`8080`），Web `5173` 与 Mobile H5 `9000` 经真实代理联调，Playwright 无头 Chromium 使用虚构账号 T10001（演示教师甲）与学生 `2023001001`；测试脚本、截图与临时凭据点均在联调后清理，不提交仓库。移动端仅运行 H5。

1. **真实工作台**：通过真实 API 建立知识点「索引原理」、已发布任务 A（T09 索引练习，延期后 v2，截止较当前晚 1 天）与草稿任务 B（T09 待发布草稿）。Web 刷新工作台显示真实 `pendingDraftTaskCount=1`、`upcomingDueTaskCount=1`，近期安排列表含任务 A 的 `任务截止` 条目（不再出现「待接入」占位）。
2. **Web 任务列表与编辑**：教师任务列表展示草稿与已发布任务及相应动作（编辑/延期、撤回、复制、进度、变更记录；草稿预览发布）。进入已发布任务编辑页，类型与必做/选做字段只读禁用并展示受限规则提示；修改标题、预计时长、优先级并延后截止时间后保存成功（提示「已保存已发布任务修改并登记延期（当前版本 v3）」）。打开变更记录抽屉显示 `DUE_EXTENDED`、操作者 T10001 与标题/截止时间前后值。
3. **H5 初始与完成**：学生打开任务 A 详情，显示原截止时间且无更新提示，展示「标记为已完成」；通过 H5 完成任务后按钮变为「撤销完成」、状态为已完成。
4. **H5 更新同步**：教师延期后学生刷新 H5 详情，出现「任务已更新」提示/徽标，展示延期后截止时间与 v3，同时保留已完成状态与「撤销完成」入口。
5. **教师只读进度**：Web 打开任务 A 进度页，汇总为分配 3、完成 1、未完成 2、已查看 1，表格展示 3 条学生行且已完成学生标记已完成；全程无任何 `/api/web/courses/` 写请求，页面无「标记完成/保存进度/撤销完成」等代标或修改控件，并展示只读说明。
6. **撤回二次确认与审计**：教师打开撤回弹窗展示「当前已有 1 名学生完成」，未完成二次确认前不发送撤回请求；不填原因无法进入下一步，填写原因进入二次确认步骤（展示完成人数与原因）再确认。撤回成功后任务行变为已撤回；API 与数据库核对任务 `WITHDRAWN` v4、`WITHDRAWN` 事件含原因、事件 `afterData` 含 `completedCount=1`/`assignedCount=3`，`allowedActions.edit/publish/withdraw=false`；安全审计 `COURSE_TASK_WITHDRAWN` 含任务/版本/人数且不含任务标题或原因片段。
7. **撤回后 H5 清理**：学生重新加载任务 A 详情显示「该任务已撤回」且无完成按钮；回到任务列表后标题不再出现。
8. **复制新草稿**：教师对已撤回任务 A 执行复制，提示已复制为新草稿；任务列表新增草稿，API 核对复制草稿为 `DRAFT` v1、内容与知识点相同，分配/事件/历史均为 0。刷新工作台显示草稿数 2、近期截止 0 及空态「未来 7 天内暂无教学安排」。
9. **归档只读与零写入**：夹具发布任务 C 供归档验证；归档前 H5 打开任务 C 可用「标记为已完成」。教师经 Web 课程设置二次确认归档成功（课程 `ARCHIVED`）；H5 重新加载任务 C 显示归档只读提示且无完成按钮，之后刷新归档课程任务未产生任何 `/views` POST 或 `/completion` PUT 请求。

浏览器控制台仅有初始会话恢复时预期的 `401` 刷新探测，无其他 UI 或 JS 错误。

#### 完整检查（#79）

| 范围 | 2026-12-27 命令与结果 |
| --- | --- |
| 后端 | `.\backend\mvnw.cmd -f backend/pom.xml test package`（真实 PostgreSQL 17 + Redis 7，`DB_PASSWORD` 由本机容器环境注入且未打印）：`learnloop-common` 4、`learnloop-framework` 11、`learnloop-system` 165、`learnloop-admin` 159，合计 339 项，0 失败 0 错误 0 跳过；打包 JAR 内含 `V001–V019`。 |
| Web | `pnpm lint`（0 错误，9 条原有测试组件告警）、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（31 文件，247 项）、`pnpm build-only` 均通过。 |
| Mobile H5 | 依次执行 `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（14 文件，93 项）均通过。仅验收 H5，未运行原生 App 或微信小程序。 |

> 未运行项与边界：M2.4 学情统计、完整统计排除口径、归档快照与 H05–H06 均未实施/未运行（T10 #80，不提前标为通过）；F04/F05 仅有 T09 底层事实与最小字段预备；未做撤回审计失败触发器注入；移动端未运行原生 App 或小程序。

### M2.3 汇总证据

2026-12-27 在 `issue-79-task-tracking-sync` 汇总 T07–T09，合并至 `main @ e6737f2` 后复验。以下结论限于 M2.3。F04–F05 完整统计与明细权限、归档快照和 H05–H06 仍待 M2.4。

| 编号 | M2.3 结论 | 主要证据 | 留待 M2.4/T10 |
| --- | --- | --- | --- |
| A04 / A05 / C04 | 通过（任务侧） | `CourseTaskTrackingPostgresTest`、`MobileCourseTaskPostgresTest` 验证归档只读，`CourseTaskDraftPostgresTest` 验证草稿阻止删课、删点及删除草稿后释放引用 | 归档快照 |
| B09 | 通过（启用时补分配） | `CourseTaskAssignmentPostgresTest.backfillsOnPublishSingleAddInvitationRejoinAndAccountEnableUsingRealEnableTime`、`MobileCourseTaskPostgresTest.rejoinAccountEnableKnowledgeLinkedTasksAndArchivedReadOnly` | 无 |
| D01–D03 | 通过 | T07 草稿与发布测试、合并后双教师同版本并发及缺字段拒发实测 | 无 |
| D04 | 通过 | T09 `postPublishRestrictedUpdateExtension...`、`CourseTaskRulesTest`、Web 编辑器/任务列表 Vitest、H04 浏览器 | 无 |
| D05 | 通过（任务与工作台当前口径） | T09 `withdrawHidesFromStudent...`、`copyPublishedTaskInheritsArchivedPoint...`、`concurrentCopyWithSameIdempotencyKeyReplaysSingleDraft`、撤回/复制/进度 Web Vitest、H04 浏览器 | 完整统计排除口径 T10 |
| E01 | 通过（个人任务口径） | T07/T08 分配与历史补学测试、合并后迟入课再延期实测 | 完整必做分子分母排除见 F04 |
| E02–E05 | 通过（分配、时间及进度） | T08 重入与启用、查看与事件幂等测试，T09 在北京时间次日 00:00 完成判为逾期 | E04 跨日趋势另验 |
| E06 | 通过（个人进度与双端展示侧） | T08 归档只读与动态判逾期；T09 逾期完成后延期重算、撤回 × 完成/撤销并发、H04 更新提示与归档只读 | 归档快照 T10 |
| F04 | **未验收（留待 T10 #80）** | 仅 T09 撤回任务排除/历史保留与工作台当前口径预备 | 完整当前分子分母、选做、历史补学与撤回统计排除、快照 |
| F05 | **未验收（留待 T10 #80）** | T09 教师进度最小字段/角色隔离与跨课 `403` 预备 | 完整学情统计与个人明细权限 |
| G01 | 通过（V001–V019） | T09 `FlywayMigrationPostgresTest`、`MigrationResourcesTest` 与 JAR 核对 | T10 新迁移 |
| G02 | 通过（M2.3） | T07/T08/T09 `COURSE_ACCESS_DENIED` 与跨课/角色隔离测试、Web 切课清理 Vitest、下方 H5 改参及跨课 403 实测 | 快照隔离 T10 |
| G05 | 通过（分配与任务写入） | T07 发布与单加、批量导入、启用并发；T08 完成/归档并发；T09 撤回/延期/复制 × 归档、撤回 × 完成/撤销并发 | 快照并发 T10 |
| G07 | 发布审计回滚通过；撤回审计同事务与字段最小化已验证 | T07 发布审计故障注入；T09 撤回审计记录核对 | 撤回审计故障注入未单列 |
| G09 | 通过（UTC 写入、窗口边界、多时区矩阵与北京时间展示） | T07/T08 时区与截止边界回归；T09 工作台窗口边界单测/集成测试与 `TimeZoneSemanticsPostgresTest.courseTaskDueExtensionWithdrawAndEventsUseUtcAcrossTimeZones` 3×3 JVM/PostgreSQL 时区矩阵 | 无 |
| H04 | 通过 | T08 H04（发布/执行/完成撤销/归档只读）与 T09 H04（受限编辑延期/撤回复制/进度只读/更新提示/撤回清理/归档只读）真实浏览器双端记录 | M2.4 H05–H06 |

#### 合并后集成复验（2026-12-27）

基线 `main @ e6737f2`，后端、Web 使用合并版本，H5 包含本轮两处修复。三端串行检查最终均退出 0。

| 范围 | 实测结果 |
| --- | --- |
| 后端与 G01 | JDK 21、PostgreSQL 17.12、Redis 7。`.\backend\mvnw.cmd -f backend/pom.xml test package` 共 339 项，失败、错误、跳过均为 0，其中 36 个 `*PostgresTest` 类实际运行 97 项。Flyway 空库执行 19 次，从 V001、V006、V012、V015、V017 升至 V019 分别执行 18、13、7、4、2 次。JAR 内 19 份 SQL 与仓库逐字节一致。用 JDK 直接双启，首启 19 次、重启 0 次，两次 `GET /api/health` 均为 HTTP 200、`code=0`、`UP`。 |
| Web / H5 | Web 依次运行 `pnpm lint`（0 错误、9 条告警）、`format:check`、`type-check`、`test:unit`（31 文件 247 项）、`build-only`。H5 修复后依次运行 `pnpm build:h5`、`type-check`、`lint`、`test:run`（15 文件 97 项）。 |
| D01 / D03 / E01 补验 | 隔离库真实 HTTP。仅有标题的草稿预览不可发布，提交返回 `200401`。双教师同时编辑 v1，一方成功，另一方 `200901`，v2 保留成功方标题。必做任务过期后单加入课，再延期、完成、撤销，迟入者始终为 `HISTORICAL`，待办不含该项，逾期数 0、个人必做数 4 不变。PG 确认 `required_for_student=false` 且保留原截止。 |
| H04 / D04–D05 / E05–E06 | Playwright 无头 Chromium 156，Web 与 H5 通过本地代理连接同一 JAR。全局选课、起草、预览班级与 3 名学生、确认发布和工作台跟踪通过。H5 必做按逾期、截止、无截止优先级排序，选做独立。任务与知识点双向跳转，完成、确认撤销、重做在 PG 恰有 v2/v3/v4 三条事件。Web 进度显示分配 3、完成 1、查看 1。延期后 H5 显示新截止与更新提示，保留完成记录。撤回前二次确认 1 人完成，撤回后 H5 详情与列表清理，教师仍可追溯。复制草稿分配、进度、事件均为 0，重新发布后分配 4、完成 0、查看 0。Web 归档后双端只读，刷新 H5 详情与列表无查看或完成写请求。 |
| H04 / G02 首轮 Vitest | [H5 页面回归测试](../../mobile/src/router/__tests__/courseDetail.spec.ts) 当时新增 4 项，模拟页面生命周期和路由更新，检查隐藏时的滚动事件与重新加载调用。 |
| H04 / G02 首轮 Playwright | 390×550 视口筛选「有截止」，从任务详情返回，修复前滚动位置从 160px 变为 44px，修复后保持 160px。原先同页仅改课程或任务参数会沿用旧数据。修复后课程页切到同名 2 班无原课任务，切换任务重新取数，跨课知识点和任务均显示 403，原会话可再访问有权任务。连续改参后返回列表的补验见下。 |

本轮未运行原生 App、小程序、撤回审计故障注入及 M2.4。临时服务、隔离库、临时 Redis 容器与演示凭据已清理。

#### H5 代码复审与补验（2026-12-27）

基于同一 `main @ e6737f2` 工作区，复验范围为 E05、G02、H04 涉及的 H5 行为。后端与 Web 全量结果沿用上节。教师撤回通过真实 Web API 执行，本次未重跑教师浏览器全流程。

| 验证方式 | 实测结果 |
| --- | --- |
| H5 自动化 | 最终依次运行 `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`，均退出 0。15 文件 106 项全部通过。其中[页面测试](../../mobile/src/router/__tests__/courseDetail.spec.ts) 8 项覆盖滚动、改参、隐藏与卸载、跨版本撤销确认等。[任务 Store 测试](../../mobile/src/store/__tests__/mobileTasks.spec.ts) 20 项，新增迟到查看、完成、冲突重载错误，以及进度版本保护和并发查看去重。 |
| Playwright · 改参与返回 | 同课仅改 `pointId` 原先无请求，修复后重新取数并移除旧关联任务，前置点入栈和返回各加载一次。跨课知识点与任务显示 403，保留会话。空白课程参数显示错误。390×550 连续改参后筛选「有截止」进入详情再返回，补修前 375px 降至 44px，补修后保持 375px，带 `due=WITH_DUE` 的列表请求仅一次。切到同名 2 班无原任务。 |
| Playwright · 查看与进度 | 从任务进入知识点，在可见文档主动派发 `visibilitychange`，隐藏任务的查看上报从 1 次降至 0 次，返回任务后上报 1 次。另暂挂 A 的 `/views` 请求，切到 B 后由教师撤回 A，再放行至真实后端。A 返回 `200402`，B 保持可见并可完成、确认撤销、重做。 |

### M2.4 T10 阶段证据（#80）

2026-12-27 在 `issue-80-course-analytics`（基于 `main @ 5b7464d`）完成 #80 交付：仅补充 V020 学情读取权限种子、Web 5 项与 Mobile 1 项实时（`LIVE`）学情接口、Web 四视图/全局选课与 H5 本人学习概览。**不含** T11（#81）的归档快照表/归档 hook/升级补建/快照读取、趋势 F09、待关注 F10、导出 F11 与完整 H05；归档课程在 #80 仅验证授权后返回 `200601` 且不展示实时值。

| 编号 | 结论 | 主要证据 | 边界/未运行 |
| --- | --- | --- | --- |
| F01 | 通过 | `AnalyticsRulesTest`、`AnalyticsCalculatorTest` 与 `CourseAnalyticsPostgresTest.f01RequiredCompletionUsesPersonTimesAndZeroDenominatorIsNull`：2/2、1/2、0/1 → 3/5 = 60.0%（非个人百分比平均），无必做课程 `percent=null`、任务/学生比例为 null；Web `CourseAnalyticsView.spec.ts` 与 H5 `MobileProgressTab.spec.ts` 断言零分母显示“暂无数据”。 | 无 |
| F02 | 通过 | `AnalyticsRulesTest`、`AnalyticsCalculatorTest` 与 `f02DeadlinesClassifyOnTimeOverdueCompletedOverdueIncompleteAndDedupeStudents`：100 个到期人次中按时 70、逾期完成 10、逾期未完成 20，四项比例 70/10/20/80；五类状态分布不重不漏；逾期人数 5 人按学生去重；北京时间截止分钟边界 `due_at+1min` 前后切换、未到期/无截止/选做/历史/撤回/草稿排除，延期后按当前 `due_at` 重算。 | 无 |
| F03 | 通过 | `AnalyticsCalculatorTest.knowledgeAggregationCountsEachLeafPointButDeduplicatesChapterAndCourse` 与 `f03KnowledgePointsDeduplicateChapterAndCourseAndKeepArchivedReferencedPoints`：同任务关联同章三点，三点各 1 次、章节与课程按 `(taskId, studentId)` 去重各 1 次；保留仍被已发布任务引用的停用节点并标记；Web 任务/知识点面板与 H5 文案仅称任务进度，不出现“掌握度”字段或文案。 | 无 |
| F04 | 通过（#80 LIVE 口径） | `f04MembershipChangesOptionalHistoricalAndWithdrawnAreSeparated` 与真实 HTTP：账号禁用/成员退课/移除退出当前有效学生并进入历史单列，重新启用/重入按当前成员计算；未打开任务学生仍出现在列表；撤回任务完全移出当前统计；选做仅算单项参与率且无逾期指标；历史补学只单列，不进入必做分子/分母、逾期、状态分布或选做参与率。 | 归档快照内历史口径留待 #81 |
| F05 | 通过（#80 LIVE 范围） | `f05G02H05PermissionsPrivacyNoWriteArchivedPreparingAnd503`：负责人/协作教师仅见本课必要字段；学生 `/me` 仅本人，不含 `activeStudentCount`、同学名单、排名、掌握度或他人记录；独立管理员、其他教师、非成员兼任管理员、教师调用 Mobile 接口均 `403`；筹备课教师 `200002`、学生 `403` 并记拒绝；归档教师/学生均 `200601` 且 `data=null`；读取前后审计、进度、进度事件、`last_viewed_at` 均无变化；跨课明细目标 `403`；数据库错误 `503` 而非空态/“暂无数据”。`WebCourseAnalyticsControllerTest` 验证 5 个 Web 接口显式 `@PreAuthorize("@ss.hasPermission('course:analytics:query')")`、Mobile 接口 `course:analytics:me` 与 `Cache-Control: no-store`。 | 归档快照内容、导出审计与完整 H05 留待 #81 |
| G02 | 通过（#80） | `f05...` 真实 HTTP 覆盖缺操作权限/缺成员资格/跨课 `courseId`/跨课学生明细/管理员/兼任管理员/教师越端均 `403`、保留会话并写 `COURSE_ACCESS_DENIED`；Web `guard.spec.ts` 验证 `/analytics` 与 `/courses/:id/analytics` 需要 `course:analytics:query`，无权限或独立管理员被拦截并保持会话；`CourseAnalyticsView.spec.ts` 验证 `403` 走课程禁止访问态；Mobile `courseDetail.spec.ts` 验证进度返回 `403` 清理对应课程缓存并回到无权态、保留其他课程缓存。 | 快照隔离与 #81 接口留待 #81 |
| H05（本轮部分） | 自动化 + 真实浏览器（LIVE 部分）通过；**完整 H05 未通过** | 自动化：Web `CourseAnalyticsView.spec.ts` 覆盖四视图、课程/页签切换丢弃迟到响应、历史学生筛选、零分母“暂无数据”、归档 `200601`、筹备 `200002`、`503` 重试与 `403`；`GlobalAnalyticsView.spec.ts` 覆盖选择授权课程；`guard.spec.ts` 覆盖管理员无入口/直达拒绝；H5 `MobileProgressTab.spec.ts`、`mobileAnalytics.spec.ts`、`courseDetail.spec.ts` 覆盖仅本人数据与隐私文案、无同学/排名/掌握度、零分母“暂无数据”、归档 `200601` 不展示实时值、`503` 重试、`403` 清缓存、从任务详情返回进度页 `onShow` 刷新、可见性恢复刷新、近期截止跳转，且打开不上报查看。真实浏览器（Playwright Chromium，隔离库演示数据）：Web 教师登录→全局学情选课→四视图（概览 `LIVE`、`60.0%`、`3 / 5`、到期 `66.7%`/`33.3%`；任务视图排除撤回/草稿并单列选做参与率 `33.3%`；当前/历史学生筛选、历史行“未计入当前统计”、当前学生明细 `50.0%` 与待完成必做、历史学生明细不计入提示；知识点视图保留已停用被引用节点并标记、章节去重 `60.0%`、无“掌握度”）；切页签触发归档后 `200601` 提示且不残留实时值。H5 学生登录→进入课程“进度”页签：仅本人 `50.0%`（`1 / 2`）、`LIVE` 元数据、隐私声明、无同学姓名/有效学生总数/掌握度、即将截止必做可进入任务详情并返回、`focus` 与返回后重新加载、全过程无课程写请求或查看上报；归档后重新加载显示“归档学情快照尚未接入”且不显示实时值。 | **归档后读取快照、恢复课程转实时统计与完整 H05 仍未验证，留待 #81；不得将 H05 标为通过** |
| G01 / 迁移 | 通过 | `V020__seed_course_analytics_permissions.sql` 仅向 `teacher` 授予 `course:analytics:query`、向 `student` 授予 `course:analytics:me`，`ON CONFLICT DO NOTHING` 幂等，不授予 `admin`，不含 `course:analytics:export`，不创建快照表；`FlywayMigrationPostgresTest` 验证空库 20 次、`V001 → V020` 19 次、`V006 → V020` 14 次、`V012 → V020` 8 次、`V015 → V020` 5 次、`V017 → V020` 3 次、重复启动 0 次与精确权限 `admin`=14、`teacher`=39、`student`=14，并断言 `course_analytics_snapshot*` 不存在；`MigrationResourcesTest` 与 JAR 核对 `V001–V020` 完整存在。 | 快照表与导出权限留待 #81 |

> 本轮完整检查、浏览器验证与隔离环境清理结果见下；`code-review` 补修在提交后记录；移动端仅验收 H5，未运行原生 App 或小程序。

**本轮三端检查（2026-12-27，`issue-80-course-analytics`）**

| 范围 | 命令与结果 |
| --- | --- |
| 后端 | `\.\backend\mvnw.cmd -f backend/pom.xml test package`（真实 PostgreSQL 17 + Redis 7）退出 0：`learnloop-common` 4 项、`learnloop-framework` 11 项、`learnloop-system` 175 项、`learnloop-admin` 166 项，合计 356 项全部通过，失败/错误/跳过均为 0；其中 37 个 `*PostgresTest` 类实际执行 102 项；分析专项 `AnalyticsRulesTest` 6 项、`AnalyticsCalculatorTest` 4 项、`CourseAnalyticsPostgresTest` 5 项、`WebCourseAnalyticsControllerTest` 2 项通过；`FlywayMigrationPostgresTest`（含 V020 权限与无快照表断言）与 `MigrationResourcesTest` 通过。 |
| Web | 在 `web/` 执行 `pnpm lint`（0 错误，9 条既有 `one-component-per-file` 告警）、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（33 文件 260 项）、`pnpm build-only` 全部退出 0。 |
| Mobile H5 | 在 `mobile/` 依次执行 `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（18 文件 120 项）全部退出 0；仅验收 H5，未运行原生 App 或小程序。 |
| 浏览器证据 | 使用独立临时 PostgreSQL 库与 Redis DB 启动打包 JAR 与 Web/H5 开发服务，Playwright 无头 Chromium 完成上述 Web 四视图/归档状态与 H5 本人进度页/归档状态验证，测试后已停止本轮启动的服务并删除临时库、清空临时 Redis DB。 |

**代码审查补修（标准 + 规格双轴）**

- 移动端 `/analytics/me` 改用独立 `MobileDeadlineVO`，从响应中移除 `overdueStudentCount`（不以字段值 0/1 变相返回人数），并在真实 HTTP 测试中断言不存在；知识点关联进度改为平铺 `completedCount/totalCount/percent`，与冻结契约一致。
- Web 任务视图移除计划外字段 `historicalExcludedCount` 与“已排除历史补学”展示，恢复冻结的任务视图字段；任务/优先级/要求文案复用 `types/courseTask.ts` 共享格式化函数，比例展示复用 `formatAnalyticsRatioPercent`。
- H5 课程详情在从任务详情返回（`onShow`）且当前为“进度”页签时主动重新加载本人概览，`403` 仍统一清理缓存并进入无权态；合并重复的三个禁止访问处理函数。补充 `courseDetail.spec.ts` 返回刷新与刷新 `403` 用例。
- 同步 `docs/subsystems/README.md`、`course-loop.md` 及学情相关契约文档中的状态与字段描述。
- 补修后重新执行完整检查：后端 `test package` 退出 0（356 项全部通过）；Web `pnpm lint`、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（33 文件 260 项）、`pnpm build-only` 退出 0；Mobile 按顺序 `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（18 文件 120 项）退出 0。审查指出的其余判断项（如跨服务重复只读事务骨架、XML 投影复用）未改动，保持本次补修范围可控。


### M2.4 T11 P0 阶段证据（#81）

2026-12-27 在 `issue-81-analytics-snapshots-export`（基于 `main @ 4ae275a`，P0 提交 `b880cf4`）完成 T11 P0：V021 快照两表与不可变触发器、归档同事务写快照与失败回滚、升级基线幂等补建、Web/Mobile 归档与基线读取展示。**P0→P1 硬门槛（扩充虚构教学数据 G10 与真实浏览器 H01–H05）已于同日通过，见下方门槛记录；尚未进入 P1**（趋势、待关注、导出未实现）。

| 编号 | 结论 | 主要证据 | 边界/未运行 |
| --- | --- | --- | --- |
| F06 | 通过（P0 自动化 + 组件 + 门槛真实浏览器） | `CourseAnalyticsPostgresTest.t11ArchiveSnapshotIsFrozenHistoricalReadsRecheckCurrentAccessAndAreImmutable`：归档后修改任务标题、学生姓名、知识点名称与成员状态，快照读取仍返回冻结标签与范围；触发器拒绝两表 UPDATE/DELETE；移出协作教师后即使携带旧 `snapshotId` 也先被当前资格拒绝 `403`；恢复课程默认回到 `LIVE`，显式旧批次仍可读；再归档生成序号 2 并按 ID 读回序号 1；跨课快照 `403` + `COURSE_ACCESS_DENIED`，本课不存在批次 `200601`；Mobile `/me` 归档读取本人最新快照；Web `CourseAnalyticsView.spec.ts` 覆盖归档默认批次、切换旧批次与明细传参、恢复默认 LIVE、基线标注；H5 `MobileProgressTab.spec.ts`/`mobileAnalytics.spec.ts` 覆盖归档/基线标注与错误分类。 | 真实浏览器 H05 归档—改名—冻结回读—恢复—再归档—旧批次保留与成员移除复核见门槛记录，已通过 |
| F07 | 通过（P0 自动化） | `t11SnapshotFailureRollsBackCourseInvitationSnapshotAndAuditThenRetrySucceeds`：重命名明细表注入写快照失败，归档失败后课程仍 `ONGOING`、版本未递增、邀请码保持 `OPEN`、快照 0 条、`COURSE_ARCHIVED` 审计 0 条；恢复后重试成功且仅 1 快照/1 审计。`t11ConcurrentArchiveOnlyOneWinsAndLateCompletionLeavesSnapshotUnchanged`：两路并发归档同版本恰一成功（另一 `200901`）、仅 1 快照/1 归档审计；归档后迟到完成写入被拒 `200002` 且无进度/事件、快照比例保持 `0/1=0.0`。`t11EmptyCourseSnapshotKeepsHeaderZeroCountsAndNullRatios`：空课程保留快照头、零计数、零明细与 `null` 比例。 | 无 |
| F08 | 通过（P0 自动化 + 启动器真实两次启动） | `t11UpgradeBaselineBackfillIsIdempotentConcurrentSafeAndKeepsArchiveBatches`：存量 `ARCHIVED` 缺快照课程补建 `UPGRADE_BASELINE`，操作者为空，`archived_at` 仅复制已有值（无则空），`captured_at` 为实际采集时钟；重复扫描新增 0；并发两路扫描合计新增 1；不覆盖已有正常 `ARCHIVE` 批次；读取 meta 显示 `UPGRADE_BASELINE`/采集与归档时点/序号 1。Web/H5 明确显示“升级时补建 · 采集于 …”，不冒充原始归档结果。 | 门槛隔离库打包 JAR 首次启动实测补建 C4 基线 1 条/47 明细，二次启动新增 0；生产隔离拒绝启用演示 |
| G01 | 通过（V021） | `FlywayMigrationPostgresTest` 验证空库 21 次、`V001 → V021` 20 次、`V006 → V021` 15 次、`V012 → V021` 9 次、`V015 → V021` 6 次、`V017 → V021` 4 次、重复启动 0 次，精确权限 `admin`=14、`teacher`=39、`student`=14 未变且不含 `course:analytics:export`，快照两表存在；`MigrationResourcesTest` 核对 JAR 内 `V001–V021` 完整。 | V022 导出权限属 P1 |
| G02 | 通过（快照范围） | `t11Archive...` 覆盖跨课 `snapshotId` 返回 `403` 并写 `COURSE_ACCESS_DENIED`、移除教师当前资格复核、不存在批次 `200601` 不泄露他课信息；Web/H5 `403` 清理状态与原有 LIVE 权限测试保持通过。 | 导出权限隔离属 P1 |
| G05 | 通过（快照并发） | `t11ConcurrentArchiveOnlyOneWinsAndLateCompletionLeavesSnapshotUnchanged`（课程锁下仅 1 版归档/1 快照、迟到完成 `200002` 零写入）与 `t11Upgrade...`（并发补建仅 1 条基线）；既有 T08/T09 归档互斥回归通过。 | 导出并发/审计失败属 P1 |
| G07 | 通过（P0 相关） | 失败回滚测试保证审计与快照同提交；`ProductionIsolationTest`、`CourseInvitationPostgresTest`、`CourseLifecyclePostgresTest` 等回归通过；读取接口成功不写审计、不写查看/进度。 | 导出先审计后交付属 P1 |
| H05（P0 部分） | 通过（自动化 + 组件 + 门槛真实浏览器） | Web `CourseAnalyticsView.spec.ts`（33 文件 262 项全通过）覆盖源标签、批次选择器、归档/恢复/基线/明细、错误分类；H5 `MobileProgressTab.spec.ts` 等（18 文件 122 项全通过）覆盖归档本人快照、基线标注、确实缺快照的 `200601` 提示且无旧占位文案；后端真实 HTTP 覆盖快照接口与 Mobile 归档读取；完整浏览器归档—恢复—再归档—权限复核见下方门槛记录。 | 无（P1 趋势/关注/导出与 H06 属后续阶段） |
| G10 / 门槛 | 通过（2026-12-27） | 将演示账号扩充至 45 个（40 名虚构学生）并为 C1/C4 补齐 6 章 22 个知识点与 12 项任务及分配/进度样本，C4 生成 `UPGRADE_BASELINE`；`CourseDemoTeachingDataPostgresTest` 验证数据计数、二次启动新增 0 与不覆盖真实同名账号/课程；隔离库打包 JAR 两次启动、生产启用演示拒绝、真实浏览器 H01–H05 全部通过，见下方门槛记录。 | 无（门禁当时未运行原生 App/小程序；P1 尚未开始，后于 P1 阶段完成） |

> 说明：P0→P1 硬门槛已通过并记录于下节，P1 可按计划开始实施与验收。

**本轮三端检查（2026-12-27，`issue-81-analytics-snapshots-export`，P0）**

| 范围 | 命令与结果 |
| --- | --- |
| 后端 | `.\backend\mvnw.cmd -f backend/pom.xml test package`（真实 PostgreSQL 17 + Redis 7）退出 0：`learnloop-common` 4 项、`learnloop-framework` 11 项、`learnloop-system` 175 项、`learnloop-admin` 171 项，合计 361 项全部通过，失败/错误/跳过均为 0；`CourseAnalyticsPostgresTest` 10 项、`WebCourseAnalyticsControllerTest` 2 项、`FlywayMigrationPostgresTest` 与 `MigrationResourcesTest` 通过。 |
| Web | 在 `web/` 执行 `pnpm lint`（0 错误，9 条既有 `one-component-per-file` 告警）、`pnpm format:check`、`pnpm type-check`、`pnpm test:unit`（33 文件 262 项）、`pnpm build-only` 全部退出 0。 |
| Mobile H5 | 在 `mobile/` 依次执行 `pnpm build:h5`、`pnpm type-check`、`pnpm lint`、`pnpm test:run`（18 文件 122 项）全部退出 0；仅验收 H5，未运行原生 App 或小程序。 |

#### P0→P1 硬门槛记录（2026-12-27）

**状态：PASS（允许进入 P1）。** 基线为 `issue-81-analytics-snapshots-export` 上的 P0 提交 `b880cf4` 加本次演示教学数据扩充。使用独立 PostgreSQL 数据库 `learnloop_gate_20261227`、Redis 隔离库 15、打包 JAR `backend/learnloop-admin/target/learnloop-admin-1.0.0-SNAPSHOT.jar`（`dev` profile 且启用演示数据）、Web `5173` 与 Mobile H5 `9000` 真实代理，Playwright 无头 Chromium 驱动真实浏览器。演示密码由运行期临时生成并仅存于临时目录，不打印、不提交，联调后清理。

| 检查 | 结果 | 证据 |
| --- | --- | --- |
| G10 数据计数与幂等 | 通过 | `CourseDemoTeachingDataPostgresTest`（真实 PG）：C1 为 35 名启用且在课学生、39 条学生成员、6 章 22 个知识点（28 节点）、12 项任务（11 必做/1 选做）、初始 463 条任务分配；C4 为 7 条学生成员（5 名计入）、28 节点、12 项任务与 1 条 `UPGRADE_BASELINE` 快照（47 条明细）；二次执行新增 0。`DemoDataBootstrapServiceTest`、`CourseDemoDataBootstrapServiceTest` 验证不覆盖同名真实账号/课程；`ProductionIsolationTest` 验证新增教学数据启动器仅存在于 `dev`/`test`。 |
| G10 开发 JAR 两次启动 | 通过 | 空隔离库第一次启动：创建 45 个账号（`sys_user` 45，学生档案 40、教师档案 4）、4 门课程、教学数据 1776 行（`knowledge_point` 56、前置边 8、`course_task` 24、任务知识点 46、分配 547、进度 451、进度事件 317），生成 C4 基线快照 1 条/47 明细。同库第二次启动：账号新增 0、课程新增 0、教学数据新增 0、基线新增 0；逐表计数与第一次完全一致。 |
| G10 生产启用演示拒绝 | 通过 | 使用 `prod` profile、合法生产配置与 `LEARNLOOP_DEMO_ENABLED=true` 启动 JAR，进程在建连/监听前退出（退出码 1），日志报 `Production environment validation failed: learnloop.demo.enabled must be false in prod`，未加载任何演示数据。 |
| H01 建课与发码入课 | 通过（真实浏览器） | T10001 在 Web 创建「操作系统 · 门槛联调班 / 联调 2024 级 1 班」→ 筹备中手动开启 → 成员页生成 8 位邀请码，关闭再打开后明文不再显示且状态为“生效中”；未入课学生 `2023001004` 在 H5 使用小写邀请码预览课程/教学班并确认加入，详情与课程列表均出现该课程。 |
| H02 同名课切换与移出 | 通过（真实浏览器） | 同时属于 C1/C2 的学生 `2023001101` 在 H5 列表同时看到「数据库原理·软件1班」与「数据库原理·软件2班」；进入 C2 仅显示软件2班、进入 C1 仅显示软件1班。教师在 C1 成员页移除该生后，H5 直访 C1 返回 `无法访问该课程（403）`，C2 仍可进入并在列表中保留，C1 软件1班不再出现。 |
| H03 知识点目录 | 通过（真实浏览器） | Web C1 知识点页显示 `6 章 · 22 点`，搜索“范式”命中并展示路径；H5 学生进入 C1 知识点页显示 `共 6 章 · 22 个知识点`，搜索“范式”显示命中数、路径、前置知识点及“仅作学习建议，不锁定顺序”说明。 |
| H04 发布—完成—撤销 | 通过（真实浏览器） | T10001 在 Web 新建任务草稿并关联知识点「关系模型」，发布预览确认「数据库原理·软件1班」与 35 名学生，确认发布后生成 35 条分配；学生 `2023001001` 在 H5 标记完成、经二次确认撤销完成，记录页显示“已完成”与“已撤销”记录。 |
| H05 四视图—冻结—恢复—再归档—权限复核 | 通过（真实浏览器） | 见下方详细记录；教师四视图覆盖概览、任务、学生、知识点，归档读取冻结快照，基线课 C4 正确标注“升级时补建”，恢复转实时后反映最新改名/改标题，再归档新增批次并保留旧批次，移出成员后旧课访问一律 `403`。 |

**H05 真实浏览器详细过程**

1. **实时四视图**：T10001 打开 C1 学情，来源为实时统计；概览显示活跃学生 35、已发布任务 13（含 H04 新发布任务）、必做完成率正常；任务视图显示 H04 新任务；学生视图按学号 `2023001001` 搜到学生甲并打开个人明细抽屉；知识点视图展示 28 个节点（含“数据库系统概述”）。打开归档课 C4 学情，显示“升级时补建 · 采集于 …”、批次 `#1`、原课程归档时间与“不代表原始归档时点数据”说明，概览活跃学生 5。
2. **学生只看本人**：`2023001001` 在 H5 C1 进度页显示实时来源、必做完成率 `50.0%`（已完成 6 项，含 H04 新增未完成任务后为 6/12），页面声明仅本人任务执行进度，未出现其他学生姓名、学号或有效学生总数。
3. **归档冻结与只读**：T10001 在 Web 课程设置页归档 C1；Web 学情显示归档冻结说明、批次 `#1` 与活跃学生 35/任务 13；H5 学生进度页显示归档批次 `#1` 与 `50.0%`，任务详情显示归档只读提示且不存在“标记为已完成”“撤销完成”按钮。随后直接在隔离库把学生 6 姓名改为“归档后改名甲”、把 H04 任务标题改为“门槛联调任务（归档后改名）”：归档批次 `#1` 的教师任务视图与学生视图仍显示旧标题“门槛联调任务（发布—完成—撤销）”与旧姓名“演示学生甲”，不泄露改名后内容。
4. **恢复实时与再归档**：Web 恢复 C1 后，学情立刻回到实时来源并显示改名后的新姓名与新任务标题；Web 再次归档后默认读取新批次 `#2`，批次选择器同时保留 `#1`/`#2`，切到 `#1` 仍显示旧冻结标题与旧姓名，切回 `#2` 显示新标题/新姓名。
5. **当前权限复核**：H5 学生 `2023001001` 先读取 C1 归档批次 `#2`；由于归档课程学生名单只读，教师先恢复 C1 为进行中，再在成员页移除 `2023001001`，H5 点击“刷新”即进入 `无法访问该课程（403）`；随后教师重新归档生成批次 `#3`，选择器保留 `#1/#2/#3`，被移除学生访问 C1 仍为 `403`。`2023001101` 在 H02 移出后同样访问 C1 返回 `403`，C2 进度与课程详情保持可用。移动端 `/me` 不提供任意旧批次选择，旧批次仅教师端按 `snapshotId` 显式读取。

**本轮未运行项**：未运行原生 App/小程序（按约定仅验收 H5）；未开始 P1 趋势、待关注与受控导出（F09–F11、H06）及 V022 导出权限。临时后端/前端进程、隔离库、隔离 Redis 与临时凭据在门槛记录后清理。

### M2.4 T11 P1 阶段证据（#81）

2026-12-27 在 `issue-81-analytics-snapshots-export`（基于 `main @ 4ae275a`）完成 T11 P1：V022 导出权限、北京时间趋势、教师固定规则待关注线索、教师二次确认后的受控四表导出，以及 Web/H5 界面与真实浏览器 H06 验证。提交：`96208b1`（backend）、`5386d89`（web）、`79959f0`（mobile）；文档随本提交同步。P0→P1 硬门槛此前已通过，未跳过。

| 场景 | 结果 | 证据 |
| --- | --- | --- |
| F09 趋势 | 通过（自动化 + 组件 + 真实浏览器） | 规则单测 [AnalyticsTrendRulesTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/service/analytics/AnalyticsTrendRulesTest.java) 覆盖北京时间跨日/闰日/区间补零/7-14-30 与自定义 366 天边界、参数互斥与非法 `400`；真实 PG/HTTP `CourseAnalyticsPostgresTest.f09TrendUsesBeijingNaturalDaysCurrentCompletionAndIsolatesOverview` 验证同一完成跨日撤销后次日重做只计新日期、只取当前完成而非事件累加、含必做与选做但不含历史/撤回/退出学生、学生仅本人、快照以 `asOf` 为锚，切换区间不改变概览/任务/学生统计；Web `CourseAnalyticsView.spec.ts` 与 H5 `MobileAnalyticsTrendPanel.spec.ts`/`MobileProgressTab.spec.ts`/`mobileAnalytics.spec.ts` 覆盖 7/14/30/自定义、零完成日、范围切换只发趋势请求且不改概览、取消/丢弃迟到响应、H5 独立 store 状态。真实浏览器 H06 见下。 |
| F10 待关注 | 通过（自动化 + 组件 + 真实浏览器） | 规则单测 [AnalyticsAttentionRulesTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/service/analytics/AnalyticsAttentionRulesTest.java) 覆盖 1/2/3 项逾期、分母 4/5、恰 60% 不触发与低于 60%、原始整数跨乘、恰 7 天与隔 1 秒、最近查看为空/7 天内、已完成排除、多规则并存与学号稳定排序；真实 PG/HTTP `CourseAnalyticsPostgresTest.f10AttentionEvaluatesFourRulesAtBoundariesFrozenSnapshotsAndWritesNothing` 验证实时/归档快照来源与当前权限、只读无提醒/教学事件/安全审计写入、无 Mobile 接口；Web `CourseAnalyticsView.spec.ts` 验证只在选择线索子页签时请求、规则/依据/相关任务渲染且无评价或预测措辞。真实浏览器 H06 逐条追溯见下。 |
| F11 受控导出 | 通过（API + 文件 + 组件 + 真实浏览器局部） | [AnalyticsExportWorkbookTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/service/analytics/AnalyticsExportWorkbookTest.java) 与 [SpreadsheetTextSafetyTest](../../backend/learnloop-system/src/test/java/cn/learnloop/system/course/service/analytics/SpreadsheetTextSafetyTest.java) 覆盖四表内容、`0020231001` 前导零往返、`=`/`+`/`-`/`@`/制表/回车/换行中和、无公式/外链/宏、文本 `@` 格式、数值列保持数值；真实 PG/HTTP `CourseAnalyticsPostgresTest.f11ExportRequiresStrictBodyAndPermissionsExportsSafeWorkbookAndAuditsBeforeResponse` 与 `f11ExportUsesSnapshotAfterArchiveLiveAfterRestoreAndDeliversNoFileOnFailure` 覆盖严格请求体/未知字段/确认缺失 `400`、双权限组合、独立管理员/非成员/跨课 `403` 与审计、归档取快照/恢复取实时/显式旧批次、先独立 `REQUIRES_NEW` 审计后 XLSX 头与字节、生成失败 `500` 与审计失败 `503` 均无文件头/字节且无残留审计、审计白名单不含表格内容。`WebCourseAnalyticsControllerTest` 核验控制器权限注解/无文件失败响应。Web `CourseAnalyticsView.spec.ts` 覆盖权限显隐、取消不发请求、二次确认下载、失败不下载、防重复、403 禁止与快照批次传参。 |
| F11 真实浏览器（H06） | 通过（真实浏览器；失败路径为前端收到服务端 503 契约响应模拟） | 见下方 H06 实测：真实导出生成 `course-analytics-1-live.xlsx`，四表与页面/接口一致，前导零学号保留，独立审计恰 1 条且仅计数元数据；失败提示时无下载。后端真实审计失败无文件由上述 PG 故障注入测试覆盖。 |
| G01 / 迁移 V022 | 通过 | [V022__seed_course_analytics_export_permission.sql](../../sql/migrations/V022__seed_course_analytics_export_permission.sql) 仅新增 `course:analytics:export` 并只授予 `teacher`（`ON CONFLICT DO NOTHING`），不授 `admin`/`student` 或通配符；`FlywayMigrationPostgresTest` 验证空库 22 次、`V001 → V022` 21 次、`V006 → V022` 16 次、`V012 → V022` 10 次、`V015 → V022` 7 次、`V017 → V022` 5 次、重复启动 0 次与精确权限 `admin`=14、`teacher`=40（含 `course:analytics:export`）、`student`=14；`MigrationResourcesTest` 与 JAR 核对 `V001–V022` 完整存在。 |
| G02 / G07 导出隔离与审计 | 通过 | PG/HTTP 导出测试验证缺 `export` 或 `query`、非成员、独立管理员、跨课快照/批次均拒绝且不泄露内容，跨课/越权记 `COURSE_ACCESS_DENIED`；导出成功仅一条独立审计、失败不留成功审计、审计详情无任何表格内容；趋势/待关注只读不写审计。 |
| H06 | 通过（真实浏览器，Web + H5） | 真实浏览器过程见下；失败反馈在浏览器中以服务端 `503` 审计失败契约响应拦截验证（无下载、弹窗保留错误）；后端真实故障注入无文件为自动化测试。 |
| 三端检查 | 通过 | 后端 `test package` 通过（含真实 PG/Redis 集成 0 skipped）；Web `lint` / `format:check` / `type-check` / `test:unit`（34 文件 272 项）/ `build-only` 通过；Mobile 仅 H5：`build:h5` / `type-check` / `lint` / `test:run`（19 文件 133 项）通过。 |

#### H06 真实浏览器过程（2026-12-27）

使用独立 PostgreSQL 数据库、隔离 Redis DB、打包 JAR（`dev` profile 且启用演示数据，运行期随机演示密码仅存临时目录、不打印/不提交）、Web `5173` 与 Mobile H5 `9000` 真实代理，Playwright 无头 Chromium 驱动；验证后停止临时进程并删除临时数据库、Redis 数据与临时目录。

- **教师趋势范围切换**：T10001 打开 C1 学情，默认 14 天 `2026-12-14 至 2026-12-27`、合计 105 人次；切换 `近 7 天` 后显示 `2026-12-21 至 2026-12-27`、50 人次、7 个日期点，网络仅发出 1 次 `/analytics/trend?range=7`，未重拉 `/analytics` 概览等接口，概览活跃学生/必做完成率卡片文本不变；切换 `近 30 天` 显示 `2026-11-28 至 2026-12-27`（30 日期点）且概览仍不变；自定义 `2026-12-20` 至 `2026-12-26` 显示闭区间 7 天且仅趋势请求，概览不变。
- **待关注线索追溯**：切到“学生分析”时未发 `/analytics/attention` 请求，选择“待关注线索”后才加载，共 26 名命中学生；首行至少包含“存在逾期必做任务”“多项任务逾期”，页面同时存在 `LOW_DUE_COMPLETION`（已截止必做任务完成率偏低）与 `LONG_UNVIEWED_REQUIRED`（长期未查看待完成必做任务）规则块，各展示可核对数值/时间依据与相关任务明细表行，并声明只读/不做评价或预测、不写提醒或修改学生数据。
- **导出确认与取消**：概览页显示导出按钮，打开弹窗展示课程“数据库原理”、教学班“软件1班”、实时来源、四张工作表名称与完整数据范围提示；点击“取消”后无 `/analytics/export` 请求、无下载。
- **确认导出与核对**：再次打开并确认，浏览器下载 `course-analytics-1-live.xlsx`；解析工作簿恰为 `课程概览 / 学生学习进度 / 教学任务分析 / 知识点分析` 四张表，概览表含“数据库原理”、实时来源、学生数 35 与必做完成分子/分母（251/370），学生学习进度表含原样文本 `0020231001`（前导零保留），工作簿无公式标签或外部链接；审计查询恰 1 条 `COURSE_ANALYTICS_EXPORTED`，详情仅 `courseId/courseNo/action/source/metricVersion/scope` 与各表行数，无任何学生/任务正文。概览页完成率与导出文件数据同源于当前实时数据集。
- **失败反馈**：拦截下一次导出请求并按服务端审计失败契约返回 HTTP `503` JSON“导出审计写入失败，未导出文件”，弹窗保留并展示错误及“本次未触发浏览器下载”，下载计数不变；未生成文件。
- **H5 个人趋势**：学生 `2023001001` 在 H5 课程 C1「进度」页查看默认 14 天（合计 2 人次）并切换近 7 天（合计 1 人次），网络仅发出 `/analytics/me/trend?range=7`、无 `/analytics/me` 概览重拉，上方必做概要与到期信息保持不变；页面不含其他学生学号、待关注或导出入口。

### T11 P1 双轴代码复审与修正（2026-12-27 后续）

对 `4ae275a..HEAD`（`b880cf4`、`e8e726d`、`96208b1`、`5386d89`、`79959f0`、`4e692ad`）完成 Standards 与 Spec 双轴复审后，在不改变已记录契约与 P0/P1 结果的前提下修正并补齐回归测试：

- **归档交接后可读**：`CourseAnalyticsPostgresTest.t11ArchivedSnapshotTrendExportRemainReadableByHandoverRecipient` 覆盖原负责人被禁用、管理员异常交接已归档课程后，新负责人读取快照列表、概览、任务、趋势与导出（归档来源、批次、冻结任务、审计操作者为新负责人），验证交接不破坏归档只读与审计边界。
- **损坏快照 fail-closed**：`CourseAnalyticsPostgresTest.t11CorruptedSnapshotFailsClosedWith503AcrossReadsTrendMobileAndExport` 在隔离测试内暂时移除不可变触发器写入合法 JSON 但缺少必需字段的快照内容，验证概览、教师趋势、Mobile `/me`、`/me/trend` 与导出均返回 `503` JSON，导出无文件头/字节且不新增导出审计；测试结束恢复触发器。后端查询与反序列化异常统一映射 `503`（快照 JSON 内容损坏不降级为实时值，也不逃逸为 `500`）。
- **Web 批次列表失败不伪装为空/实时**：`CourseAnalyticsView.spec.ts` 覆盖 `/analytics/snapshots` 首次 `503` 时显示“批次列表加载失败”与重试、归档来源仍读归档元数据、不显示批次选择器且不提供实时兜底；重试成功后恢复选择器。快照列表失败或归档且无默认批次时不再按“无默认批次”回退 `LIVE`。
- **H5 趋势缓存与来源联动**：`mobileAnalytics.spec.ts` 验证趋势缓存按“课程 + 规范化查询”区分，切换范围互不覆盖，课程级清理同时清除该课全部查询缓存；`MobileAnalyticsTrendPanel.spec.ts` 覆盖页面保持挂载且概览来源由 `LIVE` 变为 `ARCHIVE` 时按当前范围重拉趋势并展示归档来源；`MobileProgressTab.spec.ts` 验证范围结果与概览不受影响。
- **导出范围收敛**：知识点工作表移除未要求的 `节点类型`/`状态`/`涉及学生数` 列，仅保留契约规定的知识点完整路径、关联必做/选做任务数与去重任务完成率；实时导出回退文件名带 `-live.xlsx`。删除未使用的 mapper SQL、趋势 UTC 窗口辅助与重复审计插入代码，学生明细目标不存在拒绝事件改记 `STUDENT_ANALYTICS` 资源类型。
- **复审后完整检查**：后端 `test package`（含真实 PG/Redis，`learnloop-admin` 181 项、0 skipped，其中 `CourseAnalyticsPostgresTest` 16 项）通过；Web `lint` / `format:check` / `type-check` / `test:unit`（34 文件 273 项）/ `build-only` 通过；Mobile 仅 H5：`build:h5` / `type-check` / `lint` / `test:run`（19 文件 134 项）通过。未重新运行原生 App/小程序（按约定仅验收 H5），未新增独立真实浏览器截图；既有 H06 浏览器证据仍对应原 P1 前端行为，复审修正部分由上述组件/集成测试覆盖。

**P1 未运行项与边界**：按约定未运行原生 App 或小程序（仅 H5）；H06 的浏览器失败路径使用服务端 `503` 契约响应模拟，真实审计失败/生成失败的无文件与无审计残留由后端真实 PG 条件注入测试证明；未重新执行 M1 全量回归之外的独立人工真机测试。

### M2 最终全量验收汇总（#82 / T12，2026-12-27）

- **基线提交与环境**：`main @ 67df4d1`（工作区干净，`#71–#81` 已全部合入并关闭，`#70` 与 `#82` 待维护者确认关闭）；Windows 10/11 + PowerShell 5.1、JDK `21.0.12.1`、PostgreSQL 17（`pgvector`）、Redis 7、Node `v24.21.0`、pnpm `12.31.0`、本机 Playwright Chromium `1248`。**仅验收 Mobile H5，原生 App 与微信小程序按约定不在验收范围。**
- **隔离规则与安全卫生**：未修改任何已发布 Flyway 迁移（`V001–V022`），未提交 `paper/`，未写入任何生产凭据、真实学生记录或未脱敏文件；未执行 `git commit`/`push`/创建 PR/关闭 `#70`。

#### 1. 打包 JAR、Flyway 双启、演示数据幂等与生产守卫

| 检查项 | 实测结果 |
| --- | --- |
| JAR 迁移资源比对 | `backend/learnloop-admin/target/learnloop-admin-1.0.0-SNAPSHOT.jar` 内 `BOOT-INF/classes/db/migration/V*.sql` 共 **22** 份，与 `sql/migrations/` 逐字节 SHA-256 比对 **0 差异** |
| DEV1 空库首启 | `GET /api/health` → HTTP 200、`code=0`、`UP`；Flyway 成功应用 **22** 份迁移至 `v022`；演示初始化创建 45 账号（`demo_admin`、4 教师、40 学生）、4 门课程（C1–C4）、1766 行教学数据及 C4 `UPGRADE_BASELINE` 快照（1 条头 / 47 条明细，操作者为空，`M2.4-v1`）。逐表计数：`22\|45\|4\|40\|4\|54\|56\|8\|24\|547\|451\|317\|1\|47` |
| DEV1 课程隔离核验 | `LL-DEMO-C1`（数据库原理 · 软件1班，`ONGOING`，`T10001`，学生 39/活跃 35，6 章 22 点，12 任务）；`LL-DEMO-C2`（同名平行班软件2班，`ONGOING`，`T10003`，非 C1 成员，共享学生 `2023001001`/`2023001101`）；`LL-DEMO-C3`（Java 程序设计，`ONGOING`，兼管教师 `T10002`）；`LL-DEMO-C4`（数据结构，`ARCHIVED`，`T10001`，学生 7/活跃 5，6 章 22 点，12 任务，1 条 `UPGRADE_BASELINE`） |
| DEV2 同库重启幂等 | `GET /api/health` → HTTP 200、`code=0`、`UP`；Flyway 日志 `Schema "public" is up to date. No migration necessary.`；账号/课程/教学数据新增均为 `0`，逐表计数与 DEV1 完全一致（`IDEMPOTENT_MATCH: True`） |
| `prod` 启用演示拒绝 | `SPRING_PROFILES_ACTIVE=prod` + 合法非占位凭据与 HTTPS 来源 + `LEARNLOOP_DEMO_ENABLED=true` 触发 fail-fast，日志报错 `Production environment validation failed: learnloop.demo.enabled must be false in prod` 并中止初始化 |
| 日志凭据扫描 | 所有冒烟日志匹配临时演示密码与邀请码测试密钥 **0 命中** |

#### 2. 三端串行全量检查

| 端 | 执行命令 | 实测结果 |
| --- | --- | --- |
| 后端 | `.\backend\mvnw.cmd -f backend/pom.xml test package`（真实 PG 17 + Redis 7） | **390** 项通过（`learnloop-common` 1 类/4、`learnloop-framework` 3 类/11、`learnloop-system` 40 类/194 [含 `course` 单测 22 类/106]、`learnloop-admin` 49 类/181），**0 失败 / 0 错误 / 0 跳过**；其中 **38** 个 `*PostgresTest` 类 **114** 项均真实运行 |
| Web（`web/`） | `pnpm lint` → `format:check` → `type-check` → `test:unit` → `build-only` | 全部退出 0；ESLint **0 错误 / 9 条既有测试文件 `vue/one-component-per-file` 告警**；Prettier 通过；`vue-tsc -b` 通过；Vitest **34 文件 / 273 项** 通过；`build-only` 通过（4.72s） |
| Mobile H5（`mobile/`） | `pnpm build:h5` → `type-check` → `lint` → `test:run` | 全部退出 0；Vitest **19 文件 / 134 项** 通过；原生 App 与小程序按约定未检查 |

#### 3. 57 项验收矩阵（A01–H06）最终核验状态

| 编号 | 结论 | 主要代码 / 测试证据（基线 `67df4d1`） |
| --- | --- | --- |
| A01–A05 | 通过 | `CourseLifecyclePostgresTest`（5 项）、`CourseRulesTest`（8 项）、`CourseKnowledgePointPostgresTest`、`CourseTaskDraftPostgresTest`、`CourseTaskTrackingPostgresTest`、`CourseWorkspace.spec.ts` |
| B01–B09 | 通过 | `CourseTeacherTeamHandoverPostgresTest`（5 项）、`CourseStudentMemberImportPostgresTest`（2 项）、`CourseInvitationPostgresTest`（11 项）、`MobileCoursePostgresTest`（1 项）、`CourseTaskAssignmentPostgresTest`（3 项） |
| C01–C05 | 通过 | `KnowledgePointTreeRulesTest`（4 项）、`KnowledgePointImportPlannerTest`（3 项）、`KnowledgePointImportWorkbookTest`（5 项）、`CourseKnowledgePointPostgresTest`（6 项）、`CourseKnowledgeImportPostgresTest`（1 项）、`MobileKnowledgePointPostgresTest`（1 项）、`WebKnowledgePointControllerTest`（3 项） |
| D01–D05 | 通过 | `CourseTaskDraftPostgresTest`（1 项）、`CourseTaskPublishPostgresTest`（1 项）、`CourseTaskTrackingPostgresTest`（6 项）、`CourseTaskRulesTest`（6 项）、`WebCourseTaskControllerTest`（2 项） |
| E01–E06 | 通过 | `CourseTaskAssignmentPostgresTest`（3 项）、`MobileCourseTaskPostgresTest`（4 项）、`StudentTaskRulesTest`（7 项）、`CourseTaskTrackingPostgresTest`、`mobile/src/utils/__tests__/beijingTime.spec.ts` |
| F01–F11 | 通过 | `AnalyticsRulesTest`（6 项）、`AnalyticsCalculatorTest`（4 项）、`AnalyticsTrendRulesTest`（6 项）、`AnalyticsAttentionRulesTest`（5 项）、`AnalyticsExportWorkbookTest`（4 项）、`SpreadsheetTextSafetyTest`（2 项）、`CourseAnalyticsPostgresTest`（16 项）、`WebCourseAnalyticsControllerTest`（5 项） |
| G01–G10 | 通过 | `FlywayMigrationPostgresTest`（6 项）、`MigrationResourcesTest`（1 项）、`CourseAccessSecurityPostgresTest`（3 项）、`AuditOutboxPostgresTest`（1 项）、`TimeZoneSemanticsPostgresTest`（3 项）、`CourseDemoTeachingDataPostgresTest`（1 项）、`CourseDemoDataBootstrapServiceTest`（2 项）、`ProductionIsolationTest`（12 项）及上述并发/上传边界测试与本轮 JAR 双启/prod 守卫实测 |
| H01–H06 | 通过（真实浏览器单轮全绿） | 本轮本机 Chromium `1248` 隔离环境端到端实测，详见下方证据；H06 失败提示为前端接收契约 `503` JSON 模拟，后端真实故障无文件/无审计残留由 `CourseAnalyticsPostgresTest` 证明 |

#### 4. 受影响 M1 回归核验（23 个测试类全部通过，0 跳过）

`WebAuthPostgresTest`(1)、`MobileAuthIsolationPostgresTest`(1)、`TokenRotationPostgresTest`(2)、`ConcurrentSessionLimitPostgresTest`(1)、`ForcedPasswordChangePostgresTest`(1)、`ChangePasswordPostgresTest`(1)、`SystemUserCreatePostgresTest`(8)、`SystemUserStatusPostgresTest`(1)、`SystemUserRolePostgresTest`(1)、`SystemUserQueryPostgresTest`(1)、`SystemUserUpdatePostgresTest`(5)、`SystemAuditPostgresTest`(1)、`SystemSessionPostgresTest`(1)、`MySessionPostgresTest`(1)、`AuditOutboxPostgresTest`(1)、`RedisOutageConsistencyPostgresTest`(1)、`LoginTransactionPoolPostgresTest`(3)、`TimeZoneSemanticsPostgresTest`(3)、`DataRetentionPostgresTest`(3)、`ProfilePostgresTest`(3)、`TeacherMultiRolePostgresTest`(1)、`ProductionIsolationTest`(12)、`CookieRequestGuardTest`(8)。此外，本轮 E2E 过程中因多次硬刷新 `/api/web/auth/refresh` 实际触发了 M1 刷新限流（`code=429 msg=刷新过于频繁，请稍后重试`），侧面印证真实浏览器限流防护生效。

#### 5. 真实浏览器 H01–H06 单轮贯通证据（2026-12-27，Chromium 1248）

隔离库 `learnloop_t12_e2e_20261227`（测毕已删除）、Redis DB 15（测毕已清空）、打包 JAR `8080` + Web Vite `5173` + Mobile H5 Vite `9000`（测毕已 `taskkill /T /F` 释放三端口），运行期随机演示密码仅存临时文件并在 `finally` 删除，未打印任何密码或完整邀请码。

- **H01**：`T10001` 在 Web 创建筹备课「操作系统 · T12验收班 / 验收2024级1班」，确认筹备中邀请码按钮禁用；开启后发放邀请码（响应含 `Cache-Control: no-store`），关闭弹窗重开仅显示掩码、不含明文；`2023001004` 在 H5 输入小写码预览恰含 5 个约定字段，确认加入后课程列表与详情正常展示。
- **H02**：`2023001101` 在 H5 同时可见 C1（软件1班）与 C2（软件2班）；拦截暂缓 C1 详情响应后快速切至 C2 再放行，界面仅展示软件2班无旧课串染；教师从 C1 移除该生后，原会话重访 C1 即返回 `403` 提示（未踢出登录），列表仅余 C2 且 C2 仍可访问。
- **H03**：`T10001` 在 C1 上传 2 行标准 6 列 `.xlsx`（`T12导入验收章 / 子章A & 子章B / 验收同名点`），预览确认后目录由 `6 章 22 点` 增至 `9 章 24 点` 并支持移动排序；`2023001001` 在 H5 搜索「验收同名点」可按路径区分 `子章A`/`子章B`，查看「范式」展示「仅作学习建议，不锁定顺序」并可自由跳转前置节点。
- **H04**：`T10001` 经全局 `/tasks` 入口选择 C1，创建必做任务「T12验收任务：关系模型练习」（`taskId=25`）并关联「关系模型」，发布预览确认教学班「软件1班」与 `34` 名活跃学生（H02 已移除 1 人）后确认发布；`2023001001` 在 H5 首页待办进入详情，精确跳转知识点详情并核对关联任务，返回后执行「标记完成 → 弹窗确认撤销 → 再次完成」，PG `course_task_progress_event` 恰为 `3` 条。
- **H06**：`T10001` 在 C1 切换趋势 `近 7 天`、`近 30 天` 仅发起 `2` 次 `/analytics/trend`、`0` 次概览重拉且概览百分比不变；打开导出弹窗点「取消」发送 `0` 次导出请求；再次确认下载真实 `course-analytics-1-live.xlsx`，解析确认恰含 `课程概览(30行) / 学生学习进度(35行) / 教学任务分析(14行) / 知识点分析(34行)` 四张表、`FORMULAS: 0`、`EXTERNAL_OR_MACRO: []`、`LEADING_ZERO_0020231001_PRESERVED: True`、`有效学生数 | 34`，PG `sys_audit_log` 恰有 `1` 条 `COURSE_ANALYTICS_EXPORTED` 且不含学号或课名正文；拦截下一次导出返回契约 `503` JSON（`msg: '导出审计写入失败，未导出文件'`），弹窗停留并展示错误且 `0` 下载；切至「学生分析」未预拉 `/attention`，切至「待关注线索」才发起 `1` 次请求并展示规则依据；`2023001001` 在 H5 进度页切换趋势 `近 7 天` 仅发起 `/analytics/me/trend`、`0` 次 `/me` 重拉且无同学/待关注/导出信息。
- **H05**：`T10001` 浏览 C1 四视图与归档课 C4（显示「升级时补建」）；在课程设置二次确认归档 C1 生成快照 `#1`，Web 学情显示「归档冻结」，H5 进度页与任务详情处于只读态（隐藏完成/撤销按钮，全程 `0` 次课程写请求）；恢复 C1 后 Web 默认回到 `LIVE` 实时统计；再次归档生成快照 `#2`（PG 核验 `course_analytics_snapshot` 共 `2` 条）。
- **控制台与日志记录**：后端日志 **0 条 `ERROR`、0 条 `/api/** 404`**（仅启动提示、4 条预期初始未登录 `/refresh 100004` 探测及 H02 预期 `403`）；浏览器端 `pageerror` 为 **0**，另有 **2 条静态资源 `404` 控制台记录**（未影响任何业务交互，非 API 失败）。

#### 6. 设计与实现差异、遗留项及 M3 准入建议

| 类别 | 发现与说明 | 风险评估 |
| --- | --- | --- |
| 文档漂移（低） | [README.md](../../README.md) 顶部状态（第 11–16、22、42 行）仍描述 M1 完成与 `V001–V006`（文末第 246 行已更新至 M2） | 无功能影响，建议合并后或 M3 前顺手同步 |
| 文档漂移（低） | [course-loop.md](course-loop.md) 仍保留 `源码位置与当前实现（M2.1）` 标题与 `后续待补充`；[course-interaction.md](course-interaction.md) 第 45 行仍写“关联任务占位提示”，实际 `KnowledgePointDetailPanel.vue` 已渲染 `detail.linkedTasks` | 无功能影响 |
| 标识待更新（低） | `CourseServiceImpl.java:168` 仍返回 `TeachingOverviewVO.Capabilities(true, false)`（`analyticsReady=false`），与 `course-api.md`/`course-interaction.md` 描述一致但滞后于 M2.4 学情已落地事实 | 低风险，可在后续小修统一为 `true` 并同步文档 |
| 测试覆盖补充项（低） | `CourseTaskServiceImpl.java:686` 通过 `auditLogService.recordInCurrentTx(AuditEventType.COURSE_TASK_WITHDRAWN, ...)` 保证撤回与审计同事务回滚，但未单独编写 PG 触发器故障注入用例（其他关键写路径均有触发器回滚验证） | 低风险，可在需要时补单测 |
| 验收边界（已知） | Mobile 原生 App 与微信小程序按约定未构建/未验收（仅验收 H5）；H06 浏览器导出失败提示为契约 `503` 模拟（后端真实故障注入无文件/无审计残留已由 `CourseAnalyticsPostgresTest` 覆盖） | 符合本项目冻结边界 |

**结论与建议**：M2 全部 57 项验收场景（A01–H06）、受影响 M1 回归、三端全量构建与测试、空库/增量迁移/双启幂等与生产隔离均已验证通过，未发现阻塞性业务或安全缺陷。**建议维护者审阅并提交本轮 `#82` 验收文档后，关闭父 Issue `#70`，正式进入 M3（课程级 RAG 问答与引用追溯）。**

### 历史记录

以下各行的待验项指当时分支的范围。当前状态见本页各阶段汇总及其复验记录。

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
