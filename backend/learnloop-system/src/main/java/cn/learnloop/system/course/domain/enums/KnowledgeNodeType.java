package cn.learnloop.system.course.domain.enums;

/**
 * 课程目录节点类型：CHAPTER（章节）与 POINT（叶子知识点）。
 */
public enum KnowledgeNodeType {
    CHAPTER,
    POINT;

    public static KnowledgeNodeType fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (KnowledgeNodeType value : values()) {
            if (value.name().equals(code)) {
                return value;
            }
        }
        return null;
    }
}
