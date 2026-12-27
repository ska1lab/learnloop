package cn.learnloop.web;

import cn.learnloop.framework.config.SecurityConfig;
import cn.learnloop.framework.security.ApiDocsDisabledFilter;
import cn.learnloop.framework.security.HttpsEnforcementFilter;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.service.auth.AuthProperties;
import cn.learnloop.system.system.service.bootstrap.AdminBootstrapService;
import cn.learnloop.system.system.service.bootstrap.BootstrapConfiguration;
import cn.learnloop.system.system.service.bootstrap.DemoDataBootstrapService;
import cn.learnloop.web.config.ProductionEnvironmentGuard;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import cn.learnloop.web.controller.common.HealthController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 生产环境隔离与安全防护测试（D08）：
 * <ul>
 *     <li>Swagger / Knife4j / webjars 在关闭时统一返回 404</li>
 *     <li>强制 HTTPS 与安全响应头</li>
 *     <li>ProductionEnvironmentGuard 对不安全配置 fail-fast</li>
 *     <li>BootstrapConfiguration 在 prod / prod,dev 下绝不装配演示数据 Runner</li>
 * </ul>
 */
@WebMvcTest(HealthController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "learnloop.swagger.enabled=false",
        "learnloop.security.require-https=true",
        "learnloop.security.https-exempt-paths[0]=/api/health"
})
class ProductionIsolationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void blocksAllApiDocsAndKnife4jStaticPathsWhenDisabled() throws Exception {
        for (String path : List.of(
                "/v3/api-docs",
                "/v3/api-docs/swagger-config",
                "/swagger-ui.html",
                "/swagger-ui/index.html",
                "/doc.html",
                "/webjars/js/app.js"
        )) {
            mockMvc.perform(get(path))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value(404))
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(header().string("Cache-Control", "no-store"));
        }
    }

    @Test
    void apiDocsDisabledFilterReturns404EvenForAuthenticatedRequest() throws Exception {
        ApiDocsDisabledFilter filter = new ApiDocsDisabledFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/doc.html");
        request.addHeader("Authorization", "Bearer valid-session-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(404, response.getStatus());
        assertEquals(null, chain.getRequest());
    }

    @Test
    void enforcesHttpsExceptHealthProbeAndSetsSecurityHeaders() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"));

        mockMvc.perform(post("/api/web/auth/login"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/api/health").secure(true))
                .andExpect(status().isOk())
                .andExpect(header().exists("Strict-Transport-Security"));
    }

    @Test
    void httpsEnforcementFilterAllowsSecureRequestsAndRejectsPlaintext() throws Exception {
        HttpsEnforcementFilter filter = new HttpsEnforcementFilter(List.of("/api/health"));

        MockHttpServletRequest plain = new MockHttpServletRequest("POST", "/api/web/auth/login");
        plain.setSecure(false);
        MockHttpServletResponse plainResp = new MockHttpServletResponse();
        MockFilterChain plainChain = new MockFilterChain();
        filter.doFilter(plain, plainResp, plainChain);
        assertEquals(403, plainResp.getStatus());
        assertEquals(null, plainChain.getRequest());

        MockHttpServletRequest secure = new MockHttpServletRequest("POST", "/api/web/auth/login");
        secure.setSecure(true);
        MockHttpServletResponse secureResp = new MockHttpServletResponse();
        MockFilterChain secureChain = new MockFilterChain();
        filter.doFilter(secure, secureResp, secureChain);
        assertEquals(200, secureResp.getStatus());
        assertEquals(secure, secureChain.getRequest());
    }

    @Test
    void productionGuardPassesForValidHttpsProdConfiguration() {
        MockEnvironment env = validProdEnv();

        assertTrue(ProductionEnvironmentGuard.collectViolations(env).isEmpty());
    }

    @Test
    void productionGuardRejectsEmptyOrigins() {
        MockEnvironment env = validProdEnv();
        env.setProperty("learnloop.auth.trusted-origins", "");
        env.setProperty("learnloop.web.cors.allowed-origin-patterns", "");

        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> ProductionEnvironmentGuard.validate(env)
        );
        assertTrue(ex.getMessage().contains("learnloop.auth.trusted-origins"));
        assertTrue(ex.getMessage().contains("learnloop.web.cors.allowed-origin-patterns"));
    }

    @Test
    void productionGuardFailsClosedWhenSwaggerAndSpringdocFlagsAreMissing() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("spring.datasource.password", "Strong-Prod-DB-Pass-2026!");
        env.setProperty("learnloop.demo.enabled", "false");
        env.setProperty("mybatis-plus.configuration.log-impl", "org.apache.ibatis.logging.nologging.NoLoggingImpl");
        env.setProperty("learnloop.auth.cookie-secure", "true");
        env.setProperty("learnloop.auth.trusted-origins", "https://web.learnloop.edu.cn");
        env.setProperty("learnloop.web.cors.allowed-origin-patterns", "https://web.learnloop.edu.cn");
        env.setProperty("learnloop.security.require-https", "true");

        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> ProductionEnvironmentGuard.validate(env)
        );
        assertTrue(ex.getMessage().contains("learnloop.swagger.enabled"));
        assertTrue(ex.getMessage().contains("springdoc.api-docs.enabled"));
        assertTrue(ex.getMessage().contains("springdoc.swagger-ui.enabled"));
    }

    @Test
    void productionGuardRejectsSqlDebugImplsDebugLogLevelsAndMalformedOrigins() {
        MockEnvironment env = validProdEnv();
        env.setProperty("mybatis-plus.configuration.log-impl", "org.apache.ibatis.logging.slf4j.Slf4jImpl");
        env.setProperty("logging.level.org.springframework.jdbc", "DEBUG");
        env.setProperty("learnloop.auth.trusted-origins", "https://127.0.0.2:8443,https://user@web.learnloop.edu.cn,https://web.learnloop.edu.cn/app");

        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> ProductionEnvironmentGuard.validate(env)
        );
        String msg = ex.getMessage();
        assertTrue(msg.contains("NoLoggingImpl"));
        assertTrue(msg.contains("logging.level.org.springframework.jdbc"));
        assertTrue(msg.contains("loopback"));
        assertTrue(msg.contains("bare origin"));
    }

    @Test
    void writeRefreshCookieSetsSecureHttpOnlyWhenProdCookieSecureEnabled() {
        AuthProperties props = new AuthProperties();
        props.setCookieSecure(true);
        MockHttpServletResponse response = new MockHttpServletResponse();

        AuthControllerSupport.writeRefreshCookie(response, ClientType.WEB, "dummy-token", 600, props);

        String setCookie = response.getHeader("Set-Cookie");
        assertTrue(setCookie != null && setCookie.contains("HttpOnly") && setCookie.contains("Secure"));
        assertTrue(setCookie.contains("SameSite=Lax"));
        assertTrue(setCookie.contains("Path=/api/web/auth"));
    }

    @Test
    void productionGuardRejectsUnsafeConfigsWithoutLeakingPassword() {
        String leakedPassword = "learnloop_dev_only";
        MockEnvironment env = validProdEnv();
        env.setActiveProfiles("prod", "dev");
        env.setProperty("spring.datasource.password", leakedPassword);
        env.setProperty("learnloop.demo.enabled", "true");
        env.setProperty("learnloop.swagger.enabled", "true");
        env.setProperty("springdoc.api-docs.enabled", "true");
        env.setProperty("springdoc.swagger-ui.enabled", "true");
        env.setProperty("mybatis-plus.configuration.log-impl", "org.apache.ibatis.logging.stdout.StdOutImpl");
        env.setProperty("learnloop.auth.cookie-secure", "false");
        env.setProperty("learnloop.auth.trusted-origins", "http://localhost:5173,https://*");
        env.setProperty("learnloop.web.cors.allowed-origin-patterns", "");
        env.setProperty("learnloop.security.require-https", "false");

        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> ProductionEnvironmentGuard.validate(env)
        );

        String message = ex.getMessage();
        assertFalse(message.contains(leakedPassword));
        assertTrue(message.contains("dev or test"));
        assertTrue(message.contains("placeholder"));
        assertTrue(message.contains("learnloop.demo.enabled"));
        assertTrue(message.contains("learnloop.swagger.enabled"));
        assertTrue(message.contains("springdoc.api-docs.enabled"));
        assertTrue(message.contains("springdoc.swagger-ui.enabled"));
        assertTrue(message.contains("NoLoggingImpl"));
        assertTrue(message.contains("cookie-secure"));
        assertTrue(message.contains("require-https"));
        assertTrue(message.contains("trusted-origins"));
        assertTrue(message.contains("allowed-origin-patterns"));
    }

    @Test
    void productionGuardRejectsUnsafeInvitationSecretWithoutLeakingIt() {
        MockEnvironment blankEnv = validProdEnv();
        blankEnv.setProperty("learnloop.course.invitation.verifier-secret", "");
        IllegalStateException blankEx = assertThrows(
                IllegalStateException.class,
                () -> ProductionEnvironmentGuard.validate(blankEnv)
        );
        assertTrue(blankEx.getMessage().contains("learnloop.course.invitation.verifier-secret"));

        String devPlaceholder = "learnloop_dev_only_invitation_verifier_secret_key_2026";
        MockEnvironment placeholderEnv = validProdEnv();
        placeholderEnv.setProperty("learnloop.course.invitation.verifier-secret", devPlaceholder);
        IllegalStateException placeholderEx = assertThrows(
                IllegalStateException.class,
                () -> ProductionEnvironmentGuard.validate(placeholderEnv)
        );
        assertTrue(placeholderEx.getMessage().contains("placeholder"));
        assertFalse(placeholderEx.getMessage().contains(devPlaceholder));

        String shortSecret = "too-short-secret-value";
        MockEnvironment shortEnv = validProdEnv();
        shortEnv.setProperty("learnloop.course.invitation.verifier-secret", shortSecret);
        IllegalStateException shortEx = assertThrows(
                IllegalStateException.class,
                () -> ProductionEnvironmentGuard.validate(shortEnv)
        );
        assertTrue(shortEx.getMessage().contains("32 bytes"));
        assertFalse(shortEx.getMessage().contains(shortSecret));
    }

    @Test
    void productionGuardRejectsUnsafeAiOutboundTargetsAndAllowsHttpsPrefix() {
        MockEnvironment valid = validProdEnv();
        valid.setProperty("learnloop.ai.outbound.allow-local-targets", "false");
        valid.setProperty("learnloop.ai.outbound.approved-targets[0]", "https://api.learnloop.edu.cn/v1");
        valid.setProperty("learnloop.ai.outbound.approved-targets[1]", "https://chat.example.com:8443/openai");
        assertTrue(ProductionEnvironmentGuard.collectViolations(valid).isEmpty());

        MockEnvironment local = validProdEnv();
        local.setProperty("learnloop.ai.outbound.allow-local-targets", "true");
        IllegalStateException localEx = assertThrows(
                IllegalStateException.class, () -> ProductionEnvironmentGuard.validate(local));
        assertTrue(localEx.getMessage().contains("learnloop.ai.outbound.allow-local-targets"));

        MockEnvironment targets = validProdEnv();
        targets.setProperty("learnloop.ai.outbound.approved-targets[0]", "http://api.learnloop.edu.cn");
        targets.setProperty("learnloop.ai.outbound.approved-targets[1]", "https://localhost:8443");
        targets.setProperty("learnloop.ai.outbound.approved-targets[2]", "https://10.0.0.8/v1");
        targets.setProperty("learnloop.ai.outbound.approved-targets[3]", "https://[::1]/v1");
        targets.setProperty("learnloop.ai.outbound.approved-targets[4]", "https://*.example.com");
        targets.setProperty("learnloop.ai.outbound.approved-targets[5]", "https://user@api.example.com");
        targets.setProperty("learnloop.ai.outbound.approved-targets[6]", "https://169.254.169.254/latest");
        IllegalStateException targetsEx = assertThrows(
                IllegalStateException.class, () -> ProductionEnvironmentGuard.validate(targets));
        String message = targetsEx.getMessage();
        assertTrue(message.contains("https:// scheme"));
        assertTrue(message.contains("loopback"));
        assertTrue(message.contains("private, loopback or link-local"));
        assertTrue(message.contains("wildcard"));
        assertTrue(message.contains("userinfo"));
    }

    @Test
    void demoBootstrapRunnerIsNeverRegisteredWhenProdProfileIsActive() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(BootstrapConfiguration.class)
                .withBean(AdminBootstrapService.class, () -> mock(AdminBootstrapService.class))
                .withBean(DemoDataBootstrapService.class, () -> mock(DemoDataBootstrapService.class))
                .withBean(cn.learnloop.system.course.service.bootstrap.CourseDemoDataBootstrapService.class,
                        () -> mock(cn.learnloop.system.course.service.bootstrap.CourseDemoDataBootstrapService.class))
                .withBean(cn.learnloop.system.course.service.bootstrap.CourseDemoTeachingDataBootstrapService.class,
                        () -> mock(cn.learnloop.system.course.service.bootstrap.CourseDemoTeachingDataBootstrapService.class))
                .withPropertyValues("learnloop.demo.enabled=true");

        runner.withPropertyValues("spring.profiles.active=prod").run(ctx -> {
            assertFalse(ctx.containsBean("demoDataBootstrapRunner"));
            assertFalse(ctx.containsBean("courseDemoDataBootstrapRunner"));
            assertFalse(ctx.containsBean("courseDemoTeachingDataBootstrapRunner"));
        });

        runner.withPropertyValues("spring.profiles.active=prod,dev").run(ctx -> {
            assertFalse(ctx.containsBean("demoDataBootstrapRunner"));
            assertFalse(ctx.containsBean("courseDemoDataBootstrapRunner"));
            assertFalse(ctx.containsBean("courseDemoTeachingDataBootstrapRunner"));
        });

        runner.withPropertyValues("spring.profiles.active=dev").run(ctx -> {
            assertTrue(ctx.containsBean("demoDataBootstrapRunner"));
            assertTrue(ctx.containsBean("courseDemoDataBootstrapRunner"));
            assertTrue(ctx.containsBean("courseDemoTeachingDataBootstrapRunner"));
        });

        runner.withPropertyValues("spring.profiles.active=test").run(ctx -> {
            assertTrue(ctx.containsBean("demoDataBootstrapRunner"));
            assertTrue(ctx.containsBean("courseDemoDataBootstrapRunner"));
            assertTrue(ctx.containsBean("courseDemoTeachingDataBootstrapRunner"));
        });
    }

    private static MockEnvironment validProdEnv() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("spring.datasource.password", "Strong-Prod-DB-Pass-2026!");
        env.setProperty("learnloop.demo.enabled", "false");
        env.setProperty("learnloop.swagger.enabled", "false");
        env.setProperty("springdoc.api-docs.enabled", "false");
        env.setProperty("springdoc.swagger-ui.enabled", "false");
        env.setProperty("mybatis-plus.configuration.log-impl", "org.apache.ibatis.logging.nologging.NoLoggingImpl");
        env.setProperty("learnloop.auth.cookie-secure", "true");
        env.setProperty("learnloop.auth.trusted-origins", "https://web.learnloop.edu.cn,https://m.learnloop.edu.cn");
        env.setProperty("learnloop.web.cors.allowed-origin-patterns", "https://web.learnloop.edu.cn,https://m.learnloop.edu.cn");
        env.setProperty("learnloop.security.require-https", "true");
        env.setProperty("learnloop.course.invitation.verifier-secret", "Prod-Only-Invitation-Hmac-Secret-2026-Minimum-32-Bytes!");
        return env;
    }
}
