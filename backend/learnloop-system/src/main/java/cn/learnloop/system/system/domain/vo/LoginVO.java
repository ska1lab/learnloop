package cn.learnloop.system.system.domain.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

/**
 * 登录响应体（严格对齐 docs/subsystems/auth-api.md）。
 * <p>刷新令牌仅通过 HttpOnly Set-Cookie 下发，绝不放入 JSON 响应。</p>
 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LoginVO {

    /** AUTHENTICATED / PASSWORD_CHANGE_REQUIRED */
    private String loginState;

    private String accessToken;

    private String changePasswordToken;

    /** 有效期（秒） */
    private Long expiresIn;

    /** 会话绝对到期时间（UTC ISO 8601） */
    private String sessionExpiresAt;

    /**
     * 服务端会话标识（十进制字符串，来自 sys_session.id，仅 AUTHENTICATED 返回）。
     * <p>同一次登录轮换令牌期间保持不变，新登录/同账号重新登录必变更；不具备独立认证能力。</p>
     */
    private String sessionId;
}
