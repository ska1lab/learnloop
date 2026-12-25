package cn.learnloop.system.system.service.auth;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.LoginBO;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.vo.AuthMeVO;

/**
 * M1 核心认证服务接口：登录、令牌轮换、当前用户查询、退出与强制改密。
 */
public interface IAuthService {

    LoginOutcome login(ClientType clientType, LoginBO bo, HttpRequestMeta meta);

    /**
     * 原子轮换双令牌：不延长会话绝对到期时间；检测到已消费刷新令牌重用时立即撤销会话并记录审计。
     */
    LoginOutcome refresh(ClientType clientType, String rawRefreshToken, HttpRequestMeta meta);

    AuthMeVO getCurrentUser(LoginUser loginUser);

    /**
     * 退出当前会话：返回 true 表示可安全清除当前终端刷新 Cookie。
     */
    boolean logout(ClientType clientType, String accessToken, String refreshCookieToken, HttpRequestMeta meta);

    /**
     * 退出当前登录用户的全部设备会话，并递增凭据版本以立即失效未过期受限凭据。
     */
    void logoutAll(LoginUser actor, HttpRequestMeta meta, String requestPath);

    /**
     * 使用受限凭据完成强制改密。
     */
    void changeRequiredPassword(ClientType clientType,
                                String rawChangeToken,
                                String newPassword,
                                HttpRequestMeta meta);

    /**
     * 取消强制改密流程。
     */
    void cancelPasswordChange(ClientType clientType, String rawChangeToken);
}
