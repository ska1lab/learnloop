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
}
