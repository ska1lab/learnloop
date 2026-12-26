package cn.learnloop.system.system.service.user;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.SystemErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.UpdateUserStatusBO;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysStudentProfileMapper;
import cn.learnloop.system.system.mapper.SysTeacherProfileMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.mapper.SysUserRoleMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.TemporaryPasswordGenerator;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemUserStatusServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private SysRoleMapper sysRoleMapper;
    @Mock
    private SysStudentProfileMapper sysStudentProfileMapper;
    @Mock
    private SysTeacherProfileMapper sysTeacherProfileMapper;
    @Mock
    private SysUserRoleMapper sysUserRoleMapper;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private TemporaryPasswordGenerator temporaryPasswordGenerator;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private UserSessionRevocationService userSessionRevocationService;

    private SystemUserServiceImpl service;

    @BeforeEach
    void setUp() {
        ManagementScopeGuard guard = new ManagementScopeGuard(auditLogService);
        UserProfileAssembler assembler = new UserProfileAssembler();
        PlatformTransactionManager txManager = new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        };
        service = new SystemUserServiceImpl(
                sysUserMapper,
                sysRoleMapper,
                sysStudentProfileMapper,
                sysTeacherProfileMapper,
                sysUserRoleMapper,
                passwordEncoder,
                temporaryPasswordGenerator,
                auditLogService,
                guard,
                assembler,
                userSessionRevocationService,
                txManager,
                new UserCreationSupport(sysUserMapper, sysStudentProfileMapper, sysTeacherProfileMapper,
                        sysUserRoleMapper, passwordEncoder, temporaryPasswordGenerator),
                java.time.Clock.systemUTC(),
                java.util.List.of()
        );
    }

    @Test
    void boRejectsUnknownFieldsAndMissingStatus() {
        UpdateUserStatusBO unknown = objectMapper.readValue("{\"status\":\"DISABLED\",\"roles\":[\"admin\"]}",
                UpdateUserStatusBO.class);
        assertTrue(unknown.isStatusPresent());
        assertTrue(unknown.hasUnknownFields());

        UpdateUserStatusBO missing = objectMapper.readValue("{}", UpdateUserStatusBO.class);
        assertFalse(missing.isStatusPresent());
        assertFalse(missing.hasUnknownFields());

        ServiceException exUnknown = assertThrows(ServiceException.class, () ->
                service.updateUserStatus(independentAdmin(1L), 2L, unknown, meta(), "/api/web/system/users/2/status"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), exUnknown.getCode());

        ServiceException exMissing = assertThrows(ServiceException.class, () ->
                service.updateUserStatus(independentAdmin(1L), 2L, missing, meta(), "/api/web/system/users/2/status"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), exMissing.getCode());
    }

    @Test
    void rejectsInvalidStatusAndSelfStatusChange() {
        UpdateUserStatusBO invalid = statusBo("LOCKED");
        ServiceException exInvalid = assertThrows(ServiceException.class, () ->
                service.updateUserStatus(independentAdmin(1L), 2L, invalid, meta(), "/api/web/system/users/2/status"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), exInvalid.getCode());

        when(sysUserMapper.selectUserDetailRowById(1L)).thenReturn(row(1L, "admin1", "admin", "ENABLED"));
        when(sysRoleMapper.selectRoleCodesByUserId(1L)).thenReturn(List.of("admin"));

        ServiceException exSelf = assertThrows(ServiceException.class, () ->
                service.updateUserStatus(independentAdmin(1L), 1L, statusBo("DISABLED"), meta(),
                        "/api/web/system/users/1/status"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), exSelf.getCode());
        verify(sysUserMapper, never()).disableUserByAdmin(any(), any(), any());
    }

    @Test
    void dualRoleTeacherCannotToggleAdminAccountAndWritesAudit() {
        when(sysUserMapper.selectUserDetailRowById(9L)).thenReturn(row(9L, "admin_target", "admin", "ENABLED"));
        when(sysRoleMapper.selectRoleCodesByUserId(9L)).thenReturn(List.of("admin"));

        ServiceException ex = assertThrows(ServiceException.class, () ->
                service.updateUserStatus(dualRoleTeacher(2L), 9L, statusBo("DISABLED"), meta(),
                        "/api/web/system/users/9/status"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED),
                eq(2L), eq(9L), eq(20L), eq("Web"), eq("127.0.0.1"),
                eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any()
        );
        verify(sysUserMapper, never()).disableUserByAdmin(any(), any(), any());
    }

    @Test
    void returnsUserNotFoundWhenTargetMissing() {
        when(sysUserMapper.selectUserDetailRowById(999L)).thenReturn(null);
        ServiceException ex = assertThrows(ServiceException.class, () ->
                service.updateUserStatus(independentAdmin(1L), 999L, statusBo("DISABLED"), meta(),
                        "/api/web/system/users/999/status"));
        assertEquals(SystemErrorCodeConstants.USER_NOT_FOUND.code(), ex.getCode());
    }

    @Test
    void refusesDisablingLastEnabledIndependentAdminAfterAcquiringGuardLock() {
        when(sysUserMapper.selectUserDetailRowById(2L)).thenReturn(row(2L, "admin2", "admin", "ENABLED"));
        when(sysRoleMapper.selectRoleCodesByUserId(2L)).thenReturn(List.of("admin"));
        when(sysUserMapper.selectByIdForUpdate(2L)).thenReturn(user(2L, "admin2", "admin", "ENABLED"));
        when(sysUserMapper.countEnabledIndependentAdmins()).thenReturn(1L);

        ServiceException ex = assertThrows(ServiceException.class, () ->
                service.updateUserStatus(independentAdmin(1L), 2L, statusBo("DISABLED"), meta(),
                        "/api/web/system/users/2/status"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex.getCode());

        InOrder order = inOrder(sysUserMapper);
        order.verify(sysUserMapper).lockIndependentAdminGuard();
        order.verify(sysUserMapper).selectByIdForUpdate(2L);
        order.verify(sysUserMapper).countEnabledIndependentAdmins();
        verify(sysUserMapper, never()).disableUserByAdmin(any(), any(), any());
        verify(userSessionRevocationService, never()).revokeAllUserSessionsInCurrentTx(any(), any(), any(), any());
    }

    @Test
    void disablesTeacherRevokesAllSessionsAndEnqueuesOutboxWithAfterCommitFlush() {
        when(sysUserMapper.selectUserDetailRowById(5L)).thenReturn(row(5L, "T10005", "teacher", "ENABLED"));
        when(sysRoleMapper.selectRoleCodesByUserId(5L)).thenReturn(List.of("teacher"));
        when(sysUserMapper.selectByIdForUpdate(5L)).thenReturn(user(5L, "T10005", "teacher", "ENABLED"));
        when(sysUserMapper.disableUserByAdmin(eq(5L), eq("1"), any())).thenReturn(1);
        when(userSessionRevocationService.revokeAllUserSessionsInCurrentTx(
                eq(5L), eq(1L), eq("ACCOUNT_DISABLED"), eq("127.0.0.1"))).thenReturn(2);

        service.updateUserStatus(independentAdmin(1L), 5L, statusBo("DISABLED"), meta(),
                "/api/web/system/users/5/status");

        verify(sysUserMapper, never()).lockIndependentAdminGuard();
        verify(sysUserMapper).disableUserByAdmin(eq(5L), eq("1"), any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> detailCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).enqueueOutboxInCurrentTx(
                eq(AuditEventType.USER_DISABLED),
                eq(1L), eq(5L), eq(10L), eq("Web"), eq("127.0.0.1"),
                eq(true), eq("ADMIN_USER_DISABLED"), detailCaptor.capture()
        );
        assertEquals("ENABLED", detailCaptor.getValue().get("oldStatus"));
        assertEquals("DISABLED", detailCaptor.getValue().get("newStatus"));
        assertEquals(2, detailCaptor.getValue().get("count"));
        verify(auditLogService).scheduleOutboxFlushAfterCommit(anyInt());
        verify(auditLogService, never()).recordInCurrentTx(
                eq(AuditEventType.USER_DISABLED), any(), any(), any(), any(), any(), eq(true), any(), any());
    }

    @Test
    void enablesUserWritesDirectAuditAndPropagatesFailureForRollback() {
        when(sysUserMapper.selectUserDetailRowById(5L)).thenReturn(row(5L, "T10005", "teacher", "DISABLED"));
        when(sysRoleMapper.selectRoleCodesByUserId(5L)).thenReturn(List.of("teacher"));
        when(sysUserMapper.selectByIdForUpdate(5L)).thenReturn(user(5L, "T10005", "teacher", "DISABLED"));
        when(sysUserMapper.enableUserByAdmin(eq(5L), eq("1"), any())).thenReturn(1);
        doThrow(new DataAccessResourceFailureException("audit down"))
                .when(auditLogService).recordInCurrentTx(
                        eq(AuditEventType.USER_ENABLED), eq(1L), eq(5L), eq(10L), eq("Web"),
                        eq("127.0.0.1"), eq(true), eq("ADMIN_USER_ENABLED"), any());

        assertThrows(DataAccessResourceFailureException.class, () ->
                service.updateUserStatus(independentAdmin(1L), 5L, statusBo("ENABLED"), meta(),
                        "/api/web/system/users/5/status"));
        verify(userSessionRevocationService, never()).revokeAllUserSessionsInCurrentTx(any(), any(), any(), any());
    }

    @Test
    void skipsUpdateAndAuditWhenStatusUnchanged() {
        when(sysUserMapper.selectUserDetailRowById(5L)).thenReturn(row(5L, "T10005", "teacher", "ENABLED"));
        when(sysRoleMapper.selectRoleCodesByUserId(5L)).thenReturn(List.of("teacher"));
        when(sysUserMapper.selectByIdForUpdate(5L)).thenReturn(user(5L, "T10005", "teacher", "ENABLED"));

        service.updateUserStatus(independentAdmin(1L), 5L, statusBo("ENABLED"), meta(),
                "/api/web/system/users/5/status");

        verify(sysUserMapper, never()).enableUserByAdmin(any(), any(), any());
        verify(auditLogService, never()).recordInCurrentTx(any(), any(), any(), any(), any(), any(), eq(true), any(), any());
        verify(auditLogService, never()).enqueueOutboxInCurrentTx(
                any(), any(), any(), isNull(), any(), any(), eq(true), any(), any());
    }

    private UpdateUserStatusBO statusBo(String status) {
        return objectMapper.readValue("{\"status\":\"" + status + "\"}", UpdateUserStatusBO.class);
    }

    private static LoginUser independentAdmin(Long userId) {
        LoginUser u = new LoginUser();
        u.setUserId(userId);
        u.setSessionId(10L);
        u.setClientType("Web");
        u.setUserType("admin");
        u.setRoles(Set.of("admin"));
        u.setPermissions(Set.of("system:user:change-status"));
        return u;
    }

    private static LoginUser dualRoleTeacher(Long userId) {
        LoginUser u = new LoginUser();
        u.setUserId(userId);
        u.setSessionId(20L);
        u.setClientType("Web");
        u.setUserType("teacher");
        u.setRoles(Set.of("teacher", "admin"));
        u.setPermissions(Set.of("system:user:change-status"));
        return u;
    }

    private static HttpRequestMeta meta() {
        return new HttpRequestMeta("127.0.0.1", "JUnit", "Test");
    }

    private static UserQueryRow row(Long id, String username, String userType, String status) {
        UserQueryRow r = new UserQueryRow();
        r.setId(id);
        r.setUsername(username);
        r.setUserType(userType);
        r.setStatus(status);
        return r;
    }

    private static SysUser user(Long id, String username, String userType, String status) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setUsername(username);
        u.setUserType(userType);
        u.setStatus(status);
        return u;
    }
}
