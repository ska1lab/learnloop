package cn.learnloop.system.course.service.analytics;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTrendVO;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * M2.4 T11（Issue #81）P1 北京时间趋势纯规则测试：
 * 参数二选一与 366 天上限、北京自然日边界、零填充、当前有效完成口径（含选做、排除历史补学与未完成）。
 */
class AnalyticsTrendRulesTest {

    @Test
    void defaultsToFourteenDaysEndingAtBeijingDateOfAsOf() {
        // UTC 2026-12-28 16:00 == 北京 2026-12-29 00:00
        AnalyticsTrendRules.ResolvedRange range = AnalyticsTrendRules.resolveRange(
                null, null, null, LocalDateTime.of(2026, 12, 28, 16, 0));

        assertEquals("RANGE", range.mode());
        assertEquals(14, range.presetDays());
        assertEquals(LocalDate.of(2026, 12, 16), range.from());
        assertEquals(LocalDate.of(2026, 12, 29), range.to());
        assertEquals(14, range.dates().size());
        assertEquals(LocalDate.of(2026, 12, 16), range.dates().get(0));
        assertEquals(LocalDate.of(2026, 12, 29), range.dates().get(13));
    }

    @Test
    void rangeSevenEndsAtBeijingDateJustBeforeUtcMidnight() {
        // UTC 2026-12-28 15:59:59 == 北京 2026-12-28 23:59:59
        AnalyticsTrendRules.ResolvedRange range = AnalyticsTrendRules.resolveRange(
                "7", "  ", null, LocalDateTime.of(2026, 12, 28, 15, 59, 59));

        assertEquals("RANGE", range.mode());
        assertEquals(7, range.presetDays());
        assertEquals(LocalDate.of(2026, 12, 22), range.from());
        assertEquals(LocalDate.of(2026, 12, 28), range.to());
    }

    @Test
    void rangeThirtyCrossesLeapDayAndCustomRangeIsInclusive() {
        AnalyticsTrendRules.ResolvedRange thirty = AnalyticsTrendRules.resolveRange(
                "30", null, null, LocalDateTime.of(2024, 2, 29, 16, 0));
        // 北京 2024-03-01，向前 30 天：2024-02-01..2024-03-01（含闰日）
        assertEquals(LocalDate.of(2024, 2, 1), thirty.from());
        assertEquals(LocalDate.of(2024, 3, 1), thirty.to());
        assertEquals(30, thirty.dates().size());
        assertEquals(LocalDate.of(2024, 2, 29), thirty.dates().get(28));

        AnalyticsTrendRules.ResolvedRange custom = AnalyticsTrendRules.resolveRange(
                null, "2024-02-28", "2024-03-02",
                LocalDateTime.of(2026, 12, 28, 16, 0));
        assertEquals("CUSTOM", custom.mode());
        assertNull(custom.presetDays());
        assertEquals(LocalDate.of(2024, 2, 28), custom.from());
        assertEquals(LocalDate.of(2024, 3, 2), custom.to());
        assertEquals(4, custom.dates().size());
        assertEquals(List.of(LocalDate.of(2024, 2, 28), LocalDate.of(2024, 2, 29),
                LocalDate.of(2024, 3, 1), LocalDate.of(2024, 3, 2)), custom.dates());
    }

    @Test
    void rejectsInvalidRangeCombinationsAndOutOfBoundsDates() {
        LocalDateTime asOf = LocalDateTime.of(2026, 12, 28, 16, 0);
        assertBadRequest(() -> AnalyticsTrendRules.resolveRange("15", null, null, asOf));
        assertBadRequest(() -> AnalyticsTrendRules.resolveRange("abc", null, null, asOf));
        assertBadRequest(() -> AnalyticsTrendRules.resolveRange("7", "2026-12-01", null, asOf));
        assertBadRequest(() -> AnalyticsTrendRules.resolveRange("7", null, "2026-12-01", asOf));
        assertBadRequest(() -> AnalyticsTrendRules.resolveRange("7", "2026-12-01", "2026-12-02", asOf));
        assertBadRequest(() -> AnalyticsTrendRules.resolveRange(null, "2026-12-02", null, asOf));
        assertBadRequest(() -> AnalyticsTrendRules.resolveRange(null, null, "2026-12-02", asOf));
        assertBadRequest(() -> AnalyticsTrendRules.resolveRange(null, "2026-12-05", "2026-12-02", asOf));
        assertBadRequest(() -> AnalyticsTrendRules.resolveRange(null, "2026-02-30", "2026-03-01", asOf));
        assertBadRequest(() -> AnalyticsTrendRules.resolveRange(null, "2026-01-01", "2027-01-02", asOf));

        AnalyticsTrendRules.ResolvedRange max = AnalyticsTrendRules.resolveRange(
                null, "2024-01-01", "2024-12-31", asOf);
        assertEquals(366, max.dates().size());
    }

