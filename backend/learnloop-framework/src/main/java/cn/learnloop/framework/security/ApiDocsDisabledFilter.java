package cn.learnloop.framework.security;

import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.CommonResult;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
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

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (isApiDocRequest(request)) {
            SecurityFilterSupport.writeNoStoreErrorJson(
                    response,
                    HttpServletResponse.SC_NOT_FOUND,
                    CommonResult.error(GlobalErrorCodeConstants.NOT_FOUND, "请求地址不存在")
            );
            return;
        }
        filterChain.doFilter(request, response);
    }

    static boolean isApiDocRequest(HttpServletRequest request) {
        String path = SecurityFilterSupport.resolveRequestPath(request);
        if (path.isEmpty()) {
            return false;
        }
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
