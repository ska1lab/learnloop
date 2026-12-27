package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 快照头中的课程概览冻结摘要（JSONB）。
 * <p>空课程也写入合法摘要：分母为 0 的比率 percent 为 null，所有计数为 0。</p>
 */
@Data
public class AnalyticsSnapshotSummary {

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

    private List<CourseAnalyticsOverviewVO.LowCompletionTask> lowCompletionTasks = new ArrayList<>();
}
