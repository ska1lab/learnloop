package cn.learnloop.system.course.domain.task;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 教师任务进度查询行（assignment + 学生最小身份 + 课程成员状态 + progress 事实）。
 */
@Data
public class CourseTaskProgressRow {

    private Long studentId;
    private String username;
    private String realName;
    private String memberStatus;
    private String assignmentSource;
    private LocalDateTime assignedAt;
    private Boolean requiredForStudent;
    private LocalDateTime dueAtAssignment;
    private Boolean completed;
    private LocalDateTime completedAt;
    private LocalDateTime firstViewedAt;
    private LocalDateTime lastViewedAt;
    private Integer progressVersion;
}
