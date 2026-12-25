package cn.learnloop.system.course.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * MyBatis 联合查询行对象（课程 + 负责人 + 有效成员计数）。
 */
@Data
public class CourseQueryRow {

    private Long id;

    private String courseNo;

    private String name;

    private String className;

    private Integer academicYear;

    private String term;

    private String description;

    private String objective;

    private String coverKey;

    private LocalDate startDate;

    private LocalDate endDate;

    private Long ownerUserId;

    private String ownerUsername;

    private String ownerRealName;

    private String status;

    private LocalDateTime openedAt;

    private LocalDateTime archivedAt;

    private String lifecycleHistory;

    private Integer version;

    private long studentCount;

    private long teacherCount;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
