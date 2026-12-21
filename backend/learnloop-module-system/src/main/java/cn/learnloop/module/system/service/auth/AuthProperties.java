package cn.learnloop.module.system.service.auth;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 认证与双 Token 过期时间配置（前缀：learnloop.auth）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.auth")
public class AuthProperties {

    /** AccessToken 有效期，默认 2 小时 */
    private Duration accessTokenTtl = Duration.ofHours(2);

    /** RefreshToken 有效期，默认 14 天 */
    private Duration refreshTokenTtl = Duration.ofDays(14);
}
