package cn.learnloop.web;

import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.aop.framework.Advised;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 R03 登录失败审计无嵌套事务与小连接池抗压集成测试（覆盖 D01）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(LoginTransactionPoolPostgresTest.AuditFaultConfiguration.class)
class LoginTransactionPoolPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_r03_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:r03:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "PoolPassphrase-2026!";

    private static final AtomicBoolean FAIL_LOGIN_FAILURE_AUDIT = new AtomicBoolean(false);
    private static final AtomicBoolean FAIL_LOGIN_SUCCESS_AUDIT = new AtomicBoolean(false);
    private static final AtomicBoolean AUDIT_PROXY_HOOKED = new AtomicBoolean(false);

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) throws Exception {
        dbPassword = System.getenv("DB_PASSWORD");

        String baseUrl = envOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:5434/learnloop");
        dbUser = envOrDefault("DB_USERNAME", "learnloop");
        String adminUrl = replaceDatabase(baseUrl, "postgres");
        dbUrl = replaceDatabase(baseUrl, TEMP_DB);

        try (Connection conn = DriverManager.getConnection(adminUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("CREATE DATABASE \"" + TEMP_DB + "\"");
        }
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("CREATE EXTENSION IF NOT EXISTS vector");
        }

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try (Connection conn = DriverManager.getConnection(adminUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '"
                        + TEMP_DB + "' AND pid <> pg_backend_pid()");
                stmt.executeUpdate("DROP DATABASE IF EXISTS \"" + TEMP_DB + "\"");
            } catch (Exception ignored) {
            }
        }));

        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
        registry.add("spring.datasource.hikari.connection-timeout", () -> "3000");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
    }

    @TestConfiguration
    static class AuditFaultConfiguration {
        @Bean
        static BeanPostProcessor auditFaultInjector() {
            return new AuditFaultPostProcessor();
        }
    }

    static class AuditFaultPostProcessor implements BeanPostProcessor, Ordered {
        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            if (bean instanceof AuditLogService && bean instanceof Advised advised) {
                advised.addAdvice(0, (MethodInterceptor) invocation -> {
                    String name = invocation.getMethod().getName();
                    Object[] args = invocation.getArguments();
                    if ("recordIndependent".equals(name)
                            && FAIL_LOGIN_FAILURE_AUDIT.get()
                            && args.length > 0
                            && args[0] == AuditEventType.LOGIN_FAILURE) {
                        throw new RuntimeException("Simulated REQUIRES_NEW pool failure");
                    }
                    if ("recordInCurrentTx".equals(name)
                            && FAIL_LOGIN_SUCCESS_AUDIT.get()
                            && args.length > 0
                            && args[0] == AuditEventType.LOGIN_SUCCESS) {
                        throw new RuntimeException("Simulated LOGIN_SUCCESS audit failure");
                    }
                    return invocation.proceed();
                });
                AUDIT_PROXY_HOOKED.set(true);
            }
            return bean;
        }

        @Override
        public int getOrder() {
            return Ordered.LOWEST_PRECEDENCE;
        }
    }

    @BeforeEach
    void resetFaultFlags() {
        FAIL_LOGIN_FAILURE_AUDIT.set(false);
        FAIL_LOGIN_SUCCESS_AUDIT.set(false);
        clearScopedRedis();
    }

    @AfterAll
    static void tearDownRedisPrefix() {
        clearScopedRedis();
    }

    @Test
    void concurrentFailedLoginsDoNotExhaustTinyPoolAndTriggerRateLimit() throws Exception {
        String username = "r03_pool_burst";
        long userId = seedTeacher(username);
        HttpClient client = HttpClient.newHttpClient();

        int concurrency = 6;
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        List<HttpResponse<String>> responses = new ArrayList<>();
        long startNanos = System.nanoTime();
        try {
            CyclicBarrier barrier = new CyclicBarrier(concurrency);
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (int i = 0; i < concurrency; i++) {
                Callable<HttpResponse<String>> call = () -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return login(client, username, "WrongPass-" + PASS);
                };
                futures.add(pool.submit(call));
            }
            for (Future<HttpResponse<String>> f : futures) {
                responses.add(f.get(10, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        assertTrue(elapsedMs < 5000, "Concurrent failed logins took too long (possible pool deadlock): " + elapsedMs + "ms");

        int unauthorizedCount = 0;
        int rateLimitedCount = 0;
        for (HttpResponse<String> resp : responses) {
            assertFalse(resp.statusCode() >= 500, "Unexpected 5xx on tiny pool: " + resp.statusCode() + " " + resp.body());
            assertFalse(resp.body().contains("\"code\":500") || resp.body().contains("\"code\":503"),
                    "Unexpected pool/server error: " + resp.statusCode() + " " + resp.body());
            if (resp.statusCode() == 200 && resp.body().contains("\"code\":100010")) {
                unauthorizedCount++;
            } else if (resp.statusCode() == 429 && resp.body().contains("\"code\":429")) {
                rateLimitedCount++;
            } else {
                throw new AssertionError("Unexpected response: " + resp.statusCode() + " " + resp.body());
            }
        }
        assertTrue(unauthorizedCount >= 5, "Expected at least 5 failed login responses, got " + unauthorizedCount);

        // After threshold (5 failures), the next attempt MUST be rate-limited with 429 and record LOGIN_RATE_LIMITED
        HttpResponse<String> blocked = login(client, username, "WrongPass-" + PASS);
        assertEquals(429, blocked.statusCode(), blocked.body());
        assertTrue(blocked.body().contains("\"code\":429"), blocked.body());
        rateLimitedCount++;

        assertEquals(unauthorizedCount, countAuditByTarget(userId, "LOGIN_FAILURE"));
        assertEquals(rateLimitedCount, countAuditByUsername("LOGIN_RATE_LIMITED", username));
        assertEquals("ENABLED", queryUserStatus(userId), "Failed logins must never lock or disable the account");
    }

    @Test
    void auditFailureOnLoginFailureStillIncrementsRateLimitCounter() throws Exception {
        assertTrue(AUDIT_PROXY_HOOKED.get(), "AuditLogService proxy advice must be registered");

        String username = "r03_audit_fail";
        long userId = seedTeacher(username);
        HttpClient client = HttpClient.newHttpClient();

        FAIL_LOGIN_FAILURE_AUDIT.set(true);
        for (int i = 0; i < 5; i++) {
            HttpResponse<String> resp = login(client, username, "WrongPass-" + PASS);
            assertEquals(200, resp.statusCode(), "Expected HTTP 200 envelope on attempt " + (i + 1) + ": " + resp.body());
            assertTrue(resp.body().contains("\"code\":100010"),
                    "Expected code 100010 even when audit fails on attempt " + (i + 1) + ": " + resp.body());
        }
        FAIL_LOGIN_FAILURE_AUDIT.set(false);

        HttpResponse<String> sixth = login(client, username, "WrongPass-" + PASS);
        assertEquals(429, sixth.statusCode(), "6th attempt must return 429 despite LOGIN_FAILURE audit exceptions: " + sixth.body());
        assertTrue(sixth.body().contains("\"code\":429"), sixth.body());
        assertEquals(0, countAuditByTarget(userId, "LOGIN_FAILURE"));
        assertEquals(1, countAuditByUsername("LOGIN_RATE_LIMITED", username));
        assertEquals("ENABLED", queryUserStatus(userId));
    }

    @Test
    void successfulLoginIsAtomicAndRollsBackWhenSuccessAuditFails() throws Exception {
        assertTrue(AUDIT_PROXY_HOOKED.get(), "AuditLogService proxy advice must be registered");

        String username = "r03_atomic_ok";
        long userId = seedTeacher(username);
        HttpClient client = HttpClient.newHttpClient();

        // 1. Simulate LOGIN_SUCCESS audit write failure -> entire session creation must roll back
        FAIL_LOGIN_SUCCESS_AUDIT.set(true);
        HttpResponse<String> failed = login(client, username, PASS);
        FAIL_LOGIN_SUCCESS_AUDIT.set(false);
        assertEquals(200, failed.statusCode(), failed.body());
        assertTrue(failed.body().contains("\"code\":500"),
                "Audit failure inside success tx must fail the request with code 500: " + failed.body());
        assertEquals(0, countSessionsByUser(userId), "No orphan sys_session allowed on audit rollback");
        assertEquals(0, countSessionTokensByUser(userId), "No orphan sys_session_token allowed on audit rollback");
        assertNull(queryLastLoginAt(userId), "last_login_at must roll back with session creation");
        assertEquals(0, countAuditByTarget(userId, "LOGIN_SUCCESS"));

        // 2. Normal login succeeds atomically
        HttpResponse<String> ok = login(client, username, PASS);
        assertEquals(200, ok.statusCode(), ok.body());
        assertTrue(ok.body().contains("\"code\":0"), ok.body());
        assertEquals(1, countSessionsByUser(userId));
        assertEquals(1, countSessionTokensByUser(userId));
        assertNotNull(queryLastLoginAt(userId));
        assertEquals(1, countAuditByTarget(userId, "LOGIN_SUCCESS"));
    }

    private long seedTeacher(String username) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, '连接池测试教师', 'teacher', 'ENABLED', false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    userId = rs.getLong(1);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = 'teacher'")) {
                ps.setLong(1, userId);
                ps.executeUpdate();
            }
            return userId;
        }
    }

    private HttpResponse<String> login(HttpClient client, String username, String password) throws Exception {
        String body = "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/login"))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private int countAuditByTarget(long userId, String eventType) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM sys_audit_log WHERE target_user_id = ? AND event_type = ?")) {
            ps.setLong(1, userId);
            ps.setString(2, eventType);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int countAuditByUsername(String eventType, String username) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = ? AND detail ->> 'username' = ?")) {
            ps.setString(1, eventType);
            ps.setString(2, username);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int countSessionsByUser(long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM sys_session WHERE user_id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int countSessionTokensByUser(long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM sys_session_token t " +
                             "INNER JOIN sys_session s ON s.id = t.session_id WHERE s.user_id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private String queryUserStatus(long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT status FROM sys_user WHERE id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    private Object queryLastLoginAt(long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT last_login_at FROM sys_user WHERE id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getTimestamp(1);
            }
        }
    }

    private static void clearScopedRedis() {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
    }

    private static String envOrDefault(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val;
    }

    private static String replaceDatabase(String jdbcUrl, String dbName) {
        int lastSlash = jdbcUrl.lastIndexOf('/');
        int queryIdx = jdbcUrl.indexOf('?', lastSlash);
        String suffix = queryIdx >= 0 ? jdbcUrl.substring(queryIdx) : "";
        return jdbcUrl.substring(0, lastSlash + 1) + dbName + suffix;
    }
}
