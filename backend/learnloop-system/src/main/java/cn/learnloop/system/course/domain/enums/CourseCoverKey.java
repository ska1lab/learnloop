package cn.learnloop.system.course.domain.enums;

import java.util.Set;

/**
 * 课程预设封面键白名单。
 */
public final class CourseCoverKey {

    public static final String DEFAULT = "preset-emerald";

    public static final Set<String> WHITELIST = Set.of(
            "preset-emerald",
            "preset-ocean",
            "preset-amber",
            "preset-indigo",
            "preset-rose",
            "preset-slate"
    );

    private CourseCoverKey() {
    }

    public static boolean isValid(String key) {
        return key != null && WHITELIST.contains(key);
    }

    public static String resolveOrDefault(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT;
        }
        return raw.strip();
    }
}
