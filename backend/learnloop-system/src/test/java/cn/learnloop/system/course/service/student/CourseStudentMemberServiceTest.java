package cn.learnloop.system.course.service.student;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.entity.CourseMemberEvent;
import cn.learnloop.system.course.domain.enums.CourseMemberEventType;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.student.CourseMemberAddBO;
import cn.learnloop.system.course.domain.student.CourseMemberItemVO;
import cn.learnloop.system.course.domain.student.CourseMemberLookupBO;
import cn.learnloop.system.course.domain.student.CourseMemberLookupVO;
import cn.learnloop.system.course.domain.student.CourseStudentMemberQueryRow;
import cn.learnloop.system.course.domain.student.StudentLookupCandidateRow;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseStudentMemberServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");
    private static final HttpRequestMeta META = new HttpRequestMeta("127.0.0.1", "JUnit", "JUnit");

    @Mock private CourseMapper courseMapper;
    @Mock private CourseMemberMapper courseMemberMapper;
    @Mock private CourseMemberEventMapper courseMemberEventMapper;
    @Mock private CourseStudentMemberMapper studentMemberMapper;
    @Mock private SysUserMapper sysUserMapper;
    @Mock private SysSessionMapper sysSessionMapper;
    @Mock private SysPermissionMapper sysPermissionMapper;
    @Mock private CourseAccessService courseAccessService;
    @Mock private CourseStudentLookupRateLimiter lookupRateLimiter;
    @Mock private ICourseTaskAssignmentService taskAssignmentService;
    @Mock private AuditLogService auditLogService;
    @Mock private PlatformTransactionManager transactionManager;

    private CourseStudentMemberServiceImpl service;

    private LoginUser teacherActor;
    private Course ongoingCourse;
    private SysUser teacherUser;
    private CourseMember teacherMember;
    private SysSession validSession;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new CourseStudentMemberServiceImpl(
                courseMapper, courseMemberMapper, courseMemberEventMapper, studentMemberMapper,
                sysUserMapper, sysSessionMapper, sysPermissionMapper, courseAccessService,
                lookupRateLimiter, taskAssignmentService, auditLogService, transactionManager, fixedClock
        );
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
        ongoingCourse.setOwnerUserId(10L);

        teacherUser = new SysUser();
        teacherUser.setId(10L);
        teacherUser.setUserType("teacher");
        teacherUser.setStatus("ENABLED");
        teacherUser.setDeleted(false);

        teacherMember = new CourseMember();
        teacherMember.setCourseId(50L);
        teacherMember.setUserId(10L);
        teacherMember.setMemberRole(CourseMemberRole.TEACHER.name());
        teacherMember.setMemberStatus(CourseMemberStatus.ACTIVE.name());

        validSession = new SysSession();
        validSession.setId(100L);
        validSession.setUserId(10L);
        validSession.setRevokedAt(null);
        validSession.setExpiresAt(LocalDateTime.ofInstant(NOW.plusSeconds(3600), ZoneOffset.UTC));
    }

    @Test
    void lookupPreservesLeadingZerosAndFlagsRemovedStudentForRestoreConfirm() {
        when(courseAccessService.requireAccess(eq(teacherActor), eq(50L), any(), eq(META), anyString()))
                .thenReturn(new CourseAccessContext(ongoingCourse, teacherMember, teacherUser, true));

        StudentLookupCandidateRow candidate = new StudentLookupCandidateRow();
        candidate.setUserId(5L);
        candidate.setUsername("001234");
        candidate.setRealName("张同学");
        candidate.setUserType("student");
        candidate.setStatus("ENABLED");
        candidate.setDeleted(false);
        candidate.setCollege("计算机学院");
        candidate.setMajor("软件工程");
        candidate.setClassName("软工1班");
        when(studentMemberMapper.selectStudentCandidateByNormalizedUsername("001234")).thenReturn(candidate);

        CourseMember removed = new CourseMember();
        removed.setCourseId(50L);
        removed.setUserId(5L);
        removed.setMemberRole(CourseMemberRole.STUDENT.name());
        removed.setMemberStatus(CourseMemberStatus.REMOVED.name());
        when(courseMemberMapper.selectMember(50L, 5L)).thenReturn(removed);

        CourseMemberLookupBO bo = new CourseMemberLookupBO();
        bo.setUsername("  001234  ");
        bo.setMemberRole("STUDENT");

        CourseMemberLookupVO vo = service.lookupStudent(teacherActor, 50L, bo, META, "/api/web/courses/50/members/lookup");

        verify(lookupRateLimiter).checkAndIncrement(10L);
        assertEquals("001234", vo.getUsername());
        assertEquals("REMOVED", vo.getCurrentMemberStatus());
        assertTrue(vo.isRequiresRestoreConfirm());
        assertEquals("软工1班", vo.getClassName());
    }

    @Test
    void lookupRejectsDisabledOrWrongRoleAndAuditsIndependently() {
        when(courseAccessService.requireAccess(eq(teacherActor), eq(50L), any(), eq(META), anyString()))
                .thenReturn(new CourseAccessContext(ongoingCourse, teacherMember, teacherUser, true));

        StudentLookupCandidateRow disabled = new StudentLookupCandidateRow();
        disabled.setUserId(6L);
        disabled.setUsername("009999");
        disabled.setUserType("student");
        disabled.setStatus("DISABLED");
        disabled.setDeleted(false);
        when(studentMemberMapper.selectStudentCandidateByNormalizedUsername("009999")).thenReturn(disabled);

        CourseMemberLookupBO bo = new CourseMemberLookupBO();
        bo.setUsername("009999");
        bo.setMemberRole("STUDENT");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.lookupStudent(teacherActor, 50L, bo, META, "/api/web/courses/50/members/lookup"));
        assertEquals(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET.code(), ex.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.COURSE_MEMBER_LOOKUP_DENIED),
                eq(10L), eq(null), eq(100L), eq("Web"), eq("127.0.0.1"),
                eq(false), eq("CANDIDATE_NOT_ELIGIBLE"), any()
        );
    }

    @Test
    void addOrRestoreLocksUsersInAscendingIdOrderAndRequiresConfirmForRemovedStudent() {
        TransactionStatus txStatus = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);

        // targetId (5) < actorId (10) to verify ascending lock order
        SysUser studentUser = new SysUser();
        studentUser.setId(5L);
        studentUser.setUsername("001234");
        studentUser.setRealName("张同学");
        studentUser.setUserType("student");
        studentUser.setStatus("ENABLED");
        studentUser.setDeleted(false);

        CourseMember removed = new CourseMember();
        removed.setCourseId(50L);
        removed.setUserId(5L);
        removed.setMemberRole(CourseMemberRole.STUDENT.name());
        removed.setMemberStatus(CourseMemberStatus.REMOVED.name());

        when(sysUserMapper.selectByIdForUpdate(5L)).thenReturn(studentUser);
        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(teacherUser);
        when(courseMapper.selectActiveByIdForUpdate(50L)).thenReturn(ongoingCourse);
        when(studentMemberMapper.selectMembersByCourseAndUserIdsForUpdate(eq(50L), any()))
                .thenReturn(List.of(removed, teacherMember));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(validSession);
        when(sysPermissionMapper.selectPermissionCodesByUserId(10L)).thenReturn(List.of("course:member:add"));

        CourseMemberAddBO unconfirmed = new CourseMemberAddBO();
        unconfirmed.setUserId("5");
        unconfirmed.setUsername("001234");
        unconfirmed.setMemberRole("STUDENT");
        unconfirmed.setConfirmRestore(false);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.addOrRestoreStudent(teacherActor, 50L, unconfirmed, META, "/api/web/courses/50/members"));
        assertEquals(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET.code(), ex.getCode());
        verify(studentMemberMapper, never()).upsertStudentMemberActive(anyLong(), anyLong(), any(), anyString());

        InOrder lockOrder = inOrder(sysUserMapper, courseMapper, studentMemberMapper, sysSessionMapper);
        lockOrder.verify(sysUserMapper).selectByIdForUpdate(5L);
        lockOrder.verify(sysUserMapper).selectByIdForUpdate(10L);
        lockOrder.verify(courseMapper).selectActiveByIdForUpdate(50L);
        lockOrder.verify(studentMemberMapper).selectMembersByCourseAndUserIdsForUpdate(eq(50L), any());
        lockOrder.verify(sysSessionMapper).selectByIdForUpdate(100L);

        // Now confirm restore -> writes STUDENT_RESTORED event and normal audit
        CourseStudentMemberQueryRow detailRow = new CourseStudentMemberQueryRow();
        detailRow.setUserId(5L);
        detailRow.setUsername("001234");
        detailRow.setRealName("张同学");
        detailRow.setUserStatus("ENABLED");
        detailRow.setMemberRole("STUDENT");
        detailRow.setMemberStatus("ACTIVE");
        detailRow.setOwnerUserId(10L);
        detailRow.setJoinedAt(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        detailRow.setJoinSource("STUDENT_SINGLE_ADD");
        when(studentMemberMapper.selectStudentMemberDetailRow(50L, 5L)).thenReturn(detailRow);

        CourseMemberAddBO confirmed = new CourseMemberAddBO();
        confirmed.setUserId("5");
        confirmed.setUsername("001234");
        confirmed.setMemberRole("STUDENT");
        confirmed.setConfirmRestore(true);

        CourseMemberItemVO result = service.addOrRestoreStudent(teacherActor, 50L, confirmed, META, "/api/web/courses/50/members");
        assertEquals("001234", result.getUsername());
        assertEquals("ACTIVE", result.getMemberStatus());
        assertFalse(result.isOwner());

        ArgumentCaptor<CourseMemberEvent> evtCaptor = ArgumentCaptor.forClass(CourseMemberEvent.class);
        verify(courseMemberEventMapper).insertEvent(evtCaptor.capture());
        assertEquals(CourseMemberEventType.STUDENT_RESTORED.name(), evtCaptor.getValue().getEventType());
        assertEquals("REMOVED", evtCaptor.getValue().getBeforeStatus());
        assertEquals("ACTIVE", evtCaptor.getValue().getAfterStatus());
        verify(auditLogService).recordInCurrentTx(
                eq(AuditEventType.COURSE_STUDENT_ADDED),
                eq(10L), eq(5L), eq(100L), eq("Web"), eq("127.0.0.1"),
                eq(true), eq(null), any()
        );
    }

    @Test
    void removeStudentAllowsDisabledStudentAndEnqueuesOutboxCompensation() {
        TransactionStatus txStatus = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);

        SysUser disabledStudent = new SysUser();
        disabledStudent.setId(20L);
        disabledStudent.setUsername("005678");
        disabledStudent.setUserType("student");
        disabledStudent.setStatus("DISABLED");
        disabledStudent.setDeleted(false);

        CourseMember activeStudent = new CourseMember();
        activeStudent.setCourseId(50L);
        activeStudent.setUserId(20L);
        activeStudent.setMemberRole(CourseMemberRole.STUDENT.name());
        activeStudent.setMemberStatus(CourseMemberStatus.ACTIVE.name());

        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(teacherUser);
        when(sysUserMapper.selectByIdForUpdate(20L)).thenReturn(disabledStudent);
        when(courseMapper.selectActiveByIdForUpdate(50L)).thenReturn(ongoingCourse);
        when(studentMemberMapper.selectMembersByCourseAndUserIdsForUpdate(eq(50L), any()))
                .thenReturn(List.of(teacherMember, activeStudent));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(validSession);
        when(sysPermissionMapper.selectPermissionCodesByUserId(10L)).thenReturn(List.of("course:member:remove"));
        when(studentMemberMapper.updateStudentMemberStatus(eq(50L), eq(20L), eq("ACTIVE"), eq("REMOVED"), any()))
                .thenReturn(1);

        service.removeStudent(teacherActor, 50L, 20L, META, "/api/web/courses/50/members/20");

        verify(courseMemberEventMapper).insertEvent(any());
        verify(auditLogService).enqueueOutboxInCurrentTx(
                eq(AuditEventType.COURSE_STUDENT_REMOVED),
                eq(10L), eq(20L), eq(100L), eq("Web"), eq("127.0.0.1"),
                eq(true), eq(null), any()
        );
        verify(auditLogService).scheduleOutboxFlushAfterCommit(10);
        verify(auditLogService, never()).recordInCurrentTx(any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any());
    }

    @Test
    void selfTargetAddAndRemoveReturn200102InsteadOfIllegalArgumentException() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(teacherUser);
        when(courseMapper.selectActiveByIdForUpdate(50L)).thenReturn(ongoingCourse);
        when(studentMemberMapper.selectMembersByCourseAndUserIdsForUpdate(eq(50L), any()))
                .thenReturn(List.of(teacherMember));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(validSession);
        when(sysPermissionMapper.selectPermissionCodesByUserId(10L))
                .thenReturn(List.of("course:member:add", "course:member:remove"));

        CourseMemberAddBO selfAdd = new CourseMemberAddBO();
        selfAdd.setUserId("10");
        selfAdd.setUsername("T10001");
        selfAdd.setMemberRole("STUDENT");
        ServiceException addEx = assertThrows(ServiceException.class,
                () -> service.addOrRestoreStudent(teacherActor, 50L, selfAdd, META, "/api/web/courses/50/members"));
        assertEquals(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET.code(), addEx.getCode());

        ServiceException removeEx = assertThrows(ServiceException.class,
                () -> service.removeStudent(teacherActor, 50L, 10L, META, "/api/web/courses/50/members/10"));
        assertEquals(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET.code(), removeEx.getCode());
    }
}
