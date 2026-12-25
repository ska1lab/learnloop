package cn.learnloop.framework.security;

import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.CommonResult;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 生产环境 HTTPS 强制过滤器：配合 {@code server.forward-headers-strategy: framework}
 * 校验 {@link HttpServletRequest#isSecure()}，非豁免路径拒绝明文 HTTP 请求。
 * <p>生产部署时必须在可信反向代理处终结 TLS 并覆盖 {@code X-Forwarded-Proto}，后端端口不对公网直露。</p>
 */
public class HttpsEnforcementFilter extends OncePerRequestFilter {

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
            SecurityFilterSupport.writeNoStoreErrorJson(
                    response,
                    HttpServletResponse.SC_FORBIDDEN,
                    CommonResult.error(GlobalErrorCodeConstants.FORBIDDEN, "生产环境仅允许通过 HTTPS 访问")
            );
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean isExempt(HttpServletRequest request) {
        String path = SecurityFilterSupport.resolveRequestPath(request);
        return !path.isEmpty() && exemptPaths.contains(path);
    }
}
