package cn.learnloop.system.ai.qa.domain.enums;

/**
 * 问答轮次执行状态。
 */
public enum QaExecutionStatus {
    PENDING,
    RETRIEVING,
    GENERATING,
    VALIDATING,
    COMPLETED,
    FAILED,
    CANCELLED,
    TIMED_OUT;

    public static QaExecutionStatus fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (QaExecutionStatus value : values()) {
            if (value.name().equals(code)) {
                return value;
            }
        }
        return null;
    }
}
