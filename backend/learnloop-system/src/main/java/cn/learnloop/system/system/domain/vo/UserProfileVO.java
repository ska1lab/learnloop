package cn.learnloop.system.system.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 个人中心资料响应体（GET /profile）。
 * <p>结构性排除管理员备注 {@code remark} 以及 {@code passwordHash}、{@code credentialVersion}、{@code mustChangePassword} 等敏感字段。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserProfileVO {

    private String id;
    private String username;
    private String realName;
    private String userType;
    private String avatarUrl;
    private String mobile;
    private String email;
    private String college;
    private List<String> roles;
    private StudentProfileVO studentProfile;
    private TeacherProfileVO teacherProfile;
    private String lastLoginAt;
    private String passwordChangedAt;
    private String createTime;
}
