package cn.learnloop.system.course.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 教师对单份作业提交的人工评价（{@code course_task_evaluation}）。
 */
@Data
public class CourseTaskEvaluation {

    private Long id;

    private Long courseId;

    private Long taskId;

    private Long studentId;

    private Integer score;

    private String feedback;

    private Integer version;

    private Long publishedBy;

    private LocalDateTime publishedAt;

    private Long updatedBy;

    private LocalDateTime updatedAt;
}
