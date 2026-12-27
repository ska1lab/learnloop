package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentRow;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsAttentionVO;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.4 T11（Issue #81）P1 待关注名单固定四类阈值与边界纯规则测试。
 */
class AnalyticsAttentionRulesTest {

    private static final LocalDateTime AS_OF = LocalDateTime.of(2026, 12, 29, 0, 0, 0);
    private static final LocalDateTime SEVEN_DAYS_BEFORE = AS_OF.minusDays(7);
    private static final LocalDateTime DUE_PAST = AS_OF.minusDays(1);
    private static final LocalDateTime DUE_FUTURE = AS_OF.plusDays(1);
    private static final LocalDateTime JOINED_LONG_AGO = AS_OF.minusDays(30);

    @Test
    void overdueRulesTriggerAtOneAndThreeOverdueRequiredTasksOnly() {
        AnalyticsStudentRow oneStudent = student(1, "S001");
        List<AnalyticsPairRow> oneOverdue = List.of(
                required(101, 1, DUE_PAST),
                required(102, 1, DUE_FUTURE),
                completedRequired(103, 1, DUE_PAST, AS_OF.minusDays(3)),
                // 选做逾期、历史补学逾期、已撤回/无关任务不得计入
                optional(104, 1, DUE_PAST),
                historical(105, 1, DUE_PAST)
        );
        CourseAnalyticsAttentionVO.Item one = only(
                AnalyticsAttentionRules.evaluate(List.of(oneStudent), oneOverdue, AS_OF));
        assertHasRule(one, AnalyticsAttentionRules.RULE_OVERDUE_REQUIRED);
        assertNoRule(one, AnalyticsAttentionRules.RULE_MULTIPLE_OVERDUE_REQUIRED);
        CourseAnalyticsAttentionVO.Rule overdueRule = rule(one, AnalyticsAttentionRules.RULE_OVERDUE_REQUIRED);
        assertEquals(1L, overdueRule.getOverdueRequiredCount());
        assertEquals(1, overdueRule.getRelatedTasks().size());
        assertEquals("101", overdueRule.getRelatedTasks().get(0).getTaskId());
        assertTrue(overdueRule.getRelatedTasks().get(0).getOverdue());

        AnalyticsStudentRow twoStudent = student(2, "S002");
        List<AnalyticsPairRow> twoOverdue = List.of(
                required(201, 2, DUE_PAST), required(202, 2, DUE_PAST));
        CourseAnalyticsAttentionVO.Item two = only(
                AnalyticsAttentionRules.evaluate(List.of(twoStudent), twoOverdue, AS_OF));
        assertHasRule(two, AnalyticsAttentionRules.RULE_OVERDUE_REQUIRED);
        assertNoRule(two, AnalyticsAttentionRules.RULE_MULTIPLE_OVERDUE_REQUIRED);

        AnalyticsStudentRow threeStudent = student(3, "S003");
        List<AnalyticsPairRow> threeOverdue = List.of(
                required(301, 3, DUE_PAST), required(302, 3, DUE_PAST), required(303, 3, DUE_PAST));
        CourseAnalyticsAttentionVO.Item three = only(
                AnalyticsAttentionRules.evaluate(List.of(threeStudent), threeOverdue, AS_OF));
        assertHasRule(three, AnalyticsAttentionRules.RULE_OVERDUE_REQUIRED);
        assertHasRule(three, AnalyticsAttentionRules.RULE_MULTIPLE_OVERDUE_REQUIRED);
        assertEquals(3L, rule(three, AnalyticsAttentionRules.RULE_MULTIPLE_OVERDUE_REQUIRED)
                .getOverdueRequiredCount());
    }

