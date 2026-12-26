package cn.learnloop.system.course.service.task;

import cn.learnloop.system.course.domain.enums.CourseTaskPriority;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;

import java.time.LocalDateTime;
import java.util.Comparator;

/**
 * 学生任务执行领域纯规则：进度状态派生、逾期判定、待办/列表排序与完成状态机决策。
 */
public final class StudentTaskRules {

    private StudentTaskRules() {
    }

    /**
     * 派生学生任务进度状态。
     * <ul>
     *   <li>REQUIRED：未完成按当前时间判定未开始/待完成/已逾期；已完成按 {@code completedAt} 与当前 {@code dueAt} 判定按时/逾期完成。</li>
     *   <li>OPTIONAL / HISTORICAL：仅区分未完成/已完成，永不计逾期。</li>
     * </ul>
     */
    public static StudentTaskProgressState deriveProgressState(TaskAssignmentScope scope,
                                                               LocalDateTime dueAtUtc,
                                                               boolean completed,
                                                               LocalDateTime completedAtUtc,
                                                               boolean viewed,
                                                               LocalDateTime nowUtc) {
        if (scope != TaskAssignmentScope.REQUIRED) {
            return completed
                    ? StudentTaskProgressState.COMPLETED
                    : StudentTaskProgressState.INCOMPLETE;
        }
        if (completed) {
            return CourseTaskRules.isPastDue(dueAtUtc, completedAtUtc)
                    ? StudentTaskProgressState.OVERDUE_COMPLETED
                    : StudentTaskProgressState.COMPLETED;
        }
        if (CourseTaskRules.isPastDue(dueAtUtc, nowUtc)) {
            return StudentTaskProgressState.OVERDUE;
        }
        return viewed ? StudentTaskProgressState.PENDING : StudentTaskProgressState.NOT_STARTED;
    }

    /**
     * 当前是否处于“未完成的必做任务已逾期”状态。
     */
    public static boolean isOverdue(TaskAssignmentScope scope,
                                    LocalDateTime dueAtUtc,
                                    boolean completed,
                                    LocalDateTime nowUtc) {
        return scope == TaskAssignmentScope.REQUIRED
                && !completed
                && CourseTaskRules.isPastDue(dueAtUtc, nowUtc);
    }

    /**
     * 待办必做列表排序：逾期优先 → 有截止按截止升序、无截止靠后 → 优先级降序 → taskId 升序。
     */
    public static Comparator<OrderItem> todoRequiredComparator() {
        return Comparator.comparing(OrderItem::overdue, Comparator.reverseOrder())
                .thenComparing(OrderItem::dueAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(StudentTaskRules::comparePriorityDesc)
                .thenComparingLong(OrderItem::taskId);
    }

    /**
     * 待办选做列表排序：截止升序（无截止靠后）→ 优先级降序 → taskId 升序；不因逾期提升。
     */
    public static Comparator<OrderItem> todoOptionalComparator() {
        return Comparator.comparing(OrderItem::dueAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(StudentTaskRules::comparePriorityDesc)
                .thenComparingLong(OrderItem::taskId);
    }

    /**
     * 课程任务列表排序：未完成在前 → 逾期优先 → 截止升序（无截止靠后）→ 优先级降序 → taskId 升序。
     */
    public static Comparator<OrderItem> courseListComparator() {
        return Comparator.comparing(OrderItem::completed)
                .thenComparing(OrderItem::overdue, Comparator.reverseOrder())
                .thenComparing(OrderItem::dueAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(StudentTaskRules::comparePriorityDesc)
                .thenComparingLong(OrderItem::taskId);
    }

    /**
     * 完成/撤销状态机决策。
     * <p>目标状态已相等时幂等返回当前状态（即使请求版本较旧）；目标状态不同且版本不符则冲突；
     * 仅版本一致且目标不同才应用，并将版本 +1。</p>
     */
    public static CompletionDecision decideCompletion(boolean currentCompleted,
                                                      int currentVersion,
                                                      boolean targetCompleted,
                                                      int requestedVersion) {
        if (currentCompleted == targetCompleted) {
            return new CompletionDecision(CompletionAction.NO_CHANGE, currentVersion, currentVersion);
        }
        if (requestedVersion != currentVersion) {
            return new CompletionDecision(CompletionAction.VERSION_CONFLICT, currentVersion, currentVersion);
        }
        return new CompletionDecision(CompletionAction.APPLY, currentVersion, currentVersion + 1);
    }

    private static int comparePriorityDesc(OrderItem left, OrderItem right) {
        return Integer.compare(priorityRank(right.priority()), priorityRank(left.priority()));
    }

    private static int priorityRank(String priority) {
        CourseTaskPriority parsed = CourseTaskPriority.fromCode(priority);
        return parsed == null ? CourseTaskPriority.NORMAL.ordinal() : parsed.ordinal();
    }

    public enum CompletionAction {
        NO_CHANGE,
        VERSION_CONFLICT,
        APPLY
    }

    public record CompletionDecision(CompletionAction action, int currentVersion, int newVersion) {
    }

    /**
     * 排序所需的稳定字段视图（由服务层从查询结果构造）。
     */
    public record OrderItem(boolean completed,
                            TaskAssignmentScope scope,
                            LocalDateTime dueAt,
                            String priority,
                            long taskId,
                            boolean overdue) {
    }
}
