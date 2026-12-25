package cn.learnloop.system.course.domain.student;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程学生成员分页查询内部投影行。
 */
@Data
public class CourseStudentMemberQueryRow {

    private Long userId;

    private String username;

    private String realName;

    private String college;

    private String userStatus;

    private String memberRole;

    private String memberStatus;

    private Long ownerUserId;

    private LocalDateTime joinedAt;

    private LocalDateTime endedAt;

    private String joinSource;

    private String major;

    private String grade;

    private String className;
}
