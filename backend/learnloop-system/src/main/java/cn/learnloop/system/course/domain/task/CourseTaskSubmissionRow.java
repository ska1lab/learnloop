package cn.learnloop.system.course.domain.task;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 教师批改列表查询行（不包含作答正文与反馈正文）。
 */
@Data
public class CourseTaskSubmissionRow {

    private Long studentId;
    private String username;
    private String realName;
    private String memberStatus;
    private String assignmentSource;
    private LocalDateTime assignedAt;
    private Boolean requiredForStudent;
    private LocalDateTime dueAtAssignment;
    private Long submissionId;
    private LocalDateTime submittedAt;
    private Boolean completed;
    private LocalDateTime completedAt;
    private Long evaluationId;
    private Integer score;
    private Integer evaluationVersion;
    private LocalDateTime evaluationUpdatedAt;
}
