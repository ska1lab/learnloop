package cn.learnloop.system.ai.qa.support;

import cn.learnloop.system.ai.qa.domain.enums.QaBusinessResult;
import cn.learnloop.system.ai.qa.domain.enums.QaExecutionStatus;
import cn.learnloop.system.ai.qa.domain.enums.QaFeedbackRating;
import cn.learnloop.system.ai.qa.domain.enums.QaFeedbackReason;

import java.util.Set;

/**
 * 问答本人反馈资格与参数校验纯规则。
 */
public final class QaFeedbackRules {

    public static final int MAX_COMMENT_LENGTH = 300;

    private static final Set<String> ELIGIBLE_RESULTS = Set.of(
            QaBusinessResult.ANSWERED.name(),
            QaBusinessResult.PARTIALLY_ANSWERED.name(),
            QaBusinessResult.INSUFFICIENT_EVIDENCE.name());

    private QaFeedbackRules() {
    }

    public record ValidationResult(boolean valid,
                                   QaFeedbackRating rating,
                                   QaFeedbackReason reason,
                                   String comment,
                                   String errorMessage) {
        public static ValidationResult ok(QaFeedbackRating rating, QaFeedbackReason reason, String comment) {
            return new ValidationResult(true, rating, reason, comment, null);
        }

        public static ValidationResult invalid(String message) {
            return new ValidationResult(false, null, null, null, message);
        }
    }

    public static boolean isEligibleTurn(String executionStatus, String businessResult, boolean protectedContent) {
        if (protectedContent) {
            return false;
        }
        return QaExecutionStatus.COMPLETED.name().equals(executionStatus)
                && businessResult != null
                && ELIGIBLE_RESULTS.contains(businessResult);
    }

    public static ValidationResult validate(String ratingCode, String reasonCode, String commentRaw) {
        QaFeedbackRating rating = QaFeedbackRating.fromCode(ratingCode);
        if (rating == null) {
            return ValidationResult.invalid("评价类型仅支持 HELPFUL 或 UNHELPFUL");
        }
        String normalizedReason = (reasonCode == null || reasonCode.strip().isEmpty()) ? null : reasonCode.strip();
        QaFeedbackReason reason = null;
        if (rating == QaFeedbackRating.HELPFUL) {
            if (normalizedReason != null) {
                return ValidationResult.invalid("有帮助评价不能携带负面原因");
            }
        } else {
            reason = QaFeedbackReason.fromCode(normalizedReason);
            if (reason == null) {
                return ValidationResult.invalid("无帮助评价必须选择有效的负面原因");
            }
        }
        String comment = commentRaw == null ? null : commentRaw.strip();
        if (comment != null && comment.isEmpty()) {
            comment = null;
        }
        if (comment != null && comment.length() > MAX_COMMENT_LENGTH) {
            return ValidationResult.invalid("反馈说明不能超过 300 个字符");
        }
        return ValidationResult.ok(rating, reason, comment);
    }
}
