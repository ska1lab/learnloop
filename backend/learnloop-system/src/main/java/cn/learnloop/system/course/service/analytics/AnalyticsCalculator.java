package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsDeadlineVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsRatioVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsStatusDistributionVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskRow;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentDetailVO;
import cn.learnloop.system.course.domain.analytics.MobileCourseAnalyticsVO;
import cn.learnloop.system.course.domain.analytics.MobileDeadlineVO;
import cn.learnloop.system.course.domain.entity.CourseTaskKnowledgePoint;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseTaskRequirement;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.service.knowledge.KnowledgePointTreeRules;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 学情聚合计算器：只接收已按课程与当前有效范围过滤后的统计对，所有公式统一走 {@link AnalyticsRules}。
 */
public final class AnalyticsCalculator {

    private AnalyticsCalculator() {
    }

    public record RequiredSummary(long total,
                                  long completed,
                                  AnalyticsDeadlineVO deadlines,
                                  AnalyticsStatusDistributionVO statusDistribution) {

        public AnalyticsRatioVO completionRatio() {
            return AnalyticsRules.ratio(completed, total);
        }

        public long overdueIncompleteCount() {
            return statusDistribution.getOverdueIncomplete();
        }
    }

    public record OptionalSummary(AnalyticsRatioVO participation,
                                  long assignedCount,
                                  long completedCount) {
    }

    public static MobileDeadlineVO toMobileDeadline(AnalyticsDeadlineVO source) {
        MobileDeadlineVO vo = new MobileDeadlineVO();
        if (source != null) {
            vo.setDenominator(source.getDenominator());
            vo.setOnTime(source.getOnTime());
            vo.setOverdueCompleted(source.getOverdueCompleted());
            vo.setOverdueIncomplete(source.getOverdueIncomplete());
            vo.setDueCompleted(source.getDueCompleted());
        }
        return vo;
    }

    public static boolean isCompleted(AnalyticsPairRow row) {
        return row != null && Boolean.TRUE.equals(row.getCompleted());
    }

    public static TaskAssignmentScope scopeOf(AnalyticsPairRow row) {
        return AnalyticsRules.scope(row.getRequirement(), Boolean.TRUE.equals(row.getRequiredForStudent()));
    }

    public static RequiredSummary summarizeRequired(Collection<AnalyticsPairRow> pairs, LocalDateTime asOfUtc) {
        AnalyticsRules.DeadlineAccumulator deadlines = AnalyticsRules.newDeadlineAccumulator();
        AnalyticsStatusDistributionVO status = new AnalyticsStatusDistributionVO();
        long total = 0L;
        long completed = 0L;
        if (pairs != null) {
            for (AnalyticsPairRow pair : pairs) {
                if (pair == null || scopeOf(pair) != TaskAssignmentScope.REQUIRED) {
                    continue;
                }
                boolean done = isCompleted(pair);
                AnalyticsRules.RequiredState state = AnalyticsRules.classifyRequired(
                        pair.getDueAt(), done, pair.getCompletedAt(), asOfUtc);
                total++;
                if (done) {
                    completed++;
                }
                AnalyticsRules.accumulateStatus(status, state);
                deadlines.accept(pair.getStudentId(), state, AnalyticsRules.isDueAtAsOf(pair.getDueAt(), asOfUtc));
            }
        }
        return new RequiredSummary(total, completed, deadlines.toVO(), status);
    }

    public static OptionalSummary summarizeOptional(Collection<AnalyticsPairRow> pairs, long activeStudentCount) {
        Set<Long> completedStudents = new HashSet<>();
        long assigned = 0L;
        long completedPairs = 0L;
        if (pairs != null) {
            for (AnalyticsPairRow pair : pairs) {
                if (pair == null || scopeOf(pair) != TaskAssignmentScope.OPTIONAL) {
                    continue;
                }
                assigned++;
                if (isCompleted(pair)) {
                    completedPairs++;
                    if (pair.getStudentId() != null) {
                        completedStudents.add(pair.getStudentId());
                    }
                }
            }
        }
        return new OptionalSummary(
                AnalyticsRules.ratio(completedStudents.size(), activeStudentCount),
                assigned,
                completedPairs
        );
    }

    public static long countScope(Collection<AnalyticsPairRow> pairs, TaskAssignmentScope scope) {
        long count = 0L;
        if (pairs != null) {
            for (AnalyticsPairRow pair : pairs) {
                if (pair != null && scopeOf(pair) == scope) {
                    count++;
                }
            }
        }
        return count;
    }

    public static long countCompletedScope(Collection<AnalyticsPairRow> pairs, TaskAssignmentScope scope) {
        long count = 0L;
        if (pairs != null) {
            for (AnalyticsPairRow pair : pairs) {
                if (pair != null && scopeOf(pair) == scope && isCompleted(pair)) {
                    count++;
                }
            }
        }
        return count;
    }

