package cn.learnloop.system.system.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 管理端用户详情响应体（仅限授权管理范围查看，含管理员备注，不含密码哈希/凭据版本/令牌）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserDetailVO {

    private String id;
    private String username;
    private String realName;
    private String userType;
    private String avatarUrl;
    private String mobile;
    private String email;
    private String college;
    private String status;
    private List<String> roles;
    private StudentProfileVO studentProfile;
    private TeacherProfileVO teacherProfile;
    private Boolean mustChangePassword;
    private String passwordChangedAt;
    private String lastLoginAt;
    private String createTime;
    private String updateTime;
    private String remark;
}
