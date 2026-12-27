package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师查看本课程某名学生（当前或历史）的学习进度明细。
 */
@Data
public class CourseAnalyticsStudentDetailVO {

    private AnalyticsMetaVO meta;

    private String userId;

    private String username;

    private String realName;

    private String className;

    private String memberStatus;

    private String accountStatus;

    private boolean includedInCurrentStats;

    /** 当前学生返回 */
    private AnalyticsRatioVO requiredCompletion;

    /** 当前学生返回 */
    private AnalyticsDeadlineVO deadlines;

    private Long optionalAssignedCount;

    private Long optionalCompletedCount;

    private Long historicalAssignedCount;

    /** 当前学生：未完成的有效必做任务 */
    private List<PendingRequiredTask> pendingRequiredTasks = new ArrayList<>();

    /** 历史学生：已发布任务上的已记录进度事实（不计入当前统计） */
    private List<RecordedTask> recordedTasks = new ArrayList<>();

    @Data
    public static class PendingRequiredTask {

        private String taskId;

        private String title;

        private String taskType;

        private String priority;

        private String dueAt;

        private boolean overdue;
    }

    @Data
    public static class RecordedTask {

        private String taskId;

        private String title;

        private String taskType;

        private String requirement;

        /** REQUIRED / OPTIONAL / HISTORICAL */
        private String assignmentScope;

        private String dueAt;

        private boolean completed;

        private String completedAt;
    }
}
