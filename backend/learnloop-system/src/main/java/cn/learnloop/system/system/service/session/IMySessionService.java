package cn.learnloop.system.system.service.session;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.vo.MySessionVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

import java.util.List;

/**
 * 个人登录设备查询与指定会话撤销服务（仅面向当前登录用户本人）。
 */
public interface IMySessionService {

    /**
     * 查询当前用户全部有效（未撤销、未过期）会话，并标明当前会话。
     */
    List<MySessionVO> listMySessions(LoginUser actor);

    /**
     * 撤销本人指定的登录会话（已撤销或已过期时幂等成功；他人或不存在会话统一拒绝并记审计）。
     *
     * @return {@code true} 表示目标会话即为当前请求所属会话
     */
    boolean revokeMySession(LoginUser actor, Long targetSessionId, HttpRequestMeta meta, String requestPath);
}
