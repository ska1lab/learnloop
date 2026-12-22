package cn.learnloop.system.system.service.auth;

import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.TokenAuthFailureException;
import cn.learnloop.framework.security.TokenAuthenticator;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysSessionToken;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysSessionTokenMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 基于 PostgreSQL + Redis 缓存的真实不透明令牌认证器。
 * <p>PostgreSQL 是唯一最终依据；Redis 未命中或故障时受控回源；
 * 缓存命中仍校验 PostgreSQL 权威撤销状态与凭据版本，杜绝故障恢复后旧授权复活。</p>
 */
@Service
@RequiredArgsConstructor
public class DatabaseTokenAuthenticator implements TokenAuthenticator {

    private final OpaqueTokenService tokenService;
    private final SessionCacheService sessionCacheService;
    private final SysSessionTokenMapper sessionTokenMapper;
    private final SysSessionMapper sessionMapper;
    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysPermissionMapper permissionMapper;

    @Override
    public Optional<LoginUser> authenticate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new TokenAuthFailureException(AuthErrorCodeConstants.ACCESS_TOKEN_INVALID);
        }

        byte[] tokenHash = tokenService.sha256(rawToken);
        String hashHex = tokenService.toHex(tokenHash);
        Instant now = Instant.now();

        Optional<SessionCacheService.CachedAccessToken> cachedOpt = sessionCacheService.get(hashHex);
        if (cachedOpt.isPresent()) {
            SessionCacheService.CachedAccessToken cached = cachedOpt.get();
            if (cached.isSessionExpired(now)) {
                sessionCacheService.evict(hashHex);
                throw new TokenAuthFailureException(AuthErrorCodeConstants.SESSION_REVOKED);
            }
            if (cached.isAccessExpired(now)) {
                sessionCacheService.evict(hashHex);
                throw new TokenAuthFailureException(AuthErrorCodeConstants.ACCESS_TOKEN_EXPIRED);
            }
            verifyAuthoritativeState(cached, hashHex, now);
            return Optional.of(cached.toLoginUser());
        }

        return authenticateFromDatabase(tokenHash, hashHex, now);
    }

    private void verifyAuthoritativeState(SessionCacheService.CachedAccessToken cached, String hashHex, Instant now) {
        Map<String, Object> state;
        try {
            state = sessionMapper.selectAuthoritativeState(cached.getSessionId());
        } catch (Exception ex) {
            // PostgreSQL 无法确认时严格 fail-closed，绝不凭陈旧缓存放行
            throw new TokenAuthFailureException(cn.learnloop.common.exception.enums.GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, 503);
        }
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        if (state == null || state.isEmpty()) {
            sessionCacheService.evict(hashHex);
            throw new TokenAuthFailureException(AuthErrorCodeConstants.SESSION_REVOKED);
        }
        Object revokedAt = state.get("revoked_at");
        Object expiresAtObj = state.get("expires_at");
        LocalDateTime expiresAt = toLocalDateTime(expiresAtObj);
        String status = state.get("status") == null ? null : String.valueOf(state.get("status"));
        boolean deleted = Boolean.TRUE.equals(state.get("deleted"));
        Long currentCredVersion = state.get("credential_version") instanceof Number n ? n.longValue() : null;

        if (revokedAt != null
                || expiresAt == null
                || !expiresAt.isAfter(nowUtc)
                || deleted
                || !UserStatus.ENABLED.getCode().equals(status)
                || (cached.getCredentialVersion() != null && !cached.getCredentialVersion().equals(currentCredVersion))) {
            sessionCacheService.evict(hashHex);
            throw new TokenAuthFailureException(AuthErrorCodeConstants.SESSION_REVOKED);
        }
    }

    private static LocalDateTime toLocalDateTime(Object value) {
        if (value instanceof LocalDateTime ldt) {
            return ldt;
        }
        if (value instanceof Timestamp ts) {
            return ts.toLocalDateTime();
        }
        return null;
    }

    private Optional<LoginUser> authenticateFromDatabase(byte[] tokenHash, String hashHex, Instant now) {
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        SysSessionToken tokenRow = sessionTokenMapper.selectByAccessTokenHash(tokenHash);
        if (tokenRow == null) {
            throw new TokenAuthFailureException(AuthErrorCodeConstants.ACCESS_TOKEN_INVALID);
        }
        if (tokenRow.getRotatedAt() != null) {
            throw new TokenAuthFailureException(AuthErrorCodeConstants.ACCESS_TOKEN_INVALID);
        }

        SysSession session = sessionMapper.selectById(tokenRow.getSessionId());
        if (session == null || session.getRevokedAt() != null || !session.getExpiresAt().isAfter(nowUtc)) {
            throw new TokenAuthFailureException(AuthErrorCodeConstants.SESSION_REVOKED);
        }

        if (!tokenRow.getAccessExpiresAt().isAfter(nowUtc)) {
            throw new TokenAuthFailureException(AuthErrorCodeConstants.ACCESS_TOKEN_EXPIRED);
        }

        SysUser user = userMapper.selectById(session.getUserId());
        if (user == null || Boolean.TRUE.equals(user.getDeleted()) || !UserStatus.ENABLED.getCode().equals(user.getStatus())) {
            throw new TokenAuthFailureException(AuthErrorCodeConstants.SESSION_REVOKED);
        }

        Set<String> roles = Set.copyOf(roleMapper.selectRoleCodesByUserId(user.getId()));
        Set<String> permissions = Set.copyOf(permissionMapper.selectPermissionCodesByUserId(user.getId()));

        Instant accessExp = tokenRow.getAccessExpiresAt().toInstant(ZoneOffset.UTC);
        Instant sessionExp = session.getExpiresAt().toInstant(ZoneOffset.UTC);
        Instant effectiveExp = accessExp.isBefore(sessionExp) ? accessExp : sessionExp;
        Duration ttl = Duration.between(now, effectiveExp);

        SessionCacheService.CachedAccessToken cached = new SessionCacheService.CachedAccessToken(
                user.getId(),
                session.getId(),
                session.getClientType(),
                user.getUserType(),
                roles,
                permissions,
                accessExp.getEpochSecond(),
                sessionExp.getEpochSecond(),
                user.getCredentialVersion()
        );
        sessionCacheService.put(hashHex, cached, ttl);
        return Optional.of(cached.toLoginUser());
    }
}
