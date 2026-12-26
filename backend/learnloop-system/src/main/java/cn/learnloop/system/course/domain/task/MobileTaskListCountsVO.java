package cn.learnloop.system.course.domain.task;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mobile 学生端课程任务列表各范围总数与未完成数（筛选前统计）。
 */
@Data
@NoArgsConstructor
public class MobileTaskListCountsVO {

    private int requiredTotal;

    private int requiredIncomplete;

    private int optionalTotal;

    private int optionalIncomplete;

    private int historicalTotal;

    private int historicalIncomplete;
}
