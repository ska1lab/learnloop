package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

/**
 * 全部有效必做人次的五类互斥状态分布，合计等于必做分母。
 */
@Data
public class AnalyticsStatusDistributionVO {

    private long pendingIncomplete;

    private long onTimeCompleted;

    private long overdueCompleted;

    private long overdueIncomplete;

    private long noDueCompleted;
}
