package cn.learnloop.system.system.service.session;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.SystemErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.SessionPageFilter;
import cn.learnloop.system.system.domain.bo.SessionPageQueryBO;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.vo.SystemSessionQueryRow;
import cn.learnloop.system.system.domain.vo.SystemSessionVO;
import cn.learnloop.system.system.domain.vo.UserRoleCodeRow;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import cn.learnloop.system.system.service.user.ManagementScopeGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemSessionServiceTest {

    @Mock
    private SysSessionMapper sysSessionMapper;
    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private SysRoleMapper sysRoleMapper;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private UserSessionRevocationService revocationService;
    @Mock
    private PlatformTransactionManager transactionManager;

    private SystemSessionServiceImpl service;

    private final LoginUser adminActor = actor(1L, 10L, "admin", Set.of("admin"));
    private final LoginUser dualTeacherActor = actor(2L, 20L, "teacher", Set.of("teacher", "admin"));
    private final HttpRequestMeta meta = new HttpRequestMeta("10.0.0.8", "Chrome/131 Windows", "Chrome");

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        ManagementScopeGuard scopeGuard = new ManagementScopeGuard(auditLogService);
        service = new SystemSessionServiceImpl(
                sysSessionMapper, sysUserMapper, sysRoleMapper, scopeGuard, revocationService, transactionManager);
    }

    @Test
    void pagesSessionsWithScopeFilterSanitizedFieldsAndBatchRoles() {
        SessionPageQueryBO query = new SessionPageQueryBO();
        query.setPageNo(1);
        query.setPageSize(10);
        query.setKeyword("2026_01%");
        query.setClientType("Mobile");
        query.setLoginFrom("2026-12-20T00:00:00Z");
        query.setLoginTo("2026-12-25T23:59:59Z");

        SystemSessionQueryRow row = new SystemSessionQueryRow();
        row.setId(501L);
        row.setUserId(101L);
        row.setUsername("2026001001");
        row.setRealName("张同学");
        row.setUserType("student");
        row.setClientType("Mobile");
        row.setLoginIp("192.168.10.22");
        row.setUserAgent("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) Version/18.0 Safari/604.1");
        row.setLoginAt(LocalDateTime.of(2026, 12, 24, 8, 0, 0));
        row.setLastActiveAt(LocalDateTime.of(2026, 12, 24, 8, 30, 0));
        row.setExpiresAt(LocalDateTime.of(2027, 1, 7, 8, 0, 0));

        UserRoleCodeRow roleRow = new UserRoleCodeRow();
        roleRow.setUserId(101L);
        roleRow.setRoleCode("student");

        when(sysSessionMapper.countManagedActiveSessions(any(SessionPageFilter.class), eq("NON_ADMIN_USERS")))
                .thenReturn(1L);
        when(sysSessionMapper.selectManagedActiveSessionPage(any(SessionPageFilter.class), eq("NON_ADMIN_USERS"), eq(0L), eq(10)))
                .thenReturn(List.of(row));
        when(sysRoleMapper.selectRoleCodesByUserIds(List.of(101L))).thenReturn(List.of(roleRow));

        PageResult<SystemSessionVO> page = service.pageSessions(
                dualTeacherActor, query, meta, "/api/web/system/sessions");
        assertEquals(1L, page.getTotal());
        SystemSessionVO vo = page.getList().get(0);
        assertEquals("501", vo.getId());
        assertEquals("101", vo.getUserId());
        assertEquals("Safari · iOS", vo.getDeviceInfo());
        assertEquals("192.168.*.*", vo.getMaskedIp());
        assertEquals(List.of("student"), vo.getRoles());
        assertFalse(vo.isCurrent());

        ArgumentCaptor<SessionPageFilter> filterCap = ArgumentCaptor.forClass(SessionPageFilter.class);
        verify(sysSessionMapper).countManagedActiveSessions(filterCap.capture(), eq("NON_ADMIN_USERS"));
        assertEquals("%2026\\_01\\%%", filterCap.getValue().getKeywordPattern());
        assertEquals("Mobile", filterCap.getValue().getClientType());
    }

    @Test
    void validatesQueryFiltersStrictly() {
        SessionPageQueryBO badUser = new SessionPageQueryBO();
        badUser.setUserId(0L);
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.pageSessions(adminActor, badUser, meta, "/api/web/system/sessions")).getCode());

        SessionPageQueryBO badClient = new SessionPageQueryBO();
        badClient.setClientType("Desktop");
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.pageSessions(adminActor, badClient, meta, "/api/web/system/sessions")).getCode());

        SessionPageQueryBO badTime = new SessionPageQueryBO();
        badTime.setLoginFrom("not-a-date");
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.pageSessions(adminActor, badTime, meta, "/api/web/system/sessions")).getCode());

        SessionPageQueryBO inverted = new SessionPageQueryBO();
        inverted.setLoginFrom("2026-12-25T10:00:00Z");
        inverted.setLoginTo("2026-12-24T10:00:00Z");
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.pageSessions(adminActor, inverted, meta, "/api/web/system/sessions")).getCode());
    }

    @Test
    void deniesDualRoleTeacherOperatingOnAdminSessionEvenIfAlreadyRevoked() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        SysSession adminRevokedSession = session(900L, 1L, now.plusDays(3), now.minusMinutes(5));
        when(sysSessionMapper.selectById(900L)).thenReturn(adminRevokedSession);
        when(sysUserMapper.selectById(1L)).thenReturn(user(1L, "admin"));
        when(sysRoleMapper.selectRoleCodesByUserId(1L)).thenReturn(List.of("admin"));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.revokeSessionByAdmin(dualTeacherActor, 900L, meta, "/api/web/system/sessions/900"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED), eq(2L), eq(1L), eq(20L),
                any(), any(), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any());
        verify(revocationService, never()).revokeSessionInCurrentTx(any(), any(), any(), any(), any());
    }

    @Test
    void enforcesSelfProtectionAfterScopeCheck() {
        // Independent admin self-revoke -> 400
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        when(sysSessionMapper.selectById(10L)).thenReturn(session(10L, 1L, now.plusDays(5), null));
        when(sysUserMapper.selectById(1L)).thenReturn(user(1L, "admin"));
        when(sysRoleMapper.selectRoleCodesByUserId(1L)).thenReturn(List.of("admin"));
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.revokeSessionByAdmin(adminActor, 10L, meta, "/api/web/system/sessions/10")).getCode());

        // Dual-role teacher self-revoke -> 403 MANAGEMENT_SCOPE_DENIED (scope checked first)
        when(sysSessionMapper.selectById(20L)).thenReturn(session(20L, 2L, now.plusDays(5), null));
        when(sysUserMapper.selectById(2L)).thenReturn(user(2L, "teacher"));
        when(sysRoleMapper.selectRoleCodesByUserId(2L)).thenReturn(List.of("teacher", "admin"));
        assertEquals(403, assertThrows(ServiceException.class,
                () -> service.revokeSessionByAdmin(dualTeacherActor, 20L, meta, "/api/web/system/sessions/20")).getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED), eq(2L), eq(2L), eq(20L),
                any(), any(), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any());
    }

    @Test
    void detectsConcurrentRoleEscalationUnderLockAndRecordsAuditOutsideTransaction() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        when(sysUserMapper.selectById(30L)).thenReturn(user(30L, "teacher"));
        when(sysUserMapper.selectByIdForUpdate(30L)).thenReturn(user(30L, "teacher"));
        // First read (outside tx): plain teacher; second read (under lock): concurrently promoted to admin!
        when(sysRoleMapper.selectRoleCodesByUserId(30L))
                .thenReturn(List.of("teacher"))
                .thenReturn(List.of("teacher", "admin"));
        when(sysSessionMapper.selectById(300L)).thenReturn(session(300L, 30L, now.plusDays(5), null));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.revokeSessionByAdmin(dualTeacherActor, 300L, meta, "/api/web/system/sessions/300"));
        assertEquals(403, ex.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED), eq(2L), eq(30L), eq(20L),
                any(), any(), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any());
        verify(revocationService, never()).revokeSessionInCurrentTx(any(), any(), any(), any(), any());
    }

    @Test
    void handlesMissingIdsIdempotentRepeatAndDbErrors() {
        when(sysSessionMapper.selectById(999L)).thenReturn(null);
        assertEquals(GlobalErrorCodeConstants.NOT_FOUND.code(), assertThrows(ServiceException.class,
                () -> service.revokeSessionByAdmin(adminActor, 999L, meta, "/api/web/system/sessions/999")).getCode());

        when(sysUserMapper.selectById(888L)).thenReturn(null);
        assertEquals(SystemErrorCodeConstants.USER_NOT_FOUND.code(), assertThrows(ServiceException.class,
                () -> service.revokeUserSessionsByAdmin(adminActor, 888L, meta, "/api/web/system/users/888/sessions")).getCode());

        // Idempotent repeat revoke of already-revoked student session
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        SysSession alreadyRevoked = session(501L, 101L, now.plusDays(5), now.minusMinutes(2));
        when(sysSessionMapper.selectById(501L)).thenReturn(alreadyRevoked);
        when(sysSessionMapper.selectByIdForUpdate(501L)).thenReturn(alreadyRevoked);
        when(sysUserMapper.selectById(101L)).thenReturn(user(101L, "student"));
        when(sysUserMapper.selectByIdForUpdate(101L)).thenReturn(user(101L, "student"));
        when(sysRoleMapper.selectRoleCodesByUserId(101L)).thenReturn(List.of("student"));
        service.revokeSessionByAdmin(adminActor, 501L, meta, "/api/web/system/sessions/501");
        verify(revocationService, never()).revokeSessionInCurrentTx(any(), any(), any(), any(), any());

        // DB outage maps to 503
        when(sysSessionMapper.countManagedActiveSessions(any(), any()))
                .thenThrow(new QueryTimeoutException("pg down"));
        assertEquals(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE.code(), assertThrows(ServiceException.class,
                () -> service.pageSessions(adminActor, new SessionPageQueryBO(), meta, "/api/web/system/sessions")).getCode());
    }

    @Test
    void revokesAllTargetUserSessionsWithinScope() {
        when(sysUserMapper.selectById(101L)).thenReturn(user(101L, "student"));
        when(sysUserMapper.selectByIdForUpdate(101L)).thenReturn(user(101L, "student"));
        when(sysRoleMapper.selectRoleCodesByUserId(101L)).thenReturn(List.of("student"));
        when(revocationService.revokeAllUserSessionsInCurrentTx(
                eq(101L), eq(1L), eq("ADMIN_FORCE_LOGOUT_ALL"), eq("10.0.0.8"))).thenReturn(2);

        service.revokeUserSessionsByAdmin(adminActor, 101L, meta, "/api/web/system/users/101/sessions");
        verify(revocationService).revokeAllUserSessionsInCurrentTx(
                eq(101L), eq(1L), eq("ADMIN_FORCE_LOGOUT_ALL"), eq("10.0.0.8"));
        assertTrue(true);
    }

    private static LoginUser actor(Long userId, Long sessionId, String userType, Set<String> roles) {
        LoginUser u = new LoginUser();
        u.setUserId(userId);
        u.setSessionId(sessionId);
        u.setClientType("Web");
        u.setUserType(userType);
        u.setRoles(roles);
        u.setPermissions(Set.of("system:session:list", "system:session:revoke"));
        return u;
    }

    private static SysUser user(Long id, String userType) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setUserType(userType);
        u.setStatus("ENABLED");
        u.setDeleted(false);
        return u;
    }

    private static SysSession session(Long id, Long userId, LocalDateTime expiresAt, LocalDateTime revokedAt) {
        SysSession s = new SysSession();
        s.setId(id);
        s.setUserId(userId);
        s.setClientType("Mobile");
        s.setExpiresAt(expiresAt);
        s.setRevokedAt(revokedAt);
        return s;
    }
}
