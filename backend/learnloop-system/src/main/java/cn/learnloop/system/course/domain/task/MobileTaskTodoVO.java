package cn.learnloop.system.course.domain.task;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * Mobile 学生端首页待办视图：仅进行中课程的未完成个人必做/选做任务。
 */
@Data
@NoArgsConstructor
public class MobileTaskTodoVO {

    private long ongoingCourseCount;

    private int pendingCount;

    private int overdueRequiredCount;

    private List<MobileTaskSummaryVO> requiredTasks = new ArrayList<>();

    private List<MobileTaskSummaryVO> optionalTasks = new ArrayList<>();
}
