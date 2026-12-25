package cn.learnloop.system.system.service.auth;

import cn.learnloop.system.infra.service.AvatarReference;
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
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * M1 核心认证服务实现：登录、令牌轮换、当前用户查询、当前会话退出与强制改密。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements IAuthService {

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
    private final PasswordChangeTokenStore passwordChangeTokenStore;
    private final PasswordPolicyValidator passwordPolicyValidator;
    private final UserSessionRevocationService userSessionRevocationService;
    private final PlatformTransactionManager transactionManager;

    @Override
    public LoginOutcome login(ClientType clientType, LoginBO bo, HttpRequestMeta meta) {
        String normalizedUsername = UsernameNormalizer.normalizeForLookup(bo.getUsername());
        String clientIp = AuditLogService.sanitizeIp(meta.clientIp());

        try {
            rateLimiter.assertLoginAllowed(normalizedUsername, clientIp);
        } catch (ServiceException ex) {
            if (GlobalErrorCodeConstants.TOO_MANY_REQUESTS.code().equals(ex.getCode())) {
                try {
                    auditLogService.recordIndependent(
                            AuditEventType.LOGIN_RATE_LIMITED,
                            null, null, null,
                            clientType.getCode(), clientIp,
                            false, "RATE_LIMITED",
                            Map.of("username", normalizedUsername, "clientType", clientType.getCode())
                    );
                } catch (Exception auditEx) {
                    log.warn("[audit][login rate-limited audit failed clientType={} err={}]",
                            clientType.getCode(), auditEx.getClass().getSimpleName());
                }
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
            // 需改密账号仅获得 10 分钟有效的 Redis 受限凭据，绝不创建正常会话或刷新 Cookie
            PasswordChangeTokenStore.IssuedToken issued = passwordChangeTokenStore.issue(
                    user.getId(), clientType, user.getCredentialVersion());
            LoginVO vo = LoginVO.builder()
                    .loginState("PASSWORD_CHANGE_REQUIRED")
                    .changePasswordToken(issued.rawToken())
                    .expiresIn(issued.expiresInSeconds())
                    .build();
            return new LoginOutcome(vo, null, 0L);
        }

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        return txTemplate.execute(status -> createAuthenticatedSession(user, clientType, meta, clientIp));
    }

    private LoginOutcome createAuthenticatedSession(SysUser user,
                                                    ClientType clientType,
                                                    HttpRequestMeta meta,
                                                    String clientIp) {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        // 对用户行加锁并重读权威状态，防止并发改名/禁用/改密期间在途登录逃逸创建新会话
        SysUser lockedUser = userMapper.selectByIdForUpdate(user.getId());
        if (lockedUser == null
                || !UserStatus.ENABLED.getCode().equals(lockedUser.getStatus())
                || !Objects.equals(user.getUsername(), lockedUser.getUsername())
                || !Objects.equals(user.getCredentialVersion(), lockedUser.getCredentialVersion())) {
            throw new ServiceException(AuthErrorCodeConstants.INVALID_CREDENTIALS);
        }
        List<String> roles = roleMapper.selectRoleCodesByUserId(lockedUser.getId());
        List<String> permissions = permissionMapper.selectPermissionCodesByUserId(lockedUser.getId());
        boolean isAdminPrivilege = "admin".equals(lockedUser.getUserType()) || roles.contains("admin");
        int maxSessions = isAdminPrivilege
                ? properties.getAdminMaxConcurrentSessions()
                : properties.getRegularMaxConcurrentSessions();
        evictExcessSessionsIfNeeded(user.getId(), maxSessions, nowUtc, clientIp);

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
                sessionExpiresInstant.getEpochSecond(),
                user.getCredentialVersion()
        );
        Duration cacheTtl = Duration.between(now, accessExpiresInstant);
        afterCommit(() -> sessionCacheService.put(accessHashHex, cached, cacheTtl));

        LoginVO vo = LoginVO.builder()
                .loginState("AUTHENTICATED")
                .accessToken(rawAccessToken)
                .expiresIn(cacheTtl.getSeconds())
                .sessionExpiresAt(sessionExpiresInstant.toString())
                .sessionId(String.valueOf(session.getId()))
                .build();
        return new LoginOutcome(vo, rawRefreshToken, refreshTtl.getSeconds());
    }

    /**
     * 原子轮换双令牌：不延长会话绝对到期时间；
     * 先于限流检测已消费刷新令牌重用，确保命中限流时仍立即撤销会话并记录审计（不回滚撤销）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class, noRollbackFor = ServiceException.class)
    public LoginOutcome refresh(ClientType clientType, String rawRefreshToken, HttpRequestMeta meta) {
        String clientIp = AuditLogService.sanitizeIp(meta.clientIp());
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new ServiceException(AuthErrorCodeConstants.REFRESH_TOKEN_INVALID);
        }

        byte[] refreshHash = tokenService.sha256(rawRefreshToken.strip());
        SysSessionToken tokenRow = sessionTokenMapper.selectByRefreshTokenHash(refreshHash);
        if (tokenRow == null) {
            throw new ServiceException(AuthErrorCodeConstants.REFRESH_TOKEN_INVALID);
        }

        SysSession session = sessionMapper.selectByIdForUpdate(tokenRow.getSessionId());
        if (session == null || !clientType.getCode().equals(session.getClientType())) {
            throw new ServiceException(AuthErrorCodeConstants.REFRESH_TOKEN_INVALID);
        }

        // 加锁后重读并锁定刷新令牌行（绕过 MyBatis 一级缓存），防止并发重复刷新看到旧 rotatedAt == null 而被 429 掩盖重用检测
        SysSessionToken lockedTokenRow = sessionTokenMapper.selectByRefreshTokenHashForUpdate(refreshHash);
        if (lockedTokenRow == null) {
            throw new ServiceException(AuthErrorCodeConstants.REFRESH_TOKEN_INVALID);
        }
        tokenRow = lockedTokenRow;

        // 重用已消费的刷新令牌：必须先于限流检查，确保始终撤销所属会话并记录 TOKEN_REUSE_DETECTED（事务不回滚）
        if (tokenRow.getRotatedAt() != null) {
            revokeSessionInCurrentTx(
                    session,
                    session.getUserId(),
                    "TOKEN_REUSE_DETECTED",
                    AuditEventType.TOKEN_REUSE_DETECTED,
                    clientIp
            );
            throw new ServiceException(AuthErrorCodeConstants.REFRESH_TOKEN_INVALID);
        }

        rateLimiter.assertRefreshAllowed(session.getId());

        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        if (session.getRevokedAt() != null) {
            throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
        }

        if (!session.getExpiresAt().isAfter(nowUtc) || !tokenRow.getRefreshExpiresAt().isAfter(nowUtc)) {
            throw new ServiceException(AuthErrorCodeConstants.REFRESH_TOKEN_INVALID);
        }

        SysUser user = userMapper.selectById(session.getUserId());
        if (user == null || Boolean.TRUE.equals(user.getDeleted()) || !UserStatus.ENABLED.getCode().equals(user.getStatus())) {
            revokeSessionInCurrentTx(session, session.getUserId(), "ACCOUNT_DISABLED", AuditEventType.SESSION_REVOKED, clientIp);
            throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
        }

        int rotated = sessionTokenMapper.markRotated(tokenRow.getId(), nowUtc);
        if (rotated != 1) {
            revokeSessionInCurrentTx(
                    session,
                    session.getUserId(),
                    "TOKEN_REUSE_DETECTED",
                    AuditEventType.TOKEN_REUSE_DETECTED,
                    clientIp
            );
            throw new ServiceException(AuthErrorCodeConstants.REFRESH_TOKEN_INVALID);
        }

        Instant sessionExpiresInstant = session.getExpiresAt().toInstant(ZoneOffset.UTC);
        Instant accessExpiresInstant = now.plus(properties.getAccessTokenTtl());
        if (accessExpiresInstant.isAfter(sessionExpiresInstant)) {
            accessExpiresInstant = sessionExpiresInstant;
        }

        String newRawAccessToken = tokenService.generateToken();
        String newRawRefreshToken = tokenService.generateToken();
        byte[] newAccessHash = tokenService.sha256(newRawAccessToken);
        byte[] newRefreshHash = tokenService.sha256(newRawRefreshToken);

        SysSessionToken nextToken = new SysSessionToken();
        nextToken.setSessionId(session.getId());
        nextToken.setGeneration(tokenRow.getGeneration() + 1);
        nextToken.setAccessTokenHash(newAccessHash);
        nextToken.setRefreshTokenHash(newRefreshHash);
        nextToken.setIssuedAt(nowUtc);
        nextToken.setAccessExpiresAt(LocalDateTime.ofInstant(accessExpiresInstant, ZoneOffset.UTC));
        nextToken.setRefreshExpiresAt(session.getExpiresAt());
        sessionTokenMapper.insertToken(nextToken);

        sessionMapper.touchLastActive(session.getId(), nowUtc);

        List<String> roles = roleMapper.selectRoleCodesByUserId(user.getId());
        List<String> permissions = permissionMapper.selectPermissionCodesByUserId(user.getId());

        String oldAccessHashHex = tokenService.toHex(tokenRow.getAccessTokenHash());
        String newAccessHashHex = tokenService.toHex(newAccessHash);
        Duration accessTtl = Duration.between(now, accessExpiresInstant);
        Duration remainingSessionTtl = Duration.between(now, sessionExpiresInstant);

        SessionCacheService.CachedAccessToken cached = new SessionCacheService.CachedAccessToken(
                user.getId(),
                session.getId(),
                clientType.getCode(),
                user.getUserType(),
                Set.copyOf(roles),
                Set.copyOf(permissions),
                accessExpiresInstant.getEpochSecond(),
                sessionExpiresInstant.getEpochSecond(),
                user.getCredentialVersion()
        );
        afterCommit(() -> {
            sessionCacheService.evict(oldAccessHashHex);
            sessionCacheService.put(newAccessHashHex, cached, accessTtl);
        });

        LoginVO vo = LoginVO.builder()
                .loginState("AUTHENTICATED")
                .accessToken(newRawAccessToken)
                .expiresIn(Math.max(0L, accessTtl.getSeconds()))
                .sessionExpiresAt(sessionExpiresInstant.toString())
                .sessionId(String.valueOf(session.getId()))
                .build();
        return new LoginOutcome(vo, newRawRefreshToken, Math.max(0L, remainingSessionTtl.getSeconds()));
    }

    @Override
    public AuthMeVO getCurrentUser(LoginUser loginUser) {
        if (loginUser == null || loginUser.getUserId() == null) {
            throw new ServiceException(GlobalErrorCodeConstants.UNAUTHORIZED);
        }
        try {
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
                    .avatarUrl(AvatarReference.personal(user.getUserType(), user.getAvatarUrl()))
                    .roles(roles)
                    .permissions(permissions)
                    .build();
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.warn("[auth][postgres unavailable during getCurrentUser err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    /**
     * 退出当前会话：若携带 Bearer 访问令牌，仅绑定该访问令牌所属会话，绝不回落撤销后续新会话。
     * 返回 true 表示可安全清除当前终端刷新 Cookie（不误清后续新会话）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean logout(ClientType clientType, String accessToken, String refreshCookieToken, HttpRequestMeta meta) {
        try {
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
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.warn("[auth][postgres unavailable during logout err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    /**
     * 退出当前登录用户的全部设备会话：锁定用户行、递增凭据版本（失效受限改密凭据）、
     * 批量撤销全部活跃会话并写入 outbox 汇总审计。
     */
    @Override
    public void logoutAll(LoginUser actor, HttpRequestMeta meta, String requestPath) {
        if (actor == null || actor.getUserId() == null) {
            throw new ServiceException(GlobalErrorCodeConstants.UNAUTHORIZED);
        }
        Long userId = actor.getUserId();
        String clientIp = meta == null ? null : AuditLogService.sanitizeIp(meta.clientIp());
        try {
            TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
            txTemplate.executeWithoutResult(status -> {
                SysUser locked = userMapper.selectByIdForUpdate(userId);
                if (locked == null
                        || Boolean.TRUE.equals(locked.getDeleted())
                        || !UserStatus.ENABLED.getCode().equals(locked.getStatus())) {
                    throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
                }
                LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
                int updated = userMapper.incrementCredentialVersion(userId, nowUtc);
                if (updated != 1) {
                    throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
                }
                int revokedCount = userSessionRevocationService.revokeAllUserSessionsInCurrentTx(
                        userId, userId, "LOGOUT_ALL", clientIp);

                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("reason", "LOGOUT_ALL");
                detail.put("count", revokedCount);
                detail.put("path", requestPath == null ? "" : requestPath);
                if (actor.getClientType() != null) {
                    detail.put("clientType", actor.getClientType());
                }
                auditLogService.enqueueOutboxInCurrentTx(
                        AuditEventType.LOGOUT,
                        userId,
                        userId,
                        actor.getSessionId(),
                        actor.getClientType(),
                        clientIp,
                        true,
                        "LOGOUT_ALL",
                        detail
                );
                auditLogService.scheduleOutboxFlushAfterCommit(Math.max(20, revokedCount + 5));
            });
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.warn("[auth][postgres unavailable during logoutAll err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    /**
     * 使用受限凭据完成强制改密。成功后原子撤销旧凭据并递增 credential_version，用户需重新登录。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changeRequiredPassword(ClientType clientType,
                                       String rawChangeToken,
                                       String newPassword,
                                       HttpRequestMeta meta) {
        PasswordChangeTokenStore.Record record = passwordChangeTokenStore.peek(rawChangeToken, clientType);
        SysUser user = requireCurrentChangeToken(record);

        // 先校验新密码策略（策略不合格时不消耗受限凭据，便于用户直接修正重提）
        passwordPolicyValidator.validate(newPassword, user.getUsername(), user.getPasswordHash(), passwordEncoder);

        // 原子消费受限凭据，并发重复提交仅一次成功
        PasswordChangeTokenStore.Record consumed = passwordChangeTokenStore.consumeAtomic(rawChangeToken, clientType);
        if (!consumed.getUserId().equals(user.getId())
                || !consumed.getCredentialVersion().equals(user.getCredentialVersion())) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
        }

        String newHash = passwordEncoder.encode(newPassword);
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
        int updated = userMapper.completeRequiredPasswordChange(
                user.getId(), user.getCredentialVersion(), newHash, nowUtc);
        if (updated != 1) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
        }

        auditLogService.recordInCurrentTx(
                AuditEventType.PASSWORD_CHANGED,
                user.getId(), user.getId(), null,
                clientType.getCode(), AuditLogService.sanitizeIp(meta.clientIp()),
                true, "REQUIRED_PASSWORD_CHANGE",
                Map.of("reason", "REQUIRED_PASSWORD_CHANGE", "clientType", clientType.getCode())
        );
    }

    /**
     * 取消强制改密流程：撤销当前受限凭据，但账号仍保持 must_change_password=true。
     */
    @Override
    public void cancelPasswordChange(ClientType clientType, String rawChangeToken) {
        requireCurrentChangeToken(passwordChangeTokenStore.consumeAtomic(rawChangeToken, clientType));
    }

    private SysUser requireCurrentChangeToken(PasswordChangeTokenStore.Record record) {
        SysUser user = userMapper.selectById(record.getUserId());
        if (user == null
                || Boolean.TRUE.equals(user.getDeleted())
                || !UserStatus.ENABLED.getCode().equals(user.getStatus())
                || !Boolean.TRUE.equals(user.getMustChangePassword())
                || !record.getCredentialVersion().equals(user.getCredentialVersion())) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
        }
        return user;
    }

    @Transactional(rollbackFor = Exception.class)
    public void revokeSessionInCurrentTx(SysSession session,
                                         Long actorUserId,
                                         String reason,
                                         AuditEventType eventType,
                                         String clientIp) {
        userSessionRevocationService.revokeSessionInCurrentTx(session, actorUserId, reason, eventType, clientIp);
    }

    private void evictExcessSessionsIfNeeded(Long userId, int maxSessions, LocalDateTime nowUtc, String clientIp) {
        if (maxSessions <= 0) {
            return;
        }
        List<SysSession> activeSessions = sessionMapper.selectActiveByUserIdOldestFirst(userId, nowUtc);
        int toEvict = activeSessions.size() - maxSessions + 1;
        for (int i = 0; i < toEvict && i < activeSessions.size(); i++) {
            revokeSessionInCurrentTx(
                    activeSessions.get(i),
                    userId,
                    "SESSION_LIMIT_EVICTED",
                    AuditEventType.SESSION_REVOKED,
                    clientIp
            );
        }
    }

    private void failLogin(String normalizedUsername,
                           Long targetUserId,
                           ClientType clientType,
                           String clientIp,
                           String reasonCode) {
        try {
            auditLogService.recordIndependent(
                    AuditEventType.LOGIN_FAILURE,
                    null, targetUserId, null,
                    clientType.getCode(), clientIp,
                    false, reasonCode,
                    Map.of("username", normalizedUsername, "reason", reasonCode, "clientType", clientType.getCode())
            );
        } catch (Exception ex) {
            log.warn("[audit][login failure audit failed reason={} clientType={} err={}]",
                    reasonCode, clientType.getCode(), ex.getClass().getSimpleName());
        }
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
