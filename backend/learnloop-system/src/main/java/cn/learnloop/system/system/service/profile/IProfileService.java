package cn.learnloop.system.system.service.profile;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.ChangePasswordBO;
import cn.learnloop.system.system.domain.bo.UpdateProfileBO;
import cn.learnloop.system.system.domain.vo.UserProfileVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 双端共享个人中心资料服务接口（仅面向当前登录本人）。
 */
public interface IProfileService {

    /**
     * 查询当前登录用户的个人资料（排除管理员备注和敏感凭据）。
     */
    UserProfileVO getMyProfile(LoginUser actor);

    /**
     * 局部更新当前登录用户的联系方式（仅允许 mobile / email，支持显式 null 清空）。
     */
    void updateMyProfile(LoginUser actor, UpdateProfileBO bo, HttpRequestMeta meta, String requestPath);

    /**
     * 验证原密码并主动修改当前登录用户密码；成功后递增凭据版本、撤销全部活跃会话并清理改密失败计数。
     */
    void changeMyPassword(LoginUser actor, ChangePasswordBO bo, HttpRequestMeta meta, String requestPath);
}
