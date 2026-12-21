package cn.learnloop.framework.security.config;

import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.framework.security.core.filter.TokenAuthenticationFilter;
import cn.learnloop.framework.security.core.handler.SecurityExceptionHandler;
import cn.learnloop.framework.security.core.service.SecurityFrameworkService;
import cn.learnloop.framework.security.core.service.TokenAuthenticator;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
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
 * Spring Security 自动装配：无状态双 Token 骨架，默认 fail-closed，统一返回 CommonResult JSON。
 */
@AutoConfiguration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(LearnLoopSecurityProperties.class)
public class LearnLoopSecurityAutoConfiguration {

    private static final List<String> DEFAULT_PERMIT_ALL_URLS = List.of(
            "/api/health",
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
    public SecurityExceptionHandler securityExceptionHandler() {
        return new SecurityExceptionHandler();
    }

    @Bean
    @ConditionalOnMissingBean
    public TokenAuthenticationFilter tokenAuthenticationFilter(TokenAuthenticator tokenAuthenticator) {
        return new TokenAuthenticationFilter(tokenAuthenticator);
    }

    @Bean
    @ConditionalOnMissingBean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   LearnLoopSecurityProperties properties,
                                                   TokenAuthenticationFilter tokenAuthenticationFilter) throws Exception {
        List<String> permitAll = new ArrayList<>(DEFAULT_PERMIT_ALL_URLS);
        if (properties.getPermitAllUrls() != null) {
            permitAll.addAll(properties.getPermitAllUrls());
        }

        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> {
                })
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers.frameOptions(frame -> frame.disable()))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(permitAll.toArray(String[]::new)).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) ->
                                writeErrorJson(response, HttpServletResponse.SC_UNAUTHORIZED,
                                        CommonResult.error(GlobalErrorCodeConstants.UNAUTHORIZED)))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                writeErrorJson(response, HttpServletResponse.SC_FORBIDDEN,
                                        CommonResult.error(GlobalErrorCodeConstants.FORBIDDEN))))
                .addFilterBefore(tokenAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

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
}
