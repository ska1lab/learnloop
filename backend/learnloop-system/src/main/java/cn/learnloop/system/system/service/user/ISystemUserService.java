package cn.learnloop.system.system.service.user;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.CreateUserBO;
import cn.learnloop.system.system.domain.bo.UpdateUserBO;
import cn.learnloop.system.system.domain.bo.UpdateUserRolesBO;
import cn.learnloop.system.system.domain.bo.UpdateUserStatusBO;
import cn.learnloop.system.system.domain.bo.UserPageQueryBO;
import cn.learnloop.system.system.domain.vo.CreateUserVO;
import cn.learnloop.system.system.domain.vo.ResetPasswordVO;
import cn.learnloop.system.system.domain.vo.RoleVO;
import cn.learnloop.system.system.domain.vo.UserDetailVO;
import cn.learnloop.system.system.domain.vo.UserSummaryVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

import java.util.List;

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

    /**
     * 在管理范围内局部更新用户资料或登录名（保留内部 ID 与数据关联）；
     * 登录名实际变化时立即撤销全部会话，仅更新普通资料时保留会话。
     */
    void updateUser(LoginUser actor, Long targetUserId, UpdateUserBO bo, HttpRequestMeta meta, String requestPath);

    /** 重置其他受管账号的密码并撤销全部旧凭据。 */
    ResetPasswordVO resetPassword(LoginUser actor, Long targetUserId, HttpRequestMeta meta, String requestPath);

    /** 启用或禁用管理范围内的其他账号；禁用时立即撤销全部会话与受限凭据并保护最后一名独立管理员。 */
    void updateUserStatus(LoginUser actor, Long targetUserId, UpdateUserStatusBO bo, HttpRequestMeta meta, String requestPath);

    /** 查询可分配系统角色列表（仅独立管理员）。 */
    List<RoleVO> listAssignableRoles(LoginUser actor, HttpRequestMeta meta, String requestPath);

    /** 更新用户完整角色集合（仅独立管理员可为教师授予/撤销管理员角色，变更立即撤销目标全部旧会话）。 */
    void updateUserRoles(LoginUser actor, Long targetUserId, UpdateUserRolesBO bo, HttpRequestMeta meta, String requestPath);
}
