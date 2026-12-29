package cn.learnloop.system.course.domain.task;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 任务联表查询内部投影行。
 */
@Data
public class CourseTaskQueryRow {

    private Long id;
    private Long courseId;
    private String title;
    private String taskType;
    private String instructions;
    private String learningObjective;
    private Integer estimatedMinutes;
    private String priority;
    private String requirement;
    private String completionMode;
    private LocalDateTime dueAt;
    private String status;
    private String source;
    private Long createdBy;
    private String createdByUsername;
    private String createdByRealName;
    private Long updatedBy;
    private String updatedByUsername;
    private String updatedByRealName;
    private Long publishedBy;
    private String publishedByUsername;
    private String publishedByRealName;
    private LocalDateTime publishedAt;
    private LocalDateTime withdrawnAt;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private int assignedCount;
}
