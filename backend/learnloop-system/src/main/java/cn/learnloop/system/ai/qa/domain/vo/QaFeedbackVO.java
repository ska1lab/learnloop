package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

@Data
public class QaFeedbackVO {

    private String rating;
    private String reasonCode;
    private String comment;
    private String updatedAt;
    private Integer version;
}
