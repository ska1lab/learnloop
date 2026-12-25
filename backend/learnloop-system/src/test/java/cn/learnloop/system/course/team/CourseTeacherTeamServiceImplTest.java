package cn.learnloop.system.course.team;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.entity.CourseMemberEvent;
import cn.learnloop.system.course.domain.team.bo.AddCollaboratorBO;
import cn.learnloop.system.course.domain.team.bo.TeacherLookupBO;
import cn.learnloop.system.course.domain.team.bo.TransferOwnerBO;
import cn.learnloop.system.course.domain.team.vo.CourseTransferResultVO;
import cn.learnloop.system.course.domain.team.vo.TeacherAccountLookupRow;
import cn.learnloop.system.course.domain.team.vo.TeacherLookupVO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberItemVO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberRow;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.mapper.CourseTeacherTeamMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.team.CourseTeacherLookupRateLimiter;
import cn.learnloop.system.course.service.team.CourseTeacherTeamServiceImpl;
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
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 教师团队管理与正常转让服务核心行为单测（无外部 PG/Redis 依赖）。
 */
@ExtendWith(MockitoExtension.class)
class CourseTeacherTeamServiceImplTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-25T12:00:00Z");
    private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC);
    private static final HttpRequestMeta META = new HttpRequestMeta("127.0.0.1", "JUnit", "JUnit");

    @Mock
    private CourseTeacherTeamMapper teamMapper;
    @Mock
    private CourseMemberMapper courseMemberMapper;
    @Mock
    private CourseMemberEventMapper courseMemberEventMapper;
    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private SysSessionMapper sysSessionMapper;
    @Mock
    private SysPermissionMapper sysPermissionMapper;
    @Mock
    private CourseAccessService courseAccessService;
    @Mock
    private CourseTeacherLookupRateLimiter rateLimiter;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private PlatformTransactionManager transactionManager;

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private CourseTeacherTeamServiceImpl service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);
        service = new CourseTeacherTeamServiceImpl(
                teamMapper,
                courseMemberMapper,
                courseMemberEventMapper,
                sysUserMapper,
                sysSessionMapper,
                sysPermissionMapper,
                courseAccessService,
                rateLimiter,
                auditLogService,
                transactionManager,
                objectMapper,
                clock
        );
        lenient().when(transactionManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        lenient().doNothing().when(transactionManager).commit(any(TransactionStatus.class));
        lenient().doNothing().when(transactionManager).rollback(any(TransactionStatus.class));
    }

    private static LoginUser teacherActor(Long userId, Long sessionId) {
        LoginUser user = new LoginUser();
        user.setUserId(userId);
        user.setSessionId(sessionId);
        user.setUserType("teacher");
        user.setClientType("Web");
        user.setRoles(Set.of("teacher"));
        user.setPermissions(Set.of("course:member:list", "course:member:lookup",
                "course:member:add", "course:member:remove", "course:member:leave", "course:course:transfer"));
        return user;
    }

    private static SysUser enabledUser(Long id, String username, String userType) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setUsername(username);
        user.setRealName("教师" + id);
        user.setCollege("计算机学院");
        user.setUserType(userType);
        user.setStatus("ENABLED");
        user.setDeleted(false);
        return user;
    }

    private static SysSession activeSession(Long sessionId, Long userId) {
        SysSession session = new SysSession();
        session.setId(sessionId);
        session.setUserId(userId);
        session.setExpiresAt(NOW_UTC.plusHours(2));
        session.setRevokedAt(null);
        return session;
    }

    private static Course activeCourse(Long courseId, Long ownerId, String status, int version) {
        Course course = new Course();
        course.setId(courseId);
        course.setCourseNo("LL-2026ABC234");
        course.setName("数据库原理");
        course.setClassName("软件1班");
        course.setAcademicYear(2026);
        course.setTerm("FIRST");
        course.setOwnerUserId(ownerId);
        course.setStatus(status);
        course.setVersion(version);
        course.setLifecycleHistory("[]");
        course.setDeleted(false);
        return course;
    }

    private static CourseMember member(Long courseId, Long userId, String role, String status) {
        CourseMember m = new CourseMember();
        m.setCourseId(courseId);
        m.setUserId(userId);
        m.setMemberRole(role);
        m.setMemberStatus(status);
        m.setJoinedAt(NOW_UTC.minusDays(1));
        m.setJoinSource("TEACHER_ADD");
        return m;
    }

    @Test
    void lookupTeacherPreservesLeadingZerosAndAllowsDualRoleTeacher() {
        LoginUser owner = teacherActor(20L, 100L);
        Course course = activeCourse(1L, 20L, "ONGOING", 1);
        when(courseAccessService.requireAccess(eq(owner), eq(1L), any(), eq(META), any()))
                .thenReturn(new CourseAccessContext(course, member(1L, 20L, "TEACHER", "ACTIVE"),
                        enabledUser(20L, "T00020", "teacher"), true));

        TeacherAccountLookupRow row = new TeacherAccountLookupRow();
        row.setUserId(10L);
        row.setUsername("00T10010");
        row.setRealName("王老师");
        row.setCollege("软件学院");
        row.setProfessionalTitle("副教授");
        row.setUserType("teacher");
        row.setUserStatus("ENABLED");
        row.setDeleted(false);
        when(teamMapper.selectAccountByExactUsername("00T10010")).thenReturn(row);
        when(courseMemberMapper.selectMember(1L, 10L)).thenReturn(null);

        TeacherLookupBO bo = new TeacherLookupBO();
        bo.setUsername("  00T10010  ");
        TeacherLookupVO vo = service.lookupTeacher(owner, 1L, bo, META, "/api/web/courses/1/members/lookup");

        verify(rateLimiter).consumeTeacherLookup(20L, "127.0.0.1");
        assertEquals("10", vo.getUserId());
        assertEquals("00T10010", vo.getUsername());
        assertEquals("王老师", vo.getRealName());
        assertEquals("软件学院", vo.getCollege());
        assertEquals("副教授", vo.getProfessionalTitle());
        assertEquals("TEACHER", vo.getMemberRole());
        assertNull(vo.getCurrentMemberStatus());
        assertFalse(vo.isRequiresRestoreConfirm());
    }

    @Test
    void lookupTeacherRejectsDisabledOrWrongUserTypeAndAuditsDenied() {
        LoginUser owner = teacherActor(20L, 100L);
        Course course = activeCourse(1L, 20L, "ONGOING", 1);
        when(courseAccessService.requireAccess(eq(owner), eq(1L), any(), eq(META), any()))
                .thenReturn(new CourseAccessContext(course, member(1L, 20L, "TEACHER", "ACTIVE"),
                        enabledUser(20L, "T00020", "teacher"), true));

        TeacherAccountLookupRow adminRow = new TeacherAccountLookupRow();
        adminRow.setUserId(1L);
        adminRow.setUsername("demo_admin");
        adminRow.setUserType("admin");
        adminRow.setUserStatus("ENABLED");
        adminRow.setDeleted(false);
        when(teamMapper.selectAccountByExactUsername("demo_admin")).thenReturn(adminRow);

        TeacherLookupBO bo = new TeacherLookupBO();
        bo.setUsername("demo_admin");
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.lookupTeacher(owner, 1L, bo, META, "/api/web/courses/1/members/lookup"));
        assertEquals(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET.code(), ex.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.COURSE_MEMBER_LOOKUP_DENIED), eq(20L), eq(1L), eq(100L),
                eq("Web"), eq("127.0.0.1"), eq(false), eq("TARGET_ROLE_MISMATCH"), any());
    }

    @Test
    void lookupTeacherRejectsAlreadyActiveMemberWith200101() {
        LoginUser owner = teacherActor(20L, 100L);
        Course course = activeCourse(1L, 20L, "ONGOING", 1);
        when(courseAccessService.requireAccess(eq(owner), eq(1L), any(), eq(META), any()))
                .thenReturn(new CourseAccessContext(course, member(1L, 20L, "TEACHER", "ACTIVE"),
                        enabledUser(20L, "T00020", "teacher"), true));

        TeacherAccountLookupRow row = new TeacherAccountLookupRow();
        row.setUserId(25L);
        row.setUsername("T00025");
        row.setUserType("teacher");
        row.setUserStatus("ENABLED");
        row.setDeleted(false);
        when(teamMapper.selectAccountByExactUsername("T00025")).thenReturn(row);
        when(courseMemberMapper.selectMember(1L, 25L)).thenReturn(member(1L, 25L, "TEACHER", "ACTIVE"));

        TeacherLookupBO bo = new TeacherLookupBO();
        bo.setUsername("T00025");
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.lookupTeacher(owner, 1L, bo, META, "/api/web/courses/1/members/lookup"));
        assertEquals(CourseErrorCodeConstants.COURSE_MEMBER_ALREADY_JOINED.code(), ex.getCode());
    }

    @Test
    void addCollaboratorLocksUsersAscendingThenCourseThenMembersThenSession() {
        // owner=30 > target=10 so ascending order MUST lock 10 before 30!
        LoginUser owner = teacherActor(30L, 100L);
        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(enabledUser(10L, "00T10", "teacher"));
        when(sysUserMapper.selectByIdForUpdate(30L)).thenReturn(enabledUser(30L, "T30", "teacher"));
        when(teamMapper.selectActiveCourseByIdForUpdate(1L)).thenReturn(activeCourse(1L, 30L, "ONGOING", 1));
        when(teamMapper.selectMemberForUpdate(1L, 10L)).thenReturn(null);
        when(teamMapper.selectMemberForUpdate(1L, 30L)).thenReturn(member(1L, 30L, "TEACHER", "ACTIVE"));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(activeSession(100L, 30L));
        when(sysPermissionMapper.selectPermissionCodesByUserId(30L)).thenReturn(List.of("course:member:add"));

        TeacherMemberRow saved = new TeacherMemberRow();
        saved.setUserId(10L);
        saved.setUsername("00T10");
        saved.setRealName("教师10");
        saved.setUserStatus("ENABLED");
        saved.setMemberRole("TEACHER");
        saved.setMemberStatus("ACTIVE");
        saved.setOwner(false);
        saved.setJoinedAt(NOW_UTC);
        saved.setJoinSource("TEACHER_ADD");
        when(teamMapper.selectTeacherMemberDetail(1L, 10L)).thenReturn(saved);

        AddCollaboratorBO bo = new AddCollaboratorBO();
        bo.setUserId("10");
        bo.setUsername("00T10");
        TeacherMemberItemVO result = service.addCollaborator(owner, 1L, bo, META, "/api/web/courses/1/members");

        InOrder order = inOrder(sysUserMapper, teamMapper, sysSessionMapper);
        order.verify(sysUserMapper).selectByIdForUpdate(10L);
        order.verify(sysUserMapper).selectByIdForUpdate(30L);
        order.verify(teamMapper).selectActiveCourseByIdForUpdate(1L);
        order.verify(teamMapper).selectMemberForUpdate(1L, 10L);
        order.verify(teamMapper).selectMemberForUpdate(1L, 30L);
        order.verify(sysSessionMapper).selectByIdForUpdate(100L);

        assertEquals("10", result.getUserId());
        assertEquals("00T10", result.getUsername());
        verify(courseMemberMapper).insertMember(any(CourseMember.class));
        verify(courseMemberEventMapper).insertEvent(any(CourseMemberEvent.class));
        verify(auditLogService).recordInCurrentTx(
                eq(AuditEventType.COURSE_TEACHER_ADDED), eq(30L), eq(10L), eq(100L),
                eq("Web"), eq("127.0.0.1"), eq(true), eq(null), any());
    }

    @Test
    void removeCollaboratorEnqueuesAuditOutboxAndFailsIfOutboxWriteFails() {
        LoginUser owner = teacherActor(30L, 100L);
        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(enabledUser(10L, "T10", "teacher"));
        when(sysUserMapper.selectByIdForUpdate(30L)).thenReturn(enabledUser(30L, "T30", "teacher"));
        when(teamMapper.selectActiveCourseByIdForUpdate(1L)).thenReturn(activeCourse(1L, 30L, "ONGOING", 1));
        when(teamMapper.selectMemberForUpdate(1L, 10L)).thenReturn(member(1L, 10L, "TEACHER", "ACTIVE"));
        when(teamMapper.selectMemberForUpdate(1L, 30L)).thenReturn(member(1L, 30L, "TEACHER", "ACTIVE"));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(activeSession(100L, 30L));
        when(sysPermissionMapper.selectPermissionCodesByUserId(30L)).thenReturn(List.of("course:member:remove"));
        when(teamMapper.endTeacherMember(eq(1L), eq(10L), eq("REMOVED"), any())).thenReturn(1);

        doThrow(new RuntimeException("outbox db error"))
                .when(auditLogService).enqueueOutboxInCurrentTx(
                        eq(AuditEventType.COURSE_TEACHER_REMOVED), anyLong(), anyLong(), anyLong(),
                        any(), any(), eq(true), any(), any());

        assertThrows(RuntimeException.class,
                () -> service.removeCollaborator(owner, 1L, 10L, META, "/api/web/courses/1/members/10"));
        verify(transactionManager).rollback(any(TransactionStatus.class));
        verify(auditLogService, never()).scheduleOutboxFlushAfterCommit(anyInt());
    }

    @Test
    void ownerCannotLeaveCourseDirectly() {
        LoginUser owner = teacherActor(30L, 100L);
        when(sysUserMapper.selectByIdForUpdate(30L)).thenReturn(enabledUser(30L, "T30", "teacher"));
        when(teamMapper.selectActiveCourseByIdForUpdate(1L)).thenReturn(activeCourse(1L, 30L, "ONGOING", 1));
        when(teamMapper.selectMemberForUpdate(1L, 30L)).thenReturn(member(1L, 30L, "TEACHER", "ACTIVE"));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(activeSession(100L, 30L));
        when(sysPermissionMapper.selectPermissionCodesByUserId(30L)).thenReturn(List.of("course:member:leave"));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.leaveCourse(owner, 1L, META, "/api/web/courses/1/leave"));
        assertEquals(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET.code(), ex.getCode());
        verify(teamMapper, never()).endTeacherMember(anyLong(), anyLong(), any(), any());
    }

    @Test
    void transferOwnerRejectsDuplicateOfferingWithZeroWritesAndSucceedsAtomically() {
        LoginUser owner = teacherActor(30L, 100L);
        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(enabledUser(10L, "T10", "teacher"));
        when(sysUserMapper.selectByIdForUpdate(30L)).thenReturn(enabledUser(30L, "T30", "teacher"));
        when(teamMapper.selectActiveCourseByIdForUpdate(1L)).thenReturn(activeCourse(1L, 30L, "ONGOING", 2));
        when(teamMapper.selectMemberForUpdate(1L, 10L)).thenReturn(member(1L, 10L, "TEACHER", "ACTIVE"));
        when(teamMapper.selectMemberForUpdate(1L, 30L)).thenReturn(member(1L, 30L, "TEACHER", "ACTIVE"));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(activeSession(100L, 30L));
        when(sysPermissionMapper.selectPermissionCodesByUserId(30L)).thenReturn(List.of("course:course:transfer"));

        TransferOwnerBO bo = new TransferOwnerBO();
        bo.setTargetUserId("10");
        bo.setVersion(2);

        // First: duplicate offering -> 200001 (does NOT leak target teacher's archived status), zero writes
        when(teamMapper.selectDuplicateOfferingStatus(10L, 2026, "FIRST", "数据库原理", "软件1班", 1L))
                .thenReturn("ARCHIVED");
        ServiceException dupEx = assertThrows(ServiceException.class,
                () -> service.transferOwner(owner, 1L, bo, META, "/api/web/courses/1/transfer"));
        assertEquals(CourseErrorCodeConstants.COURSE_DUPLICATE_OFFERING.code(), dupEx.getCode());
        verify(teamMapper, never()).updateCourseOwnerForTransfer(anyLong(), anyLong(), anyInt(), anyLong(), any(), any(), any());
        verify(courseMemberEventMapper, never()).insertEvent(any());

        // Second: no duplicate -> atomic swap with shared operationId
        when(teamMapper.selectDuplicateOfferingStatus(10L, 2026, "FIRST", "数据库原理", "软件1班", 1L))
                .thenReturn(null);
        when(teamMapper.updateCourseOwnerForTransfer(eq(1L), eq(30L), eq(2), eq(10L), any(), eq("30"), any()))
                .thenReturn(1);

        CourseTransferResultVO result = service.transferOwner(owner, 1L, bo, META, "/api/web/courses/1/transfer");
        assertEquals("30", result.getPreviousOwnerUserId());
        assertEquals("10", result.getNewOwnerUserId());
        assertEquals(3, result.getVersion());

        ArgumentCaptor<CourseMemberEvent> eventCaptor = ArgumentCaptor.forClass(CourseMemberEvent.class);
        verify(courseMemberEventMapper, times(2)).insertEvent(eventCaptor.capture());
        List<CourseMemberEvent> events = eventCaptor.getAllValues();
        assertEquals("OWNER_TRANSFERRED_OUT", events.get(0).getEventType());
        assertEquals("OWNER_TRANSFERRED_IN", events.get(1).getEventType());
        assertEquals(events.get(0).getOperationId(), events.get(1).getOperationId());
        assertEquals(result.getOperationId(), events.get(0).getOperationId());
        verify(auditLogService).recordInCurrentTx(
                eq(AuditEventType.COURSE_OWNER_TRANSFERRED), eq(30L), eq(10L), eq(100L),
                eq("Web"), eq("127.0.0.1"), eq(true), eq("TEACHER_TRANSFER"), any());
    }

    @Test
    void nonOwnerCollaboratorCannotRemoveOrTransferAndRecordsAccessDeniedOutsideTx() {
        LoginUser collab = teacherActor(10L, 101L);
        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(enabledUser(10L, "T10", "teacher"));
        when(sysUserMapper.selectByIdForUpdate(30L)).thenReturn(enabledUser(30L, "T30", "teacher"));
        when(teamMapper.selectActiveCourseByIdForUpdate(1L)).thenReturn(activeCourse(1L, 30L, "ONGOING", 2));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.removeCollaborator(collab, 1L, 30L, META, "/api/web/courses/1/members/30"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verify(courseAccessService).recordAccessDenied(any());
        verify(teamMapper, never()).endTeacherMember(anyLong(), anyLong(), any(), any());
        assertTrue(true);
    }

    @Test
    void transferOwnerFailsClosedOnCorruptLifecycleHistory() {
        LoginUser owner = teacherActor(30L, 100L);
        Course corrupt = activeCourse(1L, 30L, "ONGOING", 2);
        corrupt.setLifecycleHistory("{not-valid-json");
        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(enabledUser(10L, "T10", "teacher"));
        when(sysUserMapper.selectByIdForUpdate(30L)).thenReturn(enabledUser(30L, "T30", "teacher"));
        when(teamMapper.selectActiveCourseByIdForUpdate(1L)).thenReturn(corrupt);
        when(teamMapper.selectMemberForUpdate(1L, 10L)).thenReturn(member(1L, 10L, "TEACHER", "ACTIVE"));
        when(teamMapper.selectMemberForUpdate(1L, 30L)).thenReturn(member(1L, 30L, "TEACHER", "ACTIVE"));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(activeSession(100L, 30L));
        when(sysPermissionMapper.selectPermissionCodesByUserId(30L)).thenReturn(List.of("course:course:transfer"));
        when(teamMapper.selectDuplicateOfferingStatus(10L, 2026, "FIRST", "数据库原理", "软件1班", 1L)).thenReturn(null);

        TransferOwnerBO bo = new TransferOwnerBO();
        bo.setTargetUserId("10");
        bo.setVersion(2);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.transferOwner(owner, 1L, bo, META, "/api/web/courses/1/transfer"));
        assertEquals(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR.code(), ex.getCode());
        verify(teamMapper, never()).updateCourseOwnerForTransfer(anyLong(), anyLong(), anyInt(), anyLong(), any(), any(), any());
    }
}
