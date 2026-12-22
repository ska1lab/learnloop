package cn.learnloop.system.system.service.auth;

import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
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
import lombok.extern.slf4j.Slf4j;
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
 * 缓存命中仍校验 PostgreSQL 权威令牌轮换状态、会话撤销状态与凭据版本，
 * 杜绝陈旧轮换令牌或故障恢复后旧授权复活。</p>
 */
@Slf4j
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
            verifyAuthoritativeState(cached, tokenHash, hashHex, now);
            return Optional.of(cached.toLoginUser());
        }

        return authenticateFromDatabase(tokenHash, hashHex, now);
    }

    private void verifyAuthoritativeState(SessionCacheService.CachedAccessToken cached,
                                          byte[] tokenHash,
                                          String hashHex,
                                          Instant now) {
        Map<String, Object> state;
        try {
            state = sessionMapper.selectAuthoritativeStateByAccessTokenHash(tokenHash);
        } catch (Exception ex) {
            log.warn("[tokenAuth][postgres unavailable during authoritative check err={}]", ex.getClass().getSimpleName());
            throw new TokenAuthFailureException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, 503);
        }
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        if (state == null || state.isEmpty()) {
            sessionCacheService.evict(hashHex);
            throw new TokenAuthFailureException(AuthErrorCodeConstants.ACCESS_TOKEN_INVALID);
        }
        if (state.get("rotated_at") != null) {
            sessionCacheService.evict(hashHex);
            throw new TokenAuthFailureException(AuthErrorCodeConstants.ACCESS_TOKEN_INVALID);
        }

        Object revokedAt = state.get("revoked_at");
        LocalDateTime sessionExpiresAt = toLocalDateTime(state.get("expires_at"));
        LocalDateTime accessExpiresAt = toLocalDateTime(state.get("access_expires_at"));
        String status = state.get("status") == null ? null : String.valueOf(state.get("status"));
        boolean deleted = Boolean.TRUE.equals(state.get("deleted"));
        Long currentCredVersion = state.get("credential_version") instanceof Number n ? n.longValue() : null;

        if (revokedAt != null || sessionExpiresAt == null || !sessionExpiresAt.isAfter(nowUtc)) {
            sessionCacheService.evict(hashHex);
            throw new TokenAuthFailureException(AuthErrorCodeConstants.SESSION_REVOKED);
        }
        if (accessExpiresAt == null || !accessExpiresAt.isAfter(nowUtc)) {
            sessionCacheService.evict(hashHex);
            throw new TokenAuthFailureException(AuthErrorCodeConstants.ACCESS_TOKEN_EXPIRED);
        }
        if (deleted
                || !UserStatus.ENABLED.getCode().equals(status)
                || cached.getCredentialVersion() == null
                || currentCredVersion == null
                || !cached.getCredentialVersion().equals(currentCredVersion)) {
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

        try {
            SysSessionToken tokenRow = sessionTokenMapper.selectByAccessTokenHash(tokenHash);
            if (tokenRow == null || tokenRow.getRotatedAt() != null) {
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
        } catch (TokenAuthFailureException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[tokenAuth][postgres unavailable during db auth err={}]", ex.getClass().getSimpleName());
            throw new TokenAuthFailureException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, 503);
        }
    }
}
