package cn.learnloop.web.controller.common;

import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.service.auth.AuthProperties;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * 认证 Controller 公共工具：Cookie 读写、防缓存响应头、请求元数据提取。
 */
public final class AuthControllerSupport {

    private AuthControllerSupport() {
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
