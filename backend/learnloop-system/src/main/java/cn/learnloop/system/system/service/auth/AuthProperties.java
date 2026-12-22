package cn.learnloop.system.system.service.auth;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * M1 认证、会话、Cookie 与限流配置（prefix: {@code learnloop.auth}）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.auth")
public class AuthProperties {

    private Duration accessTokenTtl = Duration.ofMinutes(30);
    private Duration webRefreshTokenTtl = Duration.ofDays(7);
    private Duration mobileRefreshTokenTtl = Duration.ofDays(14);
    private Duration passwordChangeTokenTtl = Duration.ofMinutes(10);

    private boolean cookieSecure = false;
    private String cookieSameSite = "Lax";

    private List<String> trustedOrigins = new ArrayList<>(List.of(
            "http://localhost:5173",
            "http://127.0.0.1:5173",
            "http://localhost:9000",
            "http://127.0.0.1:9000"
    ));

    private int loginAccountMaxFailures = 5;
    private Duration loginAccountWindow = Duration.ofMinutes(10);
    private Duration loginAccountBlock = Duration.ofMinutes(15);

    private int loginIpMaxFailures = 30;
    private Duration loginIpWindow = Duration.ofMinutes(1);
    private Duration loginIpBlock = Duration.ofMinutes(5);

    private int adminMaxConcurrentSessions = 2;
    private int regularMaxConcurrentSessions = 3;

    private int sessionRefreshMaxPerMinute = 10;
    private int changePasswordMaxFailures = 5;
    private Duration changePasswordWindow = Duration.ofMinutes(10);
    private Duration changePasswordBlock = Duration.ofMinutes(15);
}
