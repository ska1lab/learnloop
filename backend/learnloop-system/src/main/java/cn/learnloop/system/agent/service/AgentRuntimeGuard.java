package cn.learnloop.system.agent.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.config.RedisConfig;
import cn.learnloop.system.agent.config.AgentProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * M4 助手限流与并发保护：Redis 固定窗口限流 + 每用户/平台并发租约，Redis 不可用时 fail-closed。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentRuntimeGuard {

    private static final String DEFAULT_KEY_PREFIX = "learnloop:";
    private static final String RATE_KEY_SUFFIX = "agent:rl:user:";
    private static final String USER_LOCK_SUFFIX = "agent:lock:user:";
    private static final String GLOBAL_LOCK_SUFFIX = "agent:lock:global:";
    private static final long WINDOW_MS = 60_000L;

    private static final String INCR_LUA = """
            local val = redis.call('INCR', KEYS[1])
            if val == 1 or redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return val
            """;

    private final RedissonClient redissonClient;
    private final RedisConfig.RedisProperties redisProperties;
    private final AgentProperties properties;

    public void assertRateLimitAllowed(Long userId) {
        if (userId == null) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        int limit = Math.max(1, properties.getPerUserPerMinute());
        try {
            Long count = redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE,
                    INCR_LUA,
                    RScript.ReturnType.LONG,
                    List.of(prefix() + RATE_KEY_SUFFIX + userId),
                    String.valueOf(WINDOW_MS));
            if (count == null) {
                throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
            }
            if (count > limit) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS,
                        "助手请求过于频繁，请稍后重试");
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("[agent][rate limiter redis unavailable err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    public RunLease acquireConcurrency(Long userId) {
        long leaseMillis = Math.max(5_000L, properties.getRunTimeout().toMillis() + 5_000L);
        List<RLock> acquired = new ArrayList<>();
        try {
            RLock userLock = redissonClient.getLock(prefix() + USER_LOCK_SUFFIX + userId);
            if (properties.getPerUserConcurrency() <= 1) {
                if (!userLock.tryLock(0, leaseMillis, TimeUnit.MILLISECONDS)) {
                    throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS,
                            "当前已有助手请求处理中，请稍后重试");
                }
                acquired.add(userLock);
            } else {
                // 多并发配置时使用按用户槽位
                boolean userAcquired = false;
                for (int i = 0; i < properties.getPerUserConcurrency(); i++) {
                    RLock slot = redissonClient.getLock(prefix() + USER_LOCK_SUFFIX + userId + ":" + i);
                    if (slot.tryLock(0, leaseMillis, TimeUnit.MILLISECONDS)) {
                        acquired.add(slot);
                        userAcquired = true;
                        break;
                    }
                }
                if (!userAcquired) {
                    throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS,
                            "当前已有助手请求处理中，请稍后重试");
                }
            }
            int globalLimit = Math.max(1, properties.getGlobalConcurrency());
            boolean globalAcquired = false;
            for (int i = 0; i < globalLimit; i++) {
                RLock slot = redissonClient.getLock(prefix() + GLOBAL_LOCK_SUFFIX + i);
                if (slot.tryLock(0, leaseMillis, TimeUnit.MILLISECONDS)) {
                    acquired.add(slot);
                    globalAcquired = true;
                    break;
                }
            }
            if (!globalAcquired) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS,
                        "助手并发已达上限，请稍后重试");
            }
            return new RunLease(acquired);
        } catch (ServiceException ex) {
            releaseAll(acquired);
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            releaseAll(acquired);
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        } catch (RuntimeException ex) {
            releaseAll(acquired);
            log.warn("[agent][concurrency redis unavailable err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private void releaseAll(List<RLock> locks) {
        for (int i = locks.size() - 1; i >= 0; i--) {
            try {
                RLock lock = locks.get(i);
                if (lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
            } catch (RuntimeException ignored) {
                // best effort release
            }
        }
    }

    private String prefix() {
        String prefix = redisProperties == null ? null : redisProperties.getKeyPrefix();
        return prefix == null || prefix.isBlank() ? DEFAULT_KEY_PREFIX : prefix;
    }

    public final class RunLease implements AutoCloseable {
        private final List<RLock> locks;
        private boolean closed;

        private RunLease(List<RLock> locks) {
            this.locks = locks;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                releaseAll(locks);
            }
        }
    }
}
