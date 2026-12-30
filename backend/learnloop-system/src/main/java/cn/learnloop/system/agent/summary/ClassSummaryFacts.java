package cn.learnloop.system.agent.summary;

import cn.learnloop.system.course.domain.analytics.AnalyticsDeadlineVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsRatioVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsStatusDistributionVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 班级学情摘要唯一允许使用的 M2 本课聚合事实快照；绝不包含学生个人行、共享进度、问答或私人记录。
 */
public final class ClassSummaryFacts {

    private ClassSummaryFacts() {
    }

    public static Map<String, Object> meta(CourseAnalyticsOverviewVO overview) {
        Map<String, Object> meta = new LinkedHashMap<>();
        if (overview.getMeta() != null) {
            meta.put("source", overview.getMeta().getSource());
            meta.put("asOf", overview.getMeta().getAsOf());
            meta.put("metricVersion", overview.getMeta().getMetricVersion());
        }
        return meta;
    }

    public static Map<String, Object> facts(CourseAnalyticsOverviewVO overview) {
        Map<String, Object> facts = new LinkedHashMap<>();
        String metricVersion = overview.getMeta() == null ? null : overview.getMeta().getMetricVersion();
        String source = overview.getMeta() == null ? null : overview.getMeta().getSource();
        facts.put("metricVersion", metricVersion);
        facts.put("source", source);
        facts.put("courseStatus", overview.getCourseStatus());
        facts.put("activeStudentCount", overview.getActiveStudentCount());
        facts.put("publishedTaskCount", overview.getPublishedTaskCount());
        facts.put("requiredTaskCount", overview.getRequiredTaskCount());
        facts.put("optionalTaskCount", overview.getOptionalTaskCount());
        facts.put("requiredCompletion", ratio(overview.getRequiredCompletion()));
        facts.put("deadlines", deadlines(overview.getDeadlines()));
        facts.put("statusDistribution", distribution(overview.getStatusDistribution()));
        List<Map<String, Object>> low = new ArrayList<>();
        if (overview.getLowCompletionTasks() != null) {
            for (CourseAnalyticsOverviewVO.LowCompletionTask task : overview.getLowCompletionTasks()) {
                if (task == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("taskId", task.getTaskId());
                item.put("title", task.getTitle());
                item.put("requiredCompletion", ratio(task.getRequiredCompletion()));
                low.add(item);
            }
        }
        facts.put("lowCompletionTasks", low);
        return facts;
    }

    public static Map<String, Object> basis(CourseAnalyticsOverviewVO overview) {
        Map<String, Object> basis = new LinkedHashMap<>();
        basis.put("meta", meta(overview));
        basis.put("facts", facts(overview));
        return basis;
    }

    private static Map<String, Object> ratio(AnalyticsRatioVO ratio) {
        if (ratio == null) {
            return null;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("numerator", ratio.getNumerator());
        map.put("denominator", ratio.getDenominator());
        map.put("percent", ratio.getPercent());
        return map;
    }

    private static Map<String, Object> deadlines(AnalyticsDeadlineVO deadline) {
        if (deadline == null) {
            return null;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("denominator", deadline.getDenominator());
        map.put("onTime", ratio(deadline.getOnTime()));
        map.put("overdueCompleted", ratio(deadline.getOverdueCompleted()));
        map.put("overdueIncomplete", ratio(deadline.getOverdueIncomplete()));
        map.put("dueCompleted", ratio(deadline.getDueCompleted()));
        map.put("overdueStudentCount", deadline.getOverdueStudentCount());
        return map;
    }

    private static Map<String, Object> distribution(AnalyticsStatusDistributionVO distribution) {
        if (distribution == null) {
            return null;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("pendingIncomplete", distribution.getPendingIncomplete());
        map.put("onTimeCompleted", distribution.getOnTimeCompleted());
        map.put("overdueCompleted", distribution.getOverdueCompleted());
        map.put("overdueIncomplete", distribution.getOverdueIncomplete());
        map.put("noDueCompleted", distribution.getNoDueCompleted());
        return map;
    }
}
