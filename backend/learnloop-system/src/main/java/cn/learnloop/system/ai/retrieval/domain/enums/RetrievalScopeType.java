package cn.learnloop.system.ai.retrieval.domain.enums;

public enum RetrievalScopeType {
    ALL_COURSE,
    MATERIALS,
    KNOWLEDGE_POINT;

    public static RetrievalScopeType fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (RetrievalScopeType value : values()) {
            if (value.name().equals(code)) {
                return value;
            }
        }
        return null;
    }
}
