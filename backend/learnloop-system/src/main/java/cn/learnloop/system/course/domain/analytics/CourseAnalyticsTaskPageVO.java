package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师任务分析分页视图（仅统计已发布任务，撤回任务不进入）。
 */
@Data
public class CourseAnalyticsTaskPageVO {

    private AnalyticsMetaVO meta;

    private long total;

    private int pageNo;

    private int pageSize;

    private long activeStudentCount;

    private long requiredTaskCount;

    private long optionalTaskCount;

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {

        private String taskId;

        private String title;

        private String taskType;

        private String requirement;

        /** 当前任务截止（延期后为最新值），UTC ISO-8601 */
        private String dueAt;

        private String publishedAt;

        /** 必做任务返回；选做任务为 null */
        private AnalyticsRatioVO requiredCompletion;

        /** 必做任务返回；选做任务为 null */
        private AnalyticsDeadlineVO deadlines;

        /** 选做任务返回（分母为当前有效学生数）；必做任务为 null */
        private AnalyticsRatioVO optionalParticipation;

        /** 该任务分配中属于当前学生历史补学、被排除出当前统计的人次 */
        private long historicalExcludedCount;
    }
}
