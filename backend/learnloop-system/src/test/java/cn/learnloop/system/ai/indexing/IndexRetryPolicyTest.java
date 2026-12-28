package cn.learnloop.system.ai.indexing;

import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.indexing.support.IndexRetryPolicy;
import cn.learnloop.system.ai.indexing.support.IndexRetryPolicy.Decision;
import cn.learnloop.system.ai.indexing.support.IndexRetryPolicy.Outcome;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class IndexRetryPolicyTest {

    private static final List<Duration> DELAYS = List.of(Duration.ofSeconds(30), Duration.ofSeconds(120));

    @Test
    void retryableCategoriesUseFixedBackoffThenFail() {
        Decision first = IndexRetryPolicy.decide(AiFailureCategory.TIMEOUT, 0, 2, DELAYS);
        assertEquals(Outcome.RETRY, first.outcome());
        assertEquals(Duration.ofSeconds(30), first.retryDelay());
        assertEquals("TIMEOUT", first.failureCode());

        Decision second = IndexRetryPolicy.decide(AiFailureCategory.RATE_LIMITED, 1, 2, DELAYS);
        assertEquals(Outcome.RETRY, second.outcome());
        assertEquals(Duration.ofSeconds(120), second.retryDelay());

        Decision exhausted = IndexRetryPolicy.decide(AiFailureCategory.SERVER_ERROR, 2, 2, DELAYS);
        assertEquals(Outcome.FAILED, exhausted.outcome());
        assertEquals("RETRY_EXHAUSTED", exhausted.failureCode());
        assertNull(exhausted.retryDelay());
    }

    @Test
    void unavailableCategoriesBlockWithoutConsumingRetry() {
        for (AiFailureCategory category : List.of(
                AiFailureCategory.MODEL_UNAVAILABLE,
                AiFailureCategory.CREDENTIAL_UNAVAILABLE,
                AiFailureCategory.CANCELLED)) {
            Decision decision = IndexRetryPolicy.decide(category, 2, 2, DELAYS);
            assertEquals(Outcome.BLOCKED, decision.outcome());
            assertNull(decision.retryDelay());
        }
    }

    @Test
    void terminalCategoriesFailImmediately() {
        for (AiFailureCategory category : List.of(
                AiFailureCategory.AUTHENTICATION,
                AiFailureCategory.INVALID_REQUEST,
                AiFailureCategory.OUTBOUND_BLOCKED,
                AiFailureCategory.REDIRECT_BLOCKED,
                AiFailureCategory.DIMENSION_MISMATCH)) {
            Decision decision = IndexRetryPolicy.decide(category, 0, 2, DELAYS);
            assertEquals(Outcome.FAILED, decision.outcome());
            assertEquals(category.name(), decision.failureCode());
            assertNull(decision.retryDelay());
        }
    }

    @Test
    void nullCategoryIsTreatedAsUnknownRetryable() {
        Decision decision = IndexRetryPolicy.decide(null, 0, 2, DELAYS);
        assertEquals(Outcome.RETRY, decision.outcome());
        assertEquals("UNKNOWN", decision.failureCode());
        assertEquals(Duration.ofSeconds(30), decision.retryDelay());
    }

    @Test
    void defaultAndInvalidDelaysFallBackToThirtySeconds() {
        assertEquals(Duration.ofSeconds(30), IndexRetryPolicy.retryDelay(List.of(), 0));
        assertEquals(Duration.ofSeconds(30), IndexRetryPolicy.retryDelay(List.of(Duration.ZERO), 0));
        assertEquals(Duration.ofSeconds(120), IndexRetryPolicy.retryDelay(DELAYS, 5));
    }
}
