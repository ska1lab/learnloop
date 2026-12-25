package cn.learnloop.system.system.service.session;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.vo.MySessionVO;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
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
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MySessionServiceTest {

    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private SysSessionMapper sysSessionMapper;
    @Mock
    private UserSessionRevocationService revocationService;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private PlatformTransactionManager transactionManager;

    private MySessionServiceImpl service;

    private final LoginUser actor = createActor(10L, 100L, "Web", "teacher");
    private final HttpRequestMeta meta = new HttpRequestMeta("192.168.1.42", "Chrome/131.0 Windows NT 10.0", "Chrome");

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        service = new MySessionServiceImpl(
                sysUserMapper, sysSessionMapper, revocationService, auditLogService, transactionManager);
    }

    @Test
    void listsOnlyActiveSessionsWithCurrentMarkerAndSanitizedFields() {
        when(sysUserMapper.selectById(10L)).thenReturn(enabledUser(10L));
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        SysSession s1 = buildSession(100L, 10L, "Web", "192.168.1.42",
                "Mozilla/5.0 (Windows NT 10.0) Chrome/131.0.0.0 Safari/537.36", now.minusMinutes(10), now.plusDays(7), null);
        SysSession s2 = buildSession(101L, 10L, "Web", "2001:db8::99",
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_7) Safari/605.1.15", now.minusHours(2), now.plusDays(6), null);
        when(sysSessionMapper.selectActiveByUserIdNewestFirst(eq(10L), any(LocalDateTime.class)))
                .thenReturn(List.of(s1, s2));

        List<MySessionVO> list = service.listMySessions(actor);
        assertEquals(2, list.size());

        assertEquals("100", list.get(0).getId());
        assertTrue(list.get(0).isCurrent());
        assertEquals("Chrome · Windows", list.get(0).getDeviceInfo());
        assertEquals("192.168.*.*", list.get(0).getMaskedIp());
        assertTrue(list.get(0).getLoginAt().endsWith("Z"));

        assertEquals("101", list.get(1).getId());
        assertFalse(list.get(1).isCurrent());
        assertEquals("Safari · macOS", list.get(1).getDeviceInfo());
        assertEquals("2001:db8:*:*", list.get(1).getMaskedIp());
    }

    @Test
    void rejectsDisabledUserAndMapsDbFailureTo503() {
        SysUser disabled = enabledUser(10L);
        disabled.setStatus("DISABLED");
        when(sysUserMapper.selectById(10L)).thenReturn(disabled);
        ServiceException revokedEx = assertThrows(ServiceException.class, () -> service.listMySessions(actor));
        assertEquals(AuthErrorCodeConstants.SESSION_REVOKED.code(), revokedEx.getCode());

        when(sysUserMapper.selectById(10L)).thenThrow(new QueryTimeoutException("down"));
        ServiceException dbEx = assertThrows(ServiceException.class, () -> service.listMySessions(actor));
        assertEquals(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE.code(), dbEx.getCode());
    }

    @Test
    void revokesOtherAndCurrentSessionsWithDistinctAuditEvents() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        SysSession other = buildSession(101L, 10L, "Web", "10.0.1.2", "Chrome/131 Windows", now.minusHours(1), now.plusDays(5), null);
        when(sysSessionMapper.selectById(101L)).thenReturn(other);
        when(sysSessionMapper.selectByIdForUpdate(101L)).thenReturn(other);

        boolean revokedCurrent = service.revokeMySession(actor, 101L, meta, "/api/web/profile/sessions/101");
        assertFalse(revokedCurrent);
        verify(revocationService).revokeSessionInCurrentTx(
                eq(other), eq(10L), eq("USER_REVOKE_SESSION"), eq(AuditEventType.SESSION_REVOKED), eq("192.168.1.42"));

        SysSession current = buildSession(100L, 10L, "Web", "10.0.1.2", "Chrome/131 Windows", now.minusHours(1), now.plusDays(5), null);
        when(sysSessionMapper.selectById(100L)).thenReturn(current);
        when(sysSessionMapper.selectByIdForUpdate(100L)).thenReturn(current);

        boolean revokedSelf = service.revokeMySession(actor, 100L, meta, "/api/web/profile/sessions/100");
        assertTrue(revokedSelf);
        verify(revocationService).revokeSessionInCurrentTx(
                eq(current), eq(10L), eq("LOGOUT"), eq(AuditEventType.LOGOUT), eq("192.168.1.42"));
    }

    @Test
    void treatsAlreadyRevokedOrExpiredOwnSessionAsIdempotentNoOp() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        SysSession revoked = buildSession(101L, 10L, "Web", "10.0.1.2", "Chrome/131 Windows",
                now.minusHours(2), now.plusDays(5), now.minusMinutes(5));
        when(sysSessionMapper.selectById(101L)).thenReturn(revoked);
        when(sysSessionMapper.selectByIdForUpdate(101L)).thenReturn(revoked);
        assertFalse(service.revokeMySession(actor, 101L, meta, "/api/web/profile/sessions/101"));

        SysSession expired = buildSession(102L, 10L, "Web", "10.0.1.2", "Chrome/131 Windows",
                now.minusDays(8), now.minusMinutes(1), null);
        when(sysSessionMapper.selectById(102L)).thenReturn(expired);
        when(sysSessionMapper.selectByIdForUpdate(102L)).thenReturn(expired);
        assertFalse(service.revokeMySession(actor, 102L, meta, "/api/web/profile/sessions/102"));

        verify(revocationService, never()).revokeSessionInCurrentTx(any(), any(), any(), any(), any());
    }

    @Test
    void rejectsCrossUserAndNonexistentSessionIdsWithAccessDeniedAuditAndNoRevocation() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        SysSession foreign = buildSession(200L, 99L, "Web", "10.0.2.2", "Chrome/131 Windows",
                now.minusMinutes(10), now.plusDays(5), null);
        when(sysSessionMapper.selectById(200L)).thenReturn(foreign);

        ServiceException crossEx = assertThrows(ServiceException.class,
                () -> service.revokeMySession(actor, 200L, meta, "/api/web/profile/sessions/200"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), crossEx.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.ACCESS_DENIED), eq(10L), eq(99L), eq(100L),
                eq("Web"), eq("192.168.1.42"), eq(false), eq("SESSION_OWNER_MISMATCH"), any());

        when(sysSessionMapper.selectById(999L)).thenReturn(null);
        ServiceException missingEx = assertThrows(ServiceException.class,
                () -> service.revokeMySession(actor, 999L, meta, "/api/web/profile/sessions/999"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), missingEx.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.ACCESS_DENIED), eq(10L), isNull(), eq(100L),
                eq("Web"), eq("192.168.1.42"), eq(false), eq("SESSION_OWNER_MISMATCH"), any());

        verify(revocationService, never()).revokeSessionInCurrentTx(any(), any(), any(), any(), any());
        verify(transactionManager, never()).getTransaction(any());
        verify(transactionManager, never()).commit(any(TransactionStatus.class));
    }

    @Test
    void rejectsInvalidSessionId() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.revokeMySession(actor, 0L, meta, "/api/web/profile/sessions/0"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex.getCode());
    }

    private static LoginUser createActor(Long userId, Long sessionId, String clientType, String userType) {
        LoginUser user = new LoginUser();
        user.setUserId(userId);
        user.setSessionId(sessionId);
        user.setClientType(clientType);
        user.setUserType(userType);
        user.setRoles(Set.of(userType));
        user.setPermissions(Set.of());
        return user;
    }

    private static SysUser enabledUser(Long userId) {
        SysUser user = new SysUser();
        user.setId(userId);
        user.setStatus("ENABLED");
        user.setDeleted(false);
        return user;
    }

    private static SysSession buildSession(Long id,
                                           Long userId,
                                           String clientType,
                                           String ip,
                                           String ua,
                                           LocalDateTime loginAt,
                                           LocalDateTime expiresAt,
                                           LocalDateTime revokedAt) {
        SysSession s = new SysSession();
        s.setId(id);
        s.setUserId(userId);
        s.setClientType(clientType);
        s.setDeviceInfo(ua);
        s.setLoginIp(ip);
        s.setUserAgent(ua);
        s.setLoginAt(loginAt);
        s.setLastActiveAt(loginAt);
        s.setExpiresAt(expiresAt);
        s.setRevokedAt(revokedAt);
        return s;
    }
}