    @Test
    void lowDueCompletionRequiresFiveDueRequiredAndStrictlyBelowSixtyPercentByRawIntegers() {
        // 分母 4，完成 0 -> 不触发（即使 0%）
        assertNoRule(evaluateSingle(10, dueRequiredPairs(10, 4, 0)), AnalyticsAttentionRules.RULE_LOW_DUE_COMPLETION);
        // 分母 5，完成 3 -> 恰为 60% 不触发
        assertNoRule(evaluateSingle(11, dueRequiredPairs(11, 5, 3)), AnalyticsAttentionRules.RULE_LOW_DUE_COMPLETION);
        // 分母 5，完成 2 -> 40% 触发
        CourseAnalyticsAttentionVO.Item below = evaluateSingle(12, dueRequiredPairs(12, 5, 2));
        assertHasRule(below, AnalyticsAttentionRules.RULE_LOW_DUE_COMPLETION);
        CourseAnalyticsAttentionVO.Rule rule = rule(below, AnalyticsAttentionRules.RULE_LOW_DUE_COMPLETION);
        assertEquals(5L, rule.getDueRequiredDenominator());
        assertEquals(2L, rule.getDueCompletedCount());
        assertEquals(2L, rule.getDueCompletion().getNumerator());
        assertEquals(5L, rule.getDueCompletion().getDenominator());
        // 相关任务只列已截止未完成必做（3 项）
        assertEquals(3, rule.getRelatedTasks().size());
        assertTrue(rule.getRelatedTasks().stream().allMatch(task -> Boolean.TRUE.equals(task.getOverdue())));

        // 原始整数比较，不按展示一位小数（1199/2000 = 59.95% 显示 60.0%，但仍严格低于 60%）
        CourseAnalyticsAttentionVO.Item rawBelow = evaluateSingle(13, dueRequiredPairs(13, 2000, 1199));
        assertHasRule(rawBelow, AnalyticsAttentionRules.RULE_LOW_DUE_COMPLETION);
        CourseAnalyticsAttentionVO.Item rawExact = evaluateSingle(14, dueRequiredPairs(14, 2000, 1200));
        assertNoRule(rawExact, AnalyticsAttentionRules.RULE_LOW_DUE_COMPLETION);
    }

    @Test
    void lowDueCompletionExcludesOptionalNoDueFutureHistoricalAndIncompleteDueFromDenominator() {
        long sid = 20;
        List<AnalyticsPairRow> pairs = new ArrayList<>();
        // 2 项已截止必做完成、1 项已截止必做未完成 -> 分母 3（不足 5），不触发
        pairs.addAll(dueRequiredPairs(sid, 3, 2));
        // 未来到期必做、无截止必做、选做已截止、历史补学已截止均不进分母
        pairs.add(required(sid * 100 + 20, sid, DUE_FUTURE));
        AnalyticsPairRow noDue = required(sid * 100 + 21, sid, null);
        pairs.add(noDue);
        pairs.add(optional(sid * 100 + 22, sid, DUE_PAST));
        pairs.add(historical(sid * 100 + 23, sid, DUE_PAST));
        pairs.add(completedRequired(sid * 100 + 24, sid, DUE_FUTURE, AS_OF.minusDays(1)));
        pairs.add(optionalCompleted(sid * 100 + 25, sid, DUE_PAST, AS_OF.minusDays(1)));

        CourseAnalyticsAttentionVO.Item item = evaluateSingle(sid, pairs);

        assertNoRule(item, AnalyticsAttentionRules.RULE_LOW_DUE_COMPLETION);
        // 仅 1 项逾期必做（已截止未完成的 1 项），未达 3 项
        assertEquals(1L, rule(item, AnalyticsAttentionRules.RULE_OVERDUE_REQUIRED).getOverdueRequiredCount());
        assertNoRule(item, AnalyticsAttentionRules.RULE_MULTIPLE_OVERDUE_REQUIRED);
    }

