package cn.learnloop.system.course.domain.task;

import lombok.Data;

@Data
public class CourseTaskEventVO {

    private String id;

    private String eventType;

    private int taskVersion;

    private CourseTaskActorVO actor;

    private String reason;

    /** UTC ISO-8601 */
    private String occurredAt;

    /** 变更前值（仅包含实际变化字段的规范化值） */
    private java.util.Map<String, Object> beforeData;

    /** 变更后值（仅包含实际变化字段的规范化值） */
    private java.util.Map<String, Object> afterData;
}
