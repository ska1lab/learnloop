package cn.learnloop.web;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 T06 令牌原子轮换、重用检测与会话绝对期限集成测试（覆盖 C01、C03、C04、C05）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TokenRotationPostgresTest {

    private static final String TEMP_DB = "learnloop_m1_t06_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "RotatePassphrase-2026!";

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
        Assumptions.assumeTrue(dbPassword != null && !dbPassword.isBlank(),
                "Skipping TokenRotationPostgresTest because DB_PASSWORD is not set");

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
    void rotatesAtomicallyPreservesExpiryDetectsReuseAndHandlesConcurrency() throws Exception {
        Assumptions.assumeTrue(dbPassword != null && !dbPassword.isBlank());
        clearRedis();

        seedTeacher("t06_teacher");
        HttpClient client = HttpClient.newHttpClient();

        // Login -> gen 1
        HttpResponse<String> login = postJson(client, "/api/web/auth/login",
                "{\"username\":\"t06_teacher\",\"password\":\"" + PASS + "\"}", null);
        assertEquals(200, login.statusCode());
        String at1 = extractJsonString(login.body(), "accessToken");
        String exp1 = extractJsonString(login.body(), "sessionExpiresAt");
        String cookie1 = login.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        assertNotNull(at1);

        // C01: Refresh -> gen 2, absolute expiry NOT extended, old access token invalid
        HttpResponse<String> ref1 = postJson(client, "/api/web/auth/refresh", "", cookie1);
        assertEquals(200, ref1.statusCode());
        assertEquals("no-store", ref1.headers().firstValue("Cache-Control").orElse(""));
        String at2 = extractJsonString(ref1.body(), "accessToken");
        String exp2 = extractJsonString(ref1.body(), "sessionExpiresAt");
        String cookie2 = ref1.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        assertNotEquals(at1, at2);
        assertNotEquals(cookie1, cookie2);
        assertEquals(exp1, exp2, "Token rotation must NOT extend absolute session expiration");

        assertEquals(401, get(client, "/api/web/auth/me", at1).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", at2).statusCode());

        // C04: Reusing consumed refresh token (cookie1) revokes ENTIRE session and logs TOKEN_REUSE_DETECTED
        HttpResponse<String> reuse = postJson(client, "/api/web/auth/refresh", "", cookie1);
        assertEquals(401, reuse.statusCode());
        assertTrue(reuse.body().contains("\"code\":100004"), reuse.body());

        // New gen-2 access token is immediately revoked too!
        HttpResponse<String> meAfterReuse = get(client, "/api/web/auth/me", at2);
        assertEquals(401, meAfterReuse.statusCode());
        assertTrue(meAfterReuse.body().contains("\"code\":100003"), meAfterReuse.body());

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'TOKEN_REUSE_DETECTED'");
            rs.next();
            assertEquals(1, rs.getInt(1));
        }

        // Concurrent refresh with same valid cookie -> at most 1 succeeds; second triggers reuse revocation
        HttpResponse<String> loginB = postJson(client, "/api/web/auth/login",
                "{\"username\":\"t06_teacher\",\"password\":\"" + PASS + "\"}", null);
        String cookieB = loginB.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<HttpResponse<String>> call = () -> postJson(client, "/api/web/auth/refresh", "", cookieB);
            List<Future<HttpResponse<String>>> results = pool.invokeAll(List.of(call, call));
            int ok = 0;
            int fail = 0;
            for (Future<HttpResponse<String>> f : results) {
                HttpResponse<String> r = f.get();
                if (r.statusCode() == 200 && r.body().contains("\"code\":0")) ok++;
                else if (r.statusCode() == 401) fail++;
            }
            assertEquals(1, ok);
            assertEquals(1, fail);
        } finally {
            pool.shutdownNow();
        }

        // Expired absolute session rejects refresh
        HttpResponse<String> loginC = postJson(client, "/api/web/auth/login",
                "{\"username\":\"t06_teacher\",\"password\":\"" + PASS + "\"}", null);
        String cookieC = loginC.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("UPDATE sys_session SET login_at = NOW() AT TIME ZONE 'UTC' - INTERVAL '8 days', expires_at = NOW() AT TIME ZONE 'UTC' - INTERVAL '1 minute' WHERE revoked_at IS NULL");
        }
        HttpResponse<String> expiredRef = postJson(client, "/api/web/auth/refresh", "", cookieC);
        assertEquals(401, expiredRef.statusCode());
    }

    private void seedTeacher(String username) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, '轮换教师', 'teacher', 'ENABLED', false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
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

    private static void clearRedis() {
        Config config = new Config();
        config.useSingleServer().setAddress("redis://" + envOrDefault("REDIS_HOST", "127.0.0.1") + ":" + envOrDefault("REDIS_PORT", "6379"));
        RedissonClient client = Redisson.create(config);
        try {
            client.getKeys().deleteByPattern("learnloop:*");
        } finally {
            client.shutdown();
        }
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
