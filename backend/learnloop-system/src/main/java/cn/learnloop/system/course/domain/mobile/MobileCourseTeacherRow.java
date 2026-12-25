package cn.learnloop.system.course.domain.mobile;

import lombok.Data;

/**
 * Mobile 学生端课程教师团队投影行。
 */
@Data
public class MobileCourseTeacherRow {

    private Long userId;

    private String username;

    private String realName;

    private String college;

    private String professionalTitle;

    private Long ownerUserId;
}
