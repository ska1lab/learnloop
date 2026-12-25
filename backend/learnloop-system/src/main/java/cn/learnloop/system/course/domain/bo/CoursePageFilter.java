package cn.learnloop.system.course.domain.bo;

import lombok.Data;

/**
 * 传递给 MyBatis XML 的规范化课程分页筛选条件。
 */
@Data
public class CoursePageFilter {

    private Long actorUserId;

    /** 已转义并包裹 {@code %} 的 ILIKE 模式 */
    private String keywordPattern;

    private Integer academicYear;

    private String term;

    /** OWNER / COLLABORATOR */
    private String courseRole;

    /** PREPARING / ONGOING / ARCHIVED */
    private String status;
}
