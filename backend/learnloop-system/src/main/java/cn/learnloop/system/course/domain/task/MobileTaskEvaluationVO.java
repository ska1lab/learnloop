package cn.learnloop.system.course.domain.task;

import lombok.Data;

/**
 * 学生本人已发布评价。
 */
@Data
public class MobileTaskEvaluationVO {

    private String id;
    private Integer score;
    private String feedback;
    private String publishedAt;
    private String updatedAt;
}
