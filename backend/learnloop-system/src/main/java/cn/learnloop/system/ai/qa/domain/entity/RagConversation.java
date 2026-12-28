package cn.learnloop.system.ai.qa.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class RagConversation {

    private Long id;
    private Long courseId;
    private Long userId;
    private String title;
    private String scopeType;
    private Long scopeKnowledgePointId;
    private Integer turnCount;
    private LocalDateTime lastTurnAt;
    private Boolean deleted;
    private LocalDateTime deletedAt;
    private LocalDateTime purgedAt;
    private Integer version;
    private String creator;
    private LocalDateTime createTime;
    private String updater;
    private LocalDateTime updateTime;
}
