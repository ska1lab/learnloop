package cn.learnloop.system.ai.monitoring.domain.vo;

import lombok.Data;

@Data
public class AiPurposeStatsVO {

    private String purpose;
    private long totalCalls;
    private long successCalls;
    private long failureCalls;
    private long totalRetries;
    private Double avgDurationMs;
    private Double p95DurationMs;
    private long reportedTokenCalls;
    private Long inputTokens;
    private Long outputTokens;
    private Long totalTokens;
}
