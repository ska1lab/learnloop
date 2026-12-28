package cn.learnloop.system.ai.qa.domain.enums;

/**
 * 问答会话固定检索范围类型：全课、1–5 份同课资料、同课单个知识点。
 */
public enum QaScopeType {
    ALL_COURSE,
    MATERIALS,
    KNOWLEDGE_POINT;

    public static QaScopeType fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (QaScopeType value : values()) {
            if (value.name().equals(code)) {
                return value;
            }
        }
        return null;
    }
}
