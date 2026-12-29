package cn.learnloop.system.course.domain.enums;

import java.util.Locale;

/**
 * 任务完成方式：既有自主标记与 M4 单次文本提交作业。
 */
public enum TaskCompletionMode {
    SELF_MARK,
    SUBMISSION;

    public static TaskCompletionMode fromCode(String raw) {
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
