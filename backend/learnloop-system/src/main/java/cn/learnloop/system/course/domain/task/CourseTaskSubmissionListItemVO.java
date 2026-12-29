package cn.learnloop.system.course.domain.task;

import lombok.Data;

/**
 * 教师逐份批改列表中的学生行（不返回作答正文）。
 */
@Data
public class CourseTaskSubmissionListItemVO {

    private String studentId;
    private String username;
    private String realName;
    private String memberStatus;
    private String assignedAt;
    private String assignmentScope;
    /** UNSUBMITTED / SUBMITTED / EVALUATED */
    private String status;
    private String submissionId;
    private String submittedAt;
    private String completedAt;
    private String evaluationId;
    private Integer score;
    private Integer evaluationVersion;
    private String evaluationUpdatedAt;
    private boolean overdue;
}
