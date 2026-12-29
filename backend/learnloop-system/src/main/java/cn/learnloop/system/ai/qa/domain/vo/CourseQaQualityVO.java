package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

import java.util.List;

/**
 * 教师课程问答质量匿名聚合（不含任何学生身份、个人次数、问答正文或自由文本反馈）。
 */
@Data
public class CourseQaQualityVO {

    private String preset;
    private String fromDate;
    private String toDate;
    private int privacyThreshold;

    private long participatingStudentCount;
    private long effectiveTurnCount;
    private boolean qaBreakdownVisible;
    private boolean qaPrivacySuppressed;
    private Long answeredCount;
    private Long partiallyAnsweredCount;
    private Long refusalCount;
    private Double answeredRate;
    private Double partiallyAnsweredRate;
    private Double refusalRate;

    private long feedbackStudentCount;
    private long feedbackCount;
    private boolean feedbackBreakdownVisible;
    private boolean feedbackPrivacySuppressed;
    private Long helpfulCount;
    private Long unhelpfulCount;
    private Double helpfulRate;
    private Double feedbackParticipationRate;
    private List<QaUnhelpfulReasonCountVO> unhelpfulReasons;
}
