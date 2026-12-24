package cn.learnloop.system.system.service.profile;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.ChangePasswordBO;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.AuthRateLimiter;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.PasswordPolicyValidator;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import cn.learnloop.system.system.service.user.UserProfileAssembler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChangePasswordServiceTest {

    private static final String OLD_PASS = "CurrentStrongPass-2026!";
    private static final String NEW_PASS = "BrandNewStrongPass-2026!";
    private static final String OLD_HASH = "$2a$10$oldhash";
    private static final String NEW_HASH = "$2a$10$newhash";

    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private SysRoleMapper sysRoleMapper;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthRateLimiter authRateLimiter;
    @Mock
    private UserSessionRevocationService userSessionRevocationService;

    private ProfileServiceImpl service;

    @BeforeEach
    void setUp() {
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
        service = new ProfileServiceImpl(
                sysUserMapper,
                sysRoleMapper,
                new UserProfileAssembler(),
                auditLogService,
                passwordEncoder,
                new PasswordPolicyValidator(),
                authRateLimiter,
                userSessionRevocationService,
                txManager
        );
    }

    @Test
    void masksPasswordsInToStringAndRejectsUnknownFields() {
        ChangePasswordBO bo = new ChangePasswordBO();
        bo.setOldPassword(OLD_PASS);
        bo.setNewPassword(NEW_PASS);
        assertFalse(bo.toString().contains(OLD_PASS));
        assertFalse(bo.toString().contains(NEW_PASS));

        bo.captureUnknownField("userId", "999");
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.changeMyPassword(actor(), bo, null, "/api/web/profile/change-password"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex.getCode());
        verify(authRateLimiter, never()).assertChangePasswordAllowed(any());
    }

    @Test
    void rejectsWrongAndOversizedOldPasswordWithFailureAuditAndRateLimitCount() {
        LoginUser actor = actor();
        when(sysUserMapper.selectById(10L)).thenReturn(enabledUser(10L, "T10001", 2L));
        when(passwordEncoder.matches("WrongOldPass-2026!", OLD_HASH)).thenReturn(false);

        ChangePasswordBO wrongBo = bo("WrongOldPass-2026!", NEW_PASS);
        ServiceException ex1 = assertThrows(ServiceException.class,
                () -> service.changeMyPassword(actor, wrongBo, new HttpRequestMeta("127.0.0.1", "JUnit", "JUnit"), "/api/web/profile/change-password"));
        assertEquals(AuthErrorCodeConstants.OLD_PASSWORD_WRONG.code(), ex1.getCode());
        verify(authRateLimiter).recordChangePasswordFailure(10L);

        // > 72 UTF-8 bytes oldPassword must NOT throw IllegalArgumentException from BCryptPasswordEncoder
        ChangePasswordBO over72 = bo("x".repeat(80), NEW_PASS);
        ServiceException ex2 = assertThrows(ServiceException.class,
                () -> service.changeMyPassword(actor, over72, null, "/api/web/profile/change-password"));
        assertEquals(AuthErrorCodeConstants.OLD_PASSWORD_WRONG.code(), ex2.getCode());
        verify(passwordEncoder, never()).matches(eq("x".repeat(80)), any());
    }

    @Test
    void enforcesRateLimitAndRedisUnavailableFailClosed() {
        LoginUser actor = actor();
        ChangePasswordBO bo = bo(OLD_PASS, NEW_PASS);

        doThrow(new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "修改密码尝试次数过多，请稍后再试"))
                .when(authRateLimiter).assertChangePasswordAllowed(10L);
        assertEquals(GlobalErrorCodeConstants.TOO_MANY_REQUESTS.code(),
                assertThrows(ServiceException.class,
                        () -> service.changeMyPassword(actor, bo, null, "/api/web/profile/change-password")).getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.PASSWORD_CHANGED), eq(10L), eq(10L), eq(55L), eq("Web"), any(), eq(false), eq("RATE_LIMITED"), any());
        verify(sysUserMapper, never()).selectById(any());

        doThrow(new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE))
                .when(authRateLimiter).assertChangePasswordAllowed(10L);
        assertEquals(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE.code(),
                assertThrows(ServiceException.class,
                        () -> service.changeMyPassword(actor, bo, null, "/api/web/profile/change-password")).getCode());
    }

    @Test
    void rejectsWeakSameAsCurrentAndOverlongNewPasswordsWithoutIncrementingFailureCount() {
        LoginUser actor = actor();
        when(sysUserMapper.selectById(10L)).thenReturn(enabledUser(10L, "teacher_username_15", 1L));
        when(passwordEncoder.matches(OLD_PASS, OLD_HASH)).thenReturn(true);

        // Short (<15 code points)
        assertEquals(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION.code(),
                assertThrows(ServiceException.class,
                        () -> service.changeMyPassword(actor, bo(OLD_PASS, "short-pass-14!"), null, "/api/web/profile/change-password")).getCode());

        // >72 UTF-8 bytes (25 Chinese chars = 75 bytes)
        assertEquals(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION.code(),
                assertThrows(ServiceException.class,
                        () -> service.changeMyPassword(actor, bo(OLD_PASS, "汉".repeat(25)), null, "/api/web/profile/change-password")).getCode());

        // Common weak password
        assertEquals(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION.code(),
                assertThrows(ServiceException.class,
                        () -> service.changeMyPassword(actor, bo(OLD_PASS, "123456789012345"), null, "/api/web/profile/change-password")).getCode());

        // Same as username
        assertEquals(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION.code(),
                assertThrows(ServiceException.class,
                        () -> service.changeMyPassword(actor, bo(OLD_PASS, "teacher_username_15"), null, "/api/web/profile/change-password")).getCode());

        // Same as current password
        assertEquals(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION.code(),
                assertThrows(ServiceException.class,
                        () -> service.changeMyPassword(actor, bo(OLD_PASS, OLD_PASS), null, "/api/web/profile/change-password")).getCode());

        verify(authRateLimiter, never()).recordChangePasswordFailure(any());
        verify(userSessionRevocationService, never()).revokeAllUserSessionsInCurrentTx(any(), any(), any(), any());
    }

    @Test
    void updatesPasswordRevokesAllSessionsAuditsWithoutSecretsAndClearsFailures() {
        LoginUser actor = actor();
        SysUser user = enabledUser(10L, "T10001", 3L);
        when(sysUserMapper.selectById(10L)).thenReturn(user);
        when(passwordEncoder.matches(OLD_PASS, OLD_HASH)).thenReturn(true);
        when(passwordEncoder.matches(NEW_PASS, OLD_HASH)).thenReturn(false);
        when(passwordEncoder.encode(NEW_PASS)).thenReturn(NEW_HASH);
        when(sysUserMapper.updatePasswordBySelf(eq(10L), eq(3L), eq(NEW_HASH), eq("10"), any())).thenReturn(1);
        when(userSessionRevocationService.revokeAllUserSessionsInCurrentTx(eq(10L), eq(10L), eq("PASSWORD_CHANGED"), eq("127.0.0.1")))
                .thenReturn(2);

        service.changeMyPassword(actor, bo(OLD_PASS, NEW_PASS), new HttpRequestMeta("127.0.0.1", "JUnit", "JUnit"), "/api/web/profile/change-password");

        verify(sysUserMapper).lockUserById(10L);
        verify(sysUserMapper).updatePasswordBySelf(eq(10L), eq(3L), eq(NEW_HASH), eq("10"), any());
        verify(userSessionRevocationService).revokeAllUserSessionsInCurrentTx(10L, 10L, "PASSWORD_CHANGED", "127.0.0.1");
        verify(authRateLimiter).clearChangePasswordFailures(10L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> detailCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).recordInCurrentTx(
                eq(AuditEventType.PASSWORD_CHANGED), eq(10L), eq(10L), eq(55L), eq("Web"), eq("127.0.0.1"),
                eq(true), eq("SELF_PASSWORD_CHANGE"), detailCaptor.capture()
        );
        Map<String, Object> detail = detailCaptor.getValue();
        assertEquals(2, detail.get("count"));
        assertEquals("SELF_PASSWORD_CHANGE", detail.get("reason"));
        assertFalse(detail.toString().contains(OLD_PASS));
        assertFalse(detail.toString().contains(NEW_PASS));
        assertFalse(detail.toString().contains(NEW_HASH));
    }

    private static ChangePasswordBO bo(String oldPwd, String newPwd) {
        ChangePasswordBO bo = new ChangePasswordBO();
        bo.setOldPassword(oldPwd);
        bo.setNewPassword(newPwd);
        return bo;
    }

    private static SysUser enabledUser(Long id, String username, Long credVersion) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setUsername(username);
        user.setPasswordHash(OLD_HASH);
        user.setStatus("ENABLED");
        user.setDeleted(false);
        user.setCredentialVersion(credVersion);
        return user;
    }

    private static LoginUser actor() {
        LoginUser user = new LoginUser();
        user.setUserId(10L);
        user.setSessionId(55L);
        user.setUserType("teacher");
        user.setClientType("Web");
        user.setRoles(Set.of("teacher"));
        return user;
    }
}
