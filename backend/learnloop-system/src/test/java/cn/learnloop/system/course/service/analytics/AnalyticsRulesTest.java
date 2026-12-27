package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsRatioVO;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.service.analytics.AnalyticsRules.RequiredState;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalyticsRulesTest {

    private static final LocalDateTime DUE = LocalDateTime.of(2026, 12, 28, 15, 59, 0);
    private static final LocalDateTime LAST_ON_TIME = LocalDateTime.of(2026, 12, 28, 15, 59, 59, 999_999_000);
    private static final LocalDateTime FIRST_OVERDUE = LocalDateTime.of(2026, 12, 28, 16, 0, 0);

    @Test
    void computesRatioByPersonTimesNotAverageOfPersonalPercentages() {
        AnalyticsRatioVO ratio = AnalyticsRules.ratio(3, 5);

        assertEquals(3L, ratio.getNumerator());
        assertEquals(5L, ratio.getDenominator());
        assertEquals(new BigDecimal("60.0"), ratio.getPercent());

        assertEquals(new BigDecimal("33.3"), AnalyticsRules.ratio(1, 3).getPercent());
        assertEquals(new BigDecimal("66.7"), AnalyticsRules.ratio(2, 3).getPercent());
        assertEquals(new BigDecimal("0.0"), AnalyticsRules.ratio(0, 5).getPercent());
    }

    @Test
    void zeroDenominatorReturnsNullPercent() {
        AnalyticsRatioVO ratio = AnalyticsRules.ratio(0, 0);

        assertEquals(0L, ratio.getNumerator());
        assertEquals(0L, ratio.getDenominator());
        assertNull(ratio.getPercent());
    }

    @Test
    void derivesScopeFromRequirementAndAssignmentResponsibility() {
        assertEquals(TaskAssignmentScope.OPTIONAL, AnalyticsRules.scope("OPTIONAL", true));
        assertEquals(TaskAssignmentScope.OPTIONAL, AnalyticsRules.scope("OPTIONAL", false));
        assertEquals(TaskAssignmentScope.REQUIRED, AnalyticsRules.scope("REQUIRED", true));
        assertEquals(TaskAssignmentScope.HISTORICAL, AnalyticsRules.scope("REQUIRED", false));
    }

    @Test
    void classifiesRequiredStatesAtExclusiveBeijingMinuteBoundary() {
        assertEquals(RequiredState.PENDING_INCOMPLETE,
                AnalyticsRules.classifyRequired(DUE, false, null, LAST_ON_TIME));
        assertEquals(RequiredState.OVERDUE_INCOMPLETE,
                AnalyticsRules.classifyRequired(DUE, false, null, FIRST_OVERDUE));

        assertEquals(RequiredState.ON_TIME_COMPLETED,
                AnalyticsRules.classifyRequired(DUE, true, LAST_ON_TIME, FIRST_OVERDUE));
        assertEquals(RequiredState.OVERDUE_COMPLETED,
                AnalyticsRules.classifyRequired(DUE, true, FIRST_OVERDUE, FIRST_OVERDUE));
    }

    @Test
    void classifiesNoDueAndFutureEarlyCompletionWithoutOverlap() {
        assertEquals(RequiredState.NO_DUE_COMPLETED,
                AnalyticsRules.classifyRequired(null, true, LAST_ON_TIME, FIRST_OVERDUE));
        assertEquals(RequiredState.PENDING_INCOMPLETE,
                AnalyticsRules.classifyRequired(null, false, null, FIRST_OVERDUE));
        assertEquals(RequiredState.ON_TIME_COMPLETED,
                AnalyticsRules.classifyRequired(DUE, true, LAST_ON_TIME, LAST_ON_TIME));

        // Exactly due+1 minute has become overdue and must not be classified as on time.
        assertEquals(RequiredState.OVERDUE_COMPLETED,
                AnalyticsRules.classifyRequired(DUE, true, FIRST_OVERDUE, FIRST_OVERDUE));
        assertTrue(AnalyticsRules.isDueAtAsOf(DUE, FIRST_OVERDUE));
        assertTrue(!AnalyticsRules.isDueAtAsOf(DUE, LAST_ON_TIME));
        assertTrue(!AnalyticsRules.isDueAtAsOf(null, FIRST_OVERDUE));
    }

    @Test
    void rejectsInconsistentCompletedState() {
        assertThrows(IllegalArgumentException.class,
                () -> AnalyticsRules.classifyRequired(DUE, true, null, LAST_ON_TIME));
    }
}
