package cn.learnloop.system.system.service.session;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.SessionPageQueryBO;
import cn.learnloop.system.system.domain.vo.SystemSessionVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 管理员在线会话查询与强制下线服务（严格先校验权限与管理范围）。
 */
public interface ISystemSessionService {

    /**
     * 按管理范围分页查询有效在线会话。
     */
    PageResult<SystemSessionVO> pageSessions(LoginUser actor,
                                             SessionPageQueryBO query,
                                             HttpRequestMeta meta,
                                             String requestPath);

    /**
     * 强制下线管理范围内的指定会话（已失效会话幂等成功）。
     */
    void revokeSessionByAdmin(LoginUser actor,
                              Long targetSessionId,
                              HttpRequestMeta meta,
                              String requestPath);

    /**
     * 强制下线管理范围内指定用户的全部有效会话。
     */
    void revokeUserSessionsByAdmin(LoginUser actor,
                                   Long targetUserId,
                                   HttpRequestMeta meta,
                                   String requestPath);
}
