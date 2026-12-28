package cn.learnloop.system.ai.qa.domain.entity;

import lombok.Data;

@Data
public class RagQaTurnHistory {

    private Long courseId;
    private Long conversationId;
    private Long turnId;
    private Long historyTurnId;
    private Integer position;
}
