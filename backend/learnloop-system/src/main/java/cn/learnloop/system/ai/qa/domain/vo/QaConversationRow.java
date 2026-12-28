package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class QaConversationRow {

    private Long id;
    private Long courseId;
    private Long userId;
    private String title;
    private String scopeType;
    private Long scopeKnowledgePointId;
    private Integer turnCount;
    private LocalDateTime lastTurnAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
