package cn.learnloop.system.ai.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 模型配置不可变版本快照 {@code ai_model_config_version}。
 */
@Data
@TableName("ai_model_config_version")
public class AiModelConfigVersion {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long configId;

    private String modelType;

    private Integer versionNo;

    /** DRAFT / ACTIVE / SUPERSEDED / DISCARDED */
    private String status;

    private String provider;

    private String baseUrl;

    private String modelName;

    private String credentialCiphertext;

    private String credentialNonce;

    private String credentialKeyVersion;

    private String credentialMask;

    private Boolean credentialPresent;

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

    private Long embeddingSpaceId;

    /** NOT_TESTED / PASSED / FAILED */
    private String testStatus;

    private LocalDateTime testedAt;

    private Integer testDurationMs;

    private Integer observedDimensions;

    private String observedModel;

    private String testFailureCategory;

    private String creator;

    private LocalDateTime createTime;

    private String updater;

    private LocalDateTime updateTime;
}
