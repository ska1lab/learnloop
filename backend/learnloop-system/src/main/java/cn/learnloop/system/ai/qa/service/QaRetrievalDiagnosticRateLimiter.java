package cn.learnloop.system.ai.qa.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.config.RedisConfig;
import cn.learnloop.system.ai.qa.config.QaProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 教师纯检索诊断全局限流（基于 Redis 固定 60 秒窗口，多实例一致）。
 * Redis 不可用时 fail-closed 返回 503，不跳过限流。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QaRetrievalDiagnosticRateLimiter {

    private static final String DEFAULT_KEY_PREFIX = "learnloop:";
    private static final String KEY_SUFFIX = "rl:qa:retrieval-test:";
    private static final long WINDOW_MS = 60_000L;
    private static final String INCR_LUA = """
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
    private final QaProperties properties;
    private final RedisConfig.RedisProperties redisProperties;

    public void assertAllowed(Long userId) {
        if (userId == null) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        int limit = Math.max(1, properties.getRetrievalDiagnosticPerMinute());
        try {
            Long blocked = redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE,
                    INCR_LUA,
                    RScript.ReturnType.LONG,
                    List.of(keyPrefix() + KEY_SUFFIX + userId),
                    String.valueOf(WINDOW_MS),
                    String.valueOf(limit));
            if (blocked == null) {
                throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
            }
            if (blocked == 1L) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS);
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("[qa][retrieval diagnostic rate limiter redis unavailable err={}]",
                    ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private String keyPrefix() {
        String prefix = redisProperties == null ? null : redisProperties.getKeyPrefix();
        return prefix == null || prefix.isBlank() ? DEFAULT_KEY_PREFIX : prefix;
    }
}
