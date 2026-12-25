package cn.learnloop.system.course.team;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.entity.CourseMemberEvent;
import cn.learnloop.system.course.domain.team.bo.HandoverPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.HandoverTransferBO;
import cn.learnloop.system.course.domain.team.vo.CourseHandoverResultVO;
import cn.learnloop.system.course.mapper.CourseHandoverMapper;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.mapper.CourseTeacherTeamMapper;
import cn.learnloop.system.course.service.team.CourseHandoverServiceImpl;
import cn.learnloop.system.course.service.team.CourseTeacherLookupRateLimiter;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.user.ManagementScopeGuard;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 独立管理员课程负责人异常交接服务单测（无外部 PG/Redis 依赖）。
 */
@ExtendWith(MockitoExtension.class)
class CourseHandoverServiceImplTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-25T12:00:00Z");
    private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC);
    private static final HttpRequestMeta META = new HttpRequestMeta("127.0.0.1", "JUnit", "JUnit");

    @Mock
    private CourseHandoverMapper handoverMapper;
    @Mock
    private CourseTeacherTeamMapper teamMapper;
    @Mock
    private CourseMemberMapper courseMemberMapper;
    @Mock
    private CourseMemberEventMapper courseMemberEventMapper;
    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private SysRoleMapper sysRoleMapper;
    @Mock
    private SysSessionMapper sysSessionMapper;
    @Mock
    private SysPermissionMapper sysPermissionMapper;
    @Mock
    private CourseTeacherLookupRateLimiter rateLimiter;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private PlatformTransactionManager transactionManager;

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private ManagementScopeGuard scopeGuard;
    private CourseHandoverServiceImpl service;

    @BeforeEach
    void setUp() {
        scopeGuard = new ManagementScopeGuard(auditLogService);
        service = new CourseHandoverServiceImpl(
                handoverMapper,
                teamMapper,
                courseMemberMapper,
                courseMemberEventMapper,
                sysUserMapper,
                sysRoleMapper,
                sysSessionMapper,
                sysPermissionMapper,
                scopeGuard,
                rateLimiter,
                auditLogService,
                transactionManager,
                objectMapper,
                Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC)
        );
        lenient().when(transactionManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        lenient().doNothing().when(transactionManager).commit(any(TransactionStatus.class));
        lenient().doNothing().when(transactionManager).rollback(any(TransactionStatus.class));
    }

    private static LoginUser independentAdmin(Long id, Long sessionId) {
        LoginUser user = new LoginUser();
        user.setUserId(id);
        user.setSessionId(sessionId);
        user.setUserType("admin");
        user.setClientType("Web");
        user.setRoles(Set.of("admin"));
        user.setPermissions(Set.of("system:course-handover:list", "system:course-handover:transfer"));
        return user;
    }

    private static LoginUser dualRoleTeacher(Long id, Long sessionId) {
        LoginUser user = new LoginUser();
        user.setUserId(id);
        user.setSessionId(sessionId);
        user.setUserType("teacher");
        user.setClientType("Web");
        user.setRoles(Set.of("admin", "teacher"));
        user.setPermissions(Set.of("system:user:list", "system:course-handover:list", "system:course-handover:transfer"));
        return user;
    }

    private static SysUser user(Long id, String username, String userType, String status) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setUsername(username);
        u.setRealName("用户" + id);
        u.setUserType(userType);
        u.setStatus(status);
        u.setDeleted(false);
        return u;
    }

    private static SysSession activeSession(Long sessionId, Long userId) {
        SysSession s = new SysSession();
        s.setId(sessionId);
        s.setUserId(userId);
        s.setExpiresAt(NOW_UTC.plusHours(2));
        return s;
    }

    private static Course archivedCourse(Long id, Long ownerId, int version) {
        Course c = new Course();
        c.setId(id);
        c.setCourseNo("LL-2026ARC001");
        c.setName("数据结构");
        c.setClassName("计科1班");
        c.setAcademicYear(2026);
        c.setTerm("FIRST");
        c.setOwnerUserId(ownerId);
        c.setStatus("ARCHIVED");
        c.setArchivedAt(NOW_UTC.minusDays(10));
        c.setVersion(version);
        c.setLifecycleHistory("[]");
        c.setDeleted(false);
        return c;
    }

    @Test
    void dualRoleTeacherIsDeniedHandoverListAndAudited() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.pagePendingHandovers(dualRoleTeacher(20L, 200L), new HandoverPageQueryBO(),
                        META, "/api/web/system/course-handovers"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verify(handoverMapper, never()).countPendingHandovers(any());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED), eq(20L), eq(null), eq(200L),
                eq("Web"), eq("127.0.0.1"), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any());
    }

    @Test
    void executeHandoverPreservesArchivedStatusRetainsDisabledOwnerAndRecordsReason() {
        // admin=1, newOwner=15, oldOwner=40 -> locks ascending: 1, 15, 40
        LoginUser admin = independentAdmin(1L, 100L);
        when(sysUserMapper.selectById(1L)).thenReturn(user(1L, "admin", "admin", "ENABLED"));
        when(handoverMapper.selectActiveCourseOwnerId(9L)).thenReturn(40L);
        when(sysUserMapper.selectByIdForUpdate(1L)).thenReturn(user(1L, "admin", "admin", "ENABLED"));
        when(sysUserMapper.selectByIdForUpdate(15L)).thenReturn(user(15L, "T00015", "teacher", "ENABLED"));
        when(sysUserMapper.selectByIdForUpdate(40L)).thenReturn(user(40L, "T00040", "teacher", "DISABLED"));
        when(sysRoleMapper.selectRoleCodesByUserIdFresh(1L)).thenReturn(List.of("admin"));
        when(sysPermissionMapper.selectPermissionCodesByUserId(1L)).thenReturn(List.of("system:course-handover:transfer"));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(activeSession(100L, 1L));
        when(teamMapper.selectActiveCourseByIdForUpdate(9L)).thenReturn(archivedCourse(9L, 40L, 4));
        when(teamMapper.selectDuplicateOfferingStatus(15L, 2026, "FIRST", "数据结构", "计科1班", 9L)).thenReturn(null);

        CourseMember oldMember = new CourseMember();
        oldMember.setCourseId(9L);
        oldMember.setUserId(40L);
        oldMember.setMemberRole("TEACHER");
        oldMember.setMemberStatus("ACTIVE");
        when(teamMapper.selectMemberForUpdate(9L, 15L)).thenReturn(null);
        when(teamMapper.selectMemberForUpdate(9L, 40L)).thenReturn(oldMember);
        when(handoverMapper.updateCourseOwnerForHandover(eq(9L), eq(40L), eq(4), eq(15L), any(), eq("1"), any()))
                .thenReturn(1);

        HandoverTransferBO bo = new HandoverTransferBO();
        bo.setTargetUserId("15");
        bo.setVersion(4);
        bo.setReason("  原负责人离职，经院系批准交接  ");

        CourseHandoverResultVO result = service.executeHandover(
                admin, 9L, bo, META, "/api/web/system/course-handovers/9/transfer");

        InOrder order = inOrder(sysUserMapper, teamMapper, sysSessionMapper, sysRoleMapper, sysPermissionMapper);
        order.verify(sysUserMapper).selectByIdForUpdate(1L);
        order.verify(sysUserMapper).selectByIdForUpdate(15L);
        order.verify(sysUserMapper).selectByIdForUpdate(40L);
        order.verify(teamMapper).selectActiveCourseByIdForUpdate(9L);
        order.verify(teamMapper).selectMemberForUpdate(9L, 15L);
        order.verify(teamMapper).selectMemberForUpdate(9L, 40L);
        order.verify(sysSessionMapper).selectByIdForUpdate(100L);
        order.verify(sysRoleMapper).selectRoleCodesByUserIdFresh(1L);
        order.verify(sysPermissionMapper).selectPermissionCodesByUserId(1L);

        assertEquals("ARCHIVED", result.getStatus());
        assertEquals("40", result.getPreviousOwnerUserId());
        assertEquals("15", result.getNewOwnerUserId());
        assertEquals(5, result.getVersion());

        // New owner added with ADMIN_HANDOVER; old owner stays in course_member
        ArgumentCaptor<CourseMember> memberCaptor = ArgumentCaptor.forClass(CourseMember.class);
        verify(courseMemberMapper).insertMember(memberCaptor.capture());
        assertEquals(15L, memberCaptor.getValue().getUserId());
        assertEquals("ADMIN_HANDOVER", memberCaptor.getValue().getJoinSource());

        // Both events share operationId and preserve handover reason
        ArgumentCaptor<CourseMemberEvent> eventCaptor = ArgumentCaptor.forClass(CourseMemberEvent.class);
        verify(courseMemberEventMapper, times(2)).insertEvent(eventCaptor.capture());
        List<CourseMemberEvent> events = eventCaptor.getAllValues();
        assertEquals("OWNER_HANDOVER_OUT", events.get(0).getEventType());
        assertEquals("OWNER_HANDOVER_IN", events.get(1).getEventType());
        assertEquals(events.get(0).getOperationId(), events.get(1).getOperationId());
        assertEquals("原负责人离职，经院系批准交接", events.get(0).getReason());
        assertEquals("原负责人离职，经院系批准交接", events.get(1).getReason());

        verify(auditLogService).recordInCurrentTx(
                eq(AuditEventType.COURSE_OWNER_HANDOVER), eq(1L), eq(15L), eq(100L),
                eq("Web"), eq("127.0.0.1"), eq(true), eq("ADMIN_HANDOVER"), any());
    }

    @Test
    void executeHandoverRejectsReEnabledOwnerWith200701AndDuplicateWith200702() {
        LoginUser admin = independentAdmin(1L, 100L);
        when(sysUserMapper.selectById(1L)).thenReturn(user(1L, "admin", "admin", "ENABLED"));
        when(handoverMapper.selectActiveCourseOwnerId(9L)).thenReturn(40L);
        when(sysUserMapper.selectByIdForUpdate(1L)).thenReturn(user(1L, "admin", "admin", "ENABLED"));
        when(sysUserMapper.selectByIdForUpdate(15L)).thenReturn(user(15L, "T00015", "teacher", "ENABLED"));
        when(teamMapper.selectActiveCourseByIdForUpdate(9L)).thenReturn(archivedCourse(9L, 40L, 4));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(activeSession(100L, 1L));
        when(sysRoleMapper.selectRoleCodesByUserIdFresh(1L)).thenReturn(List.of("admin"));
        when(sysPermissionMapper.selectPermissionCodesByUserId(1L)).thenReturn(List.of("system:course-handover:transfer"));

        HandoverTransferBO bo = new HandoverTransferBO();
        bo.setTargetUserId("15");
        bo.setVersion(4);
        bo.setReason("原负责人禁用交接测试");

        // Case 1: old owner re-enabled before lock -> 200701
        when(sysUserMapper.selectByIdForUpdate(40L)).thenReturn(user(40L, "T00040", "teacher", "ENABLED"));
        ServiceException changedEx = assertThrows(ServiceException.class,
                () -> service.executeHandover(admin, 9L, bo, META, "/api/web/system/course-handovers/9/transfer"));
        assertEquals(CourseErrorCodeConstants.COURSE_HANDOVER_CONDITION_CHANGED.code(), changedEx.getCode());
        verify(handoverMapper, never()).updateCourseOwnerForHandover(anyLong(), anyLong(), anyInt(), anyLong(), any(), any(), any());

        // Case 2: old owner disabled, target has duplicate offering -> 200702
        when(sysUserMapper.selectByIdForUpdate(40L)).thenReturn(user(40L, "T00040", "teacher", "DISABLED"));
        when(teamMapper.selectDuplicateOfferingStatus(15L, 2026, "FIRST", "数据结构", "计科1班", 9L))
                .thenReturn("ONGOING");
        ServiceException dupEx = assertThrows(ServiceException.class,
                () -> service.executeHandover(admin, 9L, bo, META, "/api/web/system/course-handovers/9/transfer"));
        assertEquals(CourseErrorCodeConstants.COURSE_HANDOVER_DUPLICATE_OFFERING.code(), dupEx.getCode());
        verify(handoverMapper, never()).updateCourseOwnerForHandover(anyLong(), anyLong(), anyInt(), anyLong(), any(), any(), any());
    }

    @Test
    void executeHandoverRejectsRevokedAdminSessionBeforeVersionCheck() {
        LoginUser admin = independentAdmin(1L, 100L);
        when(sysUserMapper.selectById(1L)).thenReturn(user(1L, "admin", "admin", "ENABLED"));
        when(handoverMapper.selectActiveCourseOwnerId(9L)).thenReturn(40L);
        when(sysUserMapper.selectByIdForUpdate(1L)).thenReturn(user(1L, "admin", "admin", "ENABLED"));
        when(sysUserMapper.selectByIdForUpdate(15L)).thenReturn(user(15L, "T00015", "teacher", "ENABLED"));
        when(sysUserMapper.selectByIdForUpdate(40L)).thenReturn(user(40L, "T00040", "teacher", "DISABLED"));
        when(teamMapper.selectActiveCourseByIdForUpdate(9L)).thenReturn(archivedCourse(9L, 40L, 4));
        SysSession revoked = activeSession(100L, 1L);
        revoked.setRevokedAt(NOW_UTC.minusMinutes(1));
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(revoked);

        HandoverTransferBO bo = new HandoverTransferBO();
        bo.setTargetUserId("15");
        bo.setVersion(1); // intentionally stale version
        bo.setReason("原负责人离职交接验证");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.executeHandover(admin, 9L, bo, META, "/api/web/system/course-handovers/9/transfer"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
    }
}
