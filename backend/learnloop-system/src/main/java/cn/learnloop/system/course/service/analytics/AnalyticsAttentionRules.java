package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentRow;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsAttentionVO;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 待关注名单固定四类规则（M2.4 T11 / Issue #81 P1）：纯函数、只读，不预测能力、不评价态度、
 * 不生成风险分数、不自动警告学生。所有比较均基于统一数据集的 {@code asOf} 与原始整数。
 */
public final class AnalyticsAttentionRules {

    public static final String RULE_OVERDUE_REQUIRED = "OVERDUE_REQUIRED";
    public static final String RULE_MULTIPLE_OVERDUE_REQUIRED = "MULTIPLE_OVERDUE_REQUIRED";
    public static final String RULE_LOW_DUE_COMPLETION = "LOW_DUE_COMPLETION";
    public static final String RULE_LONG_UNVIEWED_REQUIRED = "LONG_UNVIEWED_REQUIRED";

    public static final String LABEL_OVERDUE_REQUIRED = "存在逾期必做任务";
    public static final String LABEL_MULTIPLE_OVERDUE_REQUIRED = "多项必做任务逾期";
    public static final String LABEL_LOW_DUE_COMPLETION = "已截止必做任务完成率偏低";
    public static final String LABEL_LONG_UNVIEWED_REQUIRED = "长期未查看待完成必做任务";

    public static final int MULTIPLE_OVERDUE_THRESHOLD = 3;
    public static final int LOW_DUE_MIN_DENOMINATOR = 5;
    public static final int LOW_DUE_PERCENT_THRESHOLD = 60;
    public static final int LONG_UNVIEWED_DAYS = 7;

    private AnalyticsAttentionRules() {
    }

    /**
     * 评估当前有效学生名单，返回命中至少一条规则的学生行；行按学号、用户 ID 稳定排序。
     */
    public static List<CourseAnalyticsAttentionVO.Item> evaluate(List<AnalyticsStudentRow> currentStudents,
                                                                 List<AnalyticsPairRow> currentPairs,
                                                                 LocalDateTime asOfUtc) {
        if (currentStudents == null || currentStudents.isEmpty() || asOfUtc == null) {
            return List.of();
        }
        LocalDateTime sevenDaysBefore = asOfUtc.minusDays(LONG_UNVIEWED_DAYS);
        Map<Long, List<AnalyticsPairRow>> pairsByStudent = new HashMap<>();
        if (currentPairs != null) {
            for (AnalyticsPairRow pair : currentPairs) {
                if (pair != null && pair.getStudentId() != null) {
                    pairsByStudent.computeIfAbsent(pair.getStudentId(), key -> new ArrayList<>()).add(pair);
                }
            }
        }

        List<AnalyticsStudentRow> sortedStudents = new ArrayList<>(currentStudents);
        sortedStudents.sort(Comparator
                .comparing(AnalyticsStudentRow::getUsername, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AnalyticsStudentRow::getUserId, Comparator.nullsLast(Comparator.naturalOrder())));

        List<CourseAnalyticsAttentionVO.Item> result = new ArrayList<>();
        for (AnalyticsStudentRow student : sortedStudents) {
            if (student == null || student.getUserId() == null) {
                continue;
            }
            List<AnalyticsPairRow> ownPairs = pairsByStudent.getOrDefault(student.getUserId(), List.of());
            List<CourseAnalyticsAttentionVO.Rule> rules = evaluateStudent(
                    student, ownPairs, asOfUtc, sevenDaysBefore);
            if (!rules.isEmpty()) {
                CourseAnalyticsAttentionVO.Item item = new CourseAnalyticsAttentionVO.Item();
                item.setUserId(String.valueOf(student.getUserId()));
                item.setUsername(student.getUsername());
                item.setRealName(student.getRealName());
                item.setClassName(student.getClassName());
                item.setRules(rules);
                result.add(item);
            }
        }
        return result;
    }

