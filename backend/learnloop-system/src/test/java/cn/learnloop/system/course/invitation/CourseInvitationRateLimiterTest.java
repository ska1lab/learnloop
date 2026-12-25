package cn.learnloop.system.course.invitation;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.framework.config.RedisConfig;
import cn.learnloop.system.course.service.invitation.CourseInvitationProperties;
import cn.learnloop.system.course.service.invitation.CourseInvitationRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CourseInvitationRateLimiterTest {

    private RedissonClient redissonClient;
    private RScript script;
    private CourseInvitationProperties properties;
    private CourseInvitationRateLimiter limiter;

    @BeforeEach
    void setUp() {
        redissonClient = mock(RedissonClient.class);
        script = mock(RScript.class);
        when(redissonClient.getScript(StringCodec.INSTANCE)).thenReturn(script);

        properties = new CourseInvitationProperties();
        properties.setAccountMaxFailures(10);
        properties.setAccountWindow(Duration.ofMinutes(10));
        properties.setIpMaxFailures(60);
        properties.setIpWindow(Duration.ofMinutes(10));

        RedisConfig.RedisProperties redisProperties = new RedisConfig.RedisProperties();
        redisProperties.setKeyPrefix("learnloop:test:");

        limiter = new CourseInvitationRateLimiter(redissonClient, properties, redisProperties);
    }

    @Test
    void allowsWhenScriptReturnsZeroAndBlocksWhenOverBudget() {
        when(script.eval(eq(RScript.Mode.READ_ONLY), any(), eq(RScript.ReturnType.LONG), anyList(), any(), any()))
                .thenReturn(0L);
        limiter.assertAllowed(101L, "192.0.2.1");

        when(script.eval(eq(RScript.Mode.READ_ONLY), any(), eq(RScript.ReturnType.LONG), anyList(), any(), any()))
                .thenReturn(1L);
        ServiceException ex = assertThrows(ServiceException.class, () -> limiter.assertAllowed(101L, "192.0.2.1"));
        assertEquals(429, ex.getCode());
    }

    @Test
    void recordFailureReturns429WhenLimitReached() {
        when(script.eval(eq(RScript.Mode.READ_WRITE), any(), eq(RScript.ReturnType.LONG), anyList(), any(), any(), any(), any()))
                .thenReturn(0L);
        limiter.recordFailure(101L, "192.0.2.1");

        when(script.eval(eq(RScript.Mode.READ_WRITE), any(), eq(RScript.ReturnType.LONG), anyList(), any(), any(), any(), any()))
                .thenReturn(1L);
        ServiceException ex = assertThrows(ServiceException.class, () -> limiter.recordFailure(101L, "192.0.2.1"));
        assertEquals(429, ex.getCode());
    }

    @Test
    void failsClosedWith503WhenRedisIsUnavailable() {
        when(script.eval(eq(RScript.Mode.READ_ONLY), any(), eq(RScript.ReturnType.LONG), anyList(), any(), any()))
                .thenThrow(new RuntimeException("redis down"));
        ServiceException checkEx = assertThrows(ServiceException.class, () -> limiter.assertAllowed(101L, "192.0.2.1"));
        assertEquals(503, checkEx.getCode());

        when(script.eval(eq(RScript.Mode.READ_WRITE), any(), eq(RScript.ReturnType.LONG), anyList(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("redis down"));
        ServiceException recordEx = assertThrows(ServiceException.class, () -> limiter.recordFailure(101L, "192.0.2.1"));
        assertEquals(503, recordEx.getCode());
    }
}
