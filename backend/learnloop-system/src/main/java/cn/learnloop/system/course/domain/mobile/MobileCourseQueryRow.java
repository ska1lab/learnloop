package cn.learnloop.system.course.domain.mobile;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Mobile 学生端课程查询内部投影行。
 */
@Data
public class MobileCourseQueryRow {

    private Long id;

    private String courseNo;

    private String name;

    private String className;

    private Integer academicYear;

    private String term;

    private String coverKey;

    private String description;

    private String objective;

    private LocalDate startDate;

    private LocalDate endDate;

    private String status;

    private LocalDateTime openedAt;

    private LocalDateTime archivedAt;

    private Long ownerUserId;

    private String ownerUsername;

    private String ownerRealName;

    private LocalDateTime joinedAt;

    private LocalDateTime updateTime;
}
