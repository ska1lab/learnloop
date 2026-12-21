package cn.learnloop.module.system.controller.admin.auth.vo;

import lombok.Data;

import java.util.Set;

/**
 * 当前登录用户信息响应（严禁包含密码哈希等敏感字段）。
 */
@Data
public class AuthUserInfoRespVO {

    private Long userId;
    private String username;
    private String nickname;
    private String userType;
    private Long deptId;
    private Long classId;
    private Set<String> roles;
    private Set<String> permissions;
}
