package cn.learnloop.system.ai.monitoring.domain.vo;

import lombok.Data;

@Data
public class AiTokenUsageVO {

    private boolean usageProvided;
    private long totalCalls;
    private long reportedCalls;
    private long missingCalls;
    private Long inputTokens;
    private Long outputTokens;
    private Long totalTokens;
}
