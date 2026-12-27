package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程学情快照头（{@code course_analytics_snapshot}）。
 * <p>创建后数据库触发器拒绝更新与删除，详情与头同事务写入。</p>
 */
@Data
public class CourseAnalyticsSnapshot {

    private Long id;

    private Long courseId;

    private Integer sequenceNo;

    /** ARCHIVE / UPGRADE_BASELINE */
    private String source;

    private LocalDateTime archivedAt;

    private LocalDateTime capturedAt;

    private Long actorUserId;

    private String metricVersion;

    /** JSONB 文本，由强类型快照摘要序列化 */
    private String summaryJson;
}
