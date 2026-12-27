package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 北京时间自然日完成趋势（教师课程级或学生本人）。
 * <p>只统计当前有效完成记录（{@code completed=true}）的当前完成日期：
 * 含必做与选做，不含历史补学、撤回任务或已退出当前统计的学生；撤销后原日期不再计数，
 * 再次完成只计新完成日期所在北京自然日。区间内无完成日期补 0。</p>
 */
@Data
public class AnalyticsTrendVO {

    private AnalyticsMetaVO meta;

    private String courseId;

    /** RANGE（7/14/30 预设）或 CUSTOM（from/to 自定义闭区间） */
    private String mode;

    /** 预设天数 7/14/30；自定义区间时为 null */
    private Integer presetDays;

    /** 北京时间起始日期（含），YYYY-MM-DD */
    private String from;

    /** 北京时间结束日期（含），YYYY-MM-DD */
    private String to;

    private long totalCompletedCount;

    private List<DayItem> items = new ArrayList<>();

    @Data
    public static class DayItem {

        /** 北京时间自然日，YYYY-MM-DD */
        private String date;

        /** 该北京自然日 [00:00, 次日 00:00) 内当前有效完成人次 */
        private long completedCount;
    }
}
