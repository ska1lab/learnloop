package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

/**
 * 已到期必做任务的截止口径比例；四项比例共用同一到期人次的 {@code denominator}。
 */
@Data
public class AnalyticsDeadlineVO {

    private long denominator;

    private AnalyticsRatioVO onTime;

    private AnalyticsRatioVO overdueCompleted;

    private AnalyticsRatioVO overdueIncomplete;

    private AnalyticsRatioVO dueCompleted;

    /** 至少一项逾期未完成必做的学生去重数 */
    private long overdueStudentCount;
}