    @Test
    void bucketsByBeijingNaturalDayInclusiveStartExclusiveNextMidnight() {
        LocalDateTime asOf = LocalDateTime.of(2026, 12, 29, 16, 0);
        AnalyticsTrendRules.ResolvedRange range = AnalyticsTrendRules.resolveRange(
                null, "2026-12-28", "2026-12-30", asOf);

        List<AnalyticsPairRow> pairs = List.of(
                // 北京 12-27 23:59:59 -> 范围外
                completed(1, 10, "2026-12-27T15:59:59"),
                // 北京 12-28 00:00:00 -> 12-28
                completed(2, 10, "2026-12-27T16:00:00"),
                // 北京 12-28 23:59:59 -> 12-28
                completed(3, 10, "2026-12-28T15:59:59"),
                // 北京 12-29 00:00:00 -> 12-29
                completed(4, 10, "2026-12-28T16:00:00"),
                // 北京 12-30 00:00:00 -> 12-30
                optionalCompleted(5, 10, "2026-12-29T16:00:00"),
                // 北京 12-31 00:00:00 -> 范围外
                completed(6, 10, "2026-12-30T16:00:00")
        );

        List<AnalyticsTrendVO.DayItem> days = AnalyticsTrendRules.buildDays(pairs, range);

        assertEquals(3, days.size());
        assertEquals("2026-12-28", days.get(0).getDate());
        assertEquals(2L, days.get(0).getCompletedCount());
        assertEquals("2026-12-29", days.get(1).getDate());
        assertEquals(1L, days.get(1).getCompletedCount());
        assertEquals("2026-12-30", days.get(2).getDate());
        assertEquals(1L, days.get(2).getCompletedCount());
        assertEquals(4L, AnalyticsTrendRules.totalCompleted(days));
        // 输入顺序不影响结果
        List<AnalyticsTrendVO.DayItem> reversed = AnalyticsTrendRules.buildDays(
                pairs.reversed(), range);
        assertEquals(days, reversed);
    }

    @Test
    void zeroFillsDaysWithoutCompletionAndOnlyCountsCurrentValidCompletions() {
        LocalDateTime asOf = LocalDateTime.of(2026, 12, 28, 16, 0);
        AnalyticsTrendRules.ResolvedRange range = AnalyticsTrendRules.resolveRange(
                "7", null, null, asOf);

        List<AnalyticsPairRow> pairs = List.of(
                // 未完成不计
                incomplete(1, 10, "2026-12-28T16:00:00", false),
                // 完成但无完成时间不计
                completedFlagWithoutTime(2, 10),
                // 历史补学不计
                historicalCompleted(3, 10, "2026-12-28T16:00:00"),
                // 必做完成计一次
                completed(4, 10, "2026-12-28T16:00:00"),
                // 选做完成也计
                optionalCompleted(5, 10, "2026-12-28T17:00:00")
        );

        List<AnalyticsTrendVO.DayItem> days = AnalyticsTrendRules.buildDays(pairs, range);

        assertEquals(7, days.size());
        assertEquals("2026-12-23", days.get(0).getDate());
        assertEquals("2026-12-29", days.get(6).getDate());
        assertEquals(0L, days.stream().filter(day -> !"2026-12-29".equals(day.getDate()))
                .mapToLong(AnalyticsTrendVO.DayItem::getCompletedCount).sum());
        assertEquals(2L, days.get(6).getCompletedCount());
    }

    private static void assertBadRequest(Runnable action) {
        ServiceException ex = assertThrows(ServiceException.class, action::run);
        assertEquals(400, ex.getCode());
    }

    private static AnalyticsPairRow base(long taskId, long studentId, String requirement,
                                         boolean requiredForStudent) {
        AnalyticsPairRow row = new AnalyticsPairRow();
        row.setTaskId(taskId);
        row.setStudentId(studentId);
        row.setTitle("任务" + taskId);
        row.setTaskType("STUDY");
        row.setPriority("NORMAL");
        row.setRequirement(requirement);
        row.setRequiredForStudent(requiredForStudent);
        row.setCompleted(false);
        return row;
    }

    private static AnalyticsPairRow completed(long taskId, long studentId, String completedAtUtc) {
        AnalyticsPairRow row = base(taskId, studentId, "REQUIRED", true);
        row.setCompleted(true);
        row.setCompletedAt(LocalDateTime.parse(completedAtUtc));
        return row;
    }

    private static AnalyticsPairRow optionalCompleted(long taskId, long studentId, String completedAtUtc) {
        AnalyticsPairRow row = base(taskId, studentId, "OPTIONAL", true);
        row.setCompleted(true);
        row.setCompletedAt(LocalDateTime.parse(completedAtUtc));
        return row;
    }

    private static AnalyticsPairRow historicalCompleted(long taskId, long studentId, String completedAtUtc) {
        AnalyticsPairRow row = base(taskId, studentId, "REQUIRED", false);
        row.setCompleted(true);
        row.setCompletedAt(LocalDateTime.parse(completedAtUtc));
        return row;
    }

    private static AnalyticsPairRow incomplete(long taskId, long studentId, String dueAtUtc, boolean requiredForStudent) {
        AnalyticsPairRow row = base(taskId, studentId, "REQUIRED", requiredForStudent);
        row.setDueAt(LocalDateTime.parse(dueAtUtc));
        return row;
    }

    private static AnalyticsPairRow completedFlagWithoutTime(long taskId, long studentId) {
        AnalyticsPairRow row = base(taskId, studentId, "REQUIRED", true);
        row.setCompleted(true);
        return row;
    }
}
