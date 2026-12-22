package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.system.domain.bo.ChangeRequiredPasswordBO;
import cn.learnloop.system.system.domain.bo.LoginBO;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.vo.AuthMeVO;
import cn.learnloop.system.system.domain.vo.LoginVO;
import cn.learnloop.system.system.service.auth.AuthProperties;
import cn.learnloop.system.system.service.auth.AuthService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.LoginOutcome;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import cn.learnloop.web.controller.common.CookieRequestGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mobile H5 端认证接口（/api/mobile/auth/**，仅限学生）。
 */
@RestController
@RequestMapping("/api/mobile/auth")
@RequiredArgsConstructor
public class MobileAuthController {

    private final AuthService authService;
    private final AuthProperties authProperties;
    private final CookieRequestGuard cookieRequestGuard;

    @PostMapping("/login")
    public CommonResult<LoginVO> login(@Valid @RequestBody LoginBO bo,
                                       HttpServletRequest request,
                                       HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        HttpRequestMeta meta = AuthControllerSupport.extractMeta(request);
        cookieRequestGuard.verify(request, ClientType.MOBILE, meta.clientIp());

        LoginOutcome outcome = authService.login(ClientType.MOBILE, bo, meta);
        if (outcome.rawRefreshToken() != null) {
            AuthControllerSupport.writeRefreshCookie(
                    response,
                    ClientType.MOBILE,
                    outcome.rawRefreshToken(),
                    outcome.refreshMaxAgeSeconds(),
                    authProperties
            );
        }
        return CommonResult.success(outcome.body());
    }

    @PostMapping("/refresh")
    public CommonResult<LoginVO> refresh(HttpServletRequest request, HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        HttpRequestMeta meta = AuthControllerSupport.extractMeta(request);
        cookieRequestGuard.verify(request, ClientType.MOBILE, meta.clientIp());

        String refreshCookie = AuthControllerSupport.readCookie(request, ClientType.MOBILE.getRefreshCookieName());
        try {
            LoginOutcome outcome = authService.refresh(ClientType.MOBILE, refreshCookie, meta);
            AuthControllerSupport.writeRefreshCookie(
                    response,
                    ClientType.MOBILE,
                    outcome.rawRefreshToken(),
                    outcome.refreshMaxAgeSeconds(),
                    authProperties
            );
            return CommonResult.success(outcome.body());
        } catch (ServiceException ex) {
            if (ex.getCode() != null && (ex.getCode() == 100003 || ex.getCode() == 100004)) {
                AuthControllerSupport.clearRefreshCookie(response, ClientType.MOBILE, authProperties);
            }
            throw ex;
        }
    }

    @PostMapping("/logout")
    public CommonResult<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        HttpRequestMeta meta = AuthControllerSupport.extractMeta(request);
        cookieRequestGuard.verify(request, ClientType.MOBILE, meta.clientIp());

        String accessToken = SecurityFrameworkUtils.obtainAuthorization(request);
        String refreshCookie = AuthControllerSupport.readCookie(request, ClientType.MOBILE.getRefreshCookieName());
        boolean shouldClearCookie = authService.logout(ClientType.MOBILE, accessToken, refreshCookie, meta);
        if (shouldClearCookie) {
            AuthControllerSupport.clearRefreshCookie(response, ClientType.MOBILE, authProperties);
        }
        return CommonResult.success();
    }

    @GetMapping("/me")
    public CommonResult<AuthMeVO> me(HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser loginUser = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(authService.getCurrentUser(loginUser));
    }

    @PostMapping("/change-required-password")
    public CommonResult<Void> changeRequiredPassword(
            @RequestHeader(value = "X-Password-Change-Token", required = false) String changeToken,
            @Valid @RequestBody ChangeRequiredPasswordBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        HttpRequestMeta meta = AuthControllerSupport.extractMeta(request);
        authService.changeRequiredPassword(ClientType.MOBILE, changeToken, bo.getNewPassword(), meta);
        return CommonResult.success();
    }

    @PostMapping("/cancel-password-change")
    public CommonResult<Void> cancelPasswordChange(
            @RequestHeader(value = "X-Password-Change-Token", required = false) String changeToken,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        authService.cancelPasswordChange(ClientType.MOBILE, changeToken);
        return CommonResult.success();
    }
}
