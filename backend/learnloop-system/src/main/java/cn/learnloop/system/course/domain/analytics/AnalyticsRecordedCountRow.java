package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

/**
 * 历史学生在已发布任务上的已记录分配/完成数（不参与当前统计）。
 */
@Data
public class AnalyticsRecordedCountRow {

    private Long studentId;

    private Long recordedTaskCount;

    private Long recordedCompletedCount;
}
