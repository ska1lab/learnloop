package cn.learnloop.system.system.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * MyBatis 关联查询内部投影（不含 password_hash、credential_version 等敏感列，不直接对外暴露）。
 */
@Data
public class UserQueryRow {

    private Long id;
    private String username;
    private String realName;
    private String userType;
    private String avatarUrl;
    private String mobile;
    private String email;
    private String college;
    private String status;
    private Boolean mustChangePassword;
    private LocalDateTime passwordChangedAt;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private String remark;

    private Long studentProfileUserId;
    private String studentMajor;
    private String studentGrade;
    private String studentClassName;

    private Long teacherProfileUserId;
    private String teacherProfessionalTitle;
}
