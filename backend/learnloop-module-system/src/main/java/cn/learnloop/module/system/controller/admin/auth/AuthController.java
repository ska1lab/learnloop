package cn.learnloop.module.system.controller.admin.auth;

import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.framework.security.core.SecurityFrameworkUtils;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthLoginReqVO;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthLoginRespVO;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthRefreshTokenReqVO;
import cn.learnloop.module.system.controller.admin.auth.vo.AuthUserInfoRespVO;
import cn.learnloop.module.system.service.auth.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@Tag(name = "认证与会话管理")
@RestController
@RequestMapping("/api/system/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @Operation(summary = "账号密码登录")
    @PostMapping("/login")
    public CommonResult<AuthLoginRespVO> login(@Valid @RequestBody AuthLoginReqVO reqVO) {
        return CommonResult.success(authService.login(reqVO));
    }

    @Operation(summary = "刷新访问令牌")
    @PostMapping("/refresh-token")
    public CommonResult<AuthLoginRespVO> refreshToken(@Valid @RequestBody AuthRefreshTokenReqVO reqVO) {
        return CommonResult.success(authService.refreshToken(reqVO.getRefreshToken()));
    }

    @Operation(summary = "登出当前会话")
    @PostMapping("/logout")
    public CommonResult<Void> logout(HttpServletRequest request) {
        String token = SecurityFrameworkUtils.obtainAuthorization(request);
        authService.logout(token);
        return CommonResult.success();
    }

    @Operation(summary = "获取当前登录用户信息与权限")
    @GetMapping("/me")
    public CommonResult<AuthUserInfoRespVO> me() {
        LoginUser loginUser = SecurityFrameworkUtils.getLoginUser().orElse(null);
        if (loginUser == null) {
            return CommonResult.error(GlobalErrorCodeConstants.UNAUTHORIZED);
        }
        return CommonResult.success(authService.getUserInfo(loginUser.getUserId()));
    }

    @Operation(summary = "管理员强制用户下线")
    @PostMapping("/kickout/{userId}")
    @PreAuthorize("@ss.hasPermission('system:auth:kickout')")
    public CommonResult<Void> kickOut(@PathVariable("userId") Long userId) {
        authService.kickOutUser(userId);
        return CommonResult.success();
    }
}
