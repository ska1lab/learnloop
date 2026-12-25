package cn.learnloop.system.course.domain.enums;

/**
 * 课程列表与卡片中的教师身份筛选/展示枚举。
 */
public enum CourseRoleFilter {
    OWNER,
    COLLABORATOR;

    public static CourseRoleFilter fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.strip();
        for (CourseRoleFilter role : values()) {
            if (role.name().equals(normalized)) {
                return role;
            }
        }
        return null;
    }
}
