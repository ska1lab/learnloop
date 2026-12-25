package cn.learnloop.framework.config;

import lombok.Data;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.List;

/**
 * Web 基础配置：CORS 过滤器与配置属性（learnloop.web）。
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(WebConfig.WebProperties.class)
public class WebConfig {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "learnloop.web.cors", name = "enabled", havingValue = "true", matchIfMissing = true)
    public CorsFilter corsFilter(WebProperties properties) {
        WebProperties.CorsProperties cors = properties.getCors();
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(cors.isAllowCredentials());
        if (cors.isAllowCredentials() && cors.getAllowedOriginPatterns().contains("*")) {
            throw new IllegalStateException("CORS wildcard origin '*' is forbidden when allowCredentials=true");
        }
        cors.getAllowedOriginPatterns().forEach(config::addAllowedOriginPattern);
        cors.getAllowedMethods().forEach(config::addAllowedMethod);
        cors.getAllowedHeaders().forEach(config::addAllowedHeader);
        config.setMaxAge(cors.getMaxAge());

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsFilter(source);
    }

    @Data
    @ConfigurationProperties(prefix = "learnloop.web")
    public static class WebProperties {

        private CorsProperties cors = new CorsProperties();

        @Data
        public static class CorsProperties {
            private boolean enabled = true;
            private List<String> allowedOriginPatterns = List.of(
                    "http://localhost:5173",
                    "http://127.0.0.1:5173",
                    "http://localhost:9000",
                    "http://127.0.0.1:9000"
            );
            private List<String> allowedMethods = List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
            private List<String> allowedHeaders = List.of("Authorization", "Content-Type", "X-LearnLoop-Request", "X-Password-Change-Token", "Idempotency-Key");
            private boolean allowCredentials = true;
            private long maxAge = 3600L;
        }
    }
}
