package cn.learnloop.system.ai.qa.support;

import cn.learnloop.system.ai.qa.domain.enums.QaFeedbackReason;
import cn.learnloop.system.ai.qa.domain.vo.CourseQaQualityVO;
import cn.learnloop.system.ai.qa.domain.vo.QaUnhelpfulReasonCountVO;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 课程问答质量指标与双隐私阈值计算（严格对齐 ADR-0019）。
 */
public final class QaQualityCalculator {

    public static final int PRIVACY_MIN_STUDENTS = 5;

    private QaQualityCalculator() {
    }

    public static CourseQaQualityVO build(String preset,
                                          String fromDate,
                                          String toDate,
                                          long participatingStudentCount,
                                          long effectiveTurnCount,
                                          long answeredCount,
                                          long partiallyAnsweredCount,
                                          long refusalCount,
                                          long feedbackStudentCount,
                                          long feedbackCount,
                                          long helpfulCount,
                                          long unhelpfulCount,
                                          Map<String, Long> reasonCounts) {
        CourseQaQualityVO vo = new CourseQaQualityVO();
        vo.setPreset(preset);
        vo.setFromDate(fromDate);
        vo.setToDate(toDate);
        vo.setPrivacyThreshold(PRIVACY_MIN_STUDENTS);

        vo.setParticipatingStudentCount(participatingStudentCount);
        vo.setEffectiveTurnCount(effectiveTurnCount);
        boolean qaVisible = effectiveTurnCount > 0 && participatingStudentCount >= PRIVACY_MIN_STUDENTS;
        vo.setQaBreakdownVisible(qaVisible);
        vo.setQaPrivacySuppressed(effectiveTurnCount > 0 && participatingStudentCount < PRIVACY_MIN_STUDENTS);
        if (qaVisible) {
            vo.setAnsweredCount(answeredCount);
            vo.setPartiallyAnsweredCount(partiallyAnsweredCount);
            vo.setRefusalCount(refusalCount);
            vo.setAnsweredRate(ratio(answeredCount, effectiveTurnCount));
            vo.setPartiallyAnsweredRate(ratio(partiallyAnsweredCount, effectiveTurnCount));
            vo.setRefusalRate(ratio(refusalCount, effectiveTurnCount));
        }

        vo.setFeedbackStudentCount(feedbackStudentCount);
        vo.setFeedbackCount(feedbackCount);
        boolean feedbackVisible = feedbackCount > 0 && feedbackStudentCount >= PRIVACY_MIN_STUDENTS;
        vo.setFeedbackBreakdownVisible(feedbackVisible);
        vo.setFeedbackPrivacySuppressed(feedbackCount > 0 && feedbackStudentCount < PRIVACY_MIN_STUDENTS);
        if (feedbackVisible) {
            vo.setHelpfulCount(helpfulCount);
            vo.setUnhelpfulCount(unhelpfulCount);
            vo.setHelpfulRate(ratio(helpfulCount, feedbackCount));
            vo.setFeedbackParticipationRate(effectiveTurnCount > 0 ? ratio(feedbackCount, effectiveTurnCount) : null);
            List<QaUnhelpfulReasonCountVO> reasons = new ArrayList<>();
            Map<String, Long> safeReasons = reasonCounts == null ? Map.of() : reasonCounts;
            for (QaFeedbackReason reason : QaFeedbackReason.values()) {
                reasons.add(new QaUnhelpfulReasonCountVO(
                        reason.name(),
                        reason.getLabel(),
                        safeReasons.getOrDefault(reason.name(), 0L)));
            }
            vo.setUnhelpfulReasons(reasons);
        }
        return vo;
    }

    private static double ratio(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return (double) numerator / (double) denominator;
    }
}
