package cn.learnloop.system.course.service.team;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.config.RedisConfig;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * 教师精确工号匹配限流器（独立 Redis 键前缀，fail-closed）。
 * <p>超限返回 HTTP 429；Redis 不可用时返回 HTTP 503，不放行枚举查询。</p>
 */
@Slf4j
@Service
public class CourseTeacherLookupRateLimiter {

    private static final String DEFAULT_KEY_PREFIX = "learnloop:";
    private static final String TEACHER_LOOKUP_ACCT_SUFFIX = "rl:course:lookup:teacher:acct:";
    private static final String TEACHER_LOOKUP_IP_SUFFIX = "rl:course:lookup:teacher:ip:";
    private static final String HANDOVER_LOOKUP_ACCT_SUFFIX = "rl:course:lookup:handover:acct:";
    private static final String HANDOVER_LOOKUP_IP_SUFFIX = "rl:course:lookup:handover:ip:";

    /**
     * 原子递增并确保窗口 TTL 存在（使用 RScript.ReturnType.LONG 兼容 Redisson 4.8）。
     */
    private static final String INCR_WITH_EXPIRE_LUA = """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 or redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """;

    private final RedissonClient redissonClient;
    private final RedisConfig.RedisProperties redisProperties;
    private final int accountMax;
    private final Duration accountWindow;
    private final int ipMax;
    private final Duration ipWindow;

    public CourseTeacherLookupRateLimiter(
            RedissonClient redissonClient,
            RedisConfig.RedisProperties redisProperties,
            @Value("${learnloop.course.teacher-lookup.account-max:30}") int accountMax,
            @Value("${learnloop.course.teacher-lookup.account-window:PT10M}") Duration accountWindow,
            @Value("${learnloop.course.teacher-lookup.ip-max:60}") int ipMax,
            @Value("${learnloop.course.teacher-lookup.ip-window:PT10M}") Duration ipWindow) {
        this.redissonClient = redissonClient;
        this.redisProperties = redisProperties;
        this.accountMax = Math.max(1, accountMax);
        this.accountWindow = accountWindow == null || accountWindow.isZero() || accountWindow.isNegative()
                ? Duration.ofMinutes(10)
                : accountWindow;
        this.ipMax = Math.max(1, ipMax);
        this.ipWindow = ipWindow == null || ipWindow.isZero() || ipWindow.isNegative()
                ? Duration.ofMinutes(10)
                : ipWindow;
    }

    public void consumeTeacherLookup(Long actorUserId, String clientIp) {
        String prefix = keyPrefix();
        consume(prefix + TEACHER_LOOKUP_ACCT_SUFFIX + actorUserId,
                clientIp == null || clientIp.isBlank() ? null : prefix + TEACHER_LOOKUP_IP_SUFFIX + clientIp.strip(),
                "teacher");
    }

    public void consumeHandoverLookup(Long actorUserId, String clientIp) {
        String prefix = keyPrefix();
        consume(prefix + HANDOVER_LOOKUP_ACCT_SUFFIX + actorUserId,
                clientIp == null || clientIp.isBlank() ? null : prefix + HANDOVER_LOOKUP_IP_SUFFIX + clientIp.strip(),
                "handover");
    }

    private void consume(String accountKey, String ipKey, String scene) {
        try {
            long accountCount = increment(accountKey, accountWindow.toMillis());
            if (accountCount > accountMax) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "查询过于频繁，请稍后再试");
            }
            if (ipKey != null) {
                long ipCount = increment(ipKey, ipWindow.toMillis());
                if (ipCount > ipMax) {
                    throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "请求过于频繁，请稍后再试");
                }
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[course-lookup-rl][redis unavailable scene={} err={}]", scene, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private long increment(String key, long windowMs) {
        Long count = redissonClient.getScript(StringCodec.INSTANCE).eval(
                RScript.Mode.READ_WRITE,
                INCR_WITH_EXPIRE_LUA,
                RScript.ReturnType.LONG,
                List.of(key),
                String.valueOf(Math.max(1000L, windowMs))
        );
        if (count == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        return count;
    }

    private String keyPrefix() {
        String prefix = redisProperties != null ? redisProperties.getKeyPrefix() : null;
        return (prefix == null || prefix.isBlank()) ? DEFAULT_KEY_PREFIX : prefix;
    }
}
