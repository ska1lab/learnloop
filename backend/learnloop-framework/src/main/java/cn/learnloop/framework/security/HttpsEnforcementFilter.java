package cn.learnloop.framework.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 生产环境 HTTPS 强制过滤器：配合 {@code server.forward-headers-strategy: framework}
 * 校验 {@link HttpServletRequest#isSecure()}，非豁免路径拒绝明文 HTTP 请求。
 */
public class HttpsEnforcementFilter extends OncePerRequestFilter {

    private static final String FORBIDDEN_HTTPS_JSON =
            "{\"code\":403,\"data\":null,\"msg\":\"生产环境仅允许通过 HTTPS 访问\",\"success\":false}";

    private final Set<String> exemptPaths;

    public HttpsEnforcementFilter(Collection<String> exemptPaths) {
        this.exemptPaths = exemptPaths == null
                ? Set.of("/api/health")
                : exemptPaths.stream()
                .filter(p -> p != null && !p.isBlank())
                .map(String::strip)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!request.isSecure() && !isExempt(request)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.getWriter().write(FORBIDDEN_HTTPS_JSON);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean isExempt(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null || uri.isEmpty()) {
            return false;
        }
        String contextPath = request.getContextPath();
        String path = (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath))
                ? uri.substring(contextPath.length())
                : uri;
        return exemptPaths.contains(path);
    }
}
