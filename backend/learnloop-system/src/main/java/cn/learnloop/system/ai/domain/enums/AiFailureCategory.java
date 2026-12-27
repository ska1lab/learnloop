package cn.learnloop.system.ai.domain.enums;

/**
 * 脱敏后的模型调用失败分类（对外仅暴露有限枚举，不包含供应商原始响应或异常文本）。
 */
public enum AiFailureCategory {
    CONNECTION,
    TIMEOUT,
    RATE_LIMITED,
    AUTHENTICATION,
    INVALID_REQUEST,
    SERVER_ERROR,
    MALFORMED_RESPONSE,
    DIMENSION_MISMATCH,
    OUTBOUND_BLOCKED,
    REDIRECT_BLOCKED,
    CANCELLED,
    CREDENTIAL_UNAVAILABLE,
    MODEL_UNAVAILABLE,
    UNKNOWN
}
