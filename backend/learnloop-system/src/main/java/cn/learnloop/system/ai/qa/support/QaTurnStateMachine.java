package cn.learnloop.system.ai.qa.support;

import cn.learnloop.system.ai.qa.domain.enums.QaBusinessResult;
import cn.learnloop.system.ai.qa.domain.enums.QaExecutionStatus;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 问答轮次状态机纯规则：显式限定活动态、终态与允许的状态迁移。
 */
public final class QaTurnStateMachine {

    private static final Set<QaExecutionStatus> ACTIVE = EnumSet.of(
            QaExecutionStatus.PENDING,
            QaExecutionStatus.RETRIEVING,
            QaExecutionStatus.GENERATING,
            QaExecutionStatus.VALIDATING);

    private static final Set<QaExecutionStatus> TERMINAL = EnumSet.of(
            QaExecutionStatus.COMPLETED,
            QaExecutionStatus.FAILED,
            QaExecutionStatus.CANCELLED,
            QaExecutionStatus.TIMED_OUT);

    private static final Map<QaExecutionStatus, Set<QaExecutionStatus>> TRANSITIONS =
            new EnumMap<>(QaExecutionStatus.class);

    static {
        TRANSITIONS.put(QaExecutionStatus.PENDING, EnumSet.of(
                QaExecutionStatus.RETRIEVING, QaExecutionStatus.FAILED,
                QaExecutionStatus.CANCELLED, QaExecutionStatus.TIMED_OUT));
        TRANSITIONS.put(QaExecutionStatus.RETRIEVING, EnumSet.of(
                QaExecutionStatus.PENDING, QaExecutionStatus.GENERATING, QaExecutionStatus.COMPLETED,
                QaExecutionStatus.FAILED, QaExecutionStatus.CANCELLED, QaExecutionStatus.TIMED_OUT));
        TRANSITIONS.put(QaExecutionStatus.GENERATING, EnumSet.of(
                QaExecutionStatus.VALIDATING, QaExecutionStatus.COMPLETED,
                QaExecutionStatus.FAILED, QaExecutionStatus.CANCELLED, QaExecutionStatus.TIMED_OUT));
        TRANSITIONS.put(QaExecutionStatus.VALIDATING, EnumSet.of(
                QaExecutionStatus.COMPLETED, QaExecutionStatus.FAILED,
                QaExecutionStatus.CANCELLED, QaExecutionStatus.TIMED_OUT));
        TRANSITIONS.put(QaExecutionStatus.COMPLETED, EnumSet.noneOf(QaExecutionStatus.class));
        TRANSITIONS.put(QaExecutionStatus.FAILED, EnumSet.noneOf(QaExecutionStatus.class));
        TRANSITIONS.put(QaExecutionStatus.CANCELLED, EnumSet.noneOf(QaExecutionStatus.class));
        TRANSITIONS.put(QaExecutionStatus.TIMED_OUT, EnumSet.noneOf(QaExecutionStatus.class));
    }

    private QaTurnStateMachine() {
    }

    public static boolean isActive(QaExecutionStatus status) {
        return status != null && ACTIVE.contains(status);
    }

    public static boolean isTerminal(QaExecutionStatus status) {
        return status != null && TERMINAL.contains(status);
    }

    public static boolean canTransition(QaExecutionStatus from, QaExecutionStatus to) {
        if (from == null || to == null) {
            return false;
        }
        return TRANSITIONS.getOrDefault(from, Set.of()).contains(to);
    }

    public static boolean requiresBusinessResult(QaExecutionStatus status) {
        return status == QaExecutionStatus.COMPLETED;
    }

    public static boolean completedBusinessResultAllowed(QaBusinessResult result) {
        return result != null;
    }

    public static boolean supportsAnswer(QaBusinessResult result) {
        return result == QaBusinessResult.ANSWERED
                || result == QaBusinessResult.PARTIALLY_ANSWERED
                || result == QaBusinessResult.INSUFFICIENT_EVIDENCE;
    }
}
