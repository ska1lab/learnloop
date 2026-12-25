package cn.learnloop.system.course.domain.mobile;

import cn.learnloop.system.course.domain.vo.CourseOwnerVO;
import lombok.Data;

/**
 * Mobile 学生端课程卡片视图（不含其他学生名单及人数隐私信息）。
 */
@Data
public class MobileCourseCardVO {

    private String id;

    private String courseNo;

    private String name;

    private String className;

    private Integer academicYear;

    private String term;

    private String coverKey;

    private String startDate;

    private String endDate;

    /** ONGOING / ARCHIVED */
    private String status;

    private CourseOwnerVO owner;

    private String joinedAt;

    private String updateTime;
}
