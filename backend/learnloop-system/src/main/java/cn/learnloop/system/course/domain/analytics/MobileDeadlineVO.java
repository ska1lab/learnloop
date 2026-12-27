package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

/**
 * H5 学生本人已到期必做任务比例：四项比例共用同一到期人次 {@code denominator}。
 * <p>仅本人数据，不返回逾期人数或任何课程聚合。</p>
 */
@Data
public class MobileDeadlineVO {

    private long denominator;

    private AnalyticsRatioVO onTime;

    private AnalyticsRatioVO overdueCompleted;

    private AnalyticsRatioVO overdueIncomplete;

    private AnalyticsRatioVO dueCompleted;
}
