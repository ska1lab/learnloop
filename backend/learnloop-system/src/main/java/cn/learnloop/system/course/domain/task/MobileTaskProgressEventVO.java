package cn.learnloop.system.course.domain.task;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mobile 学生端任务进度事件视图（仅本人 COMPLETED / REVOKED 记录）。
 */
@Data
@NoArgsConstructor
public class MobileTaskProgressEventVO {

    private String id;

    private String eventType;

    private int progressVersion;

    private String occurredAt;
}
