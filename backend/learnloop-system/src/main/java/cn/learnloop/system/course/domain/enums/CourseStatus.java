package cn.learnloop.system.course.domain.enums;

/**
 * 课程生命周期状态（对应 V007 chk_course_status）。
 */
public enum CourseStatus {
    PREPARING,
    ONGOING,
    ARCHIVED;

    public static CourseStatus fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.strip();
        for (CourseStatus status : values()) {
            if (status.name().equals(normalized)) {
                return status;
            }
        }
        return null;
    }
}
