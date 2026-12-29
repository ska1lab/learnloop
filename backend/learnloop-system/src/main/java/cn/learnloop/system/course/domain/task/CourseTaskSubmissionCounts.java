package cn.learnloop.system.course.domain.task;

import lombok.Data;

/**
 * 作业提交状态计数（按学生互斥）。
 */
@Data
public class CourseTaskSubmissionCounts {

    private long assignedCount;

    private long unsubmittedCount;

    private long submittedCount;

    private long evaluatedCount;
}
