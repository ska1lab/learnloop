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

    /** SELF_MARK / SUBMISSION */
    private String completionMode;

    /** REQUIRED / OPTIONAL / HISTORICAL */
    private String assignmentScope;

    private String dueAt;

    private boolean completed;

    private String completedAt;

    private String firstViewedAt;

    private String lastViewedAt;

    private int progressVersion;

    /** 任务当前版本（发布后修改/延期递增） */
    private int taskVersion;

    /** 发布后是否更新过内容或延期 */
    private boolean updatedAfterPublish;

    /** 发布后最近一次修改/延期时间（UTC ISO-8601） */
    private String latestUpdateAt;

    /** NOT_STARTED / PENDING / OVERDUE / COMPLETED / OVERDUE_COMPLETED / INCOMPLETE */
    private String progressState;

    private boolean viewed;

    private boolean overdue;

    private boolean canComplete;

    private boolean canSubmit;

    private boolean readOnly;
}
