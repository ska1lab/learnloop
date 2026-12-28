package cn.learnloop.system.ai.qa.support;

import cn.learnloop.system.ai.qa.domain.enums.QaBusinessResult;
import cn.learnloop.system.ai.qa.domain.enums.QaExecutionStatus;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QaTurnStateMachineTest {

    @Test
    void classifiesActiveAndTerminalStatuses() {
        assertTrue(QaTurnStateMachine.isActive(QaExecutionStatus.PENDING));
        assertTrue(QaTurnStateMachine.isActive(QaExecutionStatus.RETRIEVING));
        assertTrue(QaTurnStateMachine.isActive(QaExecutionStatus.GENERATING));
        assertTrue(QaTurnStateMachine.isActive(QaExecutionStatus.VALIDATING));
        for (QaExecutionStatus terminal : EnumSet.of(
                QaExecutionStatus.COMPLETED, QaExecutionStatus.FAILED,
                QaExecutionStatus.CANCELLED, QaExecutionStatus.TIMED_OUT)) {
            assertFalse(QaTurnStateMachine.isActive(terminal));
            assertTrue(QaTurnStateMachine.isTerminal(terminal));
        }
    }

    @Test
    void allowsTransitionsForAllEightBusinessResultsAndTechnicalTerminals() {
        assertTrue(QaTurnStateMachine.canTransition(QaExecutionStatus.PENDING, QaExecutionStatus.RETRIEVING));
        assertTrue(QaTurnStateMachine.canTransition(QaExecutionStatus.RETRIEVING, QaExecutionStatus.GENERATING));
        assertTrue(QaTurnStateMachine.canTransition(QaExecutionStatus.GENERATING, QaExecutionStatus.VALIDATING));
        assertTrue(QaTurnStateMachine.canTransition(QaExecutionStatus.VALIDATING, QaExecutionStatus.COMPLETED));
        assertTrue(QaTurnStateMachine.canTransition(QaExecutionStatus.RETRIEVING, QaExecutionStatus.COMPLETED));
        assertFalse(QaTurnStateMachine.canTransition(QaExecutionStatus.COMPLETED, QaExecutionStatus.COMPLETED));
        assertFalse(QaTurnStateMachine.canTransition(QaExecutionStatus.CANCELLED, QaExecutionStatus.COMPLETED));

        for (QaBusinessResult result : QaBusinessResult.values()) {
            assertTrue(QaTurnStateMachine.requiresBusinessResult(QaExecutionStatus.COMPLETED));
            assertTrue(QaTurnStateMachine.completedBusinessResultAllowed(result));
        }
        assertTrue(QaTurnStateMachine.supportsAnswer(QaBusinessResult.ANSWERED));
        assertTrue(QaTurnStateMachine.supportsAnswer(QaBusinessResult.PARTIALLY_ANSWERED));
        assertTrue(QaTurnStateMachine.supportsAnswer(QaBusinessResult.INSUFFICIENT_EVIDENCE));
        assertFalse(QaTurnStateMachine.supportsAnswer(QaBusinessResult.EVIDENCE_CHANGED));
        assertFalse(QaTurnStateMachine.supportsAnswer(QaBusinessResult.MODEL_UNAVAILABLE));
    }
}
