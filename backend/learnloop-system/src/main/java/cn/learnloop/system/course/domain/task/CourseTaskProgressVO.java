package cn.learnloop.system.course.domain.task;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师只读任务进度视图（任务汇总 + 分页学生进度事实）。
 */
@Data
public class CourseTaskProgressVO {

    private String taskId;

    private String courseId;

    private String courseName;

    private String className;

    private String courseStatus;

    private String title;

    private String taskType;

    private String priority;

    private String requirement;

    private String completionMode;

    private String status;

    /** 当前任务截止时间（UTC ISO-8601）；延期后为最新值 */
    private String dueAt;

    /** 撤回时间（UTC ISO-8601） */
    private String withdrawnAt;

    private int taskVersion;

    /** 已撤回或已归档课程只读追溯 */
    private boolean readOnly;

    private int assignedCount;

    private int completedCount;

    private int incompleteCount;

    private int viewedCount;

    private long total;

    private int pageNo;

    private int pageSize;

    private List<CourseTaskProgressItemVO> items = new ArrayList<>();
}
