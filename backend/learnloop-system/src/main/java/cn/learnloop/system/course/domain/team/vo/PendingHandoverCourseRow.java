package cn.learnloop.system.course.domain.team.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 待异常交接课程数据库查询行（内部使用）。
 */
@Data
public class PendingHandoverCourseRow {

    private Long courseId;

    private String courseNo;

    private String name;

    private String className;

    private Integer academicYear;

    private String term;

    private String status;

    private Integer version;

    private Long ownerUserId;

    private String ownerUsername;

    private String ownerRealName;

    private String ownerStatus;

    private LocalDateTime archivedAt;
}
