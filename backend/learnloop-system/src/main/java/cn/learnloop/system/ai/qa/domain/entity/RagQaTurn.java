package cn.learnloop.system.ai.qa.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class RagQaTurn {

    private Long id;
    private Long courseId;
    private Long conversationId;
    private Long userId;
    private String requestKey;
    private String requestHash;
    private String question;
    private String executionStatus;
    private String businessResult;
    private String failureCode;
    private String failureReason;
    private String answerText;
    private LocalDateTime acceptedAt;
    private LocalDateTime startedAt;
    private LocalDateTime generationStartedAt;
    private LocalDateTime completedAt;
    private LocalDateTime deadlineAt;
    private Long authSessionId;
    private String workerInstance;
    private LocalDateTime leaseExpiresAt;
    private Long embeddingSpaceId;
    private Double threshold;
    private Double topSimilarity;
    private Integer retrievalMs;
    private Integer generationMs;
    private Long modelConfigId;
    private Long modelVersionId;
    private Integer inputTokens;
    private Integer outputTokens;
    private Integer totalTokens;
    private Boolean repairUsed;
    private Integer version;
    private String creator;
    private LocalDateTime createTime;
    private String updater;
    private LocalDateTime updateTime;
}
