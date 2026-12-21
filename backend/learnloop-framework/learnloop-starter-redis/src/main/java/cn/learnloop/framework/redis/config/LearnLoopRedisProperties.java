package cn.learnloop.framework.redis.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Redis / 缓存基础配置属性（前缀：learnloop.redis）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.redis")
public class LearnLoopRedisProperties {

    /** 缓存键前缀 */
    private String keyPrefix = "learnloop:";

    /** 默认缓存过期时间 */
    private Duration defaultTtl = Duration.ofHours(1);
}
