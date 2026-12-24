package cn.learnloop.system.system.service.user;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.CreateUserBO;
import cn.learnloop.system.system.domain.bo.UserPageQueryBO;
import cn.learnloop.system.system.domain.vo.CreateUserVO;
import cn.learnloop.system.system.domain.vo.UserDetailVO;
import cn.learnloop.system.system.domain.vo.UserSummaryVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 平台用户管理服务接口。
 */
public interface ISystemUserService {

    /**
     * 按当前操作者的管理范围分页查询用户（先范围过滤再条件筛选与统计）。
     */
    PageResult<UserSummaryVO> pageUsers(LoginUser actor,
                                        UserPageQueryBO query,
                                        HttpRequestMeta meta,
                                        String requestPath);

    /**
     * 查询管理范围内的用户详情；目标超出范围时拒绝并写入 MANAGEMENT_SCOPE_DENIED 审计。
     */
    UserDetailVO getUserDetail(LoginUser actor, Long targetUserId, HttpRequestMeta meta, String requestPath);

    /**
     * 创建师生或独立管理员账号（仅独立管理员可创建独立管理员），同事务写入资料、基础角色与审计，
     * 并一次性返回 20 位随机临时密码。
     */
    CreateUserVO createUser(LoginUser actor, CreateUserBO bo, HttpRequestMeta meta, String requestPath);
}
