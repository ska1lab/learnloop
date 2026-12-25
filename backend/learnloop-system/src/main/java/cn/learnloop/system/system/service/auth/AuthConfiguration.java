package cn.learnloop.system.system.service.auth;

import cn.learnloop.system.system.service.retention.DataRetentionProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 认证与数据留存配置装配。
 */
@Configuration
@EnableConfigurationProperties({AuthProperties.class, DataRetentionProperties.class})
public class AuthConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public Clock systemUtcClock() {
        return Clock.systemUTC();
    }
}
