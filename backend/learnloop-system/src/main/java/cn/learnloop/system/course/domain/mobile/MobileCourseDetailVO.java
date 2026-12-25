package cn.learnloop.system.course.domain.mobile;

import cn.learnloop.system.course.domain.vo.CourseOwnerVO;
import lombok.Data;

import java.util.List;

/**
 * Mobile 学生端课程详情视图（展示教师团队，严禁返回其他学生名单）。
 */
@Data
public class MobileCourseDetailVO {

    private String id;

    private String courseNo;

    private String name;

    private String className;

    private Integer academicYear;

    private String term;

    private String coverKey;

    private String description;

    private String objective;

    private String startDate;

    private String endDate;

    /** ONGOING / ARCHIVED */
    private String status;

    private String openedAt;

    private String archivedAt;

    private CourseOwnerVO owner;

    private List<MobileCourseTeacherVO> teachers;

    private String joinedAt;

    private boolean canLeave;

    private boolean readOnly;

    private String updateTime;
}
