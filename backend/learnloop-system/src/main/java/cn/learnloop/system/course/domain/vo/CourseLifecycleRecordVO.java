package cn.learnloop.system.course.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 课程生命周期变更记录（存储在 course.lifecycle_history JSONB）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseLifecycleRecordVO {

    private String action;

    private String fromStatus;

    private String toStatus;

    private String actorUserId;

    private String operationId;

    /** UTC ISO-8601 字符串 */
    private String occurredAt;
}
