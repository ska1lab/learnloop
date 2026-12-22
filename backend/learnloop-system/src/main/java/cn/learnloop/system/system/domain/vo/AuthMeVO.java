package cn.learnloop.system.system.domain.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * GET /auth/me 响应体（ID 为十进制字符串）。
 */
@Data
@Builder
public class AuthMeVO {

    private String id;
    private String username;
    private String realName;
    private String userType;
    private String avatarUrl;
    private List<String> roles;
    private List<String> permissions;
}
