package cn.learnloop.module.system.service.auth;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthLoginReqVO;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthLoginRespVO;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthUserInfoRespVO;
import cn.learnloop.module.system.dal.dataobject.OAuth2AccessTokenDO;
import cn.learnloop.module.system.dal.dataobject.OAuth2RefreshTokenDO;
import cn.learnloop.module.system.dal.dataobject.SystemUserDO;
import cn.learnloop.module.system.dal.mapper.OAuth2AccessTokenMapper;
import cn.learnloop.module.system.dal.mapper.OAuth2RefreshTokenMapper;
import cn.learnloop.module.system.dal.mapper.SystemUserMapper;
import cn.learnloop.module.system.dal.redis.OAuth2TokenRedisDAO;
import cn.learnloop.module.system.enums.SystemErrorCodeConstants;
import cn.learnloop.module.system.service.permission.PermissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private SystemUserMapper userMapper;
    @Mock
    private OAuth2AccessTokenMapper accessTokenMapper;
    @Mock
    private OAuth2RefreshTokenMapper refreshTokenMapper;
    @Mock
    private OAuth2TokenRedisDAO tokenRedisDAO;
    @Mock
    private PermissionService permissionService;

    private PasswordEncoder passwordEncoder;
    private AuthServiceImpl authService;
    private RedisPgTokenAuthenticator authenticator;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        AuthProperties props = new AuthProperties();
        props.setAccessTokenTtl(Duration.ofHours(2));
        props.setRefreshTokenTtl(Duration.ofDays(14));
        authService = new AuthServiceImpl(
                userMapper, accessTokenMapper, refreshTokenMapper,
                tokenRedisDAO, permissionService, passwordEncoder, props
        );
        authenticator = new RedisPgTokenAuthenticator(
                tokenRedisDAO, accessTokenMapper, userMapper, permissionService
        );
    }

    private SystemUserDO activeUser() {
        SystemUserDO user = new SystemUserDO();
        user.setId(10L);
        user.setUsername("teacher01");
        user.setPassword(passwordEncoder.encode("secret123"));
        user.setNickname("张老师");
        user.setUserType("teacher");
        user.setDeptId(1L);
        user.setStatus(0);
        return user;
    }

    @Test
    void loginIssuesDoubleTokensAndCachesInRedis() {
        SystemUserDO user = activeUser();
        when(userMapper.selectByUsername("teacher01")).thenReturn(user);
        when(permissionService.getUserRoleCodes(10L)).thenReturn(Set.of("teacher"));
        when(permissionService.getUserPermissions(10L)).thenReturn(Set.of("course:read"));

        AuthLoginReqVO req = new AuthLoginReqVO();
        req.setUsername("teacher01");
        req.setPassword("secret123");

        AuthLoginRespVO resp = authService.login(req);
        assertEquals(10L, resp.getUserId());
        assertNotNull(resp.getAccessToken());
        assertNotNull(resp.getRefreshToken());
        verify(refreshTokenMapper).insert(any(OAuth2RefreshTokenDO.class));
        verify(accessTokenMapper).insert(any(OAuth2AccessTokenDO.class));
        verify(tokenRedisDAO).set(eq(resp.getAccessToken()), any(LoginUser.class), eq(Duration.ofHours(2)));
    }

    @Test
    void loginRejectsWrongPassword() {
        when(userMapper.selectByUsername("teacher01")).thenReturn(activeUser());

        AuthLoginReqVO req = new AuthLoginReqVO();
        req.setUsername("teacher01");
        req.setPassword("wrong");

        ServiceException ex = assertThrows(ServiceException.class, () -> authService.login(req));
        assertEquals(SystemErrorCodeConstants.AUTH_LOGIN_BAD_CREDENTIALS.code(), ex.getCode());
        verifyNoInteractions(tokenRedisDAO);
    }

    @Test
    void loginRejectsDisabledUser() {
        SystemUserDO disabled = activeUser();
        disabled.setStatus(1);
        when(userMapper.selectByUsername("teacher01")).thenReturn(disabled);

        AuthLoginReqVO req = new AuthLoginReqVO();
        req.setUsername("teacher01");
        req.setPassword("secret123");

        ServiceException ex = assertThrows(ServiceException.class, () -> authService.login(req));
        assertEquals(SystemErrorCodeConstants.AUTH_LOGIN_USER_DISABLED.code(), ex.getCode());
    }

    @Test
    void refreshTokenRevokesOldAccessTokenAndIssuesNewOne() {
        OAuth2RefreshTokenDO refresh = new OAuth2RefreshTokenDO();
        refresh.setRefreshToken("rt-1");
        refresh.setUserId(10L);
        refresh.setExpiresTime(LocalDateTime.now().plusDays(1));
        when(refreshTokenMapper.selectByRefreshToken("rt-1")).thenReturn(refresh);
        when(userMapper.selectById(10L)).thenReturn(activeUser());

        OAuth2AccessTokenDO oldAccess = new OAuth2AccessTokenDO();
        oldAccess.setAccessToken("at-old");
        oldAccess.setRefreshToken("rt-1");
        when(accessTokenMapper.selectListByRefreshToken("rt-1")).thenReturn(List.of(oldAccess));
        when(permissionService.getUserRoleCodes(10L)).thenReturn(Set.of("teacher"));
        when(permissionService.getUserPermissions(10L)).thenReturn(Set.of());

        AuthLoginRespVO resp = authService.refreshToken("rt-1");
        assertNotEquals("at-old", resp.getAccessToken());
        verify(tokenRedisDAO).deleteList(List.of("at-old"));
        verify(accessTokenMapper).deleteByRefreshToken("rt-1");
        verify(accessTokenMapper).insert(any(OAuth2AccessTokenDO.class));
    }

    @Test
    void refreshTokenRejectsExpiredToken() {
        OAuth2RefreshTokenDO expired = new OAuth2RefreshTokenDO();
        expired.setRefreshToken("rt-exp");
        expired.setUserId(10L);
        expired.setExpiresTime(LocalDateTime.now().minusMinutes(1));
        when(refreshTokenMapper.selectByRefreshToken("rt-exp")).thenReturn(expired);

        ServiceException ex = assertThrows(ServiceException.class, () -> authService.refreshToken("rt-exp"));
        assertEquals(SystemErrorCodeConstants.AUTH_REFRESH_TOKEN_INVALID.code(), ex.getCode());
    }

    @Test
    void logoutRevokesRedisAndPgForAccessAndRefreshTokens() {
        OAuth2AccessTokenDO access = new OAuth2AccessTokenDO();
        access.setAccessToken("at-1");
        access.setRefreshToken("rt-1");
        when(accessTokenMapper.selectByAccessToken("at-1")).thenReturn(access);
        when(accessTokenMapper.selectListByRefreshToken("rt-1")).thenReturn(List.of());

        authService.logout("at-1");

        verify(tokenRedisDAO).delete("at-1");
        verify(accessTokenMapper).deleteByAccessToken("at-1");
        verify(accessTokenMapper).deleteByRefreshToken("rt-1");
        verify(refreshTokenMapper).deleteByRefreshToken("rt-1");
    }

    @Test
    void kickOutRevokesAllUserTokens() {
        OAuth2AccessTokenDO t1 = new OAuth2AccessTokenDO();
        t1.setAccessToken("at-1");
        OAuth2AccessTokenDO t2 = new OAuth2AccessTokenDO();
        t2.setAccessToken("at-2");
        when(accessTokenMapper.selectListByUserId(10L)).thenReturn(List.of(t1, t2));

        authService.kickOutUser(10L);

        verify(tokenRedisDAO).deleteList(List.of("at-1", "at-2"));
        verify(accessTokenMapper).deleteByUserId(10L);
        verify(refreshTokenMapper).deleteByUserId(10L);
    }

    @Test
    void authenticatorRejectsExpiredTokenAndFallsBackToPgOnCacheMiss() {
        when(tokenRedisDAO.get("at-exp")).thenReturn(Optional.empty());
        OAuth2AccessTokenDO expired = new OAuth2AccessTokenDO();
        expired.setAccessToken("at-exp");
        expired.setUserId(10L);
        expired.setExpiresTime(LocalDateTime.now().minusSeconds(5));
        when(accessTokenMapper.selectByAccessToken("at-exp")).thenReturn(expired);

        assertTrue(authenticator.authenticate("at-exp").isEmpty());

        when(tokenRedisDAO.get("at-valid")).thenReturn(Optional.empty());
        OAuth2AccessTokenDO valid = new OAuth2AccessTokenDO();
        valid.setAccessToken("at-valid");
        valid.setUserId(10L);
        valid.setExpiresTime(LocalDateTime.now().plusMinutes(30));
        when(accessTokenMapper.selectByAccessToken("at-valid")).thenReturn(valid);
        when(userMapper.selectById(10L)).thenReturn(activeUser());
        when(permissionService.getUserRoleCodes(10L)).thenReturn(Set.of("teacher"));
        when(permissionService.getUserPermissions(10L)).thenReturn(Set.of("course:read"));

        Optional<LoginUser> resolved = authenticator.authenticate("at-valid");
        assertTrue(resolved.isPresent());
        assertEquals(10L, resolved.get().getUserId());
        verify(tokenRedisDAO).set(eq("at-valid"), any(LoginUser.class), any(Duration.class));
    }

    @Test
    void userDoToStringAndUserInfoExcludePasswordHash() {
        SystemUserDO user = activeUser();
        assertFalse(user.toString().contains(user.getPassword()));

        when(userMapper.selectById(10L)).thenReturn(user);
        when(permissionService.getUserRoleCodes(10L)).thenReturn(Set.of("teacher"));
        when(permissionService.getUserPermissions(10L)).thenReturn(Set.of("course:read"));

        AuthUserInfoRespVO info = authService.getUserInfo(10L);
        assertEquals("teacher01", info.getUsername());
        assertFalse(info.toString().contains("password"));
    }
}
