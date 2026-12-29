package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class QaTurnVO {

    private String id;
    private String conversationId;
    private String courseId;
    private String question;
    private String executionStatus;
    private String businessResult;
    private String answerText;
    private Boolean protectedContent;
    private String protectionReason;
    private String protectionMessage;
    private String failureCode;
    private String acceptedAt;
    private String startedAt;
    private String completedAt;
    private List<QaCitationVO> citations = new ArrayList<>();
    private QaFeedbackVO feedback;
}
