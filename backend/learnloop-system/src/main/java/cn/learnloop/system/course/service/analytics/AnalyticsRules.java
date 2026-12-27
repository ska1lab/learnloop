package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsDeadlineVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsRatioVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsStatusDistributionVO;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.service.task.CourseTaskRules;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

/**
 * M2.4 学情统计纯口径：所有 LIVE 视图与后续归档快照共用，避免各端重复实现公式。
 */
public final class AnalyticsRules {

    public static final String METRIC_VERSION = "M2.4-v1";

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private AnalyticsRules() {
    }

    /**
     * 按原始人次计算比例，显示百分比保留一位小数并 HALF_UP；不平均个人百分比。
     */
    public static AnalyticsRatioVO ratio(long numerator, long denominator) {
        AnalyticsRatioVO vo = new AnalyticsRatioVO();
        vo.setNumerator(numerator);
        vo.setDenominator(denominator);
        if (denominator <= 0L) {
            vo.setPercent(null);
            return vo;
        }
        vo.setPercent(BigDecimal.valueOf(numerator)
                .multiply(HUNDRED)
                .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP));
        return vo;
    }

    /**
     * 个人任务范围派生：选做优先；必做按分配时的个人责任区分必做与历史补学。
     */
    public static TaskAssignmentScope scope(String requirement, boolean requiredForStudent) {
        return CourseTaskRules.deriveAssignmentScope(requirement, requiredForStudent);
    }

    /**
     * 仅判断截止时刻（不含未完成/完成），供到期分母与个人“即将截止”共用。
     */
    public static boolean isDueAtAsOf(LocalDateTime dueAtUtc, LocalDateTime asOfUtc) {
        return dueAtUtc != null && CourseTaskRules.isPastDue(dueAtUtc, asOfUtc);
    }

    /**
     * 对当前有效必做任务对做五类互斥划分；调用方保证任务对属于必做范围。
     * <ul>
     *   <li>未完成且已过截止分钟排他上界：逾期未完成</li>
     *   <li>未完成且未到期或无截止：未逾期且未完成</li>
     *   <li>已完成且无截止：无截止且已完成</li>
     *   <li>已完成且完成时间未超过截止分钟排他上界：按时完成（含未到期前提前完成）</li>
     *   <li>其他已完成：逾期完成</li>
     * </ul>
     */
    public static RequiredState classifyRequired(LocalDateTime dueAtUtc,
                                                 boolean completed,
                                                 LocalDateTime completedAtUtc,
                                                 LocalDateTime asOfUtc) {
        if (completed && completedAtUtc == null) {
            throw new IllegalArgumentException("已完成任务必须存在完成时间");
        }
        if (completed) {
            if (dueAtUtc == null) {
                return RequiredState.NO_DUE_COMPLETED;
            }
            return CourseTaskRules.isPastDue(dueAtUtc, completedAtUtc)
                    ? RequiredState.OVERDUE_COMPLETED
                    : RequiredState.ON_TIME_COMPLETED;
        }
        if (isDueAtAsOf(dueAtUtc, asOfUtc)) {
            return RequiredState.OVERDUE_INCOMPLETE;
        }
        return RequiredState.PENDING_INCOMPLETE;
    }

    public static void accumulateStatus(AnalyticsStatusDistributionVO target, RequiredState state) {
        switch (state) {
            case PENDING_INCOMPLETE -> target.setPendingIncomplete(target.getPendingIncomplete() + 1);
            case ON_TIME_COMPLETED -> target.setOnTimeCompleted(target.getOnTimeCompleted() + 1);
            case OVERDUE_COMPLETED -> target.setOverdueCompleted(target.getOverdueCompleted() + 1);
            case OVERDUE_INCOMPLETE -> target.setOverdueIncomplete(target.getOverdueIncomplete() + 1);
            case NO_DUE_COMPLETED -> target.setNoDueCompleted(target.getNoDueCompleted() + 1);
        }
    }

    public static DeadlineAccumulator newDeadlineAccumulator() {
        return new DeadlineAccumulator();
    }

    /**
     * 到期必做人次的四项比例与逾期人数（按学生去重）累加器。
     */
    public static final class DeadlineAccumulator {

        private long denominator;
        private long onTime;
        private long overdueCompleted;
        private long overdueIncomplete;
        private final java.util.Set<Long> overdueStudents = new java.util.HashSet<>();

        public void accept(Long studentId, RequiredState state, boolean dueAtAsOf) {
            if (!dueAtAsOf) {
                return;
            }
            switch (state) {
                case ON_TIME_COMPLETED -> {
                    denominator++;
                    onTime++;
                }
                case OVERDUE_COMPLETED -> {
                    denominator++;
                    overdueCompleted++;
                }
                case OVERDUE_INCOMPLETE -> {
                    denominator++;
                    overdueIncomplete++;
                    if (studentId != null) {
                        overdueStudents.add(studentId);
                    }
                }
                default -> {
                    // 未到期/无截止状态的已到期必做人次不应出现，忽略防御。
                }
            }
        }

        public AnalyticsDeadlineVO toVO() {
            AnalyticsDeadlineVO vo = new AnalyticsDeadlineVO();
            vo.setDenominator(denominator);
            vo.setOnTime(ratio(onTime, denominator));
            vo.setOverdueCompleted(ratio(overdueCompleted, denominator));
            vo.setOverdueIncomplete(ratio(overdueIncomplete, denominator));
            vo.setDueCompleted(ratio(onTime + overdueCompleted, denominator));
            vo.setOverdueStudentCount(overdueStudents.size());
            return vo;
        }
    }

    public enum RequiredState {
        PENDING_INCOMPLETE,
        ON_TIME_COMPLETED,
        OVERDUE_COMPLETED,
        OVERDUE_INCOMPLETE,
        NO_DUE_COMPLETED
    }
}
