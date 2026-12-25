package cn.learnloop.system.course.domain.bo;

import cn.learnloop.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Web 教师授课列表分页查询参数（GET /api/web/courses）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CoursePageQueryBO extends PageParam {

    private String keyword;

    private Integer academicYear;

    /** FIRST / SECOND / SHORT */
    private String term;

    /** OWNER / COLLABORATOR */
    private String courseRole;

    /** PREPARING / ONGOING / ARCHIVED */
    private String status;
}
