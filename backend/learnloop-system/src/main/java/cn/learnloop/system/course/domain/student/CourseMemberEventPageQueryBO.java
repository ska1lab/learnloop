package cn.learnloop.system.course.domain.student;

import cn.learnloop.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 课程成员变更事件分页查询参数（GET /api/web/courses/{courseId}/member-events）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CourseMemberEventPageQueryBO extends PageParam {

    /** 可选：TEACHER / STUDENT */
    private String memberRole;

    /** 可选：CourseMemberEventType 名称 */
    private String eventType;
}
