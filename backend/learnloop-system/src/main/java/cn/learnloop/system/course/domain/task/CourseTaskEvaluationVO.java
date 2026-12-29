package cn.learnloop.system.course.domain.task;

import lombok.Data;

/**
 * 已发布的人工评价（学生仅可读取本人已发布评价）。
 */
@Data
public class CourseTaskEvaluationVO {

    private String id;
    private String taskId;
    private String studentId;
    private Integer score;
    private String feedback;
    private int version;
    private String publishedAt;
    private String updatedAt;
}
