package cn.learnloop.system.course.domain.task;

import cn.learnloop.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 课程教学任务列表分页筛选参数。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CourseTaskPageQueryBO extends PageParam {

    private String status;

    private String taskType;

    private String requirement;

    private String keyword;

    private String pointId;

    /** UTC ISO-8601 截止区间起点（含） */
    private String dueFrom;

    /** UTC ISO-8601 截止区间终点（含） */
    private String dueTo;
}
