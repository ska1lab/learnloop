package cn.learnloop.system.course.service.student;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.student.CourseStudentImportResultVO;
import cn.learnloop.system.course.domain.student.StudentLookupCandidateRow;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseStudentMemberMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.task.ICourseTaskAssignmentService;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import org.dhatim.fastexcel.Workbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseStudentImportServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");
    private static final HttpRequestMeta META = new HttpRequestMeta("127.0.0.1", "JUnit", "JUnit");

    @Mock private CourseMapper courseMapper;
    @Mock private CourseMemberEventMapper courseMemberEventMapper;
    @Mock private CourseStudentMemberMapper studentMemberMapper;
    @Mock private SysUserMapper sysUserMapper;
    @Mock private SysSessionMapper sysSessionMapper;
    @Mock private SysPermissionMapper sysPermissionMapper;
    @Mock private CourseAccessService courseAccessService;
    @Mock private ICourseTaskAssignmentService taskAssignmentService;
    @Mock private AuditLogService auditLogService;
    @Mock private PlatformTransactionManager transactionManager;

    private CourseStudentImportServiceImpl service;
    private LoginUser teacherActor;
    private Course ongoingCourse;
    private SysUser teacherUser;
    private CourseMember teacherMember;
    private SysSession validSession;

    @BeforeEach
    void setUp() {
        service = new CourseStudentImportServiceImpl(
                courseMapper, courseMemberEventMapper, studentMemberMapper,
                sysUserMapper, sysSessionMapper, sysPermissionMapper,
                courseAccessService, taskAssignmentService, auditLogService, transactionManager,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        setField(service, "maxFileBytes", 5L * 1024 * 1024);
        setField(service, "maxRows", 1000);
        setField(service, "maxUncompressedBytes", 64L * 1024 * 1024);

        teacherActor = new LoginUser();
        teacherActor.setUserId(10L);
        teacherActor.setSessionId(100L);
        teacherActor.setUserType("teacher");
        teacherActor.setClientType("Web");
        teacherActor.setRoles(Set.of("teacher"));
        teacherActor.setPermissions(Set.of());
        ongoingCourse = new Course();
        ongoingCourse.setId(50L);
        ongoingCourse.setCourseNo("LL-2026ABC123");
        ongoingCourse.setStatus(CourseStatus.ONGOING.name());

        teacherUser = user(10L, "T10001", "王老师", "teacher", "ENABLED");
        teacherMember = member(50L, 10L, "TEACHER", "ACTIVE");

        validSession = new SysSession();
        validSession.setId(100L);
        validSession.setUserId(10L);
        validSession.setExpiresAt(LocalDateTime.ofInstant(NOW.plusSeconds(3600), ZoneOffset.UTC));
    }

    @Test
    void classifiesMixedRowsWithPartialSuccessAndNeverAutoRestoresRemovedStudents() throws Exception {
        when(courseAccessService.requireAccess(eq(teacherActor), eq(50L), any(), eq(META), anyString()))
                .thenReturn(new CourseAccessContext(ongoingCourse, teacherMember, teacherUser, true));
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        byte[] xlsx = buildWorkbook(List.of(
                new String[]{"001001", "新同学"},     // row 2 -> SUCCESS (new)
                new String[]{"001002", "重入同学"},   // row 3 -> SUCCESS (LEFT -> ACTIVE)
                new String[]{"001001", "新同学"},     // row 4 -> SKIPPED DUPLICATE_IN_FILE
                new String[]{"001003", "在课同学"},   // row 5 -> SKIPPED ALREADY_ACTIVE
                new String[]{"001004", "被移同学"},   // row 6 -> SKIPPED PREVIOUSLY_REMOVED
                new String[]{"001005", "错姓名"},     // row 7 -> FAILED NAME_MISMATCH
                new String[]{"001006", "禁用同学"},   // row 8 -> FAILED USER_DISABLED
                new String[]{"T99999", "某教师"},     // row 9 -> FAILED USER_NOT_STUDENT
                new String[]{"009999", "不存在"}      // row 10 -> FAILED USER_NOT_FOUND
        ));

        List<StudentLookupCandidateRow> candidates = List.of(
                candidate(21L, "001001", "新同学", "student", "ENABLED"),
                candidate(22L, "001002", "重入同学", "student", "ENABLED"),
                candidate(23L, "001003", "在课同学", "student", "ENABLED"),
                candidate(24L, "001004", "被移同学", "student", "ENABLED"),
                candidate(25L, "001005", "真姓名", "student", "ENABLED"),
                candidate(26L, "001006", "禁用同学", "student", "DISABLED"),
                candidate(27L, "T99999", "某教师", "teacher", "ENABLED")
        );
        when(studentMemberMapper.selectStudentCandidatesByNormalizedUsernames(any())).thenReturn(candidates);

        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(teacherUser);
        when(sysUserMapper.selectByIdForUpdate(21L)).thenReturn(user(21L, "001001", "新同学", "student", "ENABLED"));
        when(sysUserMapper.selectByIdForUpdate(22L)).thenReturn(user(22L, "001002", "重入同学", "student", "ENABLED"));
        when(sysUserMapper.selectByIdForUpdate(23L)).thenReturn(user(23L, "001003", "在课同学", "student", "ENABLED"));
        when(sysUserMapper.selectByIdForUpdate(24L)).thenReturn(user(24L, "001004", "被移同学", "student", "ENABLED"));
        when(sysUserMapper.selectByIdForUpdate(25L)).thenReturn(user(25L, "001005", "真姓名", "student", "ENABLED"));
        when(sysUserMapper.selectByIdForUpdate(26L)).thenReturn(user(26L, "001006", "禁用同学", "student", "DISABLED"));
        when(sysUserMapper.selectByIdForUpdate(27L)).thenReturn(user(27L, "T99999", "某教师", "teacher", "ENABLED"));

        when(courseMapper.selectActiveByIdForUpdate(50L)).thenReturn(ongoingCourse);
        when(studentMemberMapper.selectMembersByCourseAndUserIdsForUpdate(eq(50L), any())).thenReturn(List.of(
                teacherMember,
                member(50L, 22L, "STUDENT", "LEFT"),
                member(50L, 23L, "STUDENT", "ACTIVE"),
                member(50L, 24L, "STUDENT", "REMOVED")
        ));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(validSession);
        when(sysPermissionMapper.selectPermissionCodesByUserId(10L)).thenReturn(List.of("course:member:import"));

        var file = new InMemoryMultipartFile(
                "file", "students.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsx
        );

        CourseStudentImportResultVO res = service.importStudents(teacherActor, 50L, file, META, "/api/web/courses/50/members/import");

        assertEquals(9, res.getTotal());
        assertEquals(2, res.getSuccessCount());
        assertEquals(3, res.getSkippedCount());
        assertEquals(4, res.getFailedCount());
        assertEquals(res.getTotal(), res.getSuccessCount() + res.getSkippedCount() + res.getFailedCount());
        assertEquals(7, res.getRows().size());

        verify(studentMemberMapper).upsertStudentMemberActive(eq(50L), eq(21L), any(), eq("STUDENT_IMPORT"));
        verify(studentMemberMapper).upsertStudentMemberActive(eq(50L), eq(22L), any(), eq("STUDENT_IMPORT"));
        verify(courseMemberEventMapper, times(2)).insertEvent(any());
        verify(auditLogService).recordInCurrentTx(
                eq(AuditEventType.COURSE_STUDENT_IMPORTED),
                eq(10L), eq(null), eq(100L), eq("Web"), eq("127.0.0.1"),
                eq(true), eq(null), any(Map.class)
        );

        assertEquals("DUPLICATE_IN_FILE", res.getRows().get(0).getReasonCode());
        assertEquals("ALREADY_ACTIVE", res.getRows().get(1).getReasonCode());
        assertEquals("PREVIOUSLY_REMOVED", res.getRows().get(2).getReasonCode());
        assertEquals("NAME_MISMATCH", res.getRows().get(3).getReasonCode());
        assertEquals("USER_DISABLED", res.getRows().get(4).getReasonCode());
        assertEquals("USER_NOT_STUDENT", res.getRows().get(5).getReasonCode());
        assertEquals("USER_NOT_FOUND", res.getRows().get(6).getReasonCode());
    }

    @Test
    void rejectsArchivedCourseBeforeParsingOrWriting() {
        Course archived = new Course();
        archived.setId(50L);
        archived.setStatus(CourseStatus.ARCHIVED.name());
        when(courseAccessService.requireAccess(eq(teacherActor), eq(50L), any(), eq(META), anyString()))
                .thenReturn(new CourseAccessContext(archived, teacherMember, teacherUser, true));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.importStudents(teacherActor, 50L, null, META, "/api/web/courses/50/members/import"));
        assertEquals(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED.code(), ex.getCode());
        verifyNoInteractions(transactionManager, studentMemberMapper, courseMemberEventMapper);
    }

    private static SysUser user(Long id, String username, String realName, String userType, String status) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setUsername(username);
        u.setRealName(realName);
        u.setUserType(userType);
        u.setStatus(status);
        u.setDeleted(false);
        return u;
    }

    private static CourseMember member(Long courseId, Long userId, String role, String status) {
        CourseMember m = new CourseMember();
        m.setCourseId(courseId);
        m.setUserId(userId);
        m.setMemberRole(role);
        m.setMemberStatus(status);
        return m;
    }

    private static StudentLookupCandidateRow candidate(Long id, String username, String realName, String userType, String status) {
        StudentLookupCandidateRow r = new StudentLookupCandidateRow();
        r.setUserId(id);
        r.setUsername(username);
        r.setRealName(realName);
        r.setUserType(userType);
        r.setStatus(status);
        r.setDeleted(false);
        return r;
    }

    private static void setField(Object target, String name, Object value) {
        try {
            Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(target, value);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static byte[] buildWorkbook(List<String[]> data) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Workbook book = new Workbook(out, "LearnLoop", "1.0")) {
            var sheet = book.newWorksheet("学生入课");
            sheet.value(0, 0, "学号");
            sheet.value(0, 1, "姓名");
            for (int i = 0; i < data.size(); i++) {
                sheet.value(i + 1, 0, data.get(i)[0]);
                sheet.value(i + 1, 1, data.get(i)[1]);
            }
        }
        return out.toByteArray();
    }
}