    private static List<CourseAnalyticsAttentionVO.Rule> evaluateStudent(AnalyticsStudentRow student,
                                                                         List<AnalyticsPairRow> ownPairs,
                                                                         LocalDateTime asOfUtc,
                                                                         LocalDateTime sevenDaysBefore) {
        List<AnalyticsPairRow> overdueIncomplete = new ArrayList<>();
        long dueDenominator = 0L;
        long dueCompleted = 0L;
        List<AnalyticsPairRow> dueIncomplete = new ArrayList<>();
        for (AnalyticsPairRow pair : ownPairs) {
            if (pair == null || AnalyticsCalculator.scopeOf(pair) != TaskAssignmentScope.REQUIRED) {
                continue;
            }
            boolean completed = AnalyticsCalculator.isCompleted(pair);
            if (AnalyticsRules.isDueAtAsOf(pair.getDueAt(), asOfUtc)) {
                dueDenominator++;
                if (completed) {
                    dueCompleted++;
                } else {
                    dueIncomplete.add(pair);
                    overdueIncomplete.add(pair);
                }
            }
        }
        // 逾期未完成必做按截止时间升序、任务 ID 稳定排序
        overdueIncomplete.sort(Comparator
                .comparing(AnalyticsPairRow::getDueAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AnalyticsPairRow::getTaskId, Comparator.nullsLast(Comparator.naturalOrder())));

        List<CourseAnalyticsAttentionVO.Rule> rules = new ArrayList<>();
        if (!overdueIncomplete.isEmpty()) {
            rules.add(overdueRule(RULE_OVERDUE_REQUIRED, LABEL_OVERDUE_REQUIRED,
                    overdueIncomplete.size(), overdueIncomplete, asOfUtc));
        }
        if (overdueIncomplete.size() >= MULTIPLE_OVERDUE_THRESHOLD) {
            rules.add(overdueRule(RULE_MULTIPLE_OVERDUE_REQUIRED, LABEL_MULTIPLE_OVERDUE_REQUIRED,
                    overdueIncomplete.size(), overdueIncomplete, asOfUtc));
        }
        if (dueDenominator >= LOW_DUE_MIN_DENOMINATOR
                && BigInteger.valueOf(dueCompleted).multiply(BigInteger.valueOf(100))
                .compareTo(BigInteger.valueOf(dueDenominator)
                        .multiply(BigInteger.valueOf(LOW_DUE_PERCENT_THRESHOLD))) < 0) {
            CourseAnalyticsAttentionVO.Rule rule = new CourseAnalyticsAttentionVO.Rule();
            rule.setCode(RULE_LOW_DUE_COMPLETION);
            rule.setLabel(LABEL_LOW_DUE_COMPLETION);
            rule.setDueRequiredDenominator(dueDenominator);
            rule.setDueCompletedCount(dueCompleted);
            rule.setDueCompletion(AnalyticsRules.ratio(dueCompleted, dueDenominator));
            rule.setRelatedTasks(relatedTasks(dueIncomplete, asOfUtc));
            rules.add(rule);
        }

        List<AnalyticsPairRow> longUnviewed = new ArrayList<>();
        for (AnalyticsPairRow pair : ownPairs) {
            if (pair == null
                    || AnalyticsCalculator.scopeOf(pair) != TaskAssignmentScope.REQUIRED
                    || AnalyticsCalculator.isCompleted(pair)) {
                continue;
            }
            if (isLongUnviewed(student, pair, sevenDaysBefore)) {
                longUnviewed.add(pair);
            }
        }
        if (!longUnviewed.isEmpty()) {
            longUnviewed.sort(Comparator
                    .comparing(AnalyticsPairRow::getAssignedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(AnalyticsPairRow::getTaskId, Comparator.nullsLast(Comparator.naturalOrder())));
            CourseAnalyticsAttentionVO.Rule rule = new CourseAnalyticsAttentionVO.Rule();
            rule.setCode(RULE_LONG_UNVIEWED_REQUIRED);
            rule.setLabel(LABEL_LONG_UNVIEWED_REQUIRED);
            rule.setJoinedAt(AnalyticsCalculator.formatUtc(student.getJoinedAt()));
            rule.setSevenDaysBeforeAsOf(AnalyticsCalculator.formatUtc(sevenDaysBefore));
            rule.setRelatedTasks(relatedTasks(longUnviewed, asOfUtc));
            rules.add(rule);
        }
        return rules;
    }

    private static boolean isLongUnviewed(AnalyticsStudentRow student,
                                          AnalyticsPairRow pair,
                                          LocalDateTime sevenDaysBefore) {
        if (student.getJoinedAt() == null || student.getJoinedAt().isAfter(sevenDaysBefore)) {
            return false;
        }
        if (pair.getAssignedAt() == null || pair.getAssignedAt().isAfter(sevenDaysBefore)) {
            return false;
        }
        return pair.getLastViewedAt() == null || !pair.getLastViewedAt().isAfter(sevenDaysBefore);
    }

    private static CourseAnalyticsAttentionVO.Rule overdueRule(String code,
                                                               String label,
                                                               long overdueCount,
                                                               List<AnalyticsPairRow> tasks,
                                                               LocalDateTime asOfUtc) {
        CourseAnalyticsAttentionVO.Rule rule = new CourseAnalyticsAttentionVO.Rule();
        rule.setCode(code);
        rule.setLabel(label);
        rule.setOverdueRequiredCount(overdueCount);
        rule.setRelatedTasks(relatedTasks(tasks, asOfUtc));
        return rule;
    }

    private static List<CourseAnalyticsAttentionVO.RelatedTask> relatedTasks(List<AnalyticsPairRow> pairs,
                                                                             LocalDateTime asOfUtc) {
        List<CourseAnalyticsAttentionVO.RelatedTask> tasks = new ArrayList<>(pairs.size());
        for (AnalyticsPairRow pair : pairs) {
            CourseAnalyticsAttentionVO.RelatedTask task = new CourseAnalyticsAttentionVO.RelatedTask();
            task.setTaskId(String.valueOf(pair.getTaskId()));
            task.setTitle(pair.getTitle());
            task.setTaskType(pair.getTaskType());
            task.setPriority(pair.getPriority());
            task.setDueAt(AnalyticsCalculator.formatUtc(pair.getDueAt()));
            task.setOverdue(AnalyticsRules.isDueAtAsOf(pair.getDueAt(), asOfUtc));
            task.setAssignedAt(AnalyticsCalculator.formatUtc(pair.getAssignedAt()));
            task.setLastViewedAt(AnalyticsCalculator.formatUtc(pair.getLastViewedAt()));
            tasks.add(task);
        }
        return tasks;
    }
}
