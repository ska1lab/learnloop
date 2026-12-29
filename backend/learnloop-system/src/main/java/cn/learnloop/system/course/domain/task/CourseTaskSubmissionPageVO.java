package cn.learnloop.system.course.domain.task;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师逐份批改列表分页结果。
 */
@Data
public class CourseTaskSubmissionPageVO {

    private String courseId;
    private String taskId;
    private String title;
    private String completionMode;
    private String taskStatus;
    private boolean readOnly;
    private long assignedCount;
    private long unsubmittedCount;
    private long submittedCount;
    private long evaluatedCount;
    private long total;
    private int pageNo;
    private int pageSize;
    private List<CourseTaskSubmissionListItemVO> items = new ArrayList<>();
}
