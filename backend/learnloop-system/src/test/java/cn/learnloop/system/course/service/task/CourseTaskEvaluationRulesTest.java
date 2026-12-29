package cn.learnloop.system.course.service.task;

import cn.learnloop.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CourseTaskEvaluationRulesTest {

    @Test
    void validatesSubmissionContentNonEmptyAndBounded() {
        assertEquals("作答正文", CourseTaskEvaluationRules.normalizeSubmissionContent("  作答正文  "));
        assertThrows(ServiceException.class, () -> CourseTaskEvaluationRules.normalizeSubmissionContent("   "));
        assertThrows(ServiceException.class, () -> CourseTaskEvaluationRules.normalizeSubmissionContent(null));
        assertThrows(ServiceException.class,
                () -> CourseTaskEvaluationRules.normalizeSubmissionContent("x".repeat(5001)));
        assertEquals(5000, CourseTaskEvaluationRules.normalizeSubmissionContent("x".repeat(5000)).length());
    }

    @Test
    void validatesManualScoreAndFeedback() {
        assertEquals(0, CourseTaskEvaluationRules.normalizeScore(0));
        assertEquals(100, CourseTaskEvaluationRules.normalizeScore(100));
        assertEquals(88, CourseTaskEvaluationRules.normalizeScore(new BigDecimal("88.0")));
        for (Number invalid : new Number[]{null, -1, 101, new BigDecimal("88.5"), new BigDecimal("-0.5")}) {
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> CourseTaskEvaluationRules.normalizeScore(invalid));
            assertNotNull(ex.getMessage());
        }
        assertEquals(1, CourseTaskEvaluationRules.normalizeVersion(1));
        assertEquals(2, CourseTaskEvaluationRules.normalizeVersion(new BigDecimal("2.0")));
        assertThrows(ServiceException.class, () -> CourseTaskEvaluationRules.normalizeVersion(new BigDecimal("1.5")));
        assertThrows(ServiceException.class, () -> CourseTaskEvaluationRules.normalizeVersion(0));
        assertThrows(ServiceException.class, () -> CourseTaskEvaluationRules.normalizeVersion(null));
        assertEquals("反馈", CourseTaskEvaluationRules.normalizeFeedback("  反馈  "));
        assertThrows(ServiceException.class, () -> CourseTaskEvaluationRules.normalizeFeedback("  "));
        assertThrows(ServiceException.class, () -> CourseTaskEvaluationRules.normalizeFeedback("x".repeat(5001)));
    }
}
