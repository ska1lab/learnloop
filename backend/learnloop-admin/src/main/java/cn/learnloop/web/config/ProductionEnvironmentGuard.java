package cn.learnloop.web.config;

import cn.learnloop.framework.config.SecurityConfig;
import cn.learnloop.framework.config.WebConfig;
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

import java.net.URI;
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

    private static final Set<String> DISALLOWED_PLACEHOLDER_DB_PASSWORDS = Set.of(
            "learnloop_dev_only",
            "change_me_local_dev_only"
    );

    private static final Set<String> LOOPBACK_HOSTS = Set.of(
            "localhost",
            "127.0.0.1",
            "0.0.0.0",
            "::1",
            "[::1]"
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

        if (Boolean.TRUE.equals(environment.getProperty("learnloop.swagger.enabled", Boolean.class, false))) {
            violations.add("learnloop.swagger.enabled must be false in prod");
        }
        if (Boolean.TRUE.equals(environment.getProperty("springdoc.api-docs.enabled", Boolean.class, false))) {
            violations.add("springdoc.api-docs.enabled must be false in prod");
        }
        if (Boolean.TRUE.equals(environment.getProperty("springdoc.swagger-ui.enabled", Boolean.class, false))) {
            violations.add("springdoc.swagger-ui.enabled must be false in prod");
        }

        String mybatisLogImpl = environment.getProperty("mybatis-plus.configuration.log-impl", "");
        if (mybatisLogImpl.toLowerCase(Locale.ROOT).contains("stdout")) {
            violations.add("mybatis-plus.configuration.log-impl must not output SQL to stdout in prod");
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

        return violations;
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
                } else if (LOOPBACK_HOSTS.contains(host.toLowerCase(Locale.ROOT))) {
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
}
