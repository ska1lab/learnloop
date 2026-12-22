package cn.learnloop.framework.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * Bearer Token 认证过滤器：异常或无效 Token 时保持未认证状态（fail-closed）。
 */
@Slf4j
public class TokenAuthenticationFilter extends OncePerRequestFilter {

    public static final String AUTH_ERROR_CODE_ATTR = "learnloop.auth.errorCode";
    public static final String AUTH_ERROR_HTTP_STATUS_ATTR = "learnloop.auth.httpStatus";

    private final TokenAuthenticator tokenAuthenticator;

    public TokenAuthenticationFilter(TokenAuthenticator tokenAuthenticator) {
        this.tokenAuthenticator = tokenAuthenticator;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String token = SecurityFrameworkUtils.obtainAuthorization(request);
        if (token != null) {
            try {
                Optional<LoginUser> loginUser = tokenAuthenticator.authenticate(token);
                loginUser.ifPresent(SecurityFrameworkUtils::setLoginUser);
            } catch (TokenAuthFailureException ex) {
                SecurityContextHolder.clearContext();
                request.setAttribute(AUTH_ERROR_CODE_ATTR, ex.getErrorCode());
                request.setAttribute(AUTH_ERROR_HTTP_STATUS_ATTR, ex.getHttpStatus());
            } catch (Exception ex) {
                SecurityContextHolder.clearContext();
                log.warn("[tokenAuth][uri={} failed={}]", request.getRequestURI(), ex.getClass().getSimpleName());
            }
        }
        filterChain.doFilter(request, response);
    }
}
