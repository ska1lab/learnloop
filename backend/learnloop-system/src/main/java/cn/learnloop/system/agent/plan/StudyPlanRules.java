package cn.learnloop.system.agent.plan;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;

@Component
public class StudyPlanRules {
    public static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    public static final int MAX_GOAL_LENGTH = 200;
    public static final int MAX_ITEMS = 50;
    public static final int MAX_ITEM_CONTENT = 500;

    public record DraftItem(Long id, LocalDate date, String content, Integer estimatedMinutes,
                            String type, Long taskId, Long pointId) {
    }

    public record DaySummary(LocalDate date, int plannedMinutes, int budgetMinutes, int itemCount) {
    }

    public record DeadlineRisk(String kind, Long itemId, Long taskId, String title,
                               LocalDateTime dueAt, LocalDate date) {
    }

    public record GapSummary(List<Long> unassignedRequiredTaskIds, int capacityShortfallMinutes,
                             List<DeadlineRisk> deadlineRisks, List<DaySummary> days) {
    }

    public record Validated(String goal, int dailyBudgetMinutes, LocalDate startDate, LocalDate endDate,
                            List<DraftItem> items, GapSummary gaps) {
    }

    public String normalizeGoal(String raw) {
        String goal = raw == null ? "" : raw.strip();
        if (goal.isEmpty()) {
            throw bad("请填写学习目标");
        }
        if (goal.length() > MAX_GOAL_LENGTH) {
            throw bad("学习目标不能超过 200 个字符");
        }
        return goal;
    }

    public int normalizeBudget(Integer raw) {
        if (raw == null || raw < 1 || raw > 1440) {
            throw bad("每日可用分钟数必须为 1~1440 的整数");
        }
        return raw;
    }

