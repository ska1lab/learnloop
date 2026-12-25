package cn.learnloop.system.course.domain.vo;

import lombok.Data;

import java.time.LocalDate;

/**
 * 课程卡片视图（列表与教师工作台最近课程共用）。
 */
@Data
public class CourseCardVO {

    private String id;

    private String courseNo;

    private String name;

    private String className;

    private Integer academicYear;

    private String term;

    private String coverKey;

    private LocalDate startDate;

    private LocalDate endDate;

    private CourseOwnerVO owner;

    private String status;

    private Integer version;

    /** OWNER / COLLABORATOR */
    private String myCourseRole;

    private long studentCount;

    private long teacherCount;

    /** READY_TO_OPEN / PAST_END_DATE / null */
    private String dateReminder;

    private CourseAllowedActionsVO allowedActions;

    /** UTC ISO-8601 字符串 */
    private String updateTime;
}
