package cn.learnloop.system.course.domain.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 课程详情视图（GET /api/web/courses/{courseId} 及生命周期写接口返回）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CourseDetailVO extends CourseCardVO {

    private String description;

    private String objective;

    /** UTC ISO-8601 字符串 */
    private String openedAt;

    /** UTC ISO-8601 字符串 */
    private String archivedAt;

    /** UTC ISO-8601 字符串 */
    private String createTime;

    private List<CourseLifecycleRecordVO> lifecycleHistory;
}
