package cn.learnloop.web.config;

import cn.learnloop.framework.config.SecurityConfig;
import cn.learnloop.framework.config.SwaggerConfig;
import cn.learnloop.framework.config.WebConfig;
import cn.learnloop.system.ai.config.AiProperties;
import cn.learnloop.system.ai.service.model.AiAddressRules;
import cn.learnloop.system.system.service.auth.AuthProperties;
import cn.learnloop.system.system.service.bootstrap.DemoDataProperties;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 生产环境启动守卫（fail-fast）：在 DataSource / Flyway / Redisson 等外部连接 Bean 实例化前强校验关键安全与隔离配置。
 * <p>错误消息绝不包含密码或其他凭据值。</p>
 */
@Component
@Profile("prod")
public class ProductionEnvironmentGuard implements BeanFactoryPostProcessor, EnvironmentAware {

    private static final String MYBATIS_NO_LOGGING_IMPL =
            "org.apache.ibatis.logging.nologging.NoLoggingImpl";

    private static final Set<String> DISALLOWED_PLACEHOLDER_DB_PASSWORDS = Set.of(
            "learnloop_dev_only",
            "change_me_local_dev_only"
    );

    private static final String DISALLOWED_DEV_INVITATION_SECRET =
            "learnloop_dev_only_invitation_verifier_secret_key_2026";
    private static final int MIN_INVITATION_SECRET_BYTES = 32;

    private static final Set<String> LOOPBACK_HOSTS = Set.of(
            "localhost",
            "0.0.0.0",
            "::1",
            "[::1]"
    );

