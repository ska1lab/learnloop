package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskRow;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.entity.CourseTaskKnowledgePoint;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AnalyticsCalculatorTest {

    private static final LocalDateTime DUE = LocalDateTime.of(2026, 12, 28, 15, 59, 0);
    private static final LocalDateTime AS_OF = LocalDateTime.of(2026, 12, 29, 0, 0, 0);
    private static final LocalDateTime FUTURE_DUE = LocalDateTime.of(2027, 1, 2, 15, 59, 0);
    private static final LocalDateTime ON_TIME = LocalDateTime.of(2026, 12, 28, 15, 59, 59, 999_999_000);
    private static final LocalDateTime FIRST_OVERDUE = LocalDateTime.of(2026, 12, 28, 16, 0, 0);

    @Test
    void courseRequiredCompletionUsesPersonTimesNotAverageOfPersonalPercentages() {
        List<AnalyticsPairRow> pairs = List.of(
                required(1L, 101L, DUE, true, ON_TIME),
                required(1L, 102L, DUE, true, ON_TIME),
                required(2L, 101L, DUE, true, ON_TIME),
                required(2L, 102L, DUE, false, null),
                required(3L, 103L, null, false, null)
        );

        // 个人百分比为 100%、50%、0%，平均为 50.0%；按人次应为 3/5 = 60.0%。
        AnalyticsCalculator.RequiredSummary summary = AnalyticsCalculator.summarizeRequired(pairs, AS_OF);

        assertEquals(5L, summary.total());
        assertEquals(3L, summary.completed());
        assertEquals(new BigDecimal("60.0"), summary.completionRatio().getPercent());
    }

    @Test
    void deadlineMetricsSplitOnTimeOverdueCompletedAndOverdueIncomplete() {
        List<AnalyticsPairRow> pairs = new ArrayList<>();
        // 100 个已到期必做人次：按时 70、逾期完成 10、逾期未完成 20（仅来自 4 名学生）。
        for (int i = 0; i < 70; i++) {
            long studentId = 1000L + (i % 38);
            pairs.add(required(10L + i, studentId, DUE, true, ON_TIME));
        }
        for (int i = 0; i < 10; i++) {
            long studentId = 1000L + (i % 5);
            pairs.add(required(200L + i, studentId, DUE, true, FIRST_OVERDUE));
        }
        for (int i = 0; i < 20; i++) {
            long studentId = 1000L + (i % 4);
            pairs.add(required(300L + i, studentId, DUE, false, null));
        }
        // 未到期提前完成：计入按时完成状态，但不进入已到期分母。
        pairs.add(required(401L, 2001L, FUTURE_DUE, true, AS_OF.minusDays(3)));
        pairs.add(required(402L, 2002L, FUTURE_DUE, false, null));
        // 无截止：完成/未完成各自落位，不进入已到期分母。
        pairs.add(required(403L, 2003L, null, true, AS_OF.minusDays(1)));
        pairs.add(required(404L, 2004L, null, false, null));
        // 历史补学与选做不应进入必做任何口径。
        pairs.add(pair(405L, 2005L, DUE, false, true, ON_TIME, "REQUIRED"));
        pairs.add(pair(406L, 2006L, DUE, true, true, ON_TIME, "OPTIONAL"));

        AnalyticsCalculator.RequiredSummary summary = AnalyticsCalculator.summarizeRequired(pairs, AS_OF);

        assertEquals(100L, summary.deadlines().getDenominator());
        assertEquals(new BigDecimal("70.0"), summary.deadlines().getOnTime().getPercent());
        assertEquals(new BigDecimal("10.0"), summary.deadlines().getOverdueCompleted().getPercent());
        assertEquals(new BigDecimal("20.0"), summary.deadlines().getOverdueIncomplete().getPercent());
        assertEquals(new BigDecimal("80.0"), summary.deadlines().getDueCompleted().getPercent());
        assertEquals(4L, summary.deadlines().getOverdueStudentCount());

        assertEquals(71L, summary.statusDistribution().getOnTimeCompleted());
        assertEquals(10L, summary.statusDistribution().getOverdueCompleted());
        assertEquals(20L, summary.statusDistribution().getOverdueIncomplete());
        assertEquals(2L, summary.statusDistribution().getPendingIncomplete());
        assertEquals(1L, summary.statusDistribution().getNoDueCompleted());
        long distributionSum = summary.statusDistribution().getPendingIncomplete()
                + summary.statusDistribution().getOnTimeCompleted()
                + summary.statusDistribution().getOverdueCompleted()
                + summary.statusDistribution().getOverdueIncomplete()
                + summary.statusDistribution().getNoDueCompleted();
        assertEquals(104L, distributionSum);
        assertEquals(104L, summary.total());
    }

    @Test
    void zeroRequiredPairsProducesNullPercent() {
        AnalyticsCalculator.RequiredSummary summary = AnalyticsCalculator.summarizeRequired(List.of(), AS_OF);

        assertEquals(0L, summary.total());
        assertNull(summary.completionRatio().getPercent());
        assertEquals(0L, summary.deadlines().getDenominator());
        assertNull(summary.deadlines().getOnTime().getPercent());
    }

    @Test
    void knowledgeAggregationCountsEachLeafPointButDeduplicatesChapterAndCourse() {
        KnowledgePoint chapter = point(1L, null, "CHAPTER", "第一章", "ACTIVE");
        KnowledgePoint p1 = point(2L, 1L, "POINT", "知识点一", "ACTIVE");
        KnowledgePoint p2 = point(3L, 1L, "POINT", "知识点二", "ACTIVE");
        KnowledgePoint p3 = point(4L, 1L, "POINT", "知识点三", "ACTIVE");
        KnowledgePoint p4 = point(5L, null, "POINT", "已停用但被引用", "ARCHIVED");

        List<AnalyticsTaskRow> tasks = List.of(
                task(10L, "REQUIRED"),
                task(11L, "OPTIONAL")
        );
        List<CourseTaskKnowledgePoint> links = List.of(
                link(10L, 2L), link(10L, 3L), link(10L, 4L),
                link(11L, 2L),
                link(12L, 5L), // 撤回/未发布任务链接不得计入
                link(10L, 5L)
        );
        List<AnalyticsPairRow> pairs = List.of(
                required(10L, 101L, null, true, AS_OF.minusDays(1)),
                required(10L, 102L, null, false, null),
                // 历史补学学生不计入必做
                pair(10L, 103L, null, false, true, AS_OF.minusDays(1), "REQUIRED"),
                // 选做完成不计入必做完成率
                pair(11L, 101L, null, true, true, AS_OF.minusDays(1), "OPTIONAL")
        );

        List<CourseAnalyticsKnowledgeListVO.Item> items = AnalyticsCalculator.buildKnowledgeItems(
                List.of(p1, p2, p3, p4, chapter), links, tasks, pairs);

        for (long leafId : new long[]{2L, 3L, 4L}) {
            CourseAnalyticsKnowledgeListVO.Item leaf = item(items, leafId);
            assertEquals(1L, leaf.getRequiredTaskCount());
            assertEquals(2L, leaf.getInvolvedStudentCount());
            assertEquals(1L, leaf.getRequiredCompletion().getNumerator());
            assertEquals(2L, leaf.getRequiredCompletion().getDenominator());
            assertEquals(new BigDecimal("50.0"), leaf.getRequiredCompletion().getPercent());
        }
        CourseAnalyticsKnowledgeListVO.Item p1Item = item(items, 2L);
        assertEquals(1L, p1Item.getOptionalTaskCount());
        assertEquals("第一章 / 知识点一", p1Item.getFullPath());

        CourseAnalyticsKnowledgeListVO.Item chapterItem = item(items, 1L);
        assertEquals(1L, chapterItem.getRequiredTaskCount());
        assertEquals(2L, chapterItem.getInvolvedStudentCount());
        assertEquals(1L, chapterItem.getRequiredCompletion().getNumerator());
        assertEquals(2L, chapterItem.getRequiredCompletion().getDenominator());
        assertEquals(new BigDecimal("50.0"), chapterItem.getRequiredCompletion().getPercent());
        assertEquals(1L, chapterItem.getOptionalTaskCount());

        CourseAnalyticsKnowledgeListVO.Item archived = item(items, 5L);
        assertEquals("ARCHIVED", archived.getStatus());
        assertEquals(1L, archived.getRequiredTaskCount());
        assertEquals(2L, archived.getInvolvedStudentCount());
        assertEquals(new BigDecimal("50.0"), archived.getRequiredCompletion().getPercent());
    }

    private static CourseAnalyticsKnowledgeListVO.Item item(List<CourseAnalyticsKnowledgeListVO.Item> items, long pointId) {
        return items.stream()
                .filter(i -> String.valueOf(pointId).equals(i.getPointId()))
                .findFirst()
                .orElseThrow();
    }

    private static KnowledgePoint point(Long id, Long parentId, String nodeType, String name, String status) {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(id);
        point.setCourseId(1L);
        point.setParentId(parentId);
        point.setNodeType(nodeType);
        point.setName(name);
        point.setStatus(status);
        point.setSortOrder(0);
        return point;
    }

    private static AnalyticsTaskRow task(Long taskId, String requirement) {
        AnalyticsTaskRow task = new AnalyticsTaskRow();
        task.setTaskId(taskId);
        task.setTitle("任务" + taskId);
        task.setTaskType("STUDY");
        task.setPriority("NORMAL");
        task.setRequirement(requirement);
        return task;
    }

    private static CourseTaskKnowledgePoint link(Long taskId, Long pointId) {
        CourseTaskKnowledgePoint link = new CourseTaskKnowledgePoint();
        link.setCourseId(1L);
        link.setTaskId(taskId);
        link.setPointId(pointId);
        return link;
    }

    private static AnalyticsPairRow required(Long taskId,
                                             Long studentId,
                                             LocalDateTime dueAt,
                                             boolean completed,
                                             LocalDateTime completedAt) {
        return pair(taskId, studentId, dueAt, true, completed, completedAt, "REQUIRED");
    }

    private static AnalyticsPairRow pair(Long taskId,
                                         Long studentId,
                                         LocalDateTime dueAt,
                                         boolean requiredForStudent,
                                         boolean completed,
                                         LocalDateTime completedAt,
                                         String requirement) {
        AnalyticsPairRow row = new AnalyticsPairRow();
        row.setTaskId(taskId);
        row.setStudentId(studentId);
        row.setTitle("任务" + taskId);
        row.setTaskType("STUDY");
        row.setPriority("NORMAL");
        row.setRequirement(requirement);
        row.setDueAt(dueAt);
        row.setRequiredForStudent(requiredForStudent);
        row.setCompleted(completed);
        row.setCompletedAt(completed ? completedAt : null);
        return row;
    }
}
