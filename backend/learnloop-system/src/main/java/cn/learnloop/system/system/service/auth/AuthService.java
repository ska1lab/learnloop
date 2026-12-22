package cn.learnloop.system.system.service.auth;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.LoginBO;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysSessionToken;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.vo.AuthMeVO;
import cn.learnloop.system.system.domain.vo.LoginVO;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysSessionTokenMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.UsernameNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * M1 核心认证服务：登录、当前用户查询、当前会话退出。
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    /** 不存在账号时执行一次虚拟 BCrypt 校验，减小枚举时间差 */
    private static final String DUMMY_BCRYPT_HASH =
            "$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5R3Z5i5N2r3B2dS4w1eR6uX8y9Z0a";

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysPermissionMapper permissionMapper;
    private final SysSessionMapper sessionMapper;
    private final SysSessionTokenMapper sessionTokenMapper;
    private final PasswordEncoder passwordEncoder;
    private final OpaqueTokenService tokenService;
    private final SessionCacheService sessionCacheService;
    private final AuthRateLimiter rateLimiter;
    private final AuditLogService auditLogService;
    private final AuthProperties properties;

    @Transactional(rollbackFor = Exception.class)
    public LoginOutcome login(ClientType clientType, LoginBO bo, HttpRequestMeta meta) {
        String normalizedUsername = UsernameNormalizer.normalizeForLookup(bo.getUsername());
        String clientIp = AuditLogService.sanitizeIp(meta.clientIp());

        try {
            rateLimiter.assertLoginAllowed(normalizedUsername, clientIp);
        } catch (ServiceException ex) {
            if (GlobalErrorCodeConstants.TOO_MANY_REQUESTS.code().equals(ex.getCode())) {
                auditLogService.recordIndependent(
                        AuditEventType.LOGIN_RATE_LIMITED,
                        null, null, null,
                        clientType.getCode(), clientIp,
                        false, "RATE_LIMITED",
                        Map.of("username", normalizedUsername, "clientType", clientType.getCode())
                );
            }
            throw ex;
        }

        SysUser user = userMapper.selectByNormalizedUsername(bo.getUsername());
        if (user == null) {
            passwordEncoder.matches(bo.getPassword(), DUMMY_BCRYPT_HASH);
            failLogin(normalizedUsername, null, clientType, clientIp, "USER_NOT_FOUND");
        }

        if (!passwordEncoder.matches(bo.getPassword(), user.getPasswordHash())) {
            failLogin(normalizedUsername, user.getId(), clientType, clientIp, "INVALID_PASSWORD");
        }

        if (!UserStatus.ENABLED.getCode().equals(user.getStatus())) {
            failLogin(normalizedUsername, user.getId(), clientType, clientIp, "ACCOUNT_DISABLED");
        }

        if (!clientType.allowsUserType(user.getUserType())) {
            failLogin(normalizedUsername, user.getId(), clientType, clientIp, "CLIENT_NOT_ALLOWED");
        }

        rateLimiter.clearAccountLoginFailures(normalizedUsername);

        if (Boolean.TRUE.equals(user.getMustChangePassword())) {
            // 需改密账号不得签发正常会话或刷新 Cookie；完整受限凭据流程在 T05 实现
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_REQUIRED);
        }

        Instant now = Instant.now();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        Duration accessTtl = properties.getAccessTokenTtl();
        Duration refreshTtl = clientType == ClientType.WEB
                ? properties.getWebRefreshTokenTtl()
                : properties.getMobileRefreshTokenTtl();

        Instant sessionExpiresInstant = now.plus(refreshTtl);
        Instant accessExpiresInstant = now.plus(accessTtl);
        if (accessExpiresInstant.isAfter(sessionExpiresInstant)) {
            accessExpiresInstant = sessionExpiresInstant;
        }

        SysSession session = new SysSession();
        session.setUserId(user.getId());
        session.setClientType(clientType.getCode());
        session.setDeviceInfo(truncate(meta.deviceInfo(), 255));
        session.setLoginIp(clientIp);
        session.setUserAgent(truncate(meta.userAgent(), 512));
        session.setLoginAt(nowUtc);
        session.setLastActiveAt(nowUtc);
        session.setExpiresAt(LocalDateTime.ofInstant(sessionExpiresInstant, ZoneOffset.UTC));
        sessionMapper.insertSession(session);

        String rawAccessToken = tokenService.generateToken();
        String rawRefreshToken = tokenService.generateToken();
        byte[] accessHash = tokenService.sha256(rawAccessToken);
        byte[] refreshHash = tokenService.sha256(rawRefreshToken);

        SysSessionToken tokenRow = new SysSessionToken();
        tokenRow.setSessionId(session.getId());
        tokenRow.setGeneration(1);
        tokenRow.setAccessTokenHash(accessHash);
        tokenRow.setRefreshTokenHash(refreshHash);
        tokenRow.setIssuedAt(nowUtc);
        tokenRow.setAccessExpiresAt(LocalDateTime.ofInstant(accessExpiresInstant, ZoneOffset.UTC));
        tokenRow.setRefreshExpiresAt(LocalDateTime.ofInstant(sessionExpiresInstant, ZoneOffset.UTC));
        sessionTokenMapper.insertToken(tokenRow);

        SysUser updateLogin = new SysUser();
        updateLogin.setId(user.getId());
        updateLogin.setLastLoginAt(nowUtc);
        userMapper.updateById(updateLogin);

        List<String> roles = roleMapper.selectRoleCodesByUserId(user.getId());
        List<String> permissions = permissionMapper.selectPermissionCodesByUserId(user.getId());

        auditLogService.recordInCurrentTx(
                AuditEventType.LOGIN_SUCCESS,
                user.getId(), user.getId(), session.getId(),
                clientType.getCode(), clientIp,
                true, null,
                Map.of("username", user.getUsername(), "clientType", clientType.getCode())
        );

        String accessHashHex = tokenService.toHex(accessHash);
        SessionCacheService.CachedAccessToken cached = new SessionCacheService.CachedAccessToken(
                user.getId(),
                session.getId(),
                clientType.getCode(),
                user.getUserType(),
                Set.copyOf(roles),
                Set.copyOf(permissions),
                accessExpiresInstant.getEpochSecond(),
                sessionExpiresInstant.getEpochSecond()
        );
        Duration cacheTtl = Duration.between(now, accessExpiresInstant);
        afterCommit(() -> sessionCacheService.put(accessHashHex, cached, cacheTtl));

        LoginVO vo = LoginVO.builder()
                .loginState("AUTHENTICATED")
                .accessToken(rawAccessToken)
                .expiresIn(cacheTtl.getSeconds())
                .sessionExpiresAt(sessionExpiresInstant.toString())
                .build();
        return new LoginOutcome(vo, rawRefreshToken, refreshTtl.getSeconds());
    }

    public AuthMeVO getCurrentUser(LoginUser loginUser) {
        if (loginUser == null || loginUser.getUserId() == null) {
            throw new ServiceException(GlobalErrorCodeConstants.UNAUTHORIZED);
        }
        SysUser user = userMapper.selectById(loginUser.getUserId());
        if (user == null || Boolean.TRUE.equals(user.getDeleted()) || !UserStatus.ENABLED.getCode().equals(user.getStatus())) {
            throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
        }
        List<String> roles = roleMapper.selectRoleCodesByUserId(user.getId());
        List<String> permissions = permissionMapper.selectPermissionCodesByUserId(user.getId());
        return AuthMeVO.builder()
                .id(String.valueOf(user.getId()))
                .username(user.getUsername())
                .realName(user.getRealName())
                .userType(user.getUserType())
                .avatarUrl(user.getAvatarUrl())
                .roles(roles)
                .permissions(permissions)
                .build();
    }

    /**
     * 退出当前会话：若携带 Bearer 访问令牌，仅绑定该访问令牌所属会话，绝不回落撤销后续新会话。
     * 返回 true 表示可安全清除当前终端刷新 Cookie（不误清后续新会话）。
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean logout(ClientType clientType, String accessToken, String refreshCookieToken, HttpRequestMeta meta) {
        SysSessionToken matchedToken = null;
        if (accessToken != null && !accessToken.isBlank()) {
            matchedToken = sessionTokenMapper.selectByAccessTokenHash(tokenService.sha256(accessToken));
        } else if (refreshCookieToken != null && !refreshCookieToken.isBlank()) {
            matchedToken = sessionTokenMapper.selectByRefreshTokenHash(tokenService.sha256(refreshCookieToken));
        }

        if (matchedToken == null) {
            return accessToken == null || accessToken.isBlank();
        }

        SysSession session = sessionMapper.selectById(matchedToken.getSessionId());
        if (session == null || !clientType.getCode().equals(session.getClientType())) {
            return false;
        }

        revokeSessionInCurrentTx(session, session.getUserId(), "LOGOUT", AuditEventType.LOGOUT, meta.clientIp());

        if (accessToken == null || accessToken.isBlank() || refreshCookieToken == null || refreshCookieToken.isBlank()) {
            return true;
        }
        SysSessionToken cookieToken = sessionTokenMapper.selectByRefreshTokenHash(tokenService.sha256(refreshCookieToken));
        return cookieToken != null && session.getId().equals(cookieToken.getSessionId());
    }

    @Transactional(rollbackFor = Exception.class)
    public void revokeSessionInCurrentTx(SysSession session,
                                         Long actorUserId,
                                         String reason,
                                         AuditEventType eventType,
                                         String clientIp) {
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
        int updated = sessionMapper.revokeIfActive(session.getId(), nowUtc, reason);
        SysSessionToken activeToken = sessionTokenMapper.selectActiveBySessionId(session.getId());
        String activeHashHex = activeToken != null ? tokenService.toHex(activeToken.getAccessTokenHash()) : null;

        if (updated > 0) {
            auditLogService.enqueueOutboxInCurrentTx(
                    eventType,
                    actorUserId,
                    session.getUserId(),
                    session.getId(),
                    session.getClientType(),
                    clientIp,
                    true,
                    reason,
                    Map.of("reason", reason, "clientType", session.getClientType())
            );
            afterCommit(() -> {
                if (activeHashHex != null) {
                    sessionCacheService.evict(activeHashHex);
                }
                auditLogService.flushOutboxBatch(20);
            });
        } else if (activeHashHex != null) {
            afterCommit(() -> sessionCacheService.evict(activeHashHex));
        }
    }

    private void failLogin(String normalizedUsername,
                           Long targetUserId,
                           ClientType clientType,
                           String clientIp,
                           String reasonCode) {
        auditLogService.recordIndependent(
                AuditEventType.LOGIN_FAILURE,
                null, targetUserId, null,
                clientType.getCode(), clientIp,
                false, reasonCode,
                Map.of("username", normalizedUsername, "reason", reasonCode, "clientType", clientType.getCode())
        );
        rateLimiter.recordLoginFailure(normalizedUsername, clientIp);
        throw new ServiceException(AuthErrorCodeConstants.INVALID_CREDENTIALS);
    }

    private static String truncate(String val, int maxLen) {
        if (val == null || val.isBlank()) {
            return null;
        }
        String trimmed = val.strip();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }

    private static void afterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }
}
