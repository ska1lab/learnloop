package cn.learnloop.system.ai.qa.support;

import cn.learnloop.system.ai.qa.domain.vo.CourseQaQualityVO;
import cn.learnloop.system.ai.qa.domain.vo.QaUnhelpfulReasonCountVO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QaQualityCalculatorTest {

    @Test
    void emptyDenominatorReturnsNullRatesAndNoDataState() {
        CourseQaQualityVO vo = QaQualityCalculator.build(
                "LAST_7_DAYS", "2026-12-22", "2026-12-28",
                0, 0, 0, 0, 0,
                0, 0, 0, 0, Map.of());
        assertEquals(0L, vo.getEffectiveTurnCount());
        assertFalse(vo.isQaBreakdownVisible());
        assertFalse(vo.isQaPrivacySuppressed());
        assertFalse(vo.isFeedbackBreakdownVisible());
        assertFalse(vo.isFeedbackPrivacySuppressed());
        assertNull(vo.getAnsweredCount());
        assertNull(vo.getAnsweredRate());
        assertNull(vo.getPartiallyAnsweredRate());
        assertNull(vo.getRefusalRate());
        assertNull(vo.getHelpfulRate());
        assertNull(vo.getFeedbackParticipationRate());
        assertNull(vo.getUnhelpfulReasons());
    }

    @Test
    void fourQaStudentsSuppressQaBreakdownWithoutZeroing() {
        CourseQaQualityVO vo = QaQualityCalculator.build(
                "LAST_30_DAYS", "2026-11-29", "2026-12-28",
                4, 10, 6, 2, 2,
                0, 0, 0, 0, Map.of());
        assertEquals(10L, vo.getEffectiveTurnCount());
        assertEquals(4L, vo.getParticipatingStudentCount());
        assertFalse(vo.isQaBreakdownVisible());
        assertTrue(vo.isQaPrivacySuppressed());
        assertNull(vo.getAnsweredCount());
        assertNull(vo.getPartiallyAnsweredCount());
        assertNull(vo.getRefusalCount());
        assertNull(vo.getAnsweredRate());
        assertNull(vo.getPartiallyAnsweredRate());
        assertNull(vo.getRefusalRate());
        assertFalse(vo.isFeedbackBreakdownVisible());
        assertFalse(vo.isFeedbackPrivacySuppressed());
    }

    @Test
    void fiveQaStudentsButFourFeedbackStudentsAppliesIndependentThresholds() {
        CourseQaQualityVO vo = QaQualityCalculator.build(
                "LAST_30_DAYS", "2026-11-29", "2026-12-28",
                5, 10, 6, 2, 2,
                4, 6, 4, 2, Map.of("INACCURATE", 1L, "FALSE_REFUSAL", 1L));
        assertTrue(vo.isQaBreakdownVisible());
        assertFalse(vo.isQaPrivacySuppressed());
        assertEquals(6L, vo.getAnsweredCount());
        assertEquals(2L, vo.getPartiallyAnsweredCount());
        assertEquals(2L, vo.getRefusalCount());
        assertEquals(0.6, vo.getAnsweredRate(), 1e-6);
        assertEquals(0.2, vo.getPartiallyAnsweredRate(), 1e-6);
        assertEquals(0.2, vo.getRefusalRate(), 1e-6);

        assertEquals(6L, vo.getFeedbackCount());
        assertEquals(4L, vo.getFeedbackStudentCount());
        assertFalse(vo.isFeedbackBreakdownVisible());
        assertTrue(vo.isFeedbackPrivacySuppressed());
        assertNull(vo.getHelpfulCount());
        assertNull(vo.getUnhelpfulCount());
        assertNull(vo.getHelpfulRate());
        assertNull(vo.getFeedbackParticipationRate());
        assertNull(vo.getUnhelpfulReasons());
    }

    @Test
    void fiveFeedbackStudentsExposesRatesAndAllSevenReasons() {
        CourseQaQualityVO vo = QaQualityCalculator.build(
                "CUSTOM", "2026-12-01", "2026-12-28",
                6, 20, 12, 5, 3,
                5, 10, 7, 3, Map.of("INACCURATE", 2L, "OTHER", 1L));
        assertTrue(vo.isQaBreakdownVisible());
        assertTrue(vo.isFeedbackBreakdownVisible());
        assertEquals(0.6, vo.getAnsweredRate(), 1e-6);
        assertEquals(0.25, vo.getPartiallyAnsweredRate(), 1e-6);
        assertEquals(0.15, vo.getRefusalRate(), 1e-6);
        assertEquals(7L, vo.getHelpfulCount());
        assertEquals(3L, vo.getUnhelpfulCount());
        assertEquals(0.7, vo.getHelpfulRate(), 1e-6);
        assertEquals(0.5, vo.getFeedbackParticipationRate(), 1e-6);
        List<QaUnhelpfulReasonCountVO> reasons = vo.getUnhelpfulReasons();
        assertNotNull(reasons);
        assertEquals(7, reasons.size());
        assertEquals(2L, reasons.stream().filter(r -> "INACCURATE".equals(r.getReasonCode())).findFirst().orElseThrow().getCount());
        assertEquals(1L, reasons.stream().filter(r -> "OTHER".equals(r.getReasonCode())).findFirst().orElseThrow().getCount());
    }
}
