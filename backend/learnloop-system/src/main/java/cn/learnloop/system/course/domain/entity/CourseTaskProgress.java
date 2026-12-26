package cn.learnloop.system.course.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 学生个人任务进度表 {@code course_task_progress}（主键 course_id, task_id, student_id）。
 */
@Data
@NoArgsConstructor
@TableName("course_task_progress")
public class CourseTaskProgress {

    private Long courseId;

    private Long taskId;

    private Long studentId;

    private LocalDateTime firstViewedAt;

    private LocalDateTime lastViewedAt;

    private Boolean completed;

    private LocalDateTime completedAt;

    private LocalDateTime lastRevokedAt;

    private Integer version;
}
