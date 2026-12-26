package cn.learnloop.system.course.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 学生个人任务分配表 {@code course_task_assignment}。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@TableName("course_task_assignment")
public class CourseTaskAssignment {

    private Long courseId;

    private Long taskId;

    private Long studentId;

    private LocalDateTime assignedAt;

    private String source;

    private Boolean requiredForStudent;

    private LocalDateTime dueAtAssignment;
}
