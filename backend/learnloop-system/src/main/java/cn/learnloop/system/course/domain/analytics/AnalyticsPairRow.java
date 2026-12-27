package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 统计基线行：当前有效学生 + 已发布任务 + 分配（LEFT JOIN 进度）。
 */
@Data
public class AnalyticsPairRow {

    private Long taskId;

    private Long studentId;

    private String title;

    private String taskType;

    private String priority;

    private String requirement;

    private LocalDateTime dueAt;

    private LocalDateTime publishedAt;

    private LocalDateTime assignedAt;

    private Boolean requiredForStudent;

    private Boolean completed;

    private LocalDateTime completedAt;

    private LocalDateTime firstViewedAt;

    private LocalDateTime lastViewedAt;
}
