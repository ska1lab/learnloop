package cn.learnloop.web.controller.common;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.AuthProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Map;

/**
 * Cookie 会话写接口防护：强制校验受控自定义请求头 {@code X-LearnLoop-Request: 1} 与可信 {@code Origin}（回落 {@code Referer}）。
 */
@Component
@RequiredArgsConstructor
public class CookieRequestGuard {

    public static final String REQUEST_HEADER = "X-LearnLoop-Request";
    public static final String EXPECTED_HEADER_VALUE = "1";

    private final AuthProperties authProperties;
    private final AuditLogService auditLogService;

    public void verify(HttpServletRequest request, ClientType clientType, String clientIp) {
        String header = request.getHeader(REQUEST_HEADER);
        if (!EXPECTED_HEADER_VALUE.equals(header)) {
            auditDenied(request, clientType, clientIp, "MISSING_REQUEST_HEADER", null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN, "非法的会话请求");
        }

        String origin = request.getHeader("Origin");
        String candidate = origin;
        if (candidate == null || candidate.isBlank()) {
            candidate = extractOriginFromReferer(request.getHeader("Referer"));
        }

        if (candidate == null || candidate.isBlank() || !isTrustedOrigin(candidate.strip())) {
            auditDenied(request, clientType, clientIp, "UNTRUSTED_ORIGIN", candidate);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN, "来源不受信任");
        }
    }

    private boolean isTrustedOrigin(String origin) {
        if (authProperties.getTrustedOrigins() == null) {
            return false;
        }
        return authProperties.getTrustedOrigins().stream()
                .anyMatch(trusted -> trusted != null && trusted.strip().equalsIgnoreCase(origin));
    }

    private static String extractOriginFromReferer(String referer) {
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(referer.strip());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            int port = uri.getPort();
            boolean defaultPort = port == -1
                    || ("http".equalsIgnoreCase(uri.getScheme()) && port == 80)
                    || ("https".equalsIgnoreCase(uri.getScheme()) && port == 443);
            return defaultPort
                    ? uri.getScheme() + "://" + uri.getHost()
                    : uri.getScheme() + "://" + uri.getHost() + ":" + port;
        } catch (Exception ex) {
            return null;
        }
    }

    private void auditDenied(HttpServletRequest request,
                             ClientType clientType,
                             String clientIp,
                             String reason,
                             String origin) {
        auditLogService.recordIndependent(
                AuditEventType.ACCESS_DENIED,
                null, null, null,
                clientType.getCode(),
                AuditLogService.sanitizeIp(clientIp),
                false,
                reason,
                Map.of(
                        "path", request.getRequestURI(),
                        "reason", reason,
                        "origin", origin == null ? "" : origin
                )
        );
    }
}
