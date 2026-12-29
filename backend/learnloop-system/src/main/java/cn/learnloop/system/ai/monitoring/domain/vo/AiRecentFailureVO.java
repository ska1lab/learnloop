package cn.learnloop.system.ai.monitoring.domain.vo;

import lombok.Data;

@Data
public class AiRecentFailureVO {

    private String purpose;
    private String modelType;
    private String configId;
    private String failureCategory;
    private Integer httpStatus;
    private Integer retryCount;
    private Integer durationMs;
    private String traceId;
    private String startedAt;
}
