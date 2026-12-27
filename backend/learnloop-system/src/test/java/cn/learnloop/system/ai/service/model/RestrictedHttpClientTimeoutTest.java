package cn.learnloop.system.ai.service.model;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RestrictedHttpClientTimeoutTest {

    @Test
    void missingZeroOrNegativeTimeoutFallsBackToDefaultInsteadOfInfinite() {
        assertEquals(5000, RestrictedHttpClient.resolveTimeoutMillis(null, 5000));
        assertEquals(5000, RestrictedHttpClient.resolveTimeoutMillis(Duration.ZERO, 5000));
        assertEquals(5000, RestrictedHttpClient.resolveTimeoutMillis(Duration.ofMillis(-1), 5000));
    }

    @Test
    void positiveTimeoutIsPreservedSubMillisecondBoundedAndCapped() {
        assertEquals(250, RestrictedHttpClient.resolveTimeoutMillis(Duration.ofMillis(250), 5000));
        assertEquals(1, RestrictedHttpClient.resolveTimeoutMillis(Duration.ofNanos(500_000), 5000));
        assertEquals(Integer.MAX_VALUE, RestrictedHttpClient.resolveTimeoutMillis(Duration.ofDays(365), 5000));
    }
}
