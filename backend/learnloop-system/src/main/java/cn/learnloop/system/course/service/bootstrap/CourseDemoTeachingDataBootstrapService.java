package cn.learnloop.system.course.service.bootstrap;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.entity.CourseTask;
import cn.learnloop.system.course.domain.entity.CourseTaskProgressEvent;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseTaskPriority;
import cn.learnloop.system.course.domain.enums.CourseTaskRequirement;
import cn.learnloop.system.course.domain.enums.CourseTaskType;
import cn.learnloop.system.course.domain.enums.CourseTaskSource;
import cn.learnloop.system.course.domain.enums.KnowledgeDifficulty;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.domain.enums.TaskAssignmentSource;
import cn.learnloop.system.course.domain.enums.TaskCompletionMode;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.mapper.CourseTaskAssignmentMapper;
import cn.learnloop.system.course.mapper.CourseTaskKnowledgePointMapper;
import cn.learnloop.system.course.mapper.CourseTaskMapper;
import cn.learnloop.system.course.mapper.CourseTaskProgressEventMapper;
import cn.learnloop.system.course.mapper.CourseTaskProgressMapper;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.mapper.KnowledgePointPrerequisiteMapper;
import cn.learnloop.system.course.service.task.CourseTaskRules;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.bootstrap.DemoDataAccounts;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 开发与测试环境虚构教学内容幂等初始化（仅演示课程 C1 与归档课 C4）。
 * <p>独立于正式 Flyway，只在演示开关开启且 profile 为 dev/test 时由启动器调用；
 * 按固定幂等键查缺补建，不覆盖教师后续修改或真实同名账号/课程。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseDemoTeachingDataBootstrapService {

    private static final String CREATOR = DemoDataAccounts.DEMO_CREATOR;
    private static final List<String> TASK_KEYS = List.of(
            "t01", "t02", "t03", "t04", "t05", "t06",
            "t07", "t08", "t09", "t10", "t11", "t12");

    private enum Mode {
        NO_ROW,
        PENDING_RECENT,
        ON_TIME,
        OVERDUE_COMPLETE,
        REVOKE_REDO
    }

    private record ChapterDef(String key, String name, String description, String objective) {
    }

    private record PointDef(String key, String chapterKey, String name, String description,
                            String objective, String difficulty, int minutes, boolean keyPoint) {
    }

    private record TaskDef(String key, String title, String taskType, String requirement,
                           String priority, int estimatedMinutes, int publishedDaysAgo,
                           Integer dueOffsetDays, List<String> pointKeys) {
    }

    private record EnsuredTask(CourseTask task, boolean created) {
    }

    private static final List<ChapterDef> CHAPTERS = List.of(
            new ChapterDef("ch01", "数据库基础", "数据库系统与关系模型基础。", "理解数据库系统组成与关系模型。"),
            new ChapterDef("ch02", "SQL 语言", "SQL 查询、更新与模式定义。", "能够编写基础 SQL 并定义约束。"),
            new ChapterDef("ch03", "关系数据库设计", "函数依赖、范式与 E-R 建模。", "能够完成关系模式设计与规范化。"),
            new ChapterDef("ch04", "事务与并发控制", "事务、隔离级别、锁与恢复。", "理解并发异常与事务隔离实现。"),
            new ChapterDef("ch05", "索引与查询优化", "索引结构、执行计划与优化方法。", "能够分析执行计划并设计索引。"),
            new ChapterDef("ch06", "数据库安全与恢复", "权限、备份与故障恢复。", "掌握数据库安全与恢复基本策略。")
    );

    private static final List<PointDef> POINTS = List.of(
            new PointDef("p01", "ch01", "数据库系统概述", "数据库系统、DBMS 与三级模式。", "能区分数据库、DBMS 与文件系统。", KnowledgeDifficulty.BASIC.name(), 25, false),
            new PointDef("p02", "ch01", "关系模型", "关系、元组、属性与键。", "能用关系模型描述现实数据。", KnowledgeDifficulty.BASIC.name(), 30, true),
            new PointDef("p03", "ch02", "数据查询", "SELECT、连接、分组与子查询。", "能编写多表查询语句。", KnowledgeDifficulty.INTERMEDIATE.name(), 45, true),
            new PointDef("p04", "ch02", "数据更新", "INSERT、UPDATE 与 DELETE。", "能安全维护关系数据。", KnowledgeDifficulty.BASIC.name(), 25, false),
            new PointDef("p05", "ch02", "表结构定义", "CREATE TABLE、主键与数据类型。", "能设计并创建关系表。", KnowledgeDifficulty.BASIC.name(), 30, false),
            new PointDef("p06", "ch02", "约束与视图", "外键、唯一约束与视图。", "能使用约束与视图保障一致性。", KnowledgeDifficulty.INTERMEDIATE.name(), 35, false),
            new PointDef("p07", "ch03", "函数依赖", "函数依赖与属性闭包。", "能求候选键与闭包。", KnowledgeDifficulty.INTERMEDIATE.name(), 35, false),
            new PointDef("p08", "ch03", "范式", "1NF、2NF、3NF 与 BCNF。", "能判断并分解范式。", KnowledgeDifficulty.CHALLENGE.name(), 45, true),
            new PointDef("p09", "ch03", "E-R 模型", "实体、联系与基数约束。", "能绘制 E-R 图并转换为关系模式。", KnowledgeDifficulty.INTERMEDIATE.name(), 40, true),
            new PointDef("p10", "ch03", "关系模式转换", "E-R 图向关系模式的转换规则。", "能完成 E-R 图到关系模式转换。", KnowledgeDifficulty.INTERMEDIATE.name(), 35, false),
            new PointDef("p11", "ch04", "事务 ACID", "原子性、一致性、隔离性与持久性。", "能解释事务四大特性。", KnowledgeDifficulty.BASIC.name(), 30, true),
            new PointDef("p12", "ch04", "隔离级别", "读未提交、读已提交、可重复读与串行化。", "能分析隔离级别与并发异常。", KnowledgeDifficulty.INTERMEDIATE.name(), 40, true),
            new PointDef("p13", "ch04", "锁与 MVCC", "两阶段锁与多版本并发控制。", "能解释锁与 MVCC 的基本工作方式。", KnowledgeDifficulty.CHALLENGE.name(), 45, false),
            new PointDef("p14", "ch04", "死锁处理", "死锁检测、预防与超时。", "能说明数据库死锁处理策略。", KnowledgeDifficulty.INTERMEDIATE.name(), 30, false),
            new PointDef("p15", "ch05", "B+树索引", "B+树结构与聚簇/二级索引。", "能解释 B+树索引查找过程。", KnowledgeDifficulty.INTERMEDIATE.name(), 40, true),
            new PointDef("p16", "ch05", "查询执行计划", "EXPLAIN 与常见扫描算子。", "能读懂基本执行计划。", KnowledgeDifficulty.INTERMEDIATE.name(), 35, true),
            new PointDef("p17", "ch05", "索引设计", "选择性、覆盖索引与联合索引。", "能针对查询设计合理索引。", KnowledgeDifficulty.CHALLENGE.name(), 45, true),
            new PointDef("p18", "ch05", "查询重写", "谓词下推、连接顺序与等价变换。", "能提出基础查询优化方案。", KnowledgeDifficulty.CHALLENGE.name(), 40, false),
            new PointDef("p19", "ch06", "用户权限", "角色、授权与最小权限。", "能说明数据库权限模型。", KnowledgeDifficulty.BASIC.name(), 25, false),
            new PointDef("p20", "ch06", "备份恢复", "逻辑备份、物理备份与恢复策略。", "能描述常见备份恢复方案。", KnowledgeDifficulty.BASIC.name(), 30, false),
            new PointDef("p21", "ch06", "日志与检查点", "WAL 日志与检查点机制。", "能解释日志先行与检查点作用。", KnowledgeDifficulty.INTERMEDIATE.name(), 35, false),
            new PointDef("p22", "ch06", "故障恢复", "事务故障、系统故障与介质故障恢复。", "能说明不同故障的恢复流程。", KnowledgeDifficulty.INTERMEDIATE.name(), 35, false)
    );

    private static final List<TaskDef> C1_TASKS = List.of(
            new TaskDef("t01", "数据库基础与关系模型预习", CourseTaskType.PREVIEW.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 30, 30, -27, List.of("p01", "p02")),
            new TaskDef("t02", "SQL 查询与关系代数练习", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 45, 27, -24, List.of("p03")),
            new TaskDef("t03", "表结构、约束与视图设计", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.IMPORTANT.name(), 45, 24, -21, List.of("p05", "p06")),
            new TaskDef("t04", "函数依赖与范式判断", CourseTaskType.STUDY.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 40, 21, -18, List.of("p07", "p08")),
            new TaskDef("t05", "E-R 模型与关系模式转换", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.IMPORTANT.name(), 50, 18, -15, List.of("p09", "p10")),
            new TaskDef("t06", "事务隔离与并发控制实验", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 45, 15, -12, List.of("p11", "p12")),
            new TaskDef("t07", "B+树索引与查询执行计划分析", CourseTaskType.STUDY.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.IMPORTANT.name(), 45, 12, -9, List.of("p15", "p16")),
            new TaskDef("t08", "查询重写与索引设计练习", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 50, 9, -6, List.of("p17", "p18")),
            new TaskDef("t09", "数据库安全与备份恢复复习", CourseTaskType.REVIEW.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 35, 6, -3, List.of("p19", "p20")),
            new TaskDef("t10", "数据库性能调优选做拓展", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.OPTIONAL.name(), CourseTaskPriority.NORMAL.name(), 40, 5, 5, List.of("p17")),
            new TaskDef("t11", "课程综合项目设计", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.IMPORTANT.name(), 90, 10, 14, List.of("p09", "p11", "p17")),
            new TaskDef("t12", "数据库前沿阅读（无截止）", CourseTaskType.OTHER.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 30, 8, null, List.of("p21", "p22"))
    );

    private static final List<TaskDef> C4_TASKS = List.of(
            new TaskDef("t01", "数据库基础与关系模型预习", CourseTaskType.PREVIEW.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 30, 150, -140, List.of("p01", "p02")),
            new TaskDef("t02", "SQL 查询与关系代数练习", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 45, 140, -130, List.of("p03")),
            new TaskDef("t03", "表结构、约束与视图设计", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.IMPORTANT.name(), 45, 130, -120, List.of("p05", "p06")),
            new TaskDef("t04", "函数依赖与范式判断", CourseTaskType.STUDY.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 40, 120, -110, List.of("p07", "p08")),
            new TaskDef("t05", "E-R 模型与关系模式转换", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.IMPORTANT.name(), 50, 110, -100, List.of("p09", "p10")),
            new TaskDef("t06", "事务隔离与并发控制实验", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 45, 100, -90, List.of("p11", "p12")),
            new TaskDef("t07", "B+树索引与查询执行计划分析", CourseTaskType.STUDY.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.IMPORTANT.name(), 45, 90, -80, List.of("p15", "p16")),
            new TaskDef("t08", "查询重写与索引设计练习", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 50, 80, -70, List.of("p17", "p18")),
            new TaskDef("t09", "数据库安全与备份恢复复习", CourseTaskType.REVIEW.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 35, 70, -60, List.of("p19", "p20")),
            new TaskDef("t10", "数据库性能调优选做拓展", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.OPTIONAL.name(), CourseTaskPriority.NORMAL.name(), 40, 75, -15, List.of("p17")),
            new TaskDef("t11", "课程综合项目设计", CourseTaskType.PRACTICE.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.IMPORTANT.name(), 90, 85, -8, List.of("p09", "p11", "p17")),
            new TaskDef("t12", "数据库前沿阅读（无截止）", CourseTaskType.OTHER.name(), CourseTaskRequirement.REQUIRED.name(), CourseTaskPriority.NORMAL.name(), 30, 80, null, List.of("p21", "p22"))
    );

    private final CourseMapper courseMapper;
    private final SysUserMapper sysUserMapper;
    private final CourseMemberMapper courseMemberMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final KnowledgePointPrerequisiteMapper prerequisiteMapper;
    private final CourseTaskMapper courseTaskMapper;
    private final CourseTaskAssignmentMapper assignmentMapper;
    private final CourseTaskKnowledgePointMapper taskKnowledgePointMapper;
    private final CourseTaskProgressMapper progressMapper;
    private final CourseTaskProgressEventMapper progressEventMapper;
    private final Clock clock;

    @Transactional(rollbackFor = Exception.class)
    public int seedDemoTeachingData() {
        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MINUTES);
        int created = 0;
        Course c1 = findDemoCourse(CourseDemoDataBootstrapService.DEMO_C1_NO);
        if (c1 != null) {
            created += seedCourseData(c1, C1_TASKS, nowUtc, false);
        }
        Course c4 = findDemoCourse(CourseDemoDataBootstrapService.DEMO_C4_NO);
        if (c4 != null) {
            LocalDateTime archiveAnchor = c4.getArchivedAt() == null
                    ? nowUtc.minusDays(50)
                    : c4.getArchivedAt().truncatedTo(ChronoUnit.MINUTES);
            created += seedCourseData(c4, C4_TASKS, archiveAnchor, true);
        }
        log.info("Demo teaching data initialization completed (createdRows={}).", created);
        return created;
    }

    private int seedCourseData(Course course, List<TaskDef> taskDefs, LocalDateTime anchor, boolean archived) {
        Long ownerId = course.getOwnerUserId();
        if (ownerId == null) {
            return 0;
        }
        int created = 0;
        Map<String, Long> pointIds = new LinkedHashMap<>();
        Set<String> newlyCreatedPoints = new java.util.HashSet<>();
        for (ChapterDef chapterDef : CHAPTERS) {
            EnsuredPoint chapter = ensurePoint(course.getId(), null, KnowledgeNodeType.CHAPTER,
                    "demo-" + course.getCourseNo().toLowerCase() + "-" + chapterDef.key(),
                    chapterDef.name(), chapterDef.description(), chapterDef.objective(),
                    null, null, false, CHAPTERS.indexOf(chapterDef) + 1, anchor);
            created += chapter.created() ? 1 : 0;
        }
        Map<String, Long> chapterIds = new HashMap<>();
        for (ChapterDef chapterDef : CHAPTERS) {
            KnowledgePoint chapter = knowledgePointMapper.selectByCourseCreatorAndIdempotencyKey(
                    course.getId(), CREATOR, pointKey(course, chapterDef.key()));
            if (chapter == null) {
                log.warn("Skipping demo curriculum for course {}: chapter {} missing", course.getCourseNo(), chapterDef.key());
                return created;
            }
            chapterIds.put(chapterDef.key(), chapter.getId());
        }
        int pointOrder = 0;
        for (PointDef pointDef : POINTS) {
            pointOrder++;
            Long chapterId = chapterIds.get(pointDef.chapterKey());
            if (chapterId == null) {
                continue;
            }
            EnsuredPoint ensured = ensurePoint(course.getId(), chapterId, KnowledgeNodeType.POINT,
                    pointKey(course, pointDef.key()),
                    pointDef.name(), pointDef.description(), pointDef.objective(),
                    pointDef.difficulty(), pointDef.minutes(), pointDef.keyPoint(), pointOrder, anchor);
            pointIds.put(pointDef.key(), ensured.point().getId());
            if (ensured.created()) {
                newlyCreatedPoints.add(pointDef.key());
                created++;
            }
        }
        if (newlyCreatedPoints.contains("p03") && newlyCreatedPoints.contains("p02")) {
            created += prerequisiteMapper.insertEdge(course.getId(), pointIds.get("p03"), pointIds.get("p02"));
        }
        if (newlyCreatedPoints.contains("p08") && newlyCreatedPoints.contains("p07")) {
            created += prerequisiteMapper.insertEdge(course.getId(), pointIds.get("p08"), pointIds.get("p07"));
        }
        if (newlyCreatedPoints.contains("p15") && newlyCreatedPoints.contains("p02")) {
            created += prerequisiteMapper.insertEdge(course.getId(), pointIds.get("p15"), pointIds.get("p02"));
        }
        if (newlyCreatedPoints.contains("p17") && newlyCreatedPoints.contains("p15")) {
            created += prerequisiteMapper.insertEdge(course.getId(), pointIds.get("p17"), pointIds.get("p15"));
        }

        List<CourseMember> demoMembers = demoStudentMembers(course.getId());
        for (TaskDef taskDef : taskDefs) {
            EnsuredTask ensuredTask = ensureTask(course.getId(), ownerId, course.getCourseNo(), taskDef, anchor);
            if (!ensuredTask.created()) {
                continue;
            }
            created++;
            CourseTask task = ensuredTask.task();
            List<Long> linkedPointIds = new ArrayList<>();
            for (String pointKey : taskDef.pointKeys()) {
                Long pointId = pointIds.get(pointKey);
                if (pointId != null) {
                    linkedPointIds.add(pointId);
                }
            }
            if (!linkedPointIds.isEmpty()) {
                taskKnowledgePointMapper.batchInsert(course.getId(), task.getId(), linkedPointIds);
                created += linkedPointIds.size();
            }
            for (CourseMember member : demoMembers) {
                created += seedAssignmentAndProgress(course, task, member, anchor, archived);
            }
        }
        return created;
    }

    private record EnsuredPoint(KnowledgePoint point, boolean created) {
    }

    private EnsuredPoint ensurePoint(Long courseId,
                                     Long parentId,
                                     KnowledgeNodeType nodeType,
                                     String idempotencyKey,
                                     String name,
                                     String description,
                                     String objective,
                                     String difficulty,
                                     Integer minutes,
                                     boolean keyPoint,
                                     int sortOrder,
                                     LocalDateTime timestamp) {
        KnowledgePoint existing = knowledgePointMapper.selectByCourseCreatorAndIdempotencyKey(
                courseId, CREATOR, idempotencyKey);
        if (existing != null) {
            return new EnsuredPoint(existing, false);
        }
        KnowledgePoint point = new KnowledgePoint();
        point.setCourseId(courseId);
        point.setParentId(parentId);
        point.setNodeType(nodeType.name());
        point.setName(name);
        point.setDescription(description);
        point.setLearningObjective(NodeTypeGuard.isPoint(nodeType) ? objective : null);
        point.setDifficulty(NodeTypeGuard.isPoint(nodeType) ? difficulty : null);
        point.setEstimatedMinutes(NodeTypeGuard.isPoint(nodeType) ? minutes : null);
        point.setIsKeyPoint(NodeTypeGuard.isPoint(nodeType) && keyPoint);
        point.setSortOrder(sortOrder);
        point.setStatus(KnowledgePointStatus.ACTIVE.name());
        point.setVersion(1);
        point.setCreateIdempotencyKey(idempotencyKey);
        point.setCreator(CREATOR);
        point.setCreateTime(timestamp);
        point.setUpdater(CREATOR);
        point.setUpdateTime(timestamp);
        knowledgePointMapper.insertKnowledgePoint(point);
        return new EnsuredPoint(point, true);
    }

    private static final class NodeTypeGuard {
        private static boolean isPoint(KnowledgeNodeType nodeType) {
            return nodeType == KnowledgeNodeType.POINT;
        }
    }

    private EnsuredTask ensureTask(Long courseId,
                                   Long ownerId,
                                   String courseNo,
                                   TaskDef taskDef,
                                   LocalDateTime anchor) {
        String idempotencyKey = "demo-" + courseNo.toLowerCase() + "-" + taskDef.key();
        CourseTask existing = courseTaskMapper.selectByCourseCreatorAndIdempotencyKey(
                courseId, ownerId, idempotencyKey);
        if (existing != null) {
            return new EnsuredTask(existing, false);
        }
        LocalDateTime publishedAt = anchor.minusDays(taskDef.publishedDaysAgo());
        LocalDateTime dueAt = taskDef.dueOffsetDays() == null
                ? null
                : anchor.plusDays(taskDef.dueOffsetDays());
        CourseTask task = new CourseTask();
        task.setCourseId(courseId);
        task.setTitle(taskDef.title());
        task.setTaskType(taskDef.taskType());
        task.setInstructions("请完成“" + taskDef.title() + "”，并按要求提交学习记录。");
        task.setLearningObjective("巩固" + taskDef.title() + "相关知识点。");
        task.setEstimatedMinutes(taskDef.estimatedMinutes());
        task.setPriority(taskDef.priority());
        task.setRequirement(taskDef.requirement());
        task.setCompletionMode(TaskCompletionMode.SELF_MARK.name());
        task.setDueAt(dueAt);
        task.setStatus("PUBLISHED");
        task.setSource(CourseTaskSource.MANUAL.name());
        task.setCreatedBy(ownerId);
        task.setUpdatedBy(ownerId);
        task.setPublishedBy(ownerId);
        task.setPublishedAt(publishedAt);
        task.setVersion(1);
        task.setCreateIdempotencyKey(idempotencyKey);
        task.setCreator(CREATOR);
        task.setCreateTime(publishedAt);
        task.setUpdater(CREATOR);
        task.setUpdateTime(publishedAt);
        courseTaskMapper.insertTask(task);
        return new EnsuredTask(task, true);
    }

    private List<CourseMember> demoStudentMembers(Long courseId) {
        List<CourseMember> result = new ArrayList<>();
        List<CourseMember> members = courseMemberMapper.selectStudentsByCourseId(courseId);
        if (members == null) {
            return result;
        }
        for (CourseMember member : members) {
            SysUser user = sysUserMapper.selectById(member.getUserId());
            if (user != null
                    && CREATOR.equals(user.getCreator())
                    && "student".equals(user.getUserType())) {
                result.add(member);
            }
        }
        return result;
    }

    private int seedAssignmentAndProgress(Course course,
                                          CourseTask task,
                                          CourseMember member,
                                          LocalDateTime anchor,
                                          boolean archived) {
        LocalDateTime joinedAt = member.getJoinedAt() == null
                ? course.getOpenedAt()
                : member.getJoinedAt();
        LocalDateTime publishedAt = task.getPublishedAt();
        LocalDateTime assignedAt = joinedAt == null
                ? publishedAt
                : (publishedAt == null || joinedAt.isAfter(publishedAt) ? joinedAt : publishedAt);
        if (assignedAt == null) {
            return 0;
        }
        if (("LEFT".equals(member.getMemberStatus()) || "REMOVED".equals(member.getMemberStatus()))
                && member.getEndedAt() != null
                && assignedAt.isAfter(member.getEndedAt())) {
            return 0;
        }
        boolean required = CourseTaskRequirement.REQUIRED.name().equals(task.getRequirement());
        boolean requiredForStudent = required && !CourseTaskRules.isPastDue(task.getDueAt(), assignedAt);
        String source = joinedAt != null && publishedAt != null && joinedAt.isAfter(publishedAt)
                ? TaskAssignmentSource.STUDENT_ADD.name()
                : TaskAssignmentSource.PUBLISH.name();
        int created = assignmentMapper.insertMissingAssignmentIgnoreConflict(
                course.getId(),
                task.getId(),
                member.getUserId(),
                assignedAt,
                source,
                requiredForStudent,
                task.getDueAt());
        if (!"PUBLISHED".equals(task.getStatus())) {
            return created;
        }
        String username = sysUserMapper.selectById(member.getUserId()).getUsername();
        Mode mode = planFor(username).getOrDefault(taskKeyOf(task, course.getCourseNo()), Mode.NO_ROW);
        created += seedProgress(course.getId(), task, member.getUserId(), mode, anchor, assignedAt);
        return created;
    }

    private String taskKeyOf(CourseTask task, String courseNo) {
        String key = task.getCreateIdempotencyKey();
        if (key == null) {
            return "";
        }
        String prefix = "demo-" + courseNo.toLowerCase() + "-";
        return key.startsWith(prefix) ? key.substring(prefix.length()) : "";
    }

    private int seedProgress(Long courseId,
                             CourseTask task,
                             Long studentId,
                             Mode mode,
                             LocalDateTime anchor,
                             LocalDateTime assignedAt) {
        if (mode == Mode.NO_ROW) {
            return 0;
        }
        if (progressMapper.selectByKey(courseId, task.getId(), studentId) != null) {
            return 0;
        }
        if (mode == Mode.PENDING_RECENT) {
            LocalDateTime viewedAt = anchor.minusDays(1);
            if (viewedAt.isBefore(assignedAt)) {
                viewedAt = assignedAt;
            }
            return progressMapper.upsertView(courseId, task.getId(), studentId, viewedAt);
        }
        if (mode == Mode.REVOKE_REDO) {
            LocalDateTime dueAt = task.getDueAt();
            if (dueAt == null) {
                mode = Mode.ON_TIME;
            } else {
                LocalDateTime firstCompleted = dueAt.minusDays(2);
                if (!firstCompleted.isAfter(assignedAt)) {
                    firstCompleted = assignedAt.plusMinutes(10);
                }
                LocalDateTime revokedAt = dueAt.minusDays(1);
                if (!revokedAt.isAfter(firstCompleted)) {
                    revokedAt = firstCompleted.plusHours(1);
                }
                LocalDateTime finalCompleted = dueAt.plusDays(1);
                if (!finalCompleted.isAfter(revokedAt)) {
                    finalCompleted = revokedAt.plusHours(1);
                }
                if (finalCompleted.isAfter(anchor)) {
                    finalCompleted = anchor.minusMinutes(1);
                }
                return seedRevokeRedo(courseId, task.getId(), studentId, assignedAt,
                        firstCompleted, revokedAt, finalCompleted);
            }
        }
        LocalDateTime completedAt = mode == Mode.OVERDUE_COMPLETE
                ? overdueCompletionAt(task.getDueAt(), assignedAt, anchor)
                : onTimeCompletionAt(task.getDueAt(), assignedAt, anchor);
        LocalDateTime viewedAt = viewedAtBefore(completedAt, assignedAt);
        int changed = progressMapper.upsertView(courseId, task.getId(), studentId, viewedAt);
        if (changed != 1) {
            throw new IllegalStateException("Demo progress view seed failed");
        }
        changed = progressMapper.completeIfVersion(courseId, task.getId(), studentId, 1, completedAt);
        if (changed != 1) {
            throw new IllegalStateException("Demo progress completion seed failed");
        }
        insertProgressEvent(courseId, task.getId(), studentId, "COMPLETED", 2, completedAt);
        return 3;
    }

    private int seedRevokeRedo(Long courseId,
                               Long taskId,
                               Long studentId,
                               LocalDateTime assignedAt,
                               LocalDateTime firstCompleted,
                               LocalDateTime revokedAt,
                               LocalDateTime finalCompleted) {
        LocalDateTime viewedAt = viewedAtBefore(firstCompleted, assignedAt);
        int changed = progressMapper.upsertView(courseId, taskId, studentId, viewedAt);
        if (changed != 1) {
            throw new IllegalStateException("Demo revoke-redo view seed failed");
        }
        changed = progressMapper.completeIfVersion(courseId, taskId, studentId, 1, firstCompleted);
        if (changed != 1) {
            throw new IllegalStateException("Demo revoke-redo first completion seed failed");
        }
        insertProgressEvent(courseId, taskId, studentId, "COMPLETED", 2, firstCompleted);
        changed = progressMapper.revokeIfVersion(courseId, taskId, studentId, 2, revokedAt);
        if (changed != 1) {
            throw new IllegalStateException("Demo revoke-redo revoke seed failed");
        }
        insertProgressEvent(courseId, taskId, studentId, "REVOKED", 3, revokedAt);
        changed = progressMapper.completeIfVersion(courseId, taskId, studentId, 3, finalCompleted);
        if (changed != 1) {
            throw new IllegalStateException("Demo revoke-redo second completion seed failed");
        }
        insertProgressEvent(courseId, taskId, studentId, "COMPLETED", 4, finalCompleted);
        return 7;
    }

    private void insertProgressEvent(Long courseId,
                                     Long taskId,
                                     Long studentId,
                                     String eventType,
                                     int progressVersion,
                                     LocalDateTime occurredAt) {
        CourseTaskProgressEvent event = new CourseTaskProgressEvent();
        event.setCourseId(courseId);
        event.setTaskId(taskId);
        event.setStudentId(studentId);
        event.setEventType(eventType);
        event.setProgressVersion(progressVersion);
        event.setOccurredAt(occurredAt);
        progressEventMapper.insertEvent(event);
    }

    private LocalDateTime onTimeCompletionAt(LocalDateTime dueAt, LocalDateTime assignedAt, LocalDateTime anchor) {
        if (dueAt == null) {
            return anchor.minusDays(2);
        }
        if (!dueAt.isBefore(anchor)) {
            return anchor.minusDays(1);
        }
        if (assignedAt.isBefore(dueAt)) {
            LocalDateTime candidate = dueAt.minusHours(2);
            if (candidate.isAfter(assignedAt)) {
                return candidate;
            }
            return assignedAt.plusMinutes(10).isBefore(dueAt) ? assignedAt.plusMinutes(10) : dueAt.minusMinutes(1);
        }
        return assignedAt.plusHours(1).isBefore(anchor) ? assignedAt.plusHours(1) : anchor.minusHours(1);
    }

    private LocalDateTime overdueCompletionAt(LocalDateTime dueAt, LocalDateTime assignedAt, LocalDateTime anchor) {
        if (dueAt == null) {
            return onTimeCompletionAt(null, assignedAt, anchor);
        }
        LocalDateTime candidate = dueAt.plusDays(1);
        if (!candidate.isAfter(assignedAt)) {
            candidate = assignedAt.plusHours(1);
        }
        if (!candidate.isBefore(anchor)) {
            candidate = anchor.minusMinutes(30);
        }
        return candidate;
    }

    private LocalDateTime viewedAtBefore(LocalDateTime completedAt, LocalDateTime assignedAt) {
        LocalDateTime viewedAt = completedAt.minusHours(1);
        if (viewedAt.isBefore(assignedAt)) {
            viewedAt = assignedAt;
        }
        if (!viewedAt.isBefore(completedAt)) {
            viewedAt = completedAt.minusMinutes(1);
        }
        return viewedAt;
    }

    private String pointKey(Course course, String key) {
        return "demo-" + course.getCourseNo().toLowerCase() + "-" + key;
    }

    private Course findDemoCourse(String courseNo) {
        return courseMapper.selectOne(new LambdaQueryWrapper<Course>()
                .eq(Course::getCourseNo, courseNo)
                .eq(Course::getCreator, CREATOR)
                .last("LIMIT 1"));
    }

    private Map<String, Mode> planFor(String username) {
        Map<String, Mode> plan = switch (username) {
            case "2023001001" -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.REVOKE_REDO, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.PENDING_RECENT, Mode.PENDING_RECENT, Mode.PENDING_RECENT,
                    Mode.ON_TIME, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case "2023001101" -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.ON_TIME, Mode.PENDING_RECENT, Mode.ON_TIME,
                    Mode.NO_ROW, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case "2023001102" -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.PENDING_RECENT, Mode.PENDING_RECENT, Mode.PENDING_RECENT,
                    Mode.NO_ROW, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case "2023001103" -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.PENDING_RECENT, Mode.PENDING_RECENT,
                    Mode.PENDING_RECENT, Mode.PENDING_RECENT, Mode.PENDING_RECENT, Mode.PENDING_RECENT,
                    Mode.PENDING_RECENT, Mode.NO_ROW, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case "2023001104" -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.NO_ROW, Mode.NO_ROW, Mode.PENDING_RECENT);
            case "2023001105" -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.ON_TIME, Mode.PENDING_RECENT, Mode.OVERDUE_COMPLETE,
                    Mode.ON_TIME, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case "2023001106" -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.PENDING_RECENT, Mode.PENDING_RECENT, Mode.PENDING_RECENT, Mode.PENDING_RECENT,
                    Mode.NO_ROW, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case "2023001107" -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME);
            case "2023001108" -> plan12(
                    Mode.ON_TIME, Mode.REVOKE_REDO, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.ON_TIME, Mode.OVERDUE_COMPLETE, Mode.PENDING_RECENT,
                    Mode.NO_ROW, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case "2023001190" -> plan12(
                    Mode.ON_TIME, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.ON_TIME, Mode.PENDING_RECENT, Mode.PENDING_RECENT,
                    Mode.NO_ROW, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case "2023001192" -> plan12(
                    Mode.ON_TIME, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.ON_TIME, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case "2023001191" -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW);
            case "2023001003" -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW);
            case "2023001198" -> plan12(
                    Mode.ON_TIME, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW);
            case "2023001199" -> plan12(
                    Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW,
                    Mode.NO_ROW, Mode.NO_ROW, Mode.NO_ROW);
            default -> defaultPlan(username);
        };
        return plan;
    }

    private Map<String, Mode> defaultPlan(String username) {
        int lastDigit = Math.floorMod(username.hashCode(), 4);
        return switch (lastDigit) {
            case 0 -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.ON_TIME, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case 1 -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.ON_TIME, Mode.ON_TIME, Mode.PENDING_RECENT,
                    Mode.NO_ROW, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            case 2 -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.ON_TIME, Mode.OVERDUE_COMPLETE, Mode.PENDING_RECENT,
                    Mode.ON_TIME, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
            default -> plan12(
                    Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME, Mode.ON_TIME,
                    Mode.PENDING_RECENT, Mode.PENDING_RECENT, Mode.PENDING_RECENT,
                    Mode.NO_ROW, Mode.PENDING_RECENT, Mode.PENDING_RECENT);
        };
    }

    private Map<String, Mode> plan12(Mode... modes) {
        if (modes.length != TASK_KEYS.size()) {
            throw new IllegalArgumentException("Demo task plan must cover all task keys");
        }
        Map<String, Mode> result = new LinkedHashMap<>();
        for (int i = 0; i < TASK_KEYS.size(); i++) {
            result.put(TASK_KEYS.get(i), modes[i]);
        }
        return result;
    }
}
