package cn.learnloop.system.ai.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 连通性测试结果（同时作为幂等重放返回体；不含探针正文、原始响应或凭据）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiModelTestResultVO {

    private String configId;
    private Integer versionNo;
    private String testStatus;
    private String failureCategory;
    private Long durationMs;
    private String observedModel;
    private Integer observedDimensions;
    private Integer retryCount;
    private Integer httpStatus;
    private String traceId;
}
