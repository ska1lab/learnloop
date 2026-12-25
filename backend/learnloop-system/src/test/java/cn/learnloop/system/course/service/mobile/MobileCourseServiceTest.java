package cn.learnloop.system.course.service.mobile;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.mobile.MobileCourseDetailVO;
import cn.learnloop.system.course.domain.mobile.MobileCoursePageQueryBO;
import cn.learnloop.system.course.domain.mobile.MobileCourseQueryRow;
import cn.learnloop.system.course.domain.mobile.MobileCourseTeacherRow;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseStudentMemberMapper;
import cn.learnloop.system.course.mapper.MobileCourseMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MobileCourseServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");
    private static final HttpRequestMeta META = new HttpRequestMeta("127.0.0.1", "JUnit", "JUnit");

    @Mock private MobileCourseMapper mobileCourseMapper;
    @Mock private CourseStudentMemberMapper studentMemberMapper;
    @Mock private CourseMemberEventMapper courseMemberEventMapper;
    @Mock private SysUserMapper sysUserMapper;
    @Mock private CourseAccessService courseAccessService;
    @Mock private AuditLogService auditLogService;
    @Mock private PlatformTransactionManager transactionManager;

    private MobileCourseServiceImpl service;
    private LoginUser studentActor;
    private SysUser studentUser;
    private CourseMember studentMember;

    @BeforeEach
    void setUp() {
        service = new MobileCourseServiceImpl(
                mobileCourseMapper, studentMemberMapper, courseMemberEventMapper,
                sysUserMapper, courseAccessService, auditLogService, transactionManager,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        studentActor = new LoginUser();
        studentActor.setUserId(30L);
        studentActor.setSessionId(300L);
        studentActor.setUserType("student");
        studentActor.setClientType("Mobile");
        studentActor.setRoles(Set.of("student"));
        studentActor.setPermissions(Set.of());
        studentUser = new SysUser();
        studentUser.setId(30L);
        studentUser.setUserType("student");
        studentUser.setStatus("ENABLED");
        studentUser.setDeleted(false);

        studentMember = new CourseMember();
        studentMember.setCourseId(50L);
        studentMember.setUserId(30L);
        studentMember.setMemberRole(CourseMemberRole.STUDENT.name());
        studentMember.setMemberStatus(CourseMemberStatus.ACTIVE.name());
    }

    @Test
    void preparingCourseReturns403WithAuditInsteadOfLeakingStatus() {
        Course preparing = new Course();
        preparing.setId(50L);
        preparing.setCourseNo("LL-2026PREP");
        preparing.setStatus(CourseStatus.PREPARING.name());
        when(courseAccessService.requireAccess(eq(studentActor), eq(50L), any(), eq(META), anyString()))
                .thenReturn(new CourseAccessContext(preparing, studentMember, studentUser, false));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.getMyCourseDetail(studentActor, 50L, META, "/api/mobile/courses/50"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verify(courseAccessService).recordAccessDenied(
                eq(studentActor), eq(50L), eq("LL-2026PREP"), eq("QUERY_MY_COURSE"),
                eq(CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE), eq(META), anyString(), eq(null)
        );
    }

    @Test
    void pageMyCoursesRejectsPreparingFilter() {
        when(sysUserMapper.selectById(30L)).thenReturn(studentUser);
        MobileCoursePageQueryBO query = new MobileCoursePageQueryBO();
        query.setStatus("PREPARING");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.pageMyCourses(studentActor, query, META, "/api/mobile/courses"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex.getCode());
    }

    @Test
    void ongoingCourseDetailExposesTeachersOnlyAndAllowsLeaveWithOutbox() {
        Course ongoing = new Course();
        ongoing.setId(50L);
        ongoing.setCourseNo("LL-2026ONGO");
        ongoing.setStatus(CourseStatus.ONGOING.name());
        when(courseAccessService.requireAccess(eq(studentActor), eq(50L), any(), eq(META), anyString()))
                .thenReturn(new CourseAccessContext(ongoing, studentMember, studentUser, false));

        MobileCourseQueryRow row = new MobileCourseQueryRow();
        row.setId(50L);
        row.setCourseNo("LL-2026ONGO");
        row.setName("数据库原理");
        row.setClassName("软件1班");
        row.setAcademicYear(2026);
        row.setTerm("FIRST");
        row.setStatus("ONGOING");
        row.setOwnerUserId(10L);
        row.setOwnerUsername("T10001");
        row.setOwnerRealName("王老师");
        row.setJoinedAt(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        row.setUpdateTime(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        when(mobileCourseMapper.selectMobileCourseDetailRow(50L, 30L)).thenReturn(row);

        MobileCourseTeacherRow ownerRow = new MobileCourseTeacherRow();
        ownerRow.setUserId(10L);
        ownerRow.setUsername("T10001");
        ownerRow.setRealName("王老师");
        ownerRow.setCollege("计算机学院");
        ownerRow.setProfessionalTitle("教授");
        ownerRow.setOwnerUserId(10L);
        when(mobileCourseMapper.selectCourseTeachers(50L)).thenReturn(List.of(ownerRow));

        MobileCourseDetailVO detail = service.getMyCourseDetail(studentActor, 50L, META, "/api/mobile/courses/50");
        assertTrue(detail.isCanLeave());
        assertFalse(detail.isReadOnly());
        assertEquals(1, detail.getTeachers().size());
        assertTrue(detail.getTeachers().get(0).isOwner());

        // Leave ongoing course -> LEFT + outbox compensation
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(courseAccessService.lockAndRequireAccessInTx(eq(studentActor), eq(50L), any(), eq("course:member:leave"), eq(META), anyString()))
                .thenReturn(new CourseAccessContext(ongoing, studentMember, studentUser, false));
        when(studentMemberMapper.updateStudentMemberStatus(eq(50L), eq(30L), eq("ACTIVE"), eq("LEFT"), any()))
                .thenReturn(1);

        service.leaveCourse(studentActor, 50L, META, "/api/mobile/courses/50/leave");

        verify(courseMemberEventMapper).insertEvent(any());
        verify(auditLogService).enqueueOutboxInCurrentTx(
                eq(AuditEventType.COURSE_STUDENT_LEFT),
                eq(30L), eq(30L), eq(300L), eq("Mobile"), eq("127.0.0.1"),
                eq(true), eq(null), any()
        );
        verify(auditLogService).scheduleOutboxFlushAfterCommit(10);
    }

    @Test
    void leaveArchivedCourseThrows200002AndPreparingThrows403() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        Course archived = new Course();
        archived.setId(50L);
        archived.setStatus(CourseStatus.ARCHIVED.name());
        when(courseAccessService.lockAndRequireAccessInTx(eq(studentActor), eq(50L), any(), eq("course:member:leave"), eq(META), anyString()))
                .thenReturn(new CourseAccessContext(archived, studentMember, studentUser, false));

        ServiceException archEx = assertThrows(ServiceException.class,
                () -> service.leaveCourse(studentActor, 50L, META, "/api/mobile/courses/50/leave"));
        assertEquals(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED.code(), archEx.getCode());

        Course preparing = new Course();
        preparing.setId(51L);
        preparing.setCourseNo("LL-2026P51");
        preparing.setStatus(CourseStatus.PREPARING.name());
        when(courseAccessService.lockAndRequireAccessInTx(eq(studentActor), eq(51L), any(), eq("course:member:leave"), eq(META), anyString()))
                .thenReturn(new CourseAccessContext(preparing, studentMember, studentUser, false));

        ServiceException prepEx = assertThrows(ServiceException.class,
                () -> service.leaveCourse(studentActor, 51L, META, "/api/mobile/courses/51/leave"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), prepEx.getCode());
        verify(courseAccessService).recordAccessDenied(any(CourseAccessDeniedInTxException.class));
    }
}
