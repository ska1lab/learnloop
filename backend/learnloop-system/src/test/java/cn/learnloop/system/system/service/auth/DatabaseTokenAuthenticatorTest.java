package cn.learnloop.system.system.service.auth;

import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.framework.security.TokenAuthFailureException;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysSessionTokenMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DatabaseTokenAuthenticatorTest {

    @Mock
    private OpaqueTokenService tokenService;
    @Mock
    private SessionCacheService sessionCacheService;
    @Mock
    private SysSessionTokenMapper sessionTokenMapper;
    @Mock
    private SysSessionMapper sessionMapper;
    @Mock
    private SysUserMapper userMapper;
    @Mock
    private SysRoleMapper roleMapper;
    @Mock
    private SysPermissionMapper permissionMapper;

    @InjectMocks
    private DatabaseTokenAuthenticator authenticator;

    @Test
    void failsClosedAndEvictsWhenCachedCredentialVersionIsNull() {
        byte[] hash = new byte[]{1, 2, 3};
        String hex = "010203";
        SessionCacheService.CachedAccessToken cached = new SessionCacheService.CachedAccessToken();
        cached.setUserId(10L);
        cached.setSessionId(20L);
        cached.setCredentialVersion(null);

        Map<String, Object> state = new HashMap<>();
        state.put("rotated_at", null);
        state.put("revoked_at", null);
        state.put("expires_at", LocalDateTime.now(ZoneOffset.UTC).plusHours(1));
        state.put("access_expires_at", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(10));
        state.put("status", "ENABLED");
        state.put("deleted", false);
        state.put("credential_version", 2L);

        when(tokenService.sha256("raw-token")).thenReturn(hash);
        when(tokenService.toHex(hash)).thenReturn(hex);
        when(sessionCacheService.get(hex)).thenReturn(Optional.of(cached));
        when(sessionMapper.selectAuthoritativeStateByAccessTokenHash(any(byte[].class))).thenReturn(state);

        TokenAuthFailureException ex = assertThrows(
                TokenAuthFailureException.class,
                () -> authenticator.authenticate("raw-token")
        );
        assertEquals(AuthErrorCodeConstants.SESSION_REVOKED.code(), ex.getErrorCode().code());
        verify(sessionCacheService).evict(hex);
    }
}
