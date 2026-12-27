package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 已发布任务统计列表行。
 */
@Data
public class AnalyticsTaskRow {

    private Long taskId;

    private String title;

    private String taskType;

    private String priority;

    private String requirement;

    private LocalDateTime dueAt;

    private LocalDateTime publishedAt;
}