    public static List<CourseAnalyticsStudentDetailVO.PendingRequiredTask> pendingRequiredTasks(
            Collection<AnalyticsPairRow> pairs,
            LocalDateTime asOfUtc) {
        List<CourseAnalyticsStudentDetailVO.PendingRequiredTask> pending = new ArrayList<>();
        if (pairs == null) {
            return pending;
        }
        for (AnalyticsPairRow pair : pairs) {
            if (pair == null || scopeOf(pair) != TaskAssignmentScope.REQUIRED || isCompleted(pair)) {
                continue;
            }
            CourseAnalyticsStudentDetailVO.PendingRequiredTask item = new CourseAnalyticsStudentDetailVO.PendingRequiredTask();
            item.setTaskId(String.valueOf(pair.getTaskId()));
            item.setTitle(pair.getTitle());
            item.setTaskType(pair.getTaskType());
            item.setPriority(pair.getPriority());
            item.setDueAt(formatUtc(pair.getDueAt()));
            item.setOverdue(AnalyticsRules.isDueAtAsOf(pair.getDueAt(), asOfUtc));
            pending.add(item);
        }
        pending.sort(Comparator
                .comparing(CourseAnalyticsStudentDetailVO.PendingRequiredTask::getDueAt,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(CourseAnalyticsStudentDetailVO.PendingRequiredTask::getTaskId,
                        Comparator.comparing(java.math.BigInteger::new)));
        return pending;
    }

    public static List<MobileCourseAnalyticsVO.UpcomingTask> upcomingRequiredTasks(
            Collection<AnalyticsPairRow> pairs,
            LocalDateTime asOfUtc,
            int limit) {
        List<MobileCourseAnalyticsVO.UpcomingTask> upcoming = new ArrayList<>();
        if (pairs == null) {
            return upcoming;
        }
        List<AnalyticsPairRow> candidates = new ArrayList<>();
        for (AnalyticsPairRow pair : pairs) {
            if (pair == null || scopeOf(pair) != TaskAssignmentScope.REQUIRED || isCompleted(pair)) {
                continue;
            }
            if (pair.getDueAt() == null || AnalyticsRules.isDueAtAsOf(pair.getDueAt(), asOfUtc)) {
                continue;
            }
            candidates.add(pair);
        }
        candidates.sort(Comparator
                .comparing(AnalyticsPairRow::getDueAt)
                .thenComparing(AnalyticsPairRow::getTaskId));
        for (AnalyticsPairRow pair : candidates) {
            if (upcoming.size() >= limit) {
                break;
            }
            MobileCourseAnalyticsVO.UpcomingTask item = new MobileCourseAnalyticsVO.UpcomingTask();
            item.setTaskId(String.valueOf(pair.getTaskId()));
            item.setTitle(pair.getTitle());
            item.setTaskType(pair.getTaskType());
            item.setPriority(pair.getPriority());
            item.setDueAt(formatUtc(pair.getDueAt()));
            upcoming.add(item);
        }
        return upcoming;
    }

    /**
     * 知识点与章节聚合：任务关联的知识点逐级上卷到祖先章节，每个节点按 (taskId, studentId) 去重。
     */
    public static List<CourseAnalyticsKnowledgeListVO.Item> buildKnowledgeItems(
            List<KnowledgePoint> points,
            List<CourseTaskKnowledgePoint> links,
            List<AnalyticsTaskRow> publishedTasks,
            List<AnalyticsPairRow> currentPairs) {
        List<KnowledgePoint> safePoints = points == null ? List.of() : points;
        Map<Long, KnowledgePoint> byId = new LinkedHashMap<>();
        for (KnowledgePoint point : safePoints) {
            if (point != null && point.getId() != null) {
                byId.put(point.getId(), point);
            }
        }
        Map<Long, String> taskRequirement = new HashMap<>();
        if (publishedTasks != null) {
            for (AnalyticsTaskRow task : publishedTasks) {
                if (task != null && task.getTaskId() != null) {
                    taskRequirement.put(task.getTaskId(), task.getRequirement());
                }
            }
        }

        Map<Long, Set<Long>> requiredTasksByNode = new HashMap<>();
        Map<Long, Set<Long>> optionalTasksByNode = new HashMap<>();
        if (links != null) {
            for (CourseTaskKnowledgePoint link : links) {
                if (link == null || link.getTaskId() == null || link.getPointId() == null) {
                    continue;
                }
                String requirement = taskRequirement.get(link.getTaskId());
                if (requirement == null) {
                    continue;
                }
                KnowledgePoint linked = byId.get(link.getPointId());
                if (linked == null) {
                    continue;
                }
                boolean required = CourseTaskRequirement.REQUIRED.name().equals(requirement);
                Set<Long> visited = new HashSet<>();
                KnowledgePoint cursor = linked;
                while (cursor != null && visited.add(cursor.getId())) {
                    Map<Long, Set<Long>> target = required ? requiredTasksByNode : optionalTasksByNode;
                    target.computeIfAbsent(cursor.getId(), k -> new LinkedHashSet<>()).add(link.getTaskId());
                    cursor = cursor.getParentId() == null ? null : byId.get(cursor.getParentId());
                }
            }
        }

        Map<Long, List<AnalyticsPairRow>> requiredPairsByTask = new HashMap<>();
        if (currentPairs != null) {
            for (AnalyticsPairRow pair : currentPairs) {
                if (pair == null || pair.getTaskId() == null || scopeOf(pair) != TaskAssignmentScope.REQUIRED) {
                    continue;
                }
                requiredPairsByTask.computeIfAbsent(pair.getTaskId(), k -> new ArrayList<>()).add(pair);
            }
        }

        List<CourseAnalyticsKnowledgeListVO.Item> items = new ArrayList<>(safePoints.size());
        for (KnowledgePoint point : safePoints) {
            if (point == null || point.getId() == null) {
                continue;
            }
            Set<Long> requiredTasks = requiredTasksByNode.getOrDefault(point.getId(), Set.of());
            Set<Long> optionalTasks = optionalTasksByNode.getOrDefault(point.getId(), Set.of());

            Set<String> requiredPairKeys = new HashSet<>();
            Set<String> completedPairKeys = new HashSet<>();
            Set<Long> involvedStudents = new HashSet<>();
            for (Long taskId : requiredTasks) {
                List<AnalyticsPairRow> taskPairs = requiredPairsByTask.get(taskId);
                if (taskPairs == null) {
                    continue;
                }
                for (AnalyticsPairRow pair : taskPairs) {
                    String key = taskId + ":" + pair.getStudentId();
                    if (requiredPairKeys.add(key) && pair.getStudentId() != null) {
                        involvedStudents.add(pair.getStudentId());
                    }
                    if (isCompleted(pair)) {
                        completedPairKeys.add(key);
                    }
                }
            }

            CourseAnalyticsKnowledgeListVO.Item item = new CourseAnalyticsKnowledgeListVO.Item();
            item.setPointId(String.valueOf(point.getId()));
            item.setParentId(point.getParentId() == null ? null : String.valueOf(point.getParentId()));
            item.setNodeType(point.getNodeType());
            item.setName(point.getName());
            item.setFullPath(KnowledgePointTreeRules.buildFullPath(point.getId(), byId));
            item.setDepth(KnowledgePointTreeRules.computeDepth(point.getId(), byId));
            item.setStatus(point.getStatus());
            item.setRequiredTaskCount(requiredTasks.size());
            item.setOptionalTaskCount(optionalTasks.size());
            item.setInvolvedStudentCount(involvedStudents.size());
            item.setRequiredCompletion(AnalyticsRules.ratio(completedPairKeys.size(), requiredPairKeys.size()));
            items.add(item);
        }
        return items;
    }

    /**
     * 从快照/已计算知识点项还原 H5 本人关联知识点进度（仅 POINT 且本人必做对分母大于 0）。
     */
    public static List<MobileCourseAnalyticsVO.KnowledgeProgress> buildMobileKnowledgePointsFromItems(
            List<CourseAnalyticsKnowledgeListVO.Item> items) {
        List<MobileCourseAnalyticsVO.KnowledgeProgress> result = new ArrayList<>();
        if (items == null) {
            return result;
        }
        for (CourseAnalyticsKnowledgeListVO.Item item : items) {
            if (item == null || !KnowledgeNodeType.POINT.name().equals(item.getNodeType())) {
                continue;
            }
            AnalyticsRatioVO ratio = item.getRequiredCompletion();
            if (ratio == null || ratio.getDenominator() <= 0L) {
                continue;
            }
            MobileCourseAnalyticsVO.KnowledgeProgress progress = new MobileCourseAnalyticsVO.KnowledgeProgress();
            progress.setPointId(item.getPointId());
            progress.setName(item.getName());
            progress.setFullPath(item.getFullPath());
            progress.setPointStatus(item.getStatus());
            progress.setCompletedCount(ratio.getNumerator());
            progress.setTotalCount(ratio.getDenominator());
            progress.setPercent(ratio.getPercent());
            result.add(progress);
        }
        return result;
    }

    /**
     * H5 本人关联知识点进度：仅已发布必做任务对，按任务去重；无必做对的知识点不展示。
     */
    public static List<MobileCourseAnalyticsVO.KnowledgeProgress> buildMobileKnowledgePoints(
            List<KnowledgePoint> points,
            List<CourseTaskKnowledgePoint> links,
            List<AnalyticsTaskRow> publishedTasks,
            List<AnalyticsPairRow> ownCurrentPairs) {
        return buildMobileKnowledgePointsFromItems(
                buildKnowledgeItems(points, links, publishedTasks, ownCurrentPairs));
    }

    public static String formatUtc(LocalDateTime dateTime) {
        return cn.learnloop.system.system.service.UtcTimeUtils.formatUtc(dateTime);
    }
}
