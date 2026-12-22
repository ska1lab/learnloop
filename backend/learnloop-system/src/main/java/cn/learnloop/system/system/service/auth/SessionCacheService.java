package cn.learnloop.system.system.service.auth;

import cn.learnloop.framework.config.RedisConfig;
import cn.learnloop.framework.security.LoginUser;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 访问令牌 Redis 缓存（仅作加速，PostgreSQL 为唯一最终依据）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SessionCacheService {

    private static final String DEFAULT_KEY_PREFIX = "learnloop:";
    private static final String ACCESS_KEY_SUFFIX = "auth:at:";

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final RedisConfig.RedisProperties redisProperties;
    private final Set<String> pendingEvictions = ConcurrentHashMap.newKeySet();

    public String getKeyPrefix() {
        String prefix = redisProperties.getKeyPrefix();
        return (prefix == null || prefix.isBlank()) ? DEFAULT_KEY_PREFIX : prefix;
    }

    public String accessKey(String accessHashHex) {
        return getKeyPrefix() + ACCESS_KEY_SUFFIX + accessHashHex;
    }

    public Optional<CachedAccessToken> get(String accessHashHex) {
        if (pendingEvictions.contains(accessHashHex)) {
            evict(accessHashHex);
            return Optional.empty();
        }
        try {
            RBucket<String> bucket = redissonClient.getBucket(accessKey(accessHashHex));
            String json = bucket.get();
            if (json == null || json.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json, CachedAccessToken.class));
        } catch (Exception ex) {
            log.warn("[sessionCache][redis read failed err={}]", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public void put(String accessHashHex, CachedAccessToken value, Duration ttl) {
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            return;
        }
        if (pendingEvictions.contains(accessHashHex)) {
            return;
        }
        try {
            RBucket<String> bucket = redissonClient.getBucket(accessKey(accessHashHex));
            bucket.set(objectMapper.writeValueAsString(value), ttl);
        } catch (Exception ex) {
            log.warn("[sessionCache][redis write failed err={}]", ex.getClass().getSimpleName());
        }
    }

    public void evict(String accessHashHex) {
        if (accessHashHex == null || accessHashHex.isBlank()) {
            return;
        }
        try {
            redissonClient.getBucket(accessKey(accessHashHex)).delete();
            pendingEvictions.remove(accessHashHex);
        } catch (Exception ex) {
            pendingEvictions.add(accessHashHex);
            log.warn("[sessionCache][redis evict deferred err={}]", ex.getClass().getSimpleName());
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CachedAccessToken {
        private Long userId;
        private Long sessionId;
        private String clientType;
        private String userType;
        private Set<String> roles;
        private Set<String> permissions;
        private long accessExpiresAtEpochSec;
        private long sessionExpiresAtEpochSec;
        private Long credentialVersion;

        public LoginUser toLoginUser() {
            LoginUser user = new LoginUser();
            user.setUserId(userId);
            user.setSessionId(sessionId);
            user.setClientType(clientType);
            user.setUserType(userType);
            user.setRoles(roles == null ? Set.of() : Set.copyOf(roles));
            user.setPermissions(permissions == null ? Set.of() : Set.copyOf(permissions));
            return user;
        }

        public boolean isAccessExpired(Instant now) {
            return now.getEpochSecond() >= accessExpiresAtEpochSec;
        }

        public boolean isSessionExpired(Instant now) {
            return now.getEpochSecond() >= sessionExpiresAtEpochSec;
        }
    }
}
