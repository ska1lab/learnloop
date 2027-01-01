package cn.learnloop.system.course.domain.task;

import lombok.Data;

/**
 * Mobile 学生首页近期已发布评价（仅评价元数据与反馈正文，不含作答内容或 AI 草案）。
 */
@Data
public class MobileRecentFeedbackVO {

    private String evaluationId;
    private String courseId;
    private String courseName;
    private String className;
    /** ONGOING / ARCHIVED */
    private String courseStatus;
    private String taskId;
    private String taskTitle;
    private Integer score;
    private String feedback;
    private Integer version;
    private String publishedAt;
    private String updatedAt;
}
