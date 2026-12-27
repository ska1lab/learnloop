package cn.learnloop.system.ai.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 模型配置版本摘要（仅掩码凭据，绝不返回密文、nonce、密钥版本或明文）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiModelVersionVO {

    private String id;
    private Integer versionNo;
    private String status;
    private String provider;
    private String baseUrl;
    private String modelName;
    private Boolean credentialPresent;
    private String credentialMask;
    private Integer timeoutMs;
    private Integer maxRetries;

    private Double temperature;
    private Integer maxOutputTokens;
    private Integer contextWindow;
    private Boolean streamEnabled;
    private String reasoningCompat;

    private Integer dimensions;
    private Integer maxInputLength;
    private Integer maxBatchSize;
    private Boolean outputDimensionsEnabled;
    private String inputProcessingVersion;
    private String embeddingSpaceId;

    private String testStatus;
    private String testedAt;
    private Integer testDurationMs;
    private Integer observedDimensions;
    private String observedModel;
    private String testFailureCategory;

    private String creator;
    private String createTime;
    private String updater;
    private String updateTime;
}
