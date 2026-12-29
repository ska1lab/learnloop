package cn.learnloop.system.course.domain.task;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 学生端任务查询行：任务 + 本人分配 + 本人进度（无进度行时 completed=false、progress_version=1）。
 */
@Data
@NoArgsConstructor
public class MobileTaskRow {

    private Long taskId;

    private Long courseId;

    private String courseName;

    private String className;

    private String courseStatus;

    private String title;

    private String taskType;

    private String instructions;

    private String learningObjective;

    private Integer estimatedMinutes;

    private String priority;

    private String requirement;

    private String completionMode;

    private Boolean submitted;

    private LocalDateTime dueAt;

    private Boolean requiredForStudent;

    private Boolean completed;

    private LocalDateTime completedAt;

    private LocalDateTime firstViewedAt;

    private LocalDateTime lastViewedAt;

    private Integer progressVersion;

    /** 任务当前版本（发布后修改/延期递增） */
    private Integer taskVersion;

    /** 发布后是否存在 UPDATED / DUE_EXTENDED 事件 */
    private Boolean updatedAfterPublish;

    /** 发布后最近一次修改/延期时间（UTC） */
    private LocalDateTime latestUpdateAt;
}
