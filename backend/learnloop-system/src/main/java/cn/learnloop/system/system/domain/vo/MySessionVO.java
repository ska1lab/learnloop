package cn.learnloop.system.system.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 个人登录设备脱敏视图对象（不含任何真实令牌、摘要或原始 IP/UA）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MySessionVO {

    /** 会话 ID（十进制字符串） */
    private String id;

    /** 终端类型：Web / Mobile */
    private String clientType;

    /** 脱敏/摘要化设备信息 */
    private String deviceInfo;

    /** 脱敏登录 IP（无值或非法时为 null） */
    private String maskedIp;

    /** 登录时间（UTC ISO-8601） */
    private String loginAt;

    /** 最近活动时间（UTC ISO-8601） */
    private String lastActiveAt;

    /** 会话绝对到期时间（UTC ISO-8601） */
    private String expiresAt;

    /** 是否为当前请求所属会话 */
    private boolean current;
}
