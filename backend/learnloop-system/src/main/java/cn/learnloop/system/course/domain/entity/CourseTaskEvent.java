package cn.learnloop.system.course.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 任务生命周期事件表 {@code course_task_event}（仅追加）。
 */
@Data
@TableName("course_task_event")
public class CourseTaskEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long taskId;

    private Long actorUserId;

    /** PUBLISHED / UPDATED / DUE_EXTENDED / WITHDRAWN */
    private String eventType;

    private Integer taskVersion;

    private String beforeData;

    private String afterData;

    private String reason;

    private LocalDateTime occurredAt;
}
