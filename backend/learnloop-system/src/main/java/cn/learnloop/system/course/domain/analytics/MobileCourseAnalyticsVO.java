package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * H5 学生本人学习概览：仅返回登录学生本人的数据，不含课程聚合、同学或排名。
 */
@Data
public class MobileCourseAnalyticsVO {

    private AnalyticsMetaVO meta;

    private String courseId;

    private String courseStatus;

    private AnalyticsRatioVO requiredCompletion;

    private long requiredCompletedCount;

    private long requiredIncompleteCount;

    private MobileDeadlineVO deadlines;

    private long optionalAssignedCount;

    private long optionalCompletedCount;

    private long historicalAssignedCount;

    private long historicalCompletedCount;

    /** 未完成且尚未逾期的必做任务，按截止时间升序，最多 5 项 */
    private List<UpcomingTask> upcomingDeadlines = new ArrayList<>();

    /** 知识点关联必做任务进度，仅作为任务执行进度，不代表知识掌握程度 */
    private List<KnowledgeProgress> knowledgePoints = new ArrayList<>();

    @Data
    public static class UpcomingTask {

        private String taskId;

        private String title;

        private String taskType;

        private String priority;

        private String dueAt;
    }

    @Data
    public static class KnowledgeProgress {

        private String pointId;

        private String name;

        private String fullPath;

        private String pointStatus;

        private long completedCount;

        private long totalCount;

        /** 本人关联必做任务完成百分比（0–100 一位小数）；无必做对时为 null */
        private BigDecimal percent;
    }
}
