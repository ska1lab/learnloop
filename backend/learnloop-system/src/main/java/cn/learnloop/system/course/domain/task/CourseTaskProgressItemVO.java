package cn.learnloop.system.course.domain.task;

import lombok.Data;

/**
 * 教师只读任务进度学生行（不包含私人学习内容、笔记、问答或完整查看日志）。
 */
@Data
public class CourseTaskProgressItemVO {

    private String studentId;

    private String username;

    private String realName;

    /** ACTIVE / REMOVED / LEFT 等课程成员当前状态；无成员行时为 null */
    private String memberStatus;

    private String assignmentSource;

    private String assignedAt;

    private boolean requiredForStudent;

    /** 原分配时的截止时间快照（UTC ISO-8601） */
    private String dueAtAssignment;

    /** REQUIRED / OPTIONAL / HISTORICAL */
    private String assignmentScope;

    private boolean completed;

    private String completedAt;

    private String firstViewedAt;

    private String lastViewedAt;

    private int progressVersion;

    /** 仅进行中课程已发布任务派生；已撤回/归档为 null */
    private String progressState;

    private boolean overdue;
}