    @Test
    void longUnviewedRequiresFullSevenDaysAfterJoinAndAssignmentAndNotViewedInLastSevenDays() {
        // 边界：joinedAt/assignedAt/lastViewedAt 恰为 asOf - 7 天 -> 均满 7 天，触发
        long boundaryId = 30;
        AnalyticsStudentRow boundaryStudent = student(boundaryId, "S030", SEVEN_DAYS_BEFORE);
        AnalyticsPairRow boundaryTask = required(3001, boundaryId, DUE_FUTURE);
        boundaryTask.setAssignedAt(SEVEN_DAYS_BEFORE);
        boundaryTask.setLastViewedAt(SEVEN_DAYS_BEFORE);
        CourseAnalyticsAttentionVO.Item boundary = only(AnalyticsAttentionRules.evaluate(
                List.of(boundaryStudent), List.of(boundaryTask), AS_OF));
        assertHasRule(boundary, AnalyticsAttentionRules.RULE_LONG_UNVIEWED_REQUIRED);
        CourseAnalyticsAttentionVO.Rule rule = rule(boundary, AnalyticsAttentionRules.RULE_LONG_UNVIEWED_REQUIRED);
        assertEquals(AnalyticsCalculator.formatUtc(SEVEN_DAYS_BEFORE), rule.getSevenDaysBeforeAsOf());
        assertEquals(AnalyticsCalculator.formatUtc(SEVEN_DAYS_BEFORE), rule.getJoinedAt());
        assertEquals(1, rule.getRelatedTasks().size());
        assertEquals(AnalyticsCalculator.formatUtc(SEVEN_DAYS_BEFORE),
                rule.getRelatedTasks().get(0).getAssignedAt());
        assertEquals(AnalyticsCalculator.formatUtc(SEVEN_DAYS_BEFORE),
                rule.getRelatedTasks().get(0).getLastViewedAt());

        // 从未查看（lastViewedAt=null）且入课/分配满足 -> 触发
        long neverViewedId = 31;
        AnalyticsStudentRow neverStudent = student(neverViewedId, "S031", JOINED_LONG_AGO);
        AnalyticsPairRow neverTask = required(3101, neverViewedId, DUE_PAST);
        neverTask.setAssignedAt(SEVEN_DAYS_BEFORE.minusSeconds(1));
        CourseAnalyticsAttentionVO.Item never = only(AnalyticsAttentionRules.evaluate(
                List.of(neverStudent), List.of(neverTask), AS_OF));
        assertHasRule(never, AnalyticsAttentionRules.RULE_LONG_UNVIEWED_REQUIRED);
        assertNull(rule(never, AnalyticsAttentionRules.RULE_LONG_UNVIEWED_REQUIRED)
                .getRelatedTasks().get(0).getLastViewedAt());

        // 最近查看晚于边界 1 秒 -> 不触发
        long recentViewId = 32;
        AnalyticsStudentRow recentStudent = student(recentViewId, "S032", JOINED_LONG_AGO);
        AnalyticsPairRow recentTask = required(3201, recentViewId, DUE_FUTURE);
        recentTask.setAssignedAt(JOINED_LONG_AGO);
        recentTask.setLastViewedAt(SEVEN_DAYS_BEFORE.plusSeconds(1));
        assertNoAttention(AnalyticsAttentionRules.evaluate(
                List.of(recentStudent), List.of(recentTask), AS_OF));

        // 入课晚 1 秒 -> 不触发
        long lateJoinId = 33;
        AnalyticsStudentRow lateJoinStudent = student(lateJoinId, "S033", SEVEN_DAYS_BEFORE.plusSeconds(1));
        AnalyticsPairRow lateJoinTask = required(3301, lateJoinId, DUE_FUTURE);
        lateJoinTask.setAssignedAt(JOINED_LONG_AGO);
        assertNoAttention(AnalyticsAttentionRules.evaluate(
                List.of(lateJoinStudent), List.of(lateJoinTask), AS_OF));

        // 分配晚 1 秒 -> 不触发
        long lateAssignId = 34;
        AnalyticsStudentRow lateAssignStudent = student(lateAssignId, "S034", JOINED_LONG_AGO);
        AnalyticsPairRow lateAssignTask = required(3401, lateAssignId, DUE_FUTURE);
        lateAssignTask.setAssignedAt(SEVEN_DAYS_BEFORE.plusSeconds(1));
        assertNoAttention(AnalyticsAttentionRules.evaluate(
                List.of(lateAssignStudent), List.of(lateAssignTask), AS_OF));

        // 已完成、选做、历史补学即使满足时间也不触发
        long excludedId = 35;
        AnalyticsStudentRow excludedStudent = student(excludedId, "S035", JOINED_LONG_AGO);
        AnalyticsPairRow completed = completedRequired(3501, excludedId, DUE_FUTURE, AS_OF.minusDays(10));
        completed.setAssignedAt(JOINED_LONG_AGO);
        AnalyticsPairRow optionalTask = optional(3502, excludedId, DUE_FUTURE);
        optionalTask.setAssignedAt(JOINED_LONG_AGO);
        AnalyticsPairRow historicalTask = historical(3503, excludedId, DUE_FUTURE);
        historicalTask.setAssignedAt(JOINED_LONG_AGO);
        assertNoAttention(AnalyticsAttentionRules.evaluate(List.of(excludedStudent),
                List.of(completed, optionalTask, historicalTask), AS_OF));
    }

