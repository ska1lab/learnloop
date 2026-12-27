package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 学情比例：始终同时保留原始人次分子、分母与展示百分比。
 * <p>分母为 0 时 {@code percent} 为 {@code null}，表示“暂无数据”，不等于 0%。</p>
 */
@Data
public class AnalyticsRatioVO {

    private long numerator;

    private long denominator;

    /** 0–100，一位小数，HALF_UP；分母为 0 时为 null */
    private BigDecimal percent;
}
