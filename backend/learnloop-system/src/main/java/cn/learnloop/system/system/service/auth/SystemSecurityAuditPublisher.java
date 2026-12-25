package cn.learnloop.system.system.service.auth;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityAuditPublisher;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.ClientType;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 将 Spring Security 过滤链及方法级拒绝访问事件写入 {@link AuditLogService}。
 * <p>严格白名单记录，绝不包含令牌、密码或其摘要。</p>
 */
@Component
@RequiredArgsConstructor
public class SystemSecurityAuditPublisher implements SecurityAuditPublisher {

    private final AuditLogService auditLogService;

    @Override
    public void publishAccessDenied(HttpServletRequest request, LoginUser loginUser, String reason) {
        String safeReason = (reason == null || reason.isBlank()) ? "ACCESS_DENIED" : reason;
        String path = request != null ? request.getRequestURI() : "";
        String ip = request != null ? AuditLogService.sanitizeIp(request.getRemoteAddr()) : null;
        Long actorUserId = loginUser != null ? loginUser.getUserId() : null;
        Long sessionId = loginUser != null ? loginUser.getSessionId() : null;
        String clientType = loginUser != null ? loginUser.getClientType() : resolveClientTypeFromPath(path);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("path", path);
        detail.put("reason", safeReason);
        if (clientType != null) {
            detail.put("clientType", clientType);
        }

        boolean courseDenied = "PERMISSION_DENIED".equals(safeReason) && path != null
                && (path.equals("/api/web/courses") || path.startsWith("/api/web/courses/")
                || path.equals("/api/mobile/courses") || path.startsWith("/api/mobile/courses/")
                || path.startsWith("/api/mobile/course-invitations/"));
        auditLogService.recordIndependent(
                courseDenied ? AuditEventType.COURSE_ACCESS_DENIED : AuditEventType.ACCESS_DENIED,
                actorUserId,
                null,
                sessionId,
                clientType,
                ip,
                false,
                safeReason,
                detail
        );
    }

    private static String resolveClientTypeFromPath(String path) {
        if (path == null) {
            return null;
        }
        if (path.startsWith("/api/web/")) {
            return ClientType.WEB.getCode();
        }
        if (path.startsWith("/api/mobile/")) {
            return ClientType.MOBILE.getCode();
        }
        return null;
    }
}
