package cn.learnloop.framework.web.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Web 基础配置属性（前缀：learnloop.web）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.web")
public class LearnLoopWebProperties {

    private CorsProperties cors = new CorsProperties();

    @Data
    public static class CorsProperties {
        private boolean enabled = true;
        private List<String> allowedOriginPatterns = List.of("*");
        private List<String> allowedMethods = List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
        private List<String> allowedHeaders = List.of("*");
        private boolean allowCredentials = true;
        private long maxAge = 3600L;
    }
}
