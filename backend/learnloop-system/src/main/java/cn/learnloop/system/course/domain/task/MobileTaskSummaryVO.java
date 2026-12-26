package cn.learnloop.system.course.domain.task;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mobile 学生端任务摘要（待办、课程任务列表、知识点关联任务共用）。
 */
@Data
@NoArgsConstructor
public class MobileTaskSummaryVO {

    private String id;

    private String courseId;

    private String courseName;

    private String className;

    private String title;

    private String taskType;

    private String priority;

    /** REQUIRED / OPTIONAL */
    private String requirement;

    /** REQUIRED / OPTIONAL / HISTORICAL */
    private String assignmentScope;

    private String dueAt;

    private boolean completed;

    private String completedAt;

    private String firstViewedAt;

    private String lastViewedAt;

    private int progressVersion;

    /** NOT_STARTED / PENDING / OVERDUE / COMPLETED / OVERDUE_COMPLETED / INCOMPLETE */
    private String progressState;

    private boolean viewed;

    private boolean overdue;

    private boolean canComplete;

    private boolean readOnly;
}
