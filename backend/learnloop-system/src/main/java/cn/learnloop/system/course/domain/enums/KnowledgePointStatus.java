package cn.learnloop.system.course.domain.enums;

/**
 * 知识点状态：ACTIVE（正常使用）、ARCHIVED（已停用，保留历史关联但禁止新增关联）。
 */
public enum KnowledgePointStatus {
    ACTIVE,
    ARCHIVED;

    public static KnowledgePointStatus fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (KnowledgePointStatus value : values()) {
            if (value.name().equals(code)) {
                return value;
            }
        }
        return null;
    }
}
