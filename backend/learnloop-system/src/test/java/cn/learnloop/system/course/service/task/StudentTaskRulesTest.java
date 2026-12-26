package cn.learnloop.system.course.service.task;

import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.service.task.StudentTaskRules.CompletionAction;
import cn.learnloop.system.course.service.task.StudentTaskRules.CompletionDecision;
import cn.learnloop.system.course.service.task.StudentTaskRules.OrderItem;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudentTaskRulesTest {

    // Beijing 2026-12-28 23:59 == UTC 2026-12-28 15:59:00 (exclusive upper bound 16:00:00Z)
    private static final LocalDateTime DUE_UTC = LocalDateTime.of(2026, 12, 28, 15, 59, 0);
    private static final LocalDateTime LAST_ON_TIME_UTC = LocalDateTime.of(2026, 12, 28, 15, 59, 59, 999_999_000);
    private static final LocalDateTime FIRST_OVERDUE_UTC = LocalDateTime.of(2026, 12, 28, 16, 0, 0);

    @Test
    void derivesRequiredRequiredStateAtBeijingExclusiveMinuteBoundary() {
        assertEquals(StudentTaskProgressState.NOT_STARTED,
                StudentTaskRules.deriveProgressState(TaskAssignmentScope.REQUIRED, DUE_UTC, false, null, false, LAST_ON_TIME_UTC));
        assertEquals(StudentTaskProgressState.PENDING,
                StudentTaskRules.deriveProgressState(TaskAssignmentScope.REQUIRED, DUE_UTC, false, null, true, LAST_ON_TIME_UTC));

        assertEquals(StudentTaskProgressState.OVERDUE,
                StudentTaskRules.deriveProgressState(TaskAssignmentScope.REQUIRED, DUE_UTC, false, null, false, FIRST_OVERDUE_UTC));
        assertEquals(StudentTaskProgressState.OVERDUE,
                StudentTaskRules.deriveProgressState(TaskAssignmentScope.REQUIRED, DUE_UTC, false, null, true, FIRST_OVERDUE_UTC));

        // No due date never becomes overdue
        assertEquals(StudentTaskProgressState.NOT_STARTED,
                StudentTaskRules.deriveProgressState(TaskAssignmentScope.REQUIRED, null, false, null, false, FIRST_OVERDUE_UTC));
        assertEquals(StudentTaskProgressState.PENDING,
                StudentTaskRules.deriveProgressState(TaskAssignmentScope.REQUIRED, null, false, null, true, FIRST_OVERDUE_UTC));

        assertFalse(StudentTaskRules.isOverdue(TaskAssignmentScope.REQUIRED, DUE_UTC, false, LAST_ON_TIME_UTC));
        assertTrue(StudentTaskRules.isOverdue(TaskAssignmentScope.REQUIRED, DUE_UTC, false, FIRST_OVERDUE_UTC));
        assertFalse(StudentTaskRules.isOverdue(TaskAssignmentScope.REQUIRED, null, false, FIRST_OVERDUE_UTC));
    }

    @Test
    void optionalAndHistoricalNeverBecomeOverdueAndUseIncompleteOrCompleted() {
        for (TaskAssignmentScope scope : List.of(TaskAssignmentScope.OPTIONAL, TaskAssignmentScope.HISTORICAL)) {
            assertEquals(StudentTaskProgressState.INCOMPLETE,
                    StudentTaskRules.deriveProgressState(scope, DUE_UTC, false, null, false, FIRST_OVERDUE_UTC));
            assertEquals(StudentTaskProgressState.INCOMPLETE,
                    StudentTaskRules.deriveProgressState(scope, DUE_UTC, false, null, true, FIRST_OVERDUE_UTC));
            assertEquals(StudentTaskProgressState.COMPLETED,
                    StudentTaskRules.deriveProgressState(scope, DUE_UTC, true, FIRST_OVERDUE_UTC, true, FIRST_OVERDUE_UTC));
            assertFalse(StudentTaskRules.isOverdue(scope, DUE_UTC, false, FIRST_OVERDUE_UTC));
        }
    }

    @Test
    void completedRequiredRecalculatesOverdueFromCompletionTimeAndCurrentDue() {
        assertEquals(StudentTaskProgressState.COMPLETED,
                StudentTaskRules.deriveProgressState(TaskAssignmentScope.REQUIRED, DUE_UTC, true, LAST_ON_TIME_UTC, true, LocalDateTime.of(2027, 1, 1, 0, 0)));
        assertEquals(StudentTaskProgressState.OVERDUE_COMPLETED,
                StudentTaskRules.deriveProgressState(TaskAssignmentScope.REQUIRED, DUE_UTC, true, FIRST_OVERDUE_UTC, true, FIRST_OVERDUE_UTC));
        assertEquals(StudentTaskProgressState.COMPLETED,
                StudentTaskRules.deriveProgressState(TaskAssignmentScope.REQUIRED, null, true, FIRST_OVERDUE_UTC, true, FIRST_OVERDUE_UTC));

        // Completed tasks are never flagged as outstanding overdue
        assertFalse(StudentTaskRules.isOverdue(TaskAssignmentScope.REQUIRED, DUE_UTC, true, FIRST_OVERDUE_UTC));
    }

    @Test
    void ordersRequiredTodoOverdueThenDueThenPriorityThenId() {
        List<OrderItem> items = new ArrayList<>(List.of(
                // on-time, due later, urgent
                new OrderItem(false, TaskAssignmentScope.REQUIRED, LocalDateTime.of(2026, 12, 29, 10, 0), "URGENT", 1L, false),
                // not overdue yet but due soonest
                new OrderItem(false, TaskAssignmentScope.REQUIRED, LocalDateTime.of(2026, 12, 28, 16, 0), "NORMAL", 9L, false),
                // no due, normal
                new OrderItem(false, TaskAssignmentScope.REQUIRED, null, "NORMAL", 4L, false),
                // no due, important
                new OrderItem(false, TaskAssignmentScope.REQUIRED, null, "IMPORTANT", 5L, false),
                // overdue due earlier
                new OrderItem(false, TaskAssignmentScope.REQUIRED, LocalDateTime.of(2026, 12, 27, 10, 0), "NORMAL", 7L, true),
                // overdue due later
                new OrderItem(false, TaskAssignmentScope.REQUIRED, LocalDateTime.of(2026, 12, 28, 10, 0), "URGENT", 3L, true),
                // no due urgent
                new OrderItem(false, TaskAssignmentScope.REQUIRED, null, "URGENT", 6L, false),
                // tie on due & priority -> id asc
                new OrderItem(false, TaskAssignmentScope.REQUIRED, LocalDateTime.of(2026, 12, 28, 16, 0), "NORMAL", 2L, false)
        ));
        items.sort(StudentTaskRules.todoRequiredComparator());
        assertEquals(List.of(7L, 3L, 2L, 9L, 1L, 6L, 5L, 4L),
                items.stream().map(OrderItem::taskId).toList());
    }

    @Test
    void ordersOptionalTodoByDueThenPriorityThenIdWithoutOverdueBoost() {
        Comparator<OrderItem> comparator = StudentTaskRules.todoOptionalComparator();
        List<OrderItem> items = new ArrayList<>(List.of(
                new OrderItem(false, TaskAssignmentScope.OPTIONAL, LocalDateTime.of(2026, 12, 28, 10, 0), "NORMAL", 1L, false),
                new OrderItem(false, TaskAssignmentScope.OPTIONAL, null, "NORMAL", 2L, false),
                new OrderItem(false, TaskAssignmentScope.OPTIONAL, LocalDateTime.of(2026, 12, 29, 10, 0), "URGENT", 3L, false),
                new OrderItem(false, TaskAssignmentScope.OPTIONAL, null, "URGENT", 4L, false),
                new OrderItem(false, TaskAssignmentScope.OPTIONAL, LocalDateTime.of(2026, 12, 28, 10, 0), "URGENT", 5L, false)
        ));
        items.sort(comparator);
        assertEquals(List.of(5L, 1L, 3L, 4L, 2L),
                items.stream().map(OrderItem::taskId).toList());
    }

    @Test
    void ordersCourseListIncompleteFirstThenOverdueThenDuePriorityId() {
        List<OrderItem> items = new ArrayList<>(List.of(
                new OrderItem(true, TaskAssignmentScope.REQUIRED, LocalDateTime.of(2026, 12, 28, 10, 0), "URGENT", 1L, false),
                new OrderItem(false, TaskAssignmentScope.HISTORICAL, LocalDateTime.of(2026, 12, 27, 10, 0), "URGENT", 2L, false),
                new OrderItem(false, TaskAssignmentScope.REQUIRED, LocalDateTime.of(2026, 12, 28, 10, 0), "NORMAL", 3L, true),
                new OrderItem(false, TaskAssignmentScope.REQUIRED, null, "NORMAL", 4L, false),
                new OrderItem(false, TaskAssignmentScope.OPTIONAL, LocalDateTime.of(2026, 12, 29, 10, 0), "IMPORTANT", 5L, false),
                new OrderItem(false, TaskAssignmentScope.REQUIRED, LocalDateTime.of(2026, 12, 28, 10, 0), "URGENT", 6L, true),
                new OrderItem(true, TaskAssignmentScope.OPTIONAL, null, "NORMAL", 7L, false)
        ));
        items.sort(StudentTaskRules.courseListComparator());
        assertEquals(List.of(6L, 3L, 2L, 5L, 4L, 1L, 7L),
                items.stream().map(OrderItem::taskId).toList());
    }

    @Test
    void decidesCompletionIdempotentlyAndRejectsStaleOppositeTarget() {
        CompletionDecision same = StudentTaskRules.decideCompletion(true, 4, true, 1);
        assertEquals(CompletionAction.NO_CHANGE, same.action());
        assertEquals(4, same.currentVersion());
        assertEquals(4, same.newVersion());

        CompletionDecision staleOpposite = StudentTaskRules.decideCompletion(false, 3, true, 2);
        assertEquals(CompletionAction.VERSION_CONFLICT, staleOpposite.action());
        assertEquals(3, staleOpposite.currentVersion());
        assertEquals(3, staleOpposite.newVersion());

        CompletionDecision apply = StudentTaskRules.decideCompletion(false, 3, true, 3);
        assertEquals(CompletionAction.APPLY, apply.action());
        assertEquals(3, apply.currentVersion());
        assertEquals(4, apply.newVersion());

        // First effective completion from absent row (effective version 1) yields version 2
        CompletionDecision first = StudentTaskRules.decideCompletion(false, 1, true, 1);
        assertEquals(CompletionAction.APPLY, first.action());
        assertEquals(2, first.newVersion());
    }
}
