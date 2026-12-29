package cn.learnloop.system.ai.qa.support;

import cn.learnloop.system.ai.qa.domain.enums.QaFeedbackRating;
import cn.learnloop.system.ai.qa.domain.enums.QaFeedbackReason;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QaFeedbackRulesTest {

    @Test
    void onlyEligibleCompletedTurnsAllowFeedback() {
        assertTrue(QaFeedbackRules.isEligibleTurn("COMPLETED", "ANSWERED", false));
        assertTrue(QaFeedbackRules.isEligibleTurn("COMPLETED", "PARTIALLY_ANSWERED", false));
        assertTrue(QaFeedbackRules.isEligibleTurn("COMPLETED", "INSUFFICIENT_EVIDENCE", false));

        assertFalse(QaFeedbackRules.isEligibleTurn("COMPLETED", "ANSWERED", true));
        assertFalse(QaFeedbackRules.isEligibleTurn("COMPLETED", "NO_AVAILABLE_MATERIAL", false));
        assertFalse(QaFeedbackRules.isEligibleTurn("COMPLETED", "INDEX_NOT_READY", false));
        assertFalse(QaFeedbackRules.isEligibleTurn("COMPLETED", "INDEX_REBUILD_REQUIRED", false));
        assertFalse(QaFeedbackRules.isEligibleTurn("COMPLETED", "EVIDENCE_CHANGED", false));
        assertFalse(QaFeedbackRules.isEligibleTurn("COMPLETED", "MODEL_UNAVAILABLE", false));
        assertFalse(QaFeedbackRules.isEligibleTurn("FAILED", null, false));
        assertFalse(QaFeedbackRules.isEligibleTurn("CANCELLED", null, false));
        assertFalse(QaFeedbackRules.isEligibleTurn("TIMED_OUT", null, false));
        assertFalse(QaFeedbackRules.isEligibleTurn("GENERATING", null, false));
    }

    @Test
    void validatesHelpfulAndUnhelpfulPayloadsStrictly() {
        var helpful = QaFeedbackRules.validate("HELPFUL", null, "  很有帮助  ");
        assertTrue(helpful.valid());
        assertEquals(QaFeedbackRating.HELPFUL, helpful.rating());
        assertNull(helpful.reason());
        assertEquals("很有帮助", helpful.comment());

        var helpfulBlankComment = QaFeedbackRules.validate("HELPFUL", " ", "   ");
        assertTrue(helpfulBlankComment.valid());
        assertNull(helpfulBlankComment.comment());

        assertFalse(QaFeedbackRules.validate("HELPFUL", "INACCURATE", null).valid());
        assertFalse(QaFeedbackRules.validate("UNHELPFUL", null, null).valid());
        assertFalse(QaFeedbackRules.validate("UNHELPFUL", "BAD_CODE", null).valid());

        var unhelpful = QaFeedbackRules.validate("UNHELPFUL", "FALSE_REFUSAL", "讲义第三页有定义");
        assertTrue(unhelpful.valid());
        assertEquals(QaFeedbackRating.UNHELPFUL, unhelpful.rating());
        assertEquals(QaFeedbackReason.FALSE_REFUSAL, unhelpful.reason());
        assertEquals("讲义第三页有定义", unhelpful.comment());

        assertFalse(QaFeedbackRules.validate("UNKNOWN", null, null).valid());
        assertFalse(QaFeedbackRules.validate("HELPFUL", null, "a".repeat(301)).valid());
        assertTrue(QaFeedbackRules.validate("HELPFUL", null, "a".repeat(300)).valid());
    }
}
