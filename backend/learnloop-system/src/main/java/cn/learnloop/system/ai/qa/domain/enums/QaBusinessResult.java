package cn.learnloop.system.ai.qa.domain.enums;

/**
 * 问答完成后的业务判定结果（M3-E07）。
 */
public enum QaBusinessResult {
    ANSWERED,
    PARTIALLY_ANSWERED,
    INSUFFICIENT_EVIDENCE,
    NO_AVAILABLE_MATERIAL,
    INDEX_NOT_READY,
    INDEX_REBUILD_REQUIRED,
    EVIDENCE_CHANGED,
    MODEL_UNAVAILABLE;

    public static QaBusinessResult fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (QaBusinessResult value : values()) {
            if (value.name().equals(code)) {
                return value;
            }
        }
        return null;
    }
}
