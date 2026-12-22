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

import java.util.Map;

/**
 * Cookie 会话写接口防护：强制校验受控自定义请求头 {@code X-LearnLoop-Request: 1} 与可信 {@code Origin}（不回落 {@code Referer}）。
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
        if (origin == null || origin.isBlank()) {
            auditDenied(request, clientType, clientIp, "UNTRUSTED_ORIGIN", origin);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN, "来源不受信任");
        }

        String trimmedOrigin = origin.strip();
        if ("null".equalsIgnoreCase(trimmedOrigin) || !isTrustedOrigin(trimmedOrigin)) {
            auditDenied(request, clientType, clientIp, "UNTRUSTED_ORIGIN", trimmedOrigin);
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
