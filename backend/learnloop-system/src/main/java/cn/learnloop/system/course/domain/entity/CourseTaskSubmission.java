package cn.learnloop.system.course.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 作业型任务单次正式文本提交（{@code course_task_submission}）。
 */
@Data
public class CourseTaskSubmission {

    private Long id;

    private Long courseId;

    private Long taskId;

    private Long studentId;

    private String content;

    private LocalDateTime submittedAt;
}
