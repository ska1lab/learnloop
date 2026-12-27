package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

/**
 * 课程学情快照明细（{@code course_analytics_snapshot_detail}）。
 */
@Data
public class CourseAnalyticsSnapshotDetail {

    public static final String DIMENSION_STUDENT = "STUDENT";
    public static final String DIMENSION_TASK = "TASK";
    public static final String DIMENSION_KNOWLEDGE_POINT = "KNOWLEDGE_POINT";

    private Long courseId;

    private Long snapshotId;

    private String dimension;

    private String itemKey;

    /** JSONB 文本，由强类型明细记录序列化 */
    private String payloadJson;
}
