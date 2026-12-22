package cn.learnloop.system.system.service.auth;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 基于 Redis 的登录与认证限流器。
 * <p>Redis 不可用时对依赖 Redis 的认证流程返回 503（fail-closed）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthRateLimiter {

    private static final String LOGIN_ACCT_CNT = "learnloop:rl:login:acct:cnt:";
    private static final String LOGIN_ACCT_BLK = "learnloop:rl:login:acct:blk:";
    private static final String LOGIN_IP_CNT = "learnloop:rl:login:ip:cnt:";
    private static final String LOGIN_IP_BLK = "learnloop:rl:login:ip:blk:";
    private static final String REFRESH_SESS_CNT = "learnloop:rl:refresh:sess:cnt:";

    private final RedissonClient redissonClient;
    private final AuthProperties properties;

    public void assertLoginAllowed(String normalizedUsername, String clientIp) {
        try {
            if (isBlocked(LOGIN_ACCT_BLK + normalizedUsername)) {
                throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS, "尝试次数过多，请稍后再试");
            }
            if (clientIp != null && !clientIp.isBlank() && isBlocked(LOGIN_IP_BLK + clientIp)) {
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
                    LOGIN_ACCT_CNT + normalizedUsername,
                    LOGIN_ACCT_BLK + normalizedUsername,
                    properties.getLoginAccountMaxFailures(),
                    properties.getLoginAccountWindow(),
                    properties.getLoginAccountBlock()
            );
            if (clientIp != null && !clientIp.isBlank()) {
                incrementAndMaybeBlock(
                        LOGIN_IP_CNT + clientIp,
                        LOGIN_IP_BLK + clientIp,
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
            RAtomicLong counter = redissonClient.getAtomicLong(REFRESH_SESS_CNT + sessionId);
            long value = counter.incrementAndGet();
            if (value == 1L) {
                counter.expire(Duration.ofMinutes(1));
            }
            if (value > properties.getSessionRefreshMaxPerMinute()) {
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
            redissonClient.getAtomicLong(LOGIN_ACCT_CNT + normalizedUsername).delete();
            redissonClient.getBucket(LOGIN_ACCT_BLK + normalizedUsername).delete();
        } catch (Exception ex) {
            log.warn("[rateLimit][redis unavailable during clear err={}]", ex.getClass().getSimpleName());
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
        RAtomicLong counter = redissonClient.getAtomicLong(countKey);
        long value = counter.incrementAndGet();
        if (value == 1L) {
            counter.expire(window);
        }
        if (value >= maxFailures) {
            RBucket<String> block = redissonClient.getBucket(blockKey);
            block.set("1", blockDuration);
            counter.delete();
        }
    }
}
