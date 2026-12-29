package cn.learnloop.system.course.service.task;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;

import java.math.BigDecimal;

/**
 * M4 MVP-02 作业提交与人工评价纯规则。
 */
public final class CourseTaskEvaluationRules {

    public static final int MAX_CONTENT_LENGTH = 5000;
    public static final int MAX_FEEDBACK_LENGTH = 5000;
    public static final int MIN_SCORE = 0;
    public static final int MAX_SCORE = 100;

    private CourseTaskEvaluationRules() {
    }

    public static String normalizeSubmissionContent(String raw) {
        String normalized = raw == null ? "" : raw.strip();
        if (normalized.isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "作答内容不能为空");
        }
        if (normalized.length() > MAX_CONTENT_LENGTH) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                    "作答内容不能超过 " + MAX_CONTENT_LENGTH + " 个字符");
        }
        return normalized;
    }

    public static int normalizeScore(Number raw) {
        if (raw == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "分数须为 0 到 100 之间的整数");
        }
        BigDecimal value = toBigDecimal(raw);
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() > 0
                || stripped.compareTo(BigDecimal.valueOf(MIN_SCORE)) < 0
                || stripped.compareTo(BigDecimal.valueOf(MAX_SCORE)) > 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "分数须为 0 到 100 之间的整数");
        }
        return stripped.intValueExact();
    }

    public static int normalizeVersion(Number raw) {
        if (raw == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "版本号必须为正整数");
        }
        BigDecimal value = toBigDecimal(raw);
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() > 0 || stripped.compareTo(BigDecimal.ONE) < 0
                || stripped.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "版本号必须为正整数");
        }
        return stripped.intValueExact();
    }

    private static BigDecimal toBigDecimal(Number raw) {
        if (raw instanceof BigDecimal decimal) {
            return decimal;
        }
        if (raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            return BigDecimal.valueOf(raw.longValue());
        }
        try {
            return new BigDecimal(raw.toString());
        } catch (NumberFormatException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "数值格式不正确");
        }
    }

    public static String normalizeFeedback(String raw) {
        String normalized = raw == null ? "" : raw.strip();
        if (normalized.isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "评价反馈不能为空");
        }
        if (normalized.length() > MAX_FEEDBACK_LENGTH) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                    "评价反馈不能超过 " + MAX_FEEDBACK_LENGTH + " 个字符");
        }
        return normalized;
    }
}
