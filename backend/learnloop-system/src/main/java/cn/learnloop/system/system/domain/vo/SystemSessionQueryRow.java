package cn.learnloop.system.system.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理员在线会话联表查询中间行对象（仅供 Service 层组装脱敏 VO，禁止直接暴露）。
 */
@Data
public class SystemSessionQueryRow {

    private Long id;
    private Long userId;
    private String username;
    private String realName;
    private String userType;
    private String clientType;
    private String deviceInfo;
    private String loginIp;
    private String userAgent;
    private LocalDateTime loginAt;
    private LocalDateTime lastActiveAt;
    private LocalDateTime expiresAt;
}
