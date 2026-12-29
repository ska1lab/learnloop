package cn.learnloop.system.course.domain.task;

import lombok.Data;

/**
 * 学生本人已提交作答。
 */
@Data
public class MobileTaskSubmissionVO {

    private String id;
    private String content;
    private String submittedAt;
}
