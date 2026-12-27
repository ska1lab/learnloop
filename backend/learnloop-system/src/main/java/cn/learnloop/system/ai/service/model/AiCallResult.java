package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;

/**
 * 单次统一封装的模型调用结果（不包含供应商原始响应或异常文本）。
 */
public record AiCallResult<T>(boolean success,
                              T value,
                              AiFailureCategory failureCategory,
                              String traceId,
                              int retryCount,
                              Integer httpStatus,
                              long durationMs,
                              Integer inputTokens,
                              Integer outputTokens,
                              Integer totalTokens,
                              AiModelType modelType,
                              Long configId,
                              Long configVersionId) {

    public static <T> AiCallResult<T> success(T value,
                                              String traceId,
                                              int retryCount,
                                              Integer httpStatus,
                                              long durationMs,
                                              AiCallOutput<T> output,
                                              AiModelType modelType,
                                              long configId,
                                              long configVersionId) {
        return new AiCallResult<>(true, value, null, traceId, retryCount, httpStatus, durationMs,
                output == null ? null : output.inputTokens(),
                output == null ? null : output.outputTokens(),
                output == null ? null : output.totalTokens(),
                modelType, configId, configVersionId);
    }

    public static <T> AiCallResult<T> failure(AiFailureCategory category,
                                              String traceId,
                                              int retryCount,
                                              Integer httpStatus,
                                              long durationMs,
                                              AiModelType modelType,
                                              Long configId,
                                              Long configVersionId) {
        return new AiCallResult<>(false, null, category, traceId, retryCount, httpStatus, durationMs,
                null, null, null, modelType, configId, configVersionId);
    }
}
