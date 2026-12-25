package cn.learnloop.system.course.domain.student;

import cn.learnloop.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 课程成员分页查询参数（GET /api/web/courses/{courseId}/members）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CourseMemberPageQueryBO extends PageParam {

    /** TEACHER / STUDENT */
    private String memberRole;

    /** ACTIVE / LEFT / REMOVED */
    private String memberStatus;

    private String className;

    private String keyword;
}
