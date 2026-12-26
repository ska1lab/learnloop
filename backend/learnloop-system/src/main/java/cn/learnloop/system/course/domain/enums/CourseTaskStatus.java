package cn.learnloop.system.course.domain.enums;

import java.util.Locale;

public enum CourseTaskStatus {
    DRAFT, PUBLISHED, WITHDRAWN;

    public static CourseTaskStatus fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
