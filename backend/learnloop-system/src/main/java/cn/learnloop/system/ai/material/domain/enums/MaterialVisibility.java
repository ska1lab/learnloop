package cn.learnloop.system.ai.material.domain.enums;

/**
 * 资料可见性：默认仅教师可见，ALL_COURSE 表示可向全课学生开放（仍受当前版本与隐藏内容确认守卫约束）。
 */
public enum MaterialVisibility {
    TEACHER_ONLY,
    ALL_COURSE;

    public static MaterialVisibility fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        for (MaterialVisibility value : values()) {
            if (value.name().equals(raw.strip())) {
                return value;
            }
        }
        return null;
    }
}
