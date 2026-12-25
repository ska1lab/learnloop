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
import java.util.Set;

/**
 * 文档关闭时统一拦截 OpenAPI / Swagger UI / Knife4j 静态资源路径并返回 404 CommonResult。
 * <p>避免 knife4j-openapi3-ui WebJar 在关闭 springdoc 后仍被静态资源处理器直接返回。</p>
 */
public class ApiDocsDisabledFilter extends OncePerRequestFilter {

    private static final Set<String> EXACT_PATHS = Set.of(
            "/v3/api-docs",
            "/swagger-ui.html",
            "/doc.html"
    );

    private static final String[] PATH_PREFIXES = {
            "/v3/api-docs/",
            "/swagger-ui/",
            "/webjars/"
    };

    private static final String NOT_FOUND_JSON =
            "{\"code\":404,\"data\":null,\"msg\":\"请求地址不存在\",\"success\":false}";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (isApiDocRequest(request)) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.getWriter().write(NOT_FOUND_JSON);
            return;
        }
        filterChain.doFilter(request, response);
    }

    static boolean isApiDocRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null || uri.isEmpty()) {
            return false;
        }
        String contextPath = request.getContextPath();
        String path = (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath))
                ? uri.substring(contextPath.length())
                : uri;
        if (EXACT_PATHS.contains(path)) {
            return true;
        }
        for (String prefix : PATH_PREFIXES) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
