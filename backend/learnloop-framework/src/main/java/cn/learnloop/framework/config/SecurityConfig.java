package cn.learnloop.framework.config;

import cn.learnloop.common.exception.ErrorCode;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.ApiDocsDisabledFilter;
import cn.learnloop.framework.security.ClientTypeEnforcementFilter;
import cn.learnloop.framework.security.HttpsEnforcementFilter;
import cn.learnloop.framework.security.SecurityAuditPublisher;
import cn.learnloop.framework.security.SecurityFrameworkService;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.framework.security.TokenAuthenticationFilter;
import cn.learnloop.framework.security.TokenAuthenticator;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Data;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Spring Security 配置：无状态 Bearer Token 骨架，默认 fail-closed，统一返回 CommonResult JSON。
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(SecurityConfig.SecurityProperties.class)
public class SecurityConfig {

    private static final List<String> DEFAULT_PERMIT_ALL_URLS = List.of(
            "/api/health"
    );

    private static final List<String> API_DOC_URLS = List.of(
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/doc.html",
            "/webjars/**"
    );

    @Bean
    @ConditionalOnMissingBean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    @ConditionalOnMissingBean
    public TokenAuthenticator tokenAuthenticator() {
        return token -> Optional.empty();
    }

    @Bean("ss")
    @ConditionalOnMissingBean(name = "ss")
    public SecurityFrameworkService securityFrameworkService() {
        return new SecurityFrameworkService();
    }

    @Bean
    @ConditionalOnMissingBean
    public SecurityAuditPublisher securityAuditPublisher() {
        return (request, loginUser, reason) -> {
        };
    }

    @Bean
    @ConditionalOnMissingBean
    public TokenAuthenticationFilter tokenAuthenticationFilter(TokenAuthenticator tokenAuthenticator) {
        return new TokenAuthenticationFilter(tokenAuthenticator);
    }

    @Bean
    @ConditionalOnMissingBean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   SecurityProperties properties,
                                                   Environment environment,
                                                   TokenAuthenticationFilter tokenAuthenticationFilter,
                                                   SecurityAuditPublisher securityAuditPublisher) throws Exception {
        boolean swaggerEnabled = Boolean.TRUE.equals(
                environment.getProperty("learnloop.swagger.enabled", Boolean.class, true));

        List<String> permitAll = new ArrayList<>(DEFAULT_PERMIT_ALL_URLS);
        if (swaggerEnabled) {
            permitAll.addAll(API_DOC_URLS);
        }
        if (properties.getPermitAllUrls() != null) {
            permitAll.addAll(properties.getPermitAllUrls());
        }

        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> {
                })
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> {
                    headers.contentTypeOptions(Customizer.withDefaults());
                    headers.frameOptions(swaggerEnabled ? frame -> frame.sameOrigin() : frame -> frame.deny());
                    if (properties.isRequireHttps()) {
                        headers.httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true)
                                .maxAgeInSeconds(31536000));
                    }
                })
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(permitAll.toArray(String[]::new)).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            Object errorAttr = request.getAttribute(TokenAuthenticationFilter.AUTH_ERROR_CODE_ATTR);
                            Object statusAttr = request.getAttribute(TokenAuthenticationFilter.AUTH_ERROR_HTTP_STATUS_ATTR);
                            ErrorCode errorCode = errorAttr instanceof ErrorCode ec
                                    ? ec
                                    : GlobalErrorCodeConstants.UNAUTHORIZED;
                            int httpStatus = statusAttr instanceof Integer s
                                    ? s
                                    : HttpServletResponse.SC_UNAUTHORIZED;
                            writeErrorJson(response, httpStatus, CommonResult.error(errorCode));
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            securityAuditPublisher.publishAccessDenied(
                                    request, SecurityFrameworkUtils.getLoginUser().orElse(null), "ACCESS_DENIED");
                            writeErrorJson(response, HttpServletResponse.SC_FORBIDDEN,
                                    CommonResult.error(GlobalErrorCodeConstants.FORBIDDEN));
                        }))
                .addFilterBefore(tokenAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(new ClientTypeEnforcementFilter(securityAuditPublisher), TokenAuthenticationFilter.class);

        if (properties.isRequireHttps()) {
            http.addFilterBefore(new HttpsEnforcementFilter(properties.getHttpsExemptPaths()), TokenAuthenticationFilter.class);
        }
        if (!swaggerEnabled) {
            Class<? extends Filter> anchor = properties.isRequireHttps()
                    ? HttpsEnforcementFilter.class
                    : TokenAuthenticationFilter.class;
            http.addFilterBefore(new ApiDocsDisabledFilter(), anchor);
        }

        return http.build();
    }

    private static void writeErrorJson(HttpServletResponse response, int httpStatus, CommonResult<Void> result)
            throws IOException {
        response.setStatus(httpStatus);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        String json = String.format(
                "{\"code\":%d,\"data\":null,\"msg\":\"%s\",\"success\":false}",
                result.getCode(),
                result.getMsg() == null ? "" : result.getMsg().replace("\"", "\\\"")
        );
        response.getWriter().write(json);
    }

    @Data
    @ConfigurationProperties(prefix = "learnloop.security")
    public static class SecurityProperties {

        /** 是否强制 HTTPS 访问（生产环境强制开启） */
        private boolean requireHttps = false;

        /** HTTPS 强制检查豁免路径（默认仅健康检查探针） */
        private List<String> httpsExemptPaths = new ArrayList<>(List.of("/api/health"));

        /** 额外允许匿名访问的 URL 模式 */
        private List<String> permitAllUrls = new ArrayList<>();
    }
}
