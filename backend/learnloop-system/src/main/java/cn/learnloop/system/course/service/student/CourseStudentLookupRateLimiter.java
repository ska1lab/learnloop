package cn.learnloop.system.course.service.student;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.config.RedisConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * 课程学生精确匹配（lookup）Redis 原子限流器。
 * <p>独立键空间：{@code <prefix>rl:course:lookup:student:<actorUserId>}；Redis 故障时返回 503（fail-closed）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseStudentLookupRateLimiter {

    private static final String DEFAULT_KEY_PREFIX = "learnloop:";
    private static final String KEY_SUFFIX = "rl:course:lookup:student:";

    private static final String INCR_WITH_EXPIRE_LUA = """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 or redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """;

    private final RedissonClient redissonClient;
    private final RedisConfig.RedisProperties redisProperties;

    @Value("${learnloop.course.lookup.student-max-per-window:30}")
    private int maxPerWindow;

    @Value("${learnloop.course.lookup.student-window:PT1M}")
    private Duration window;

    public void checkAndIncrement(Long actorUserId) {
        if (actorUserId == null) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        String key = buildKey(actorUserId);
        long windowMs = Math.max(1000L, window != null ? window.toMillis() : 60_000L);
        try {
            Long current = redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE,
                    INCR_WITH_EXPIRE_LUA,
                    RScript.ReturnType.LONG,
                    List.of(key),
                    String.valueOf(windowMs)
            );
            if (current == null) {
                throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
            }
            if (current > Math.max(1, maxPerWindow)) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "查询过于频繁，请稍后再试");
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[course-student-lookup][redis unavailable err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    String buildKey(Long actorUserId) {
        String prefix = redisProperties.getKeyPrefix();
        String normalized = (prefix == null || prefix.isBlank()) ? DEFAULT_KEY_PREFIX : prefix;
        return normalized + KEY_SUFFIX + actorUserId;
    }
}