    private static final List<String> SQL_DEBUG_LOGGER_KEYS = List.of(
            "logging.level.root",
            "logging.level.org.apache.ibatis",
            "logging.level.org.springframework.jdbc",
            "logging.level.cn.learnloop.system"
    );

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        validate(this.environment);
    }

    public static void validate(Environment environment) {
        List<String> violations = collectViolations(environment);
        if (!violations.isEmpty()) {
            throw new IllegalStateException(
                    "Production environment validation failed: " + String.join("; ", violations));
        }
    }

    public static List<String> collectViolations(Environment environment) {
        List<String> violations = new ArrayList<>();

        Binder binder = Binder.get(environment);
        AuthProperties authProperties = binder.bind("learnloop.auth", AuthProperties.class)
                .orElseGet(AuthProperties::new);
        WebConfig.WebProperties webProperties = binder.bind("learnloop.web", WebConfig.WebProperties.class)
                .orElseGet(WebConfig.WebProperties::new);
        SecurityConfig.SecurityProperties securityProperties = binder.bind("learnloop.security", SecurityConfig.SecurityProperties.class)
                .orElseGet(SecurityConfig.SecurityProperties::new);
        DemoDataProperties demoDataProperties = binder.bind("learnloop.demo", DemoDataProperties.class)
                .orElseGet(DemoDataProperties::new);
        SwaggerConfig.SwaggerProperties swaggerProperties = binder.bind("learnloop.swagger", SwaggerConfig.SwaggerProperties.class)
                .orElseGet(SwaggerConfig.SwaggerProperties::new);
        AiProperties aiProperties = binder.bind("learnloop.ai", AiProperties.class)
                .orElseGet(AiProperties::new);

        if (environment.acceptsProfiles(Profiles.of("dev | test"))) {
            violations.add("prod profile must not be combined with dev or test profile");
        }

        String dbPassword = environment.getProperty("spring.datasource.password", "");
        if (dbPassword.isBlank()) {
            violations.add("DB_PASSWORD (spring.datasource.password) must not be blank in prod");
        } else if (DISALLOWED_PLACEHOLDER_DB_PASSWORDS.contains(dbPassword.strip())) {
            violations.add("DB_PASSWORD must not use a development placeholder password in prod");
        }

        if (demoDataProperties.isEnabled()) {
            violations.add("learnloop.demo.enabled must be false in prod");
        }

        // fail-closed：缺失开关按默认开启视为违规
        if (swaggerProperties.isEnabled()) {
            violations.add("learnloop.swagger.enabled must be false in prod");
        }
        if (Boolean.TRUE.equals(environment.getProperty("springdoc.api-docs.enabled", Boolean.class, true))) {
            violations.add("springdoc.api-docs.enabled must be false in prod");
        }
        if (Boolean.TRUE.equals(environment.getProperty("springdoc.swagger-ui.enabled", Boolean.class, true))) {
            violations.add("springdoc.swagger-ui.enabled must be false in prod");
        }

        String mybatisLogImpl = environment.getProperty("mybatis-plus.configuration.log-impl", "").strip();
        if (!mybatisLogImpl.isEmpty() && !MYBATIS_NO_LOGGING_IMPL.equals(mybatisLogImpl)) {
            violations.add("mybatis-plus.configuration.log-impl must be NoLoggingImpl in prod");
        }
        for (String loggerKey : SQL_DEBUG_LOGGER_KEYS) {
            String level = environment.getProperty(loggerKey, "").strip().toUpperCase(Locale.ROOT);
            if ("DEBUG".equals(level) || "TRACE".equals(level)) {
                violations.add(loggerKey + " must not be DEBUG or TRACE in prod");
            }
        }

        if (!authProperties.isCookieSecure()) {
            violations.add("learnloop.auth.cookie-secure must be true in prod");
        }
        if (!securityProperties.isRequireHttps()) {
            violations.add("learnloop.security.require-https must be true in prod");
        }

        validateHttpsOrigins("learnloop.auth.trusted-origins", authProperties.getTrustedOrigins(), violations);
        validateHttpsOrigins(
                "learnloop.web.cors.allowed-origin-patterns",
                webProperties.getCors() == null ? List.of() : webProperties.getCors().getAllowedOriginPatterns(),
                violations
        );

        String invitationSecret = environment.getProperty("learnloop.course.invitation.verifier-secret", "");
        if (invitationSecret.isBlank()) {
            violations.add("learnloop.course.invitation.verifier-secret must not be blank in prod");
        } else if (DISALLOWED_DEV_INVITATION_SECRET.equals(invitationSecret.strip())) {
            violations.add("learnloop.course.invitation.verifier-secret must not use the development placeholder value in prod");
        } else if (invitationSecret.strip().getBytes(StandardCharsets.UTF_8).length < MIN_INVITATION_SECRET_BYTES) {
            violations.add("learnloop.course.invitation.verifier-secret must be at least 32 bytes in prod");
        }

        validateAiProperties(aiProperties, violations);

        return violations;
    }

    private static void validateAiProperties(AiProperties aiProperties, List<String> violations) {
        AiProperties.Outbound outbound = aiProperties.getOutbound();
        if (outbound == null) {
            return;
        }
        if (outbound.isAllowLocalTargets()) {
            violations.add("learnloop.ai.outbound.allow-local-targets must be false in prod");
        }
        validateAiApprovedTargets(outbound.getApprovedTargets(), violations);
    }

    private static void validateAiApprovedTargets(List<String> targets, List<String> violations) {
        if (targets == null) {
            return;
        }
        String propertyName = "learnloop.ai.outbound.approved-targets";
        for (String raw : targets) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String target = raw.strip();
            if (target.contains("*")) {
                violations.add(propertyName + " must not contain wildcard '*': " + target);
                continue;
            }
            for (int i = 0; i < target.length(); i++) {
                char c = target.charAt(i);
                if (c <= 0x20 || c >= 0x7F || c == '\\' || c == '%' || c == '?' || c == '#') {
                    violations.add(propertyName + " contains invalid character: " + target);
                    break;
                }
            }
            if (!target.toLowerCase(Locale.ROOT).startsWith("https://")) {
                violations.add(propertyName + " must use https:// scheme in prod: " + target);
                continue;
            }
            try {
                URI uri = URI.create(target);
                String host = uri.getHost();
                if (host == null || host.isBlank()) {
                    violations.add(propertyName + " contains invalid HTTPS target: " + target);
                    continue;
                }
                if (uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                    violations.add(propertyName + " must not contain userinfo, query or fragment in prod: " + target);
                    continue;
                }
                String rawPath = uri.getRawPath();
                if (rawPath != null && !rawPath.isEmpty()) {
                    if (!rawPath.startsWith("/") || rawPath.contains("//") || rawPath.contains("/./")
                            || rawPath.endsWith("/.") || rawPath.contains("/../") || rawPath.endsWith("/..")) {
                        violations.add(propertyName + " contains invalid path prefix: " + target);
                        continue;
                    }
                }
                String hostLower = host.toLowerCase(Locale.ROOT);
                if (isLoopbackHost(hostLower) || hostLower.endsWith(".localhost")) {
                    violations.add(propertyName + " must not allow loopback host in prod: " + target);
                    continue;
                }
                String literalHost = hostLower.startsWith("[") || AiAddressRules.isLiteral(hostLower)
                        ? hostLower : null;
                if (literalHost != null) {
                    InetAddress address = AiAddressRules.parseLiteral(literalHost);
                    if (address == null || !AiAddressRules.isAllowed(address, false)) {
                        violations.add(propertyName + " must not target private, loopback or link-local address in prod: " + target);
                    }
                }
            } catch (IllegalArgumentException ex) {
                violations.add(propertyName + " contains malformed target: " + target);
            }
        }
    }

    private static void validateHttpsOrigins(String propertyName, List<String> origins, List<String> violations) {
        if (origins == null || origins.isEmpty()) {
            violations.add(propertyName + " must declare at least one explicit HTTPS origin in prod");
            return;
        }
        boolean hasValidEntry = false;
        for (String raw : origins) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            hasValidEntry = true;
            String origin = raw.strip();
            if (origin.contains("*")) {
                violations.add(propertyName + " must not contain wildcard '*': " + origin);
                continue;
            }
            if (!origin.toLowerCase(Locale.ROOT).startsWith("https://")) {
                violations.add(propertyName + " must use https:// scheme in prod: " + origin);
                continue;
            }
            try {
                URI uri = URI.create(origin);
                String host = uri.getHost();
                if (host == null || host.isBlank()) {
                    violations.add(propertyName + " contains invalid HTTPS origin: " + origin);
                } else if (uri.getUserInfo() != null
                        || (uri.getRawPath() != null && !uri.getRawPath().isEmpty())
                        || uri.getRawQuery() != null
                        || uri.getRawFragment() != null) {
                    violations.add(propertyName + " must be a bare origin (scheme + host[:port]) in prod: " + origin);
                } else if (isLoopbackHost(host)) {
                    violations.add(propertyName + " must not allow loopback host in prod: " + origin);
                }
            } catch (IllegalArgumentException ex) {
                violations.add(propertyName + " contains malformed origin: " + origin);
            }
        }
        if (!hasValidEntry) {
            violations.add(propertyName + " must declare at least one explicit HTTPS origin in prod");
        }
    }

    private static boolean isLoopbackHost(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return LOOPBACK_HOSTS.contains(lower) || lower.startsWith("127.");
    }
}
