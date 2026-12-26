package cn.learnloop.system.course.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 学生个人任务进度事件表 {@code course_task_progress_event}（COMPLETED / REVOKED）。
 */
@Data
@NoArgsConstructor
@TableName("course_task_progress_event")
public class CourseTaskProgressEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long taskId;

    private Long studentId;

    /** COMPLETED / REVOKED */
    private String eventType;

    private Integer progressVersion;

    private LocalDateTime occurredAt;
}