    @Test
    void combinesRulesPerStudentOrdersRowsByUsernameAndExposesVerifiableEvidenceWithoutRiskWording() {
        AnalyticsStudentRow bob = student(41, "S041", JOINED_LONG_AGO);
        AnalyticsStudentRow alice = student(40, "S040", JOINED_LONG_AGO);
        List<AnalyticsPairRow> alicePairs = new ArrayList<>();
        // Alice：3 项逾期未完成必做，同时分母 5（这 3 项 + 2 项完成）-> 逾期 2 条 + 完成率 2/5 偏低
        alicePairs.addAll(dueRequiredPairs(40, 5, 2));
        alicePairs.forEach(pair -> {
            pair.setAssignedAt(JOINED_LONG_AGO);
            // 最近 7 天内查看过，避免同时命中长期未查看，隔离本用例断言
            pair.setLastViewedAt(SEVEN_DAYS_BEFORE.plusSeconds(1));
        });
        // Bob：1 项尚未到期但满足“入课/分配已满 7 天且最近 7 天未查看”的待完成必做
        AnalyticsPairRow bobTask = required(4101, 41, DUE_FUTURE);
        bobTask.setAssignedAt(SEVEN_DAYS_BEFORE);
        List<AnalyticsPairRow> bobPairs = List.of(bobTask);

        List<CourseAnalyticsAttentionVO.Item> items = AnalyticsAttentionRules.evaluate(
                List.of(bob, alice), concat(alicePairs, bobPairs), AS_OF);

        assertEquals(2, items.size());
        // 固定按学号稳定排序，不按命中数量或风险分数排序
        assertEquals("S040", items.get(0).getUsername());
        assertEquals("S041", items.get(1).getUsername());
        CourseAnalyticsAttentionVO.Item aliceItem = items.get(0);
        assertEquals(List.of(
                AnalyticsAttentionRules.RULE_OVERDUE_REQUIRED,
                AnalyticsAttentionRules.RULE_MULTIPLE_OVERDUE_REQUIRED,
                AnalyticsAttentionRules.RULE_LOW_DUE_COMPLETION), aliceItem.getRules().stream()
                .map(CourseAnalyticsAttentionVO.Rule::getCode).toList());
        assertNotNull(aliceItem.getRules().get(2).getDueCompletion());
        assertTrue(aliceItem.getRules().get(2).getRelatedTasks().size() == 3);
        // 同一行的 Bob 三条规则均未命中，只有长期未查看
        CourseAnalyticsAttentionVO.Item bobItem = items.get(1);
        assertEquals(List.of(AnalyticsAttentionRules.RULE_LONG_UNVIEWED_REQUIRED),
                bobItem.getRules().stream().map(CourseAnalyticsAttentionVO.Rule::getCode).toList());

        String serialized = items.toString();
        assertFalse(serialized.contains("风险"));
        assertFalse(serialized.contains("态度"));
        assertFalse(serialized.contains("预测"));
    }

