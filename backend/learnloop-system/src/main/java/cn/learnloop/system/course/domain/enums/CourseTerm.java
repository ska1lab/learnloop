package cn.learnloop.system.course.domain.enums;

/**
 * 课程学期枚举（对应 V007 chk_course_term）。
 */
public enum CourseTerm {
    FIRST,
    SECOND,
    SHORT;

    public static CourseTerm fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.strip();
        for (CourseTerm term : values()) {
            if (term.name().equals(normalized)) {
                return term;
            }
        }
        return null;
    }
}
