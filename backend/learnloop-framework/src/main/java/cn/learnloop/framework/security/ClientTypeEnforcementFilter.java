package cn.learnloop.framework.security;

import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.CommonResult;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * 终端会话隔离过滤器：每次鉴权校验会话所属终端，禁止跨端令牌混用（fail-closed）。
 */
public class ClientTypeEnforcementFilter extends OncePerRequestFilter {

    private final SecurityAuditPublisher auditPublisher;

    public ClientTypeEnforcementFilter() {
        this((request, loginUser, reason) -> {
        });
    }

    public ClientTypeEnforcementFilter(SecurityAuditPublisher auditPublisher) {
        this.auditPublisher = auditPublisher != null ? auditPublisher : (request, loginUser, reason) -> {
        };
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Optional<LoginUser> loginUserOpt = SecurityFrameworkUtils.getLoginUser();
        if (loginUserOpt.isPresent()) {
            LoginUser user = loginUserOpt.get();
            String uri = request.getRequestURI();
            String expectedClientType = resolveExpectedClientType(uri);
            if (expectedClientType != null && !expectedClientType.equals(user.getClientType())) {
                auditPublisher.publishAccessDenied(request, user, "CLIENT_TYPE_MISMATCH");
                writeForbiddenJson(response);
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private static String resolveExpectedClientType(String uri) {
        if (uri == null) {
            return null;
        }
        if (uri.startsWith("/api/web/")) {
            return "Web";
        }
        if (uri.startsWith("/api/mobile/")) {
            return "Mobile";
        }
        return null;
    }

    private static void writeForbiddenJson(HttpServletResponse response) throws IOException {
        CommonResult<Void> result = CommonResult.error(GlobalErrorCodeConstants.FORBIDDEN, "会话终端不匹配");
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(String.format(
                "{\"code\":%d,\"data\":null,\"msg\":\"%s\",\"success\":false}",
                result.getCode(),
                result.getMsg()
        ));
    }
}
