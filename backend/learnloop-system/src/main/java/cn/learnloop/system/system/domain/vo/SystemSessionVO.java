package cn.learnloop.system.system.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 管理端在线会话脱敏视图对象（不含任何真实令牌、摘要或原始 IP/UA）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SystemSessionVO {

    private String id;
    private String userId;
    private String username;
    private String realName;
    private String userType;
    private List<String> roles;
    private String clientType;
    private String deviceInfo;
    private String maskedIp;
    private String loginAt;
    private String lastActiveAt;
    private String expiresAt;
    private boolean current;
}
