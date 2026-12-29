package cn.learnloop.system.course.service.task;

import cn.learnloop.system.course.domain.entity.CourseTask;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTaskRequirement;
import cn.learnloop.system.course.domain.enums.CourseTaskType;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseTaskRulesTest {

    @Test
    void parsesUtcIsoMinuteAndRejectsNonZeroSeconds() {
        LocalDateTime parsed = CourseTaskRules.parseOptionalDueAtUtc("2026-12-28T15:59:00Z");
        assertEquals(LocalDateTime.of(2026, 12, 28, 15, 59, 0), parsed);

        assertNull(CourseTaskRules.parseOptionalDueAtUtc(null));
        assertNull(CourseTaskRules.parseOptionalDueAtUtc("   "));

        assertThrows(IllegalArgumentException.class,
                () -> CourseTaskRules.parseOptionalDueAtUtc("2026-12-28T15:59:30Z"));
        assertThrows(IllegalArgumentException.class,
                () -> CourseTaskRules.parseOptionalDueAtUtc("2026-12-28 23:59"));
    }

    @Test
    void evaluatesInclusiveMinuteDueBoundaryAndAssignmentScope() {
        // Beijing 2026-12-28 23:59 -> UTC 2026-12-28 15:59:00 (inclusive entire minute)
        LocalDateTime dueAtUtc = LocalDateTime.of(2026, 12, 28, 15, 59, 0);
        assertFalse(CourseTaskRules.isPastDue(dueAtUtc, LocalDateTime.of(2026, 12, 28, 15, 59, 59, 999_999_000)));
        assertTrue(CourseTaskRules.isPastDue(dueAtUtc, LocalDateTime.of(2026, 12, 28, 16, 0, 0, 0)));
        assertFalse(CourseTaskRules.isPastDue(null, LocalDateTime.of(2027, 1, 1, 0, 0, 0)));

        assertEquals(TaskAssignmentScope.OPTIONAL,
                CourseTaskRules.deriveAssignmentScope(CourseTaskRequirement.OPTIONAL.name(), false));
        assertEquals(TaskAssignmentScope.OPTIONAL,
                CourseTaskRules.deriveAssignmentScope(CourseTaskRequirement.OPTIONAL.name(), true));
        assertEquals(TaskAssignmentScope.REQUIRED,
                CourseTaskRules.deriveAssignmentScope(CourseTaskRequirement.REQUIRED.name(), true));
        assertEquals(TaskAssignmentScope.HISTORICAL,
                CourseTaskRules.deriveAssignmentScope(CourseTaskRequirement.REQUIRED.name(), false));
    }

    @Test
    void evaluatesPublishReadinessIncludingStrictFutureDueAndArchivedPoints() {
        CourseTask ready = new CourseTask();
        ready.setTitle("预习第 1 章");
        ready.setTaskType(CourseTaskType.PREVIEW.name());
        ready.setInstructions("阅读讲义并整理 3 个问题");
        ready.setRequirement(CourseTaskRequirement.REQUIRED.name());
        ready.setDueAt(LocalDateTime.of(2026, 12, 28, 15, 59, 0));

        KnowledgePoint activePoint = new KnowledgePoint();
        activePoint.setId(10L);
        activePoint.setNodeType(KnowledgeNodeType.POINT.name());
        activePoint.setStatus(KnowledgePointStatus.ACTIVE.name());
        activePoint.setDeleted(false);

        KnowledgePoint archivedPoint = new KnowledgePoint();
        archivedPoint.setId(11L);
        archivedPoint.setNodeType(KnowledgeNodeType.POINT.name());
        archivedPoint.setStatus(KnowledgePointStatus.ARCHIVED.name());
        archivedPoint.setDeleted(false);

        LocalDateTime nowBefore = LocalDateTime.of(2026, 12, 28, 15, 58, 59);
        assertTrue(CourseTaskRules.collectPublishBlockers(
                CourseStatus.ONGOING.name(), ready, List.of(activePoint), nowBefore).isEmpty());

        // Strict future minute-start: same minute is rejected (Option A)
        LocalDateTime nowSameMinute = LocalDateTime.of(2026, 12, 28, 15, 59, 10);
        assertTrue(CourseTaskRules.collectPublishBlockers(
                CourseStatus.ONGOING.name(), ready, List.of(activePoint), nowSameMinute).contains("DUE_AT_PAST"));

        // Preparing course rejected
        assertTrue(CourseTaskRules.collectPublishBlockers(
                CourseStatus.PREPARING.name(), ready, List.of(activePoint), nowBefore).contains("COURSE_NOT_ONGOING"));

        // Any archived knowledge point rejected even if another is active
        assertTrue(CourseTaskRules.collectPublishBlockers(
                CourseStatus.ONGOING.name(), ready, List.of(activePoint, archivedPoint), nowBefore)
                .contains("ARCHIVED_KNOWLEDGE_POINTS"));

        // No knowledge points rejected
        assertTrue(CourseTaskRules.collectPublishBlockers(
                CourseStatus.ONGOING.name(), ready, List.of(), nowBefore).contains("NO_KNOWLEDGE_POINT"));
    }

    @Test
    void computesDeterministicCreateRequestHashSensitiveToPointOrderSet() {
        String h1 = CourseTaskRules.computeCreateRequestHash(
                "T1", "STUDY", "Do it", null, 30, "NORMAL", "REQUIRED",
                LocalDateTime.of(2026, 12, 28, 15, 59), List.of(2L, 1L, 1L));
        String h2 = CourseTaskRules.computeCreateRequestHash(
                "T1", "STUDY", "Do it", null, 30, "NORMAL", "REQUIRED",
                LocalDateTime.of(2026, 12, 28, 15, 59), List.of(1L, 2L));
        String h3 = CourseTaskRules.computeCreateRequestHash(
                "T1", "STUDY", "Do it", null, 30, "NORMAL", "OPTIONAL",
                LocalDateTime.of(2026, 12, 28, 15, 59), List.of(1L, 2L));
        assertEquals(h1, h2);
        assertNotEquals(h1, h3);
    }

    @Test
    void normalizesCompletionModeAndKeepsDefaultHashCompatible() {
        assertEquals("SELF_MARK", CourseTaskRules.normalizeCompletionMode(null));
        assertEquals("SELF_MARK", CourseTaskRules.normalizeCompletionMode(" self_mark "));
        assertEquals("SUBMISSION", CourseTaskRules.normalizeCompletionMode("SUBMISSION"));
        assertThrows(IllegalArgumentException.class, () -> CourseTaskRules.normalizeCompletionMode("other"));

        String legacy = CourseTaskRules.computeCreateRequestHash(
                "T1", "STUDY", "Do it", null, 30, "NORMAL", "REQUIRED",
                LocalDateTime.of(2026, 12, 28, 15, 59), List.of(1L, 2L));
        String defaultMode = CourseTaskRules.computeCreateRequestHash(
                "T1", "STUDY", "Do it", null, 30, "NORMAL", "REQUIRED",
                LocalDateTime.of(2026, 12, 28, 15, 59), List.of(1L, 2L), "SELF_MARK");
        String submissionMode = CourseTaskRules.computeCreateRequestHash(
                "T1", "STUDY", "Do it", null, 30, "NORMAL", "REQUIRED",
                LocalDateTime.of(2026, 12, 28, 15, 59), List.of(1L, 2L), "SUBMISSION");
        assertEquals(legacy, defaultMode);
        assertNotEquals(defaultMode, submissionMode);
    }

    @Test
    void classifiesPublishedDeadlineChanges() {
        LocalDateTime oldDue = LocalDateTime.of(2026, 12, 28, 15, 59);
        assertEquals(CourseTaskRules.DeadlineChange.UNCHANGED,
                CourseTaskRules.classifyDeadlineChange(null, null));
        assertEquals(CourseTaskRules.DeadlineChange.UNCHANGED,
                CourseTaskRules.classifyDeadlineChange(oldDue, oldDue));
        assertEquals(CourseTaskRules.DeadlineChange.EXTENDED,
                CourseTaskRules.classifyDeadlineChange(oldDue, oldDue.plusMinutes(1)));
        assertEquals(CourseTaskRules.DeadlineChange.INVALID,
                CourseTaskRules.classifyDeadlineChange(oldDue, oldDue.minusMinutes(1)));
        assertEquals(CourseTaskRules.DeadlineChange.INVALID,
                CourseTaskRules.classifyDeadlineChange(oldDue, null));
        assertEquals(CourseTaskRules.DeadlineChange.INVALID,
                CourseTaskRules.classifyDeadlineChange(null, oldDue));
    }

    @Test
    void normalizesWithdrawReasonAndCopyRequestHash() {
        assertEquals("内容有误，需撤回", CourseTaskRules.normalizeWithdrawReason("  内容有误，需撤回  "));
        assertThrows(IllegalArgumentException.class, () -> CourseTaskRules.normalizeWithdrawReason("   "));
        assertThrows(IllegalArgumentException.class, () -> CourseTaskRules.normalizeWithdrawReason(null));
        assertThrows(IllegalArgumentException.class, () -> CourseTaskRules.normalizeWithdrawReason("x".repeat(501)));
        assertEquals(500, CourseTaskRules.normalizeWithdrawReason("x".repeat(500)).length());

        String copy1 = CourseTaskRules.computeCopyRequestHash(10L);
        String copy2 = CourseTaskRules.computeCopyRequestHash(10L);
        String copy3 = CourseTaskRules.computeCopyRequestHash(11L);
        assertEquals(copy1, copy2);
        assertNotEquals(copy1, copy3);
        assertEquals(64, copy1.length());
    }
}
