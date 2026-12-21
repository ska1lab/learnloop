package cn.learnloop.module.system.dal.redis;

import cn.learnloop.framework.security.core.LoginUser;
import org.springframework.data.redis.core.RedisTemplate;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * AccessToken Redis 缓存访问对象。
 */
public class OAuth2TokenRedisDAO {

    private static final String ACCESS_TOKEN_KEY_PREFIX = "learnloop:auth:access_token:";

    private final RedisTemplate<String, Object> redisTemplate;

    public OAuth2TokenRedisDAO(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void set(String accessToken, LoginUser loginUser, Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        redisTemplate.opsForValue().set(formatKey(accessToken), loginUser, ttl);
    }

    public Optional<LoginUser> get(String accessToken) {
        Object value = redisTemplate.opsForValue().get(formatKey(accessToken));
        if (value instanceof LoginUser loginUser) {
            return Optional.of(loginUser);
        }
        return Optional.empty();
    }

    public void delete(String accessToken) {
        redisTemplate.delete(formatKey(accessToken));
    }

    public void deleteList(Collection<String> accessTokens) {
        if (accessTokens == null || accessTokens.isEmpty()) {
            return;
        }
        List<String> keys = accessTokens.stream().map(this::formatKey).toList();
        redisTemplate.delete(keys);
    }

    private String formatKey(String accessToken) {
        return ACCESS_TOKEN_KEY_PREFIX + accessToken;
    }
}
