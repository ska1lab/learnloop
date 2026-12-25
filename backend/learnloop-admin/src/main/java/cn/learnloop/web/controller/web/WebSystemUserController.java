package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.system.domain.bo.CreateUserBO;
import cn.learnloop.system.system.domain.bo.UpdateUserBO;
import cn.learnloop.system.system.domain.bo.UpdateUserRolesBO;
import cn.learnloop.system.system.domain.bo.UpdateUserStatusBO;
import cn.learnloop.system.system.domain.bo.UserPageQueryBO;
import cn.learnloop.system.system.domain.vo.CreateUserVO;
import cn.learnloop.system.system.domain.vo.ResetPasswordVO;
import cn.learnloop.system.system.domain.vo.UserDetailVO;
import cn.learnloop.system.system.domain.vo.UserSummaryVO;
import cn.learnloop.system.system.service.session.ISystemSessionService;
import cn.learnloop.system.system.service.user.ISystemUserService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 端用户管理接口（/api/web/system/users，仅限授权管理员访问）。
 */
@RestController
@RequestMapping("/api/web/system/users")
@RequiredArgsConstructor
public class WebSystemUserController {

    private final ISystemUserService systemUserService;
    private final ISystemSessionService systemSessionService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('system:user:list')")
    public CommonResult<PageResult<UserSummaryVO>> pageUsers(@Valid UserPageQueryBO query,
                                                             HttpServletRequest request,
                                                             HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(systemUserService.pageUsers(
                actor,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:user:query')")
    public CommonResult<UserDetailVO> getUserDetail(@PathVariable("id") Long id,
                                                    HttpServletRequest request,
                                                    HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(systemUserService.getUserDetail(
                actor,
                id,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping
    @PreAuthorize("@ss.hasPermission('system:user:create')")
    public CommonResult<CreateUserVO> createUser(@RequestBody CreateUserBO bo,
                                                 HttpServletRequest request,
                                                 HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(systemUserService.createUser(
                actor,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{id}/reset-password")
    @PreAuthorize("@ss.hasPermission('system:user:reset-password')")
    public CommonResult<ResetPasswordVO> resetPassword(@PathVariable("id") Long id,
                                                        HttpServletRequest request,
                                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        return CommonResult.success(systemUserService.resetPassword(
                SecurityFrameworkUtils.getLoginUser().orElse(null), id,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:user:update')")
    public CommonResult<Void> updateUser(@PathVariable("id") Long id,
                                         @RequestBody UpdateUserBO bo,
                                         HttpServletRequest request,
                                         HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        systemUserService.updateUser(
                actor,
                id,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("@ss.hasPermission('system:user:change-status')")
    public CommonResult<Void> updateUserStatus(@PathVariable("id") Long id,
                                               @RequestBody UpdateUserStatusBO bo,
                                               HttpServletRequest request,
                                               HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        systemUserService.updateUserStatus(
                actor,
                id,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }

    @PutMapping("/{id}/roles")
    @PreAuthorize("@ss.hasPermission('system:user:assign-role')")
    public CommonResult<Void> updateUserRoles(@PathVariable("id") Long id,
                                              @RequestBody UpdateUserRolesBO bo,
                                              HttpServletRequest request,
                                              HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        systemUserService.updateUserRoles(
                actor,
                id,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }

    @DeleteMapping("/{id}/sessions")
    @PreAuthorize("@ss.hasPermission('system:session:revoke')")
    public CommonResult<Void> revokeUserSessions(@PathVariable("id") Long id,
                                                 HttpServletRequest request,
                                                 HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        systemSessionService.revokeUserSessionsByAdmin(
                actor,
                id,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }
}
