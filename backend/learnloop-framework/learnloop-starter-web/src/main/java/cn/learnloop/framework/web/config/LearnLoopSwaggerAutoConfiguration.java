package cn.learnloop.framework.web.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import lombok.Data;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * OpenAPI / Knife4j 文档基础自动装配。
 */
@AutoConfiguration
@ConditionalOnClass(OpenAPI.class)
@ConditionalOnProperty(prefix = "learnloop.swagger", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(LearnLoopSwaggerAutoConfiguration.SwaggerProperties.class)
public class LearnLoopSwaggerAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public OpenAPI learnLoopOpenAPI(SwaggerProperties properties) {
        return new OpenAPI()
                .info(new Info()
                        .title(properties.getTitle())
                        .description(properties.getDescription())
                        .version(properties.getVersion()));
    }

    @Data
    @ConfigurationProperties(prefix = "learnloop.swagger")
    public static class SwaggerProperties {
        private boolean enabled = true;
        private String title = "LearnLoop API";
        private String description = "基于检索增强生成与智能体的课程智能教学辅助平台接口文档";
        private String version = "1.0.0";
    }
}
