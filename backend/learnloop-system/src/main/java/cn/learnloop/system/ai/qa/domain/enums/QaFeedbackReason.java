package cn.learnloop.system.ai.qa.domain.enums;

import java.util.Locale;

/**
 * 问答负面反馈原因分类（7 项）。
 */
public enum QaFeedbackReason {
    INACCURATE("回答不准确"),
    INCOMPLETE("回答不完整"),
    CITATION_MISMATCH("引用与答案不符"),
    LOCATION_INACCURATE("引用位置不准确"),
    MISUNDERSTOOD("没有理解问题"),
    FALSE_REFUSAL("本应可以回答却拒答"),
    OTHER("其他");

    private final String label;

    QaFeedbackReason(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static QaFeedbackReason fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.strip().toUpperCase(Locale.ROOT);
        for (QaFeedbackReason value : values()) {
            if (value.name().equals(normalized)) {
                return value;
            }
        }
        return null;
    }
}
