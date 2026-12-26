package cn.learnloop.system.course.domain.enums;

/**
 * 知识点难度等级（未填写时为 null 表示未知）。
 */
public enum KnowledgeDifficulty {
    BASIC,
    INTERMEDIATE,
    CHALLENGE;

    public static KnowledgeDifficulty fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (KnowledgeDifficulty value : values()) {
            if (value.name().equals(code)) {
                return value;
            }
        }
        return null;
    }
}
