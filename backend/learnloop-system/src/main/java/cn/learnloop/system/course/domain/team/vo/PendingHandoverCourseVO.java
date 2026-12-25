package cn.learnloop.system.course.domain.team.vo;

import lombok.Data;

/**
 * 独立管理员待异常交接课程最少信息视图（不含简介、目标、成员数或任何教学数据）。
 */
@Data
public class PendingHandoverCourseVO {

    private String courseId;

    private String courseNo;

    private String name;

    private String className;

    private Integer academicYear;

    private String term;

    /** PREPARING / ONGOING / ARCHIVED */
    private String status;

    private Integer version;

    private String ownerUserId;

    private String ownerUsername;

    private String ownerRealName;

    /** DISABLED */
    private String ownerStatus;

    /** UTC ISO-8601（仅已归档课程非空） */
    private String archivedAt;
}