    public LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(BEIJING));
    }

    public Validated validate(String rawGoal, Integer rawBudget, LocalDate startDate, LocalDate endDate,
                              List<DraftItem> rawItems, Long baselinePlanId,
                              Map<Long, StudyPlanItem> baselineItems,
                              Map<Long, PlanFacts.TaskFact> tasks,
                              Map<Long, KnowledgePoint> points,
                              boolean allowEmpty) {
        String goal = normalizeGoal(rawGoal);
        int budget = normalizeBudget(rawBudget);
        if (startDate == null || endDate == null || !endDate.equals(startDate.plusDays(6))) {
            throw bad("学习计划必须为连续七天");
        }
        List<DraftItem> items = rawItems == null ? List.of() : rawItems;
        if (items.size() > MAX_ITEMS) {
            throw bad("计划项不能超过 50 项");
        }
        if (!allowEmpty && items.isEmpty()) {
            throw bad("请至少添加一个计划项");
        }
        Set<Long> seenIds = new HashSet<>();
        Set<Long> retainedCompleted = new HashSet<>();
        List<DraftItem> normalized = new ArrayList<>();
        for (DraftItem item : items) {
            if (item == null) {
                throw bad("计划项不能为空");
            }
            if (item.id() != null) {
                if (baselinePlanId == null || !baselineItems.containsKey(item.id()) || !seenIds.add(item.id())) {
                    throw bad("计划项标识无效或重复");
                }
            }
            if (item.date() == null || item.date().isBefore(startDate) || item.date().isAfter(endDate)) {
                throw bad("计划项日期必须位于计划七天范围内");
            }
            String content = item.content() == null ? "" : item.content().strip();
            if (content.isEmpty() || content.length() > MAX_ITEM_CONTENT) {
                throw bad("计划项内容不能为空且不超过 500 个字符");
            }
            if (item.estimatedMinutes() == null || item.estimatedMinutes() < 1 || item.estimatedMinutes() > 1440) {
                throw bad("计划项预计时长必须为 1~1440 分钟的整数");
            }
            String type = item.type() == null ? "" : item.type().strip();
            Long taskId = item.taskId();
            Long pointId = item.pointId();
            if ("TASK".equals(type)) {
                if (taskId == null || pointId != null) {
                    throw bad("任务型计划项必须且只能关联一个本课任务");
                }
            } else if ("POINT".equals(type)) {
                if (pointId == null || taskId != null) {
                    throw bad("知识点型计划项必须且只能关联一个本课知识点");
                }
            } else {
                throw bad("计划项类型只能为 TASK 或 POINT");
            }
            DraftItem next = new DraftItem(item.id(), item.date(), content, item.estimatedMinutes(),
                    type, taskId, pointId);
            boolean preservedCompleted = false;
            if (baselinePlanId != null && item.id() != null) {
                StudyPlanItem baseline = baselineItems.get(item.id());
                if (baseline.completed()) {
                    if (!sameFields(baseline, next)) {
                        throw new ServiceException(CourseErrorCodeConstants.STUDY_PLAN_ITEM_COMPLETED);
                    }
                    retainedCompleted.add(baseline.id());
                    preservedCompleted = true;
                }
            }
            // Preserved completed items stay visible even when their original task/point later changes;
            // their source is reported as unavailable instead of blocking unrelated maintenance.
            if (!preservedCompleted && "TASK".equals(type)) {
                PlanFacts.TaskFact task = tasks.get(taskId);
                if (task == null || !"PUBLISHED".equals(task.status())) {
                    throw bad("所选任务不可用、未发布或不属于当前课程与本人");
                }
                if (item.id() == null && Boolean.TRUE.equals(task.completed())) {
                    throw bad("不能为已完成任务新增计划项");
                }
                if (task.dueAt() != null) {
                    LocalDate dueDate = task.dueAt().toInstant(ZoneOffset.UTC).atZone(BEIJING).toLocalDate();
                    if (item.date().isAfter(dueDate)) {
                        throw bad("计划项不能排在任务截止之后");
                    }
                }
            } else if (!preservedCompleted && "POINT".equals(type)) {
                if (!points.containsKey(pointId)) {
                    throw bad("所选知识点不可用或不属于当前课程");
                }
            }
            normalized.add(next);
        }
        if (baselinePlanId != null) {
            for (StudyPlanItem baseline : baselineItems.values()) {
                if (baseline.completed() && !retainedCompleted.contains(baseline.id())) {
                    throw new ServiceException(CourseErrorCodeConstants.STUDY_PLAN_ITEM_COMPLETED);
                }
            }
        }
        Map<LocalDate, Integer> plannedByDay = new LinkedHashMap<>();
        for (LocalDate day = startDate; !day.isAfter(endDate); day = day.plusDays(1)) {
            plannedByDay.put(day, 0);
        }
        for (DraftItem item : normalized) {
            int sum = plannedByDay.merge(item.date(), item.estimatedMinutes(), Integer::sum);
            if (sum > budget) {
                throw bad("每日计划总时长不能超过每日可用分钟数");
            }
        }
        GapSummary gaps = summarize(startDate, endDate, budget, normalized, tasks);
        return new Validated(goal, budget, startDate, endDate, normalized, gaps);
    }

    public GapSummary summarize(LocalDate startDate, LocalDate endDate, int budget,
                                List<DraftItem> items, Map<Long, PlanFacts.TaskFact> tasks) {
        Map<LocalDate, Integer> plannedByDay = new LinkedHashMap<>();
        Map<LocalDate, Integer> countByDay = new LinkedHashMap<>();
        for (LocalDate day = startDate; !day.isAfter(endDate); day = day.plusDays(1)) {
            plannedByDay.put(day, 0);
            countByDay.put(day, 0);
        }
        for (DraftItem item : items) {
            if (item.date() != null && plannedByDay.containsKey(item.date()) && item.estimatedMinutes() != null) {
                plannedByDay.merge(item.date(), item.estimatedMinutes(), Integer::sum);
                countByDay.merge(item.date(), 1, Integer::sum);
            }
        }
        List<DaySummary> days = new ArrayList<>();
        int plannedTotal = 0;
        for (var entry : plannedByDay.entrySet()) {
            plannedTotal += entry.getValue();
            days.add(new DaySummary(entry.getKey(), entry.getValue(), budget, countByDay.get(entry.getKey())));
        }
        Set<Long> referencedTasks = new HashSet<>();
        for (DraftItem item : items) {
            if ("TASK".equals(item.type()) && item.taskId() != null) {
                referencedTasks.add(item.taskId());
            }
        }
        List<Long> unassigned = new ArrayList<>();
        int neededMinutes = 0;
        List<DeadlineRisk> risks = new ArrayList<>();
        for (PlanFacts.TaskFact task : tasks.values().stream()
                .sorted(Comparator.comparing(PlanFacts.TaskFact::id)).toList()) {
            if (!Boolean.TRUE.equals(task.requiredForStudent()) || Boolean.TRUE.equals(task.completed())) {
                continue;
            }
            if (!referencedTasks.contains(task.id())) {
                unassigned.add(task.id());
                if (task.estimatedMinutes() != null) {
                    neededMinutes += task.estimatedMinutes();
                }
                if (task.dueAt() != null) {
                    LocalDate dueDate = task.dueAt().toInstant(ZoneOffset.UTC).atZone(BEIJING).toLocalDate();
                    if (!dueDate.isAfter(endDate)) {
                        risks.add(new DeadlineRisk(dueDate.isBefore(startDate) ? "OVERDUE" : "UNASSIGNED",
                                null, task.id(), task.title(), task.dueAt(), dueDate));
                    }
                }
            }
        }
        for (DraftItem item : items) {
            if (!"TASK".equals(item.type()) || item.taskId() == null) {
                continue;
            }
            PlanFacts.TaskFact task = tasks.get(item.taskId());
            if (task != null && task.dueAt() != null && item.date() != null) {
                LocalDate dueDate = task.dueAt().toInstant(ZoneOffset.UTC).atZone(BEIJING).toLocalDate();
                if (item.date().equals(dueDate)) {
                    risks.add(new DeadlineRisk("SAME_DAY", item.id(), task.id(), task.title(), task.dueAt(), dueDate));
                }
            }
        }
        int availableCapacity = plannedByDay.size() * budget - plannedTotal;
        int shortfall = Math.max(0, neededMinutes - Math.max(0, availableCapacity));
        return new GapSummary(unassigned, shortfall, risks, days);
    }

    public static boolean sameFields(StudyPlanItem baseline, DraftItem item) {
        return baseline.itemDate().equals(item.date())
                && baseline.content().equals(item.content())
                && baseline.estimatedMinutes() == item.estimatedMinutes()
                && baseline.itemType().equals(item.type())
                && Objects.equals(baseline.taskId(), item.taskId())
                && Objects.equals(baseline.pointId(), item.pointId());
    }

    private static ServiceException bad(String message) {
        return new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, message);
    }
}