    private static List<AnalyticsPairRow> concat(List<AnalyticsPairRow> a, List<AnalyticsPairRow> b) {
        List<AnalyticsPairRow> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    private static CourseAnalyticsAttentionVO.Item evaluateSingle(long studentId, List<AnalyticsPairRow> pairs) {
        AnalyticsStudentRow student = student(studentId, "S" + studentId, JOINED_LONG_AGO);
        // 为未显式设置分配时间的测试对补齐分配时间：满足其他规则的时间条件，不影响逾期/完成率规则
        for (AnalyticsPairRow pair : pairs) {
            if (pair.getAssignedAt() == null) {
                pair.setAssignedAt(JOINED_LONG_AGO);
            }
        }
        return only(AnalyticsAttentionRules.evaluate(List.of(student), pairs, AS_OF));
    }

    private static CourseAnalyticsAttentionVO.Item only(List<CourseAnalyticsAttentionVO.Item> items) {
        assertEquals(1, items.size());
        return items.get(0);
    }

    private static CourseAnalyticsAttentionVO.Rule rule(CourseAnalyticsAttentionVO.Item item, String code) {
        return item.getRules().stream().filter(rule -> code.equals(rule.getCode())).findFirst()
                .orElseThrow(() -> new AssertionError("missing rule " + code + " in " + item));
    }

    private static void assertHasRule(CourseAnalyticsAttentionVO.Item item, String code) {
        assertNotNull(rule(item, code));
    }

    private static void assertNoAttention(List<CourseAnalyticsAttentionVO.Item> items) {
        assertTrue(items.isEmpty(), "expected no attention rows but was " + items);
    }

    private static void assertNoRule(CourseAnalyticsAttentionVO.Item item, String code) {
        assertTrue(item.getRules().stream().noneMatch(rule -> code.equals(rule.getCode())),
                "unexpected rule " + code + " in " + item);
    }

    private static List<AnalyticsPairRow> dueRequiredPairs(long studentId, int denominator, int completed) {
        List<AnalyticsPairRow> pairs = new ArrayList<>();
        for (int i = 0; i < denominator; i++) {
            if (i < completed) {
                pairs.add(completedRequired(studentId * 1000 + i, studentId, DUE_PAST, DUE_PAST.minusDays(2)));
            } else {
                pairs.add(required(studentId * 1000 + i, studentId, DUE_PAST));
            }
        }
        return pairs;
    }

    private static AnalyticsStudentRow student(long userId, String username) {
        return student(userId, username, JOINED_LONG_AGO);
    }

    private static AnalyticsStudentRow student(long userId, String username, LocalDateTime joinedAt) {
        AnalyticsStudentRow row = new AnalyticsStudentRow();
        row.setUserId(userId);
        row.setUsername(username);
        row.setRealName("学生" + userId);
        row.setClassName("测试班");
        row.setMemberRole("STUDENT");
        row.setMemberStatus("ACTIVE");
        row.setAccountStatus("ENABLED");
        row.setCurrentEligible(true);
        row.setJoinedAt(joinedAt);
        return row;
    }

    private static AnalyticsPairRow base(long taskId, long studentId, String requirement,
                                         boolean requiredForStudent, LocalDateTime dueAt) {
        AnalyticsPairRow row = new AnalyticsPairRow();
        row.setTaskId(taskId);
        row.setStudentId(studentId);
        row.setTitle("任务" + taskId);
        row.setTaskType("STUDY");
        row.setPriority("NORMAL");
        row.setRequirement(requirement);
        row.setRequiredForStudent(requiredForStudent);
        row.setDueAt(dueAt);
        row.setCompleted(false);
        row.setAssignedAt(JOINED_LONG_AGO);
        return row;
    }

    private static AnalyticsPairRow required(long taskId, long studentId, LocalDateTime dueAt) {
        return base(taskId, studentId, "REQUIRED", true, dueAt);
    }

    private static AnalyticsPairRow optional(long taskId, long studentId, LocalDateTime dueAt) {
        return base(taskId, studentId, "OPTIONAL", true, dueAt);
    }

    private static AnalyticsPairRow historical(long taskId, long studentId, LocalDateTime dueAt) {
        return base(taskId, studentId, "REQUIRED", false, dueAt);
    }

    private static AnalyticsPairRow completedRequired(long taskId, long studentId,
                                                     LocalDateTime dueAt, LocalDateTime completedAt) {
        AnalyticsPairRow row = required(taskId, studentId, dueAt);
        row.setCompleted(true);
        row.setCompletedAt(completedAt);
        row.setLastViewedAt(completedAt);
        return row;
    }

    private static AnalyticsPairRow optionalCompleted(long taskId, long studentId,
                                                     LocalDateTime dueAt, LocalDateTime completedAt) {
        AnalyticsPairRow row = optional(taskId, studentId, dueAt);
        row.setCompleted(true);
        row.setCompletedAt(completedAt);
        row.setLastViewedAt(completedAt);
        return row;
    }
}
