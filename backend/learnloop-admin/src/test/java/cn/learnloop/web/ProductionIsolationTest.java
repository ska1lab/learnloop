package cn.learnloop.web;

import cn.learnloop.framework.config.SecurityConfig;
import cn.learnloop.framework.security.ApiDocsDisabledFilter;
import cn.learnloop.framework.security.HttpsEnforcementFilter;
import cn.learnloop.system.system.service.bootstrap.AdminBootstrapService;
import cn.learnloop.system.system.service.bootstrap.BootstrapConfiguration;
import cn.learnloop.system.system.service.bootstrap.DemoDataBootstrapService;
import cn.learnloop.web.config.ProductionEnvironmentGuard;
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
        assertTrue(message.contains("stdout"));
        assertTrue(message.contains("cookie-secure"));
        assertTrue(message.contains("require-https"));
        assertTrue(message.contains("trusted-origins"));
        assertTrue(message.contains("allowed-origin-patterns"));
    }

    @Test
    void demoBootstrapRunnerIsNeverRegisteredWhenProdProfileIsActive() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(BootstrapConfiguration.class)
                .withBean(AdminBootstrapService.class, () -> mock(AdminBootstrapService.class))
                .withBean(DemoDataBootstrapService.class, () -> mock(DemoDataBootstrapService.class))
                .withPropertyValues("learnloop.demo.enabled=true");

        runner.withPropertyValues("spring.profiles.active=prod").run(ctx ->
                assertFalse(ctx.containsBean("demoDataBootstrapRunner")));

        runner.withPropertyValues("spring.profiles.active=prod,dev").run(ctx ->
                assertFalse(ctx.containsBean("demoDataBootstrapRunner")));

        runner.withPropertyValues("spring.profiles.active=dev").run(ctx ->
                assertTrue(ctx.containsBean("demoDataBootstrapRunner")));

        runner.withPropertyValues("spring.profiles.active=test").run(ctx ->
                assertTrue(ctx.containsBean("demoDataBootstrapRunner")));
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
        return env;
    }
}
