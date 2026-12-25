package cn.learnloop.system.course.service.invitation;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.config.RedisConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * 课程邀请码预览与加入共享失败预算限流器（基于 Redis Lua 原子计数）。
 * <p>Redis 不可用时 fail-closed 返回 503，绝不跳过限流；不影响已入课学生的正常查询。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseInvitationRateLimiter {

    private static final String DEFAULT_KEY_PREFIX = "learnloop:";
    private static final String ACCT_KEY_SUFFIX = "rl:course:invite:acct:";
    private static final String IP_KEY_SUFFIX = "rl:course:invite:ip:";

    private static final String CHECK_BOTH_LUA = """
            local acct = tonumber(redis.call('GET', KEYS[1]) or '0')
            local ip = tonumber(redis.call('GET', KEYS[2]) or '0')
            if acct >= tonumber(ARGV[1]) or ip >= tonumber(ARGV[2]) then
                return 1
            end
            return 0
            """;

    private static final String CHECK_SINGLE_LUA = """
            local val = tonumber(redis.call('GET', KEYS[1]) or '0')
            if val >= tonumber(ARGV[1]) then
                return 1
            end
            return 0
            """;

    private static final String INCR_BOTH_LUA = """
            local acct = redis.call('INCR', KEYS[1])
            if acct == 1 or redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            local ip = redis.call('INCR', KEYS[2])
            if ip == 1 or redis.call('PTTL', KEYS[2]) < 0 then
                redis.call('PEXPIRE', KEYS[2], ARGV[2])
            end
            if acct > tonumber(ARGV[3]) or ip > tonumber(ARGV[4]) then
                return 1
            end
            return 0
            """;

    private static final String INCR_SINGLE_LUA = """
            local val = redis.call('INCR', KEYS[1])
            if val == 1 or redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            if val > tonumber(ARGV[2]) then
                return 1
            end
            return 0
            """;

    private final RedissonClient redissonClient;
    private final CourseInvitationProperties properties;
    private final RedisConfig.RedisProperties redisProperties;

    public String accountKey(Long userId) {
        return getKeyPrefix() + ACCT_KEY_SUFFIX + userId;
    }

    public String ipKey(String clientIp) {
        return getKeyPrefix() + IP_KEY_SUFFIX + clientIp;
    }

    public void assertAllowed(Long userId, String clientIp) {
        if (userId == null) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        int maxAcct = Math.max(1, properties.getAccountMaxFailures());
        int maxIp = Math.max(1, properties.getIpMaxFailures());
        boolean hasIp = clientIp != null && !clientIp.isBlank();
        try {
            Long blocked = hasIp
                    ? redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_ONLY,
                    CHECK_BOTH_LUA,
                    RScript.ReturnType.LONG,
                    List.of(accountKey(userId), ipKey(clientIp.strip())),
                    String.valueOf(maxAcct),
                    String.valueOf(maxIp))
                    : redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_ONLY,
                    CHECK_SINGLE_LUA,
                    RScript.ReturnType.LONG,
                    List.of(accountKey(userId)),
                    String.valueOf(maxAcct));
            if (blocked == null) {
                throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
            }
            if (blocked == 1L) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "尝试次数过多，请稍后再试");
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[course-invitation-rl][redis unavailable during check err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    /**
     * 记录一次共享失败计次；若本次失败后已达到任一维度阈值，直接抛出 429。
     */
    public void recordFailure(Long userId, String clientIp) {
        if (userId == null) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        int maxAcct = Math.max(1, properties.getAccountMaxFailures());
        int maxIp = Math.max(1, properties.getIpMaxFailures());
        long acctWindowMs = toPositiveMs(properties.getAccountWindow(), Duration.ofMinutes(10));
        long ipWindowMs = toPositiveMs(properties.getIpWindow(), Duration.ofMinutes(10));
        boolean hasIp = clientIp != null && !clientIp.isBlank();
        try {
            Long blocked = hasIp
                    ? redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE,
                    INCR_BOTH_LUA,
                    RScript.ReturnType.LONG,
                    List.of(accountKey(userId), ipKey(clientIp.strip())),
                    String.valueOf(acctWindowMs),
                    String.valueOf(ipWindowMs),
                    String.valueOf(maxAcct),
                    String.valueOf(maxIp))
                    : redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE,
                    INCR_SINGLE_LUA,
                    RScript.ReturnType.LONG,
                    List.of(accountKey(userId)),
                    String.valueOf(acctWindowMs),
                    String.valueOf(maxAcct));
            if (blocked == null) {
                throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
            }
            if (blocked == 1L) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "尝试次数过多，请稍后再试");
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[course-invitation-rl][redis unavailable during record err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private String getKeyPrefix() {
        String prefix = redisProperties.getKeyPrefix();
        return (prefix == null || prefix.isBlank()) ? DEFAULT_KEY_PREFIX : prefix;
    }

    private static long toPositiveMs(Duration duration, Duration fallback) {
        Duration effective = duration != null ? duration : fallback;
        return Math.max(1000L, effective.toMillis());
    }
}
