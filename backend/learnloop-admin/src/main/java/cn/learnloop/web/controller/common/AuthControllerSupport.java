package cn.learnloop.web.controller.common;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.system.domain.bo.ChangeRequiredPasswordBO;
import cn.learnloop.system.system.domain.bo.LoginBO;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.vo.AuthMeVO;
import cn.learnloop.system.system.domain.vo.LoginVO;
import cn.learnloop.system.system.service.auth.AuthProperties;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.IAuthService;
import cn.learnloop.system.system.service.auth.LoginOutcome;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * 认证 Controller 公共工具：Cookie 读写、防缓存响应头、请求元数据提取与双端共用处理流程。
 */
public final class AuthControllerSupport {

    private AuthControllerSupport() {
    }

    public static CommonResult<LoginVO> handleLogin(IAuthService authService,
                                                    AuthProperties authProperties,
                                                    CookieRequestGuard cookieRequestGuard,
                                                    ClientType clientType,
                                                    LoginBO bo,
                                                    HttpServletRequest request,
                                                    HttpServletResponse response) {
        setNoStoreHeaders(response);
        HttpRequestMeta meta = extractMeta(request);
        cookieRequestGuard.verify(request, clientType, meta.clientIp());

        LoginOutcome outcome = authService.login(clientType, bo, meta);
        if (outcome.rawRefreshToken() != null) {
            writeRefreshCookie(response, clientType, outcome.rawRefreshToken(), outcome.refreshMaxAgeSeconds(), authProperties);
        }
        return CommonResult.success(outcome.body());
    }

    public static CommonResult<LoginVO> handleRefresh(IAuthService authService,
                                                      AuthProperties authProperties,
                                                      CookieRequestGuard cookieRequestGuard,
                                                      ClientType clientType,
                                                      HttpServletRequest request,
                                                      HttpServletResponse response) {
        setNoStoreHeaders(response);
        HttpRequestMeta meta = extractMeta(request);
        cookieRequestGuard.verify(request, clientType, meta.clientIp());

        String refreshCookie = readCookie(request, clientType.getRefreshCookieName());
        try {
            LoginOutcome outcome = authService.refresh(clientType, refreshCookie, meta);
            writeRefreshCookie(response, clientType, outcome.rawRefreshToken(), outcome.refreshMaxAgeSeconds(), authProperties);
            return CommonResult.success(outcome.body());
        } catch (ServiceException ex) {
            if (ex.getCode() != null && (ex.getCode() == AuthErrorCodeConstants.SESSION_REVOKED.code()
                    || ex.getCode() == AuthErrorCodeConstants.REFRESH_TOKEN_INVALID.code())) {
                clearRefreshCookie(response, clientType, authProperties);
            }
            throw ex;
        }
    }

    public static CommonResult<Void> handleLogout(IAuthService authService,
                                                  AuthProperties authProperties,
                                                  CookieRequestGuard cookieRequestGuard,
                                                  ClientType clientType,
                                                  HttpServletRequest request,
                                                  HttpServletResponse response) {
        setNoStoreHeaders(response);
        HttpRequestMeta meta = extractMeta(request);
        cookieRequestGuard.verify(request, clientType, meta.clientIp());

        String accessToken = SecurityFrameworkUtils.obtainAuthorization(request);
        String refreshCookie = readCookie(request, clientType.getRefreshCookieName());
        boolean shouldClearCookie = authService.logout(clientType, accessToken, refreshCookie, meta);
        if (shouldClearCookie) {
            clearRefreshCookie(response, clientType, authProperties);
        }
        return CommonResult.success();
    }

    public static CommonResult<Void> handleLogoutAll(IAuthService authService,
                                                     AuthProperties authProperties,
                                                     ClientType clientType,
                                                     HttpServletRequest request,
                                                     HttpServletResponse response) {
        setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        authService.logoutAll(actor, extractMeta(request), request.getRequestURI());
        clearRefreshCookie(response, clientType, authProperties);
        return CommonResult.success();
    }

    public static CommonResult<AuthMeVO> handleMe(IAuthService authService, HttpServletResponse response) {
        setNoStoreHeaders(response);
        LoginUser loginUser = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(authService.getCurrentUser(loginUser));
    }

    public static CommonResult<Void> handleChangeRequiredPassword(IAuthService authService,
                                                                  ClientType clientType,
                                                                  String changeToken,
                                                                  ChangeRequiredPasswordBO bo,
                                                                  HttpServletRequest request,
                                                                  HttpServletResponse response) {
        setNoStoreHeaders(response);
        HttpRequestMeta meta = extractMeta(request);
        authService.changeRequiredPassword(clientType, changeToken, bo.getNewPassword(), meta);
        return CommonResult.success();
    }

    public static CommonResult<Void> handleCancelPasswordChange(IAuthService authService,
                                                                ClientType clientType,
                                                                String changeToken,
                                                                HttpServletResponse response) {
        setNoStoreHeaders(response);
        authService.cancelPasswordChange(clientType, changeToken);
        return CommonResult.success();
    }

    public static void setNoStoreHeaders(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.PRAGMA, "no-cache");
    }

    public static void writeRefreshCookie(HttpServletResponse response,
                                          ClientType clientType,
                                          String token,
                                          long maxAgeSeconds,
                                          AuthProperties properties) {
        ResponseCookie cookie = ResponseCookie.from(clientType.getRefreshCookieName(), token)
                .httpOnly(true)
                .secure(properties.isCookieSecure())
                .sameSite(properties.getCookieSameSite())
                .path(clientType.getRefreshCookiePath())
                .maxAge(maxAgeSeconds)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public static void clearRefreshCookie(HttpServletResponse response,
                                          ClientType clientType,
                                          AuthProperties properties) {
        ResponseCookie cookie = ResponseCookie.from(clientType.getRefreshCookieName(), "")
                .httpOnly(true)
                .secure(properties.isCookieSecure())
                .sameSite(properties.getCookieSameSite())
                .path(clientType.getRefreshCookiePath())
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public static String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public static HttpRequestMeta extractMeta(HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        String userAgent = request.getHeader(HttpHeaders.USER_AGENT);
        String deviceInfo = summarizeDevice(userAgent);
        return new HttpRequestMeta(ip, userAgent, deviceInfo);
    }

    private static String summarizeDevice(String ua) {
        if (ua == null || ua.isBlank()) {
            return "未知设备";
        }
        String trimmed = ua.strip();
        return trimmed.length() <= 120 ? trimmed : trimmed.substring(0, 120);
    }
}
