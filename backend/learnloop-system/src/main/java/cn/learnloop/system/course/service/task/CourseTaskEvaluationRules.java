package cn.learnloop.system.course.service.task;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;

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

    public static int normalizeScore(Integer raw) {
        if (raw == null || raw < MIN_SCORE || raw > MAX_SCORE) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "分数须为 0 到 100 之间的整数");
        }
        return raw;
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
