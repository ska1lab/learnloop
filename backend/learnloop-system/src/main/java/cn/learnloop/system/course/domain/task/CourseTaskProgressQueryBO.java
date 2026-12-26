package cn.learnloop.system.course.domain.task;

import cn.learnloop.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 教师查看任务进度分页筛选参数（GET /api/web/courses/{courseId}/tasks/{taskId}/progress）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CourseTaskProgressQueryBO extends PageParam {

    /** COMPLETED / INCOMPLETE（可选） */
    private String completion;

    /** REQUIRED / OPTIONAL / HISTORICAL（可选） */
    private String scope;
}
