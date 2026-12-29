package cn.learnloop.system.ai.qa.domain.enums;

import java.util.Locale;

/**
 * 问答轮次本人反馈评价。
 */
public enum QaFeedbackRating {
    HELPFUL,
    UNHELPFUL;

    public static QaFeedbackRating fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.strip().toUpperCase(Locale.ROOT);
        for (QaFeedbackRating value : values()) {
            if (value.name().equals(normalized)) {
                return value;
            }
        }
        return null;
    }
}
