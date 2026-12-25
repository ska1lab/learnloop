package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.system.system.domain.bo.ChangeRequiredPasswordBO;
import cn.learnloop.system.system.domain.bo.LoginBO;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.vo.AuthMeVO;
import cn.learnloop.system.system.domain.vo.LoginVO;
import cn.learnloop.system.system.service.auth.AuthProperties;
import cn.learnloop.system.system.service.auth.IAuthService;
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

    private final IAuthService authService;
    private final AuthProperties authProperties;
    private final CookieRequestGuard cookieRequestGuard;

    @PostMapping("/login")
    public CommonResult<LoginVO> login(@Valid @RequestBody LoginBO bo,
                                       HttpServletRequest request,
                                       HttpServletResponse response) {
        return AuthControllerSupport.handleLogin(
                authService, authProperties, cookieRequestGuard, ClientType.MOBILE, bo, request, response);
    }

    @PostMapping("/refresh")
    public CommonResult<LoginVO> refresh(HttpServletRequest request, HttpServletResponse response) {
        return AuthControllerSupport.handleRefresh(
                authService, authProperties, cookieRequestGuard, ClientType.MOBILE, request, response);
    }

    @PostMapping("/logout")
    public CommonResult<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        return AuthControllerSupport.handleLogout(
                authService, authProperties, cookieRequestGuard, ClientType.MOBILE, request, response);
    }

    @PostMapping("/logout-all")
    public CommonResult<Void> logoutAll(HttpServletRequest request, HttpServletResponse response) {
        return AuthControllerSupport.handleLogoutAll(
                authService, authProperties, ClientType.MOBILE, request, response);
    }

    @GetMapping("/me")
    public CommonResult<AuthMeVO> me(HttpServletResponse response) {
        return AuthControllerSupport.handleMe(authService, response);
    }

    @PostMapping("/change-required-password")
    public CommonResult<Void> changeRequiredPassword(
            @RequestHeader(value = "X-Password-Change-Token", required = false) String changeToken,
            @Valid @RequestBody ChangeRequiredPasswordBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        return AuthControllerSupport.handleChangeRequiredPassword(
                authService, ClientType.MOBILE, changeToken, bo, request, response);
    }

    @PostMapping("/cancel-password-change")
    public CommonResult<Void> cancelPasswordChange(
            @RequestHeader(value = "X-Password-Change-Token", required = false) String changeToken,
            HttpServletResponse response) {
        return AuthControllerSupport.handleCancelPasswordChange(
                authService, ClientType.MOBILE, changeToken, response);
    }
}
