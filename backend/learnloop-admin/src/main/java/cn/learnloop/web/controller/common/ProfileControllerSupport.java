package cn.learnloop.web.controller.common;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.system.domain.bo.ChangePasswordBO;
import cn.learnloop.system.system.domain.bo.UpdateProfileBO;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.vo.MySessionVO;
import cn.learnloop.system.system.domain.vo.UserProfileVO;
import cn.learnloop.system.system.service.auth.AuthProperties;
import cn.learnloop.system.system.service.profile.IProfileService;
import cn.learnloop.system.system.service.session.IMySessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 双端个人中心 Controller 公共处理（禁止通过查询参数指定其他用户、统一防缓存响应头）。
 */
public final class ProfileControllerSupport {

    private static final Set<String> FORBIDDEN_TARGET_PARAMS = Set.of(
            "userid", "user_id", "id", "targetuserid", "target_user_id",
            "targetid", "target_id", "uid", "username", "loginname", "login_name"
    );

    private ProfileControllerSupport() {
    }

    public static CommonResult<UserProfileVO> handleGetProfile(IProfileService profileService,
                                                               HttpServletRequest request,
                                                               HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        rejectTargetUserParams(request);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(profileService.getMyProfile(actor));
    }

    public static CommonResult<Void> handlePatchProfile(IProfileService profileService,
                                                        UpdateProfileBO bo,
                                                        HttpServletRequest request,
                                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        rejectTargetUserParams(request);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        profileService.updateMyProfile(
                actor,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success();
    }

    public static CommonResult<Void> handleChangePassword(IProfileService profileService,
                                                          AuthProperties authProperties,
                                                          ClientType clientType,
                                                          ChangePasswordBO bo,
                                                          HttpServletRequest request,
                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        rejectTargetUserParams(request);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        profileService.changeMyPassword(
                actor,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        AuthControllerSupport.clearRefreshCookie(response, clientType, authProperties);
        return CommonResult.success();
    }

    public static CommonResult<List<MySessionVO>> handleListMySessions(IMySessionService mySessionService,
                                                                       HttpServletRequest request,
                                                                       HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        rejectTargetUserParams(request);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mySessionService.listMySessions(actor));
    }

    public static CommonResult<Void> handleRevokeMySession(IMySessionService mySessionService,
                                                           AuthProperties authProperties,
                                                           ClientType clientType,
                                                           Long sessionId,
                                                           HttpServletRequest request,
                                                           HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        rejectTargetUserParams(request);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        boolean revokedCurrent = mySessionService.revokeMySession(
                actor,
                sessionId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        if (revokedCurrent) {
            AuthControllerSupport.clearRefreshCookie(response, clientType, authProperties);
        }
        return CommonResult.success();
    }

    private static void rejectTargetUserParams(HttpServletRequest request) {
        if (request == null || request.getParameterMap().isEmpty()) {
            return;
        }
        for (String paramName : request.getParameterMap().keySet()) {
            if (paramName != null && FORBIDDEN_TARGET_PARAMS.contains(paramName.toLowerCase(Locale.ROOT))) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "个人中心仅限操作当前登录账号，禁止指定其他用户");
            }
        }
    }
}
