package cn.learnloop.system.course.service.bootstrap;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.entity.CourseMemberEvent;
import cn.learnloop.system.course.domain.enums.CourseCoverKey;
import cn.learnloop.system.course.domain.enums.CourseMemberEventSource;
import cn.learnloop.system.course.domain.enums.CourseMemberEventType;
import cn.learnloop.system.course.domain.enums.CourseMemberJoinSource;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTerm;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.bootstrap.DemoDataAccounts;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * 开发与测试环境虚构演示课程与成员幂等初始化服务（C1–C4 的 M2.1 部分）。
 * <p>独立于正式 Flyway 迁移，仅在 {@code (dev | test) & !prod} 且 {@code learnloop.demo.enabled=true} 时运行。</p>
 * <p>不预置固定密码或明文邀请码，重复启动不重复插入、不覆盖真实修改。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseDemoDataBootstrapService {

    public static final String DEMO_C1_NO = "LL-DEMO-C1";
    public static final String DEMO_C2_NO = "LL-DEMO-C2";
    public static final String DEMO_C3_NO = "LL-DEMO-C3";
    public static final String DEMO_C4_NO = "LL-DEMO-C4";

    private final SysUserMapper sysUserMapper;
    private final CourseMapper courseMapper;
    private final CourseMemberMapper courseMemberMapper;
    private final CourseMemberEventMapper courseMemberEventMapper;
    private final Clock clock;

    @Transactional(rollbackFor = Exception.class)
    public int seedDemoCourses() {
        SysUser t1 = findUser("T10001", UserType.TEACHER);
        SysUser t2 = findUser("T10002", UserType.TEACHER);
        SysUser t3 = findUser("T10003", UserType.TEACHER);
        SysUser t4 = findUser("T10004", UserType.TEACHER);
        SysUser s1 = findUser("2023001001", UserType.STUDENT);
        SysUser s2 = findUser("2023001002", UserType.STUDENT);
        SysUser s3Disabled = findUser("2023001003", UserType.STUDENT);
        SysUser sLeadingZero = findUser("0020231001", UserType.STUDENT);

        if (t1 == null || t2 == null || t3 == null || t4 == null) {
            log.info("Skipping demo course seeding: required demo teacher accounts are missing.");
            return 0;
        }

        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
        LocalDate start = nowUtc.toLocalDate().minusDays(30);
        LocalDate end = nowUtc.toLocalDate().plusDays(90);
        int year = nowUtc.getYear();

        int created = 0;

        // C1: T10001 主演示课（T10004 协作，T10003 严格非成员）
        created += ensureCourse(
                DEMO_C1_NO, "数据库原理", "软件1班", year, CourseTerm.FIRST.name(),
                "关系模型、SQL、事务与索引基础（演示课程 C1）。",
                "掌握关系数据库建模、规范化与并发控制。",
                CourseCoverKey.DEFAULT, start, end,
                t1, CourseStatus.ONGOING.name(), nowUtc.minusDays(32), null,
                List.of(t4),
                nonNullList(s1, s2, sLeadingZero, s3Disabled),
                nowUtc
        );

        // C2: T10003 同名平行班（与 C1 严格隔离）
        created += ensureCourse(
                DEMO_C2_NO, "数据库原理", "软件2班", year, CourseTerm.FIRST.name(),
                "同名平行教学班，用于跨课程隔离验证（演示课程 C2）。",
                "掌握数据库设计与查询优化。",
                "preset-ocean", start, end,
                t3, CourseStatus.ONGOING.name(), nowUtc.minusDays(20), null,
                List.of(),
                nonNullList(s1),
                nowUtc
        );

        // C3: T10002 兼任管理员授课
        created += ensureCourse(
                DEMO_C3_NO, "Java 程序设计", "软工1班", year, CourseTerm.FIRST.name(),
                "兼任管理员教师授课示例，验证教学与系统权限分离（演示课程 C3）。",
                "掌握面向对象设计与集合并发基础。",
                "preset-indigo", start, end,
                t2, CourseStatus.ONGOING.name(), nowUtc.minusDays(18), null,
                List.of(),
                nonNullList(s2),
                nowUtc
        );

        // C4: T10001 归档课程（只读与恢复验证）
        created += ensureCourse(
                DEMO_C4_NO, "数据结构", "计算机1班", year - 1, CourseTerm.SECOND.name(),
                "已归档历史课程，用于验证归档只读与恢复不复活旧码（演示课程 C4）。",
                "掌握线性表、树、图与基础算法分析。",
                "preset-slate", start.minusDays(180), start.minusDays(60),
                t1, CourseStatus.ARCHIVED.name(), nowUtc.minusDays(200), nowUtc.minusDays(50),
                List.of(),
                nonNullList(s1),
                nowUtc
        );

        reconcileC1Members(nowUtc);
        reconcileC2SharedMember();
        reconcileC4Members(nowUtc);

        log.info("Demo course initialization completed (createdCourses={}).", created);
        return created;
    }

    protected Course findExistingCourseByNo(String courseNo) {
        return courseMapper.selectOne(new LambdaQueryWrapper<Course>()
                .eq(Course::getCourseNo, courseNo)
                .last("LIMIT 1"));
    }

    private SysUser findUser(String username, UserType expectedType) {
        SysUser user = sysUserMapper.selectByNormalizedUsername(username.toLowerCase(java.util.Locale.ROOT));
        if (user == null || !"demo-seed".equals(user.getCreator()) || !expectedType.getCode().equals(user.getUserType())) {
            return null;
        }
        return user;
    }

    private int ensureCourse(String courseNo,
                             String name,
                             String className,
                             int academicYear,
                             String term,
                             String description,
                             String objective,
                             String coverKey,
                             LocalDate startDate,
                             LocalDate endDate,
                             SysUser owner,
                             String status,
                             LocalDateTime openedAt,
                             LocalDateTime archivedAt,
                             List<SysUser> collaborators,
                             List<SysUser> students,
                             LocalDateTime nowUtc) {
        Course existing = findExistingCourseByNo(courseNo);
        if (existing != null) {
            if (!DemoDataAccounts.DEMO_CREATOR.equals(existing.getCreator())) {
                log.warn("Skipping demo course seeding for non-demo course number {}", courseNo);
            }
            return 0;
        }
        String opId = UUID.randomUUID().toString();

        Course course = new Course();
        course.setCourseNo(courseNo);
        course.setName(name);
        course.setClassName(className);
        course.setAcademicYear(academicYear);
        course.setTerm(term);
        course.setDescription(description);
        course.setObjective(objective);
        course.setCoverKey(coverKey);
        course.setStartDate(startDate);
        course.setEndDate(endDate);
        course.setOwnerUserId(owner.getId());
        course.setStatus(status);
        course.setOpenedAt(openedAt);
        course.setArchivedAt(archivedAt);
        course.setLifecycleHistory("[]");
        course.setVersion(1);
        course.setCreator("demo-seed");
        course.setCreateTime(nowUtc);
        course.setUpdater("demo-seed");
        course.setUpdateTime(nowUtc);
        courseMapper.insertCourse(course);

        ensureMember(course.getId(), owner.getId(), owner.getId(),
                CourseMemberRole.TEACHER, CourseMemberJoinSource.COURSE_CREATE,
                CourseMemberEventType.COURSE_OWNER_INIT, CourseMemberEventSource.COURSE_CREATE,
                opId, openedAt != null ? openedAt : nowUtc);

        for (SysUser collab : collaborators) {
            ensureMember(course.getId(), collab.getId(), owner.getId(),
                    CourseMemberRole.TEACHER, CourseMemberJoinSource.TEACHER_ADD,
                    CourseMemberEventType.TEACHER_ADDED, CourseMemberEventSource.TEACHER_MANAGE,
                    UUID.randomUUID().toString(), openedAt != null ? openedAt : nowUtc);
        }

        for (SysUser student : students) {
            ensureMember(course.getId(), student.getId(), owner.getId(),
                    CourseMemberRole.STUDENT, CourseMemberJoinSource.STUDENT_SINGLE_ADD,
                    CourseMemberEventType.STUDENT_ADDED, CourseMemberEventSource.STUDENT_SINGLE_ADD,
                    UUID.randomUUID().toString(), openedAt != null ? openedAt : nowUtc);
        }
        return 1;
    }

    private void reconcileC1Members(LocalDateTime nowUtc) {
        Course c1 = findDemoCourseByNo(DEMO_C1_NO);
        if (c1 == null) {
            return;
        }
        SysUser owner = findUser("T10001", UserType.TEACHER);
        if (owner == null) {
            return;
        }
        LocalDateTime baseJoinAt = c1.getOpenedAt() != null ? c1.getOpenedAt() : nowUtc.minusDays(32);
        for (DemoDataAccounts.StudentAccount account : DemoDataAccounts.c1ExtraStudentAccounts()) {
            SysUser student = findUser(account.username(), UserType.STUDENT);
            if (student == null) {
                continue;
            }
            switch (account.username()) {
                case "2023001190" -> ensureRejoinedMember(c1, student, owner, nowUtc);
                case "2023001191" -> ensureLeftMember(c1, student, owner, baseJoinAt, nowUtc.minusDays(12));
                case "2023001192" -> ensureMember(c1.getId(), student.getId(), owner.getId(),
                        CourseMemberRole.STUDENT, CourseMemberJoinSource.STUDENT_SINGLE_ADD,
                        CourseMemberEventType.STUDENT_ADDED, CourseMemberEventSource.STUDENT_SINGLE_ADD,
                        UUID.randomUUID().toString(), nowUtc.minusDays(2));
                default -> ensureMember(c1.getId(), student.getId(), owner.getId(),
                        CourseMemberRole.STUDENT, CourseMemberJoinSource.STUDENT_SINGLE_ADD,
                        CourseMemberEventType.STUDENT_ADDED, CourseMemberEventSource.STUDENT_SINGLE_ADD,
                        UUID.randomUUID().toString(), baseJoinAt);
            }
        }
    }

    private void reconcileC2SharedMember() {
        Course c2 = findDemoCourseByNo(DEMO_C2_NO);
        SysUser owner = findUser("T10003", UserType.TEACHER);
        SysUser shared = findUser("2023001101", UserType.STUDENT);
        if (c2 == null || owner == null || shared == null) {
            return;
        }
        LocalDateTime joinAt = c2.getOpenedAt() != null ? c2.getOpenedAt() : c2.getCreateTime();
        ensureMember(c2.getId(), shared.getId(), owner.getId(),
                CourseMemberRole.STUDENT, CourseMemberJoinSource.STUDENT_SINGLE_ADD,
                CourseMemberEventType.STUDENT_ADDED, CourseMemberEventSource.STUDENT_SINGLE_ADD,
                UUID.randomUUID().toString(), joinAt);
    }

    private void reconcileC4Members(LocalDateTime nowUtc) {
        Course c4 = findDemoCourseByNo(DEMO_C4_NO);
        SysUser owner = findUser("T10001", UserType.TEACHER);
        if (c4 == null || owner == null) {
            return;
        }
        LocalDateTime joinAt = c4.getOpenedAt() != null ? c4.getOpenedAt() : nowUtc.minusDays(200);
        LocalDateTime archivedAt = c4.getArchivedAt() != null ? c4.getArchivedAt() : nowUtc.minusDays(50);
        for (String username : List.of(
                "0020231001", "2023001101", "2023001102", "2023001190", "2023001003")) {
            SysUser student = findUser(username, UserType.STUDENT);
            if (student == null) {
                continue;
            }
            ensureMember(c4.getId(), student.getId(), owner.getId(),
                    CourseMemberRole.STUDENT, CourseMemberJoinSource.STUDENT_SINGLE_ADD,
                    CourseMemberEventType.STUDENT_ADDED, CourseMemberEventSource.STUDENT_SINGLE_ADD,
                    UUID.randomUUID().toString(), joinAt);
        }
        SysUser leftStudent = findUser("2023001191", UserType.STUDENT);
        if (leftStudent != null) {
            ensureLeftMember(c4, leftStudent, owner, joinAt, archivedAt.minusDays(5));
        }
    }

    private Course findDemoCourseByNo(String courseNo) {
        Course course = findExistingCourseByNo(courseNo);
        if (course == null) {
            return null;
        }
        if (!DemoDataAccounts.DEMO_CREATOR.equals(course.getCreator())) {
            log.warn("Skipping demo course data for non-demo course number {}", courseNo);
            return null;
        }
        return course;
    }

    private void ensureRejoinedMember(Course course,
                                      SysUser student,
                                      SysUser owner,
                                      LocalDateTime nowUtc) {
        if (courseMemberMapper.selectMember(course.getId(), student.getId()) != null) {
            return;
        }
        LocalDateTime firstJoin = nowUtc.minusDays(32);
        LocalDateTime leftAt = nowUtc.minusDays(18);
        LocalDateTime rejoinAt = nowUtc.minusDays(10);
        CourseMember member = new CourseMember();
        member.setCourseId(course.getId());
        member.setUserId(student.getId());
        member.setMemberRole(CourseMemberRole.STUDENT.name());
        member.setMemberStatus(CourseMemberStatus.ACTIVE.name());
        member.setJoinedAt(rejoinAt);
        member.setJoinSource(CourseMemberJoinSource.STUDENT_SINGLE_ADD.name());
        courseMemberMapper.insertMember(member);

        insertMemberEvent(course.getId(), student.getId(), owner.getId(), null,
                CourseMemberEventType.STUDENT_ADDED.name(), CourseMemberStatus.ACTIVE.name(),
                CourseMemberEventSource.STUDENT_SINGLE_ADD.name(), firstJoin);
        insertMemberEvent(course.getId(), student.getId(), student.getId(),
                CourseMemberStatus.ACTIVE.name(), CourseMemberEventType.STUDENT_LEFT.name(),
                CourseMemberStatus.LEFT.name(), CourseMemberEventSource.SELF_LEAVE.name(), leftAt);
        insertMemberEvent(course.getId(), student.getId(), owner.getId(),
                CourseMemberStatus.LEFT.name(), CourseMemberEventType.STUDENT_RESTORED.name(),
                CourseMemberStatus.ACTIVE.name(), CourseMemberEventSource.STUDENT_SINGLE_ADD.name(), rejoinAt);
    }

    private void ensureLeftMember(Course course,
                                  SysUser student,
                                  SysUser owner,
                                  LocalDateTime joinedAt,
                                  LocalDateTime endedAt) {
        if (courseMemberMapper.selectMember(course.getId(), student.getId()) != null) {
            return;
        }
        CourseMember member = new CourseMember();
        member.setCourseId(course.getId());
        member.setUserId(student.getId());
        member.setMemberRole(CourseMemberRole.STUDENT.name());
        member.setMemberStatus(CourseMemberStatus.LEFT.name());
        member.setJoinedAt(joinedAt);
        member.setEndedAt(endedAt);
        member.setJoinSource(CourseMemberJoinSource.STUDENT_SINGLE_ADD.name());
        courseMemberMapper.insertMember(member);

        insertMemberEvent(course.getId(), student.getId(), owner.getId(), null,
                CourseMemberEventType.STUDENT_ADDED.name(), CourseMemberStatus.ACTIVE.name(),
                CourseMemberEventSource.STUDENT_SINGLE_ADD.name(), joinedAt);
        insertMemberEvent(course.getId(), student.getId(), student.getId(),
                CourseMemberStatus.ACTIVE.name(), CourseMemberEventType.STUDENT_LEFT.name(),
                CourseMemberStatus.LEFT.name(), CourseMemberEventSource.SELF_LEAVE.name(), endedAt);
    }

    private void insertMemberEvent(Long courseId,
                                   Long userId,
                                   Long actorUserId,
                                   String beforeStatus,
                                   String eventType,
                                   String afterStatus,
                                   String source,
                                   LocalDateTime occurredAt) {
        CourseMemberEvent event = new CourseMemberEvent();
        event.setCourseId(courseId);
        event.setUserId(userId);
        event.setActorUserId(actorUserId);
        event.setOperationId(UUID.randomUUID().toString());
        event.setEventType(eventType);
        event.setBeforeStatus(beforeStatus);
        event.setAfterStatus(afterStatus);
        event.setSource(source);
        event.setOccurredAt(occurredAt);
        courseMemberEventMapper.insertEvent(event);
    }

    private void ensureMember(Long courseId,
                              Long userId,
                              Long actorUserId,
                              CourseMemberRole role,
                              CourseMemberJoinSource joinSource,
                              CourseMemberEventType eventType,
                              CourseMemberEventSource eventSource,
                              String operationId,
                              LocalDateTime nowUtc) {
        if (courseMemberMapper.selectMember(courseId, userId) != null) {
            return;
        }
        CourseMember member = new CourseMember();
        member.setCourseId(courseId);
        member.setUserId(userId);
        member.setMemberRole(role.name());
        member.setMemberStatus(CourseMemberStatus.ACTIVE.name());
        member.setJoinedAt(nowUtc);
        member.setJoinSource(joinSource.name());
        courseMemberMapper.insertMember(member);

        insertMemberEvent(courseId, userId, actorUserId, null, eventType.name(),
                CourseMemberStatus.ACTIVE.name(), eventSource.name(), nowUtc);
    }

    private static List<SysUser> nonNullList(SysUser... items) {
        return java.util.Arrays.stream(items).filter(java.util.Objects::nonNull).toList();
    }
}
