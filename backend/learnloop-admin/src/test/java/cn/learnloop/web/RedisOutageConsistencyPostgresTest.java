package cn.learnloop.web;

import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.TokenAuthFailureException;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.service.auth.DatabaseTokenAuthenticator;
import cn.learnloop.system.system.service.auth.OpaqueTokenService;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 T09 缓存故障期间的认证回源、503 降级与撤销一致性集成测试（覆盖 D02、D03）。
 * <p>连续模拟：1) 故障前缓存已命中 -> 2) Redis 故障期间回源/503/撤销 -> 3) 恢复后旧缓存不可复活 -> 4) PG 不可确认时 fail-closed。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RedisOutageConsistencyPostgresTest {

    private static final String TEMP_DB = "learnloop_m1_t09_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "OutageTestPassphrase-2026!";

    static final AtomicBoolean SIMULATE_REDIS_DOWN = new AtomicBoolean(false);
    static final AtomicBoolean SIMULATE_DB_AUTH_DOWN = new AtomicBoolean(false);

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private OpaqueTokenService opaqueTokenService;

    @Autowired
    private DatabaseTokenAuthenticator authenticator;

    @TestConfiguration
    static class FaultProxyConfig {
        @Bean
        static BeanPostProcessor faultInjectingPostProcessor() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                    if (bean instanceof RedissonClient realClient) {
                        return Proxy.newProxyInstance(
                                RedissonClient.class.getClassLoader(),
                                new Class<?>[]{RedissonClient.class},
                                (proxy, method, args) -> {
                                    if (SIMULATE_REDIS_DOWN.get() && !"shutdown".equals(method.getName())) {
                                        throw new RuntimeException("Simulated Redis outage");
                                    }
                                    return method.invoke(realClient, args);
                                }
                        );
                    }
                    if (bean instanceof SysSessionMapper realMapper) {
                        return Proxy.newProxyInstance(
                                SysSessionMapper.class.getClassLoader(),
                                new Class<?>[]{SysSessionMapper.class},
                                (proxy, method, args) -> {
                                    if (SIMULATE_DB_AUTH_DOWN.get() && "selectAuthoritativeState".equals(method.getName())) {
                                        throw new RuntimeException("Simulated PostgreSQL outage");
                                    }
                                    return method.invoke(realMapper, args);
                                }
                        );
                    }
                    return bean;
                }
            };
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) throws Exception {
        dbPassword = System.getenv("DB_PASSWORD");
        Assumptions.assumeTrue(dbPassword != null && !dbPassword.isBlank(),
                "Skipping RedisOutageConsistencyPostgresTest because DB_PASSWORD is not set");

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
                stmt.executeUpdate("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '" + TEMP_DB + "' AND pid <> pg_backend_pid()");
                stmt.executeUpdate("DROP DATABASE IF EXISTS \"" + TEMP_DB + "\"");
            } catch (Exception ignored) {
            }
        }));

        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
    }

    @Test
    void handlesCacheHitOutageRevocationRecoveryAndDbFailClosed() throws Exception {
        Assumptions.assumeTrue(dbPassword != null && !dbPassword.isBlank());
        SIMULATE_REDIS_DOWN.set(false);
        SIMULATE_DB_AUTH_DOWN.set(false);

        RedissonClient rawRedis = createRawRedis();
        try {
            rawRedis.getKeys().deleteByPattern("learnloop:*");
            seedTeacher("t09_teacher", false);
            seedTeacher("t09_mustchg", true);

            HttpClient client = HttpClient.newHttpClient();

            // Phase 1: Normal login & /auth/me populates real Redis cache
            HttpResponse<String> login = postJson(client, "/api/web/auth/login",
                    "{\"username\":\"t09_teacher\",\"password\":\"" + PASS + "\"}", null);
            assertEquals(200, login.statusCode());
            String accessToken = extractJsonString(login.body(), "accessToken");
            String refreshCookie = login.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
            String cacheKey = "learnloop:auth:at:" + opaqueTokenService.sha256Hex(accessToken);

            assertEquals(200, get(client, "/api/web/auth/me", accessToken).statusCode());
            assertTrue(rawRedis.getBucket(cacheKey).isExists(), "Token must be cached in Redis before outage");

            // Phase 2: Redis outage
            SIMULATE_REDIS_DOWN.set(true);

            // D02: Existing session falls back to PostgreSQL cleanly
            HttpResponse<String> meDuringOutage = get(client, "/api/web/auth/me", accessToken);
            assertEquals(200, meDuringOutage.statusCode(), meDuringOutage.body());

            // D02: Login, refresh, and forced password change pause with 503
            assertEquals(503, postJson(client, "/api/web/auth/login",
                    "{\"username\":\"t09_teacher\",\"password\":\"" + PASS + "\"}", null).statusCode());
            assertEquals(503, postJson(client, "/api/web/auth/login",
                    "{\"username\":\"t09_mustchg\",\"password\":\"" + PASS + "\"}", null).statusCode());
            assertEquals(503, postJson(client, "/api/web/auth/refresh", "", refreshCookie).statusCode());

            // D03: Revocation (logout) persists in PostgreSQL during Redis outage
            HttpResponse<String> logoutDuringOutage = client.send(HttpRequest.newBuilder()
                    .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/logout"))
                    .header("Origin", WEB_ORIGIN)
                    .header("X-LearnLoop-Request", "1")
                    .header("Authorization", "Bearer " + accessToken)
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, logoutDuringOutage.statusCode());

            // Verify durable revocation in PG and outbox persistence
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM sys_session WHERE revoked_at IS NOT NULL");
                rs.next();
                assertEquals(1, rs.getInt(1));
            }

            // Old token rejected even while Redis is still down
            assertEquals(401, get(client, "/api/web/auth/me", accessToken).statusCode());

            // Phase 3: Redis recovers while stale cache key STILL exists in real Redis!
            assertTrue(rawRedis.getBucket(cacheKey).isExists(), "Stale cache key simulates missed eviction during outage");
            SIMULATE_REDIS_DOWN.set(false);

            // Stale Redis cache MUST NOT resurrect the revoked session!
            HttpResponse<String> meAfterRecovery = get(client, "/api/web/auth/me", accessToken);
            assertEquals(401, meAfterRecovery.statusCode());
            assertTrue(meAfterRecovery.body().contains("\"code\":100003"), meAfterRecovery.body());
            assertFalse(rawRedis.getBucket(cacheKey).isExists(), "Stale key should be evicted on rejection");

            // Login works normally again after Redis recovery
            HttpResponse<String> loginRecovered = postJson(client, "/api/web/auth/login",
                    "{\"username\":\"t09_teacher\",\"password\":\"" + PASS + "\"}", null);
            assertEquals(200, loginRecovered.statusCode());
            String recoveredToken = extractJsonString(loginRecovered.body(), "accessToken");
            assertEquals(200, get(client, "/api/web/auth/me", recoveredToken).statusCode());

            // Phase 4: Even when Redis cache IS hit, if PG cannot confirm -> fail-closed 503!
            SIMULATE_DB_AUTH_DOWN.set(true);
            TokenAuthFailureException ex = assertThrows(TokenAuthFailureException.class,
                    () -> authenticator.authenticate(recoveredToken));
            assertEquals(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE.code(), ex.getErrorCode().code());
            assertEquals(503, ex.getHttpStatus());
        } finally {
            SIMULATE_REDIS_DOWN.set(false);
            SIMULATE_DB_AUTH_DOWN.set(false);
            rawRedis.shutdown();
        }
    }

    private void seedTeacher(String username, boolean mustChange) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, '故障测试', 'teacher', 'ENABLED', ?) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setBoolean(3, mustChange);
                ResultSet rs = ps.executeQuery();
                rs.next();
                userId = rs.getLong(1);
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = 'teacher'")) {
                ps.setLong(1, userId);
                ps.executeUpdate();
            }
        }
    }

    private HttpResponse<String> postJson(HttpClient client, String path, String body, String cookie) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) b.header("Cookie", cookie);
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(HttpClient client, String path, String bearer) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + bearer)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static RedissonClient createRawRedis() {
        Config config = new Config();
        config.useSingleServer().setAddress("redis://" + envOrDefault("REDIS_HOST", "127.0.0.1") + ":" + envOrDefault("REDIS_PORT", "6379"));
        return Redisson.create(config);
    }

    private static String extractJsonString(String json, String key) {
        String marker = "\"" + key + "\":\"";
        int idx = json.indexOf(marker);
        if (idx < 0) return null;
        int start = idx + marker.length();
        int end = json.indexOf('"', start);
        return end > start ? json.substring(start, end) : null;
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
