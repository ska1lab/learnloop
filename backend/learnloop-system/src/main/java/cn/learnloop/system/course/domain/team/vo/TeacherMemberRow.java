package cn.learnloop.system.course.domain.team.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 教师团队成员联表查询行（内部使用）。
 */
@Data
public class TeacherMemberRow {

    private Long userId;

    private String username;

    private String realName;

    private String college;

    private String professionalTitle;

    private String userStatus;

    private String memberRole;

    private String memberStatus;

    private Boolean owner;

    private LocalDateTime joinedAt;

    private LocalDateTime endedAt;

    private String joinSource;
}
