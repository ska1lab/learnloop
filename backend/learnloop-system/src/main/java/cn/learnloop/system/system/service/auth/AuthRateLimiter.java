package cn.learnloop.system.system.service.auth;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.config.RedisConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * 基于 Redis 的登录与认证限流器（使用 Lua 脚本保证计数与过期原子性）。
 * <p>Redis 不可用时对依赖 Redis 的认证流程返回 503（fail-closed）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthRateLimiter {

    private static final String DEFAULT_KEY_PREFIX = "learnloop:";
    private static final String LOGIN_ACCT_CNT_SUFFIX = "rl:login:acct:cnt:";
    private static final String LOGIN_ACCT_BLK_SUFFIX = "rl:login:acct:blk:";
    private static final String LOGIN_IP_CNT_SUFFIX = "rl:login:ip:cnt:";
    private static final String LOGIN_IP_BLK_SUFFIX = "rl:login:ip:blk:";
    private static final String REFRESH_SESS_CNT_SUFFIX = "rl:refresh:sess:cnt:";
    private static final String CHANGE_PWD_CNT_SUFFIX = "rl:chgpwd:uid:cnt:";
    private static final String CHANGE_PWD_BLK_SUFFIX = "rl:chgpwd:uid:blk:";

    /**
     * 原子递增并保证键必有过期时间（若键新建或无 TTL 则设置 PEXPIRE）。
     * KEYS[1] = countKey, ARGV[1] = windowMs
     */
    private static final String INCR_WITH_EXPIRE_LUA = """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 or redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """;

    /**
     * 原子递增计数、保证窗口 TTL，并在达到阈值时写入封禁键且删除计数键。
     * KEYS[1] = countKey, KEYS[2] = blockKey, ARGV[1] = maxFailures, ARGV[2] = windowMs, ARGV[3] = blockMs
     */
    private static final String INCR_AND_MAYBE_BLOCK_LUA = """
            if redis.call('EXISTS', KEYS[2]) == 1 then
                return -1
            end
            local current = redis.call('INCR', KEYS[1])
            if current == 1 or redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[2])
            end
            if current >= tonumber(ARGV[1]) then
                redis.call('SET', KEYS[2], '1', 'PX', ARGV[3])
                redis.call('DEL', KEYS[1])
            end
            return current
            """;

    private final RedissonClient redissonClient;
    private final AuthProperties properties;
    private final RedisConfig.RedisProperties redisProperties;

    public String getKeyPrefix() {
        String prefix = redisProperties.getKeyPrefix();
        return (prefix == null || prefix.isBlank()) ? DEFAULT_KEY_PREFIX : prefix;
    }

    public String loginAccountCountKey(String normalizedUsername) {
        return getKeyPrefix() + LOGIN_ACCT_CNT_SUFFIX + normalizedUsername;
    }

    public String loginAccountBlockKey(String normalizedUsername) {
        return getKeyPrefix() + LOGIN_ACCT_BLK_SUFFIX + normalizedUsername;
    }

    public String loginIpCountKey(String clientIp) {
        return getKeyPrefix() + LOGIN_IP_CNT_SUFFIX + clientIp;
    }

    public String loginIpBlockKey(String clientIp) {
        return getKeyPrefix() + LOGIN_IP_BLK_SUFFIX + clientIp;
    }

    public String refreshCountKey(Long sessionId) {
        return getKeyPrefix() + REFRESH_SESS_CNT_SUFFIX + sessionId;
    }

    public String changePasswordCountKey(Long userId) {
        return getKeyPrefix() + CHANGE_PWD_CNT_SUFFIX + userId;
    }

    public String changePasswordBlockKey(Long userId) {
        return getKeyPrefix() + CHANGE_PWD_BLK_SUFFIX + userId;
    }

    public void assertLoginAllowed(String normalizedUsername, String clientIp) {
        try {
            if (isBlocked(loginAccountBlockKey(normalizedUsername))) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "尝试次数过多，请稍后再试");
            }
            if (clientIp != null && !clientIp.isBlank() && isBlocked(loginIpBlockKey(clientIp))) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "请求过于频繁，请稍后再试");
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[rateLimit][redis unavailable during check err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    public void recordLoginFailure(String normalizedUsername, String clientIp) {
        try {
            incrementAndMaybeBlock(
                    loginAccountCountKey(normalizedUsername),
                    loginAccountBlockKey(normalizedUsername),
                    properties.getLoginAccountMaxFailures(),
                    properties.getLoginAccountWindow(),
                    properties.getLoginAccountBlock()
            );
            if (clientIp != null && !clientIp.isBlank()) {
                incrementAndMaybeBlock(
                        loginIpCountKey(clientIp),
                        loginIpBlockKey(clientIp),
                        properties.getLoginIpMaxFailures(),
                        properties.getLoginIpWindow(),
                        properties.getLoginIpBlock()
                );
            }
        } catch (Exception ex) {
            log.warn("[rateLimit][redis unavailable during failure record err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    public void assertRefreshAllowed(Long sessionId) {
        try {
            long windowMs = Math.max(1L, Duration.ofMinutes(1).toMillis());
            Number value = redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE,
                    INCR_WITH_EXPIRE_LUA,
                    RScript.ReturnType.LONG,
                    List.of(refreshCountKey(sessionId)),
                    String.valueOf(windowMs)
            );
            if (value != null && value.longValue() > properties.getSessionRefreshMaxPerMinute()) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "刷新过于频繁，请稍后重试");
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[rateLimit][redis unavailable during refresh check err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    public void clearAccountLoginFailures(String normalizedUsername) {
        try {
            redissonClient.getAtomicLong(loginAccountCountKey(normalizedUsername)).delete();
            redissonClient.getBucket(loginAccountBlockKey(normalizedUsername)).delete();
        } catch (Exception ex) {
            log.warn("[rateLimit][redis unavailable during clear err={}]", ex.getClass().getSimpleName());
        }
    }

    public void assertChangePasswordAllowed(Long userId) {
        try {
            if (isBlocked(changePasswordBlockKey(userId))) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "修改密码尝试次数过多，请稍后再试");
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[rateLimit][redis unavailable during change-password check err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    public void recordChangePasswordFailure(Long userId) {
        try {
            incrementAndMaybeBlock(
                    changePasswordCountKey(userId),
                    changePasswordBlockKey(userId),
                    properties.getChangePasswordMaxFailures(),
                    properties.getChangePasswordWindow(),
                    properties.getChangePasswordBlock()
            );
        } catch (Exception ex) {
            log.warn("[rateLimit][redis unavailable during change-password failure record err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    public void clearChangePasswordFailures(Long userId) {
        try {
            redissonClient.getAtomicLong(changePasswordCountKey(userId)).delete();
            redissonClient.getBucket(changePasswordBlockKey(userId)).delete();
        } catch (Exception ex) {
            log.warn("[rateLimit][redis unavailable during change-password clear err={}]", ex.getClass().getSimpleName());
        }
    }

    private boolean isBlocked(String key) {
        RBucket<String> bucket = redissonClient.getBucket(key);
        return bucket.isExists();
    }

    private void incrementAndMaybeBlock(String countKey,
                                        String blockKey,
                                        int maxFailures,
                                        Duration window,
                                        Duration blockDuration) {
        long windowMs = Math.max(1L, window.toMillis());
        long blockMs = Math.max(1L, blockDuration.toMillis());
        redissonClient.getScript(StringCodec.INSTANCE).eval(
                RScript.Mode.READ_WRITE,
                INCR_AND_MAYBE_BLOCK_LUA,
                RScript.ReturnType.LONG,
                List.of(countKey, blockKey),
                String.valueOf(maxFailures),
                String.valueOf(windowMs),
                String.valueOf(blockMs)
        );
    }
}
