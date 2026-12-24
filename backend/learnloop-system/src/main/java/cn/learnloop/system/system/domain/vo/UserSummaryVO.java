package cn.learnloop.system.system.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 管理端用户分页列表项响应体（ID 为十进制字符串，不含密码哈希或凭据版本）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserSummaryVO {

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
    private String lastLoginAt;
    private String createTime;
}
