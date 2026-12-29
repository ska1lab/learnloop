package cn.learnloop.system.agent.plan;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StudyPlanRulesTest {
    private final StudyPlanRules rules = new StudyPlanRules();
    private final LocalDate start = LocalDate.of(2026, 12, 29);
    private final LocalDate end = LocalDate.of(2027, 1, 4);

    @Test
    void validatesWindowBudgetReferencesDeadlineAndGaps() {
        Map<Long, PlanFacts.TaskFact> tasks = new LinkedHashMap<>();
        tasks.put(1L, task(1L, "任务一", LocalDateTime.of(2026, 12, 29, 15, 59), 60, true, false));
        tasks.put(2L, task(2L, "任务二", LocalDateTime.of(2026, 12, 30, 15, 59), 500, true, false));
        Map<Long, KnowledgePoint> points = Map.of(5L, point());
        var items = List.of(
                new StudyPlanRules.DraftItem(null, start, "完成预习", 30, "TASK", 1L, null),
                new StudyPlanRules.DraftItem(null, LocalDate.of(2026, 12, 30), "复习知识点", 30, "POINT", null, 5L));
        var valid = rules.validate("通过考试", 60, start, end, items, null, Map.of(), tasks, points, false);
        assertEquals("通过考试", valid.goal());
        assertEquals(7, valid.gaps().days().size());
        assertEquals(List.of(2L), valid.gaps().unassignedRequiredTaskIds());
        assertTrue(valid.gaps().capacityShortfallMinutes() > 0);
        assertTrue(valid.gaps().deadlineRisks().stream().anyMatch(r -> "SAME_DAY".equals(r.kind())
                && Long.valueOf(1L).equals(r.taskId())));
        assertTrue(valid.gaps().deadlineRisks().stream().anyMatch(r -> "UNASSIGNED".equals(r.kind())
                && Long.valueOf(2L).equals(r.taskId())));

        assertThrows(ServiceException.class, () -> rules.validate(" ", 60, start, end, items, null, Map.of(), tasks, points, false));
        assertThrows(ServiceException.class, () -> rules.validate("目标", 0, start, end, items, null, Map.of(), tasks, points, false));
        assertThrows(ServiceException.class, () -> rules.validate("目标", 60, start, start.plusDays(5), items, null, Map.of(), tasks, points, false));
        assertThrows(ServiceException.class, () -> rules.validate("目标", 60, start, end, List.of(), null, Map.of(), tasks, points, false));
        assertThrows(ServiceException.class, () -> rules.validate("目标", 60, start, end, List.of(
                new StudyPlanRules.DraftItem(null, start, "超预算", 40, "TASK", 1L, null),
                new StudyPlanRules.DraftItem(null, start, "超预算", 30, "POINT", null, 5L)),
                null, Map.of(), tasks, points, false));
        assertThrows(ServiceException.class, () -> rules.validate("目标", 60, start, end, List.of(
                new StudyPlanRules.DraftItem(null, LocalDate.of(2026, 12, 31), "超过截止", 30, "TASK", 1L, null)),
                null, Map.of(), tasks, points, false));
        assertThrows(ServiceException.class, () -> rules.validate("目标", 60, start, end, List.of(
                new StudyPlanRules.DraftItem(null, start, "跨课知识", 30, "POINT", null, 99L)),
                null, Map.of(), tasks, points, false));
        assertThrows(ServiceException.class, () -> rules.validate("目标", 60, start, end, List.of(
                new StudyPlanRules.DraftItem(null, start, "双关联", 30, "TASK", 1L, 5L)),
                null, Map.of(), tasks, points, false));
        assertThrows(ServiceException.class, () -> rules.validate("目标", 60, start, end, List.of(
                new StudyPlanRules.DraftItem(null, start.minusDays(1), "窗外", 30, "POINT", null, 5L)),
                null, Map.of(), tasks, points, false));
    }

    @Test
    void preservesCompletedItemsAndComputesBeijingToday() {
        StudyPlanItem completed = new StudyPlanItem(9L, 10L, 20L, start, "已完成内容", 20,
                "POINT", null, 5L, true, LocalDateTime.of(2026, 12, 29, 1, 0), 2, null, null);
        Map<Long, StudyPlanItem> baseline = Map.of(9L, completed);
        Map<Long, PlanFacts.TaskFact> tasks = Map.of();
        Map<Long, KnowledgePoint> points = Map.of(5L, point());
        var same = List.of(new StudyPlanRules.DraftItem(9L, start, "已完成内容", 20, "POINT", null, 5L));
        var ok = rules.validate("目标", 60, start, end, same, 20L, baseline, tasks, points, true);
        assertEquals(1, ok.items().size());
        // Preserved completed items no longer block maintenance when their original point is unavailable.
        var preservedWithoutSource = rules.validate("目标", 60, start, end, same, 20L, baseline, tasks, Map.of(), true);
        assertEquals(1, preservedWithoutSource.items().size());
        // But new items still cannot reuse a completed task.
        var completedTask = task(3L, "已完成任务", LocalDateTime.of(2026, 12, 30, 15, 59), 30, true, true);
        assertThrows(ServiceException.class, () -> rules.validate("目标", 60, start, end, List.of(
                new StudyPlanRules.DraftItem(null, start, "重复任务", 30, "TASK", 3L, null)),
                null, Map.of(), Map.of(3L, completedTask), points, true));
        // Existing uncompleted items whose task completed later can still be kept/maintained.
        StudyPlanItem openTask = new StudyPlanItem(11L, 10L, 20L, start, "保留项", 30,
                "TASK", 3L, null, false, null, 1, null, null);
        assertEquals(1, rules.validate("目标", 60, start, end, List.of(
                new StudyPlanRules.DraftItem(11L, start, "保留项", 30, "TASK", 3L, null)),
                20L, Map.of(11L, openTask), Map.of(3L, completedTask), points, true).items().size());
        var changed = List.of(new StudyPlanRules.DraftItem(9L, start, "被改内容", 20, "POINT", null, 5L));
        ServiceException changedError = assertThrows(ServiceException.class,
                () -> rules.validate("目标", 60, start, end, changed, 20L, baseline, tasks, points, true));
        assertEquals(201102, changedError.getCode());
        ServiceException removedError = assertThrows(ServiceException.class,
                () -> rules.validate("目标", 60, start, end, List.of(), 20L, baseline, tasks, points, true));
        assertEquals(201102, removedError.getCode());
        assertThrows(ServiceException.class, () -> rules.validate("目标", 60, start, end, same, null,
                Map.of(), tasks, points, true));

        Clock beijing = Clock.fixed(Instant.parse("2026-12-29T18:00:00Z"), ZoneOffset.UTC);
        assertEquals(LocalDate.of(2026, 12, 30), rules.today(beijing));
    }

    private static PlanFacts.TaskFact task(long id, String title, LocalDateTime due, int estimated,
                                           boolean required, boolean completed) {
        return new PlanFacts.TaskFact(id, title, "PUBLISHED", due, due, "REQUIRED", "SELF_MARK",
                completed, 1, false, required, estimated, 1);
    }

    private static KnowledgePoint point() {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(5L);
        point.setCourseId(10L);
        point.setNodeType("POINT");
        point.setName("知识点");
        point.setStatus("ACTIVE");
        point.setVersion(1);
        point.setDeleted(false);
        return point;
    }
}
