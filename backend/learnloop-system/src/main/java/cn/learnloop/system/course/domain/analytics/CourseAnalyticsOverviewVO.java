package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师课程学情概览（LIVE）。
 */
@Data
public class CourseAnalyticsOverviewVO {

    private AnalyticsMetaVO meta;

    private String courseId;

    private String courseName;

    private String className;

    private String courseStatus;

    private long activeStudentCount;

    private long publishedTaskCount;

    private long requiredTaskCount;

    private long optionalTaskCount;

    private AnalyticsRatioVO requiredCompletion;

    private AnalyticsDeadlineVO deadlines;

    private AnalyticsStatusDistributionVO statusDistribution;

    /** 完成率较低且分母大于 0 的必做任务，按完成率升序、taskId 升序，最多 5 项 */
    private List<LowCompletionTask> lowCompletionTasks = new ArrayList<>();

    @Data
    public static class LowCompletionTask {

        private String taskId;

        private String title;

        private AnalyticsRatioVO requiredCompletion;
    }
}
