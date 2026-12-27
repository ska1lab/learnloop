package cn.learnloop.system.ai.material.domain.enums;

/**
 * 课程资料分类（与 V025 chk_course_material_category 一致）。
 */
public enum MaterialCategory {
    COURSEWARE,
    HANDOUT,
    LAB_GUIDE,
    EXERCISES,
    REFERENCE,
    OTHER;

    public static MaterialCategory fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        for (MaterialCategory value : values()) {
            if (value.name().equals(raw.strip())) {
                return value;
            }
        }
        return null;
    }
}
