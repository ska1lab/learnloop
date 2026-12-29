package cn.learnloop.system.course.domain.task;

import lombok.Data;

/**
 * 教师查看单份作答与当前评价详情。
 */
@Data
public class CourseTaskSubmissionDetailVO {

    private String courseId;
    private String taskId;
    private String taskTitle;
    private String taskInstructions;
    private String taskLearningObjective;
    private String taskDueAt;
    private String completionMode;
    private String taskStatus;
    private boolean readOnly;
    private String submissionId;
    private String studentId;
    private String username;
    private String realName;
    private String content;
    private String submittedAt;
    private String completedAt;
    private CourseTaskEvaluationVO evaluation;
}
