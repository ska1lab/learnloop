package cn.learnloop.web;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 T04 学生登录与双端会话隔离集成测试（覆盖 A02、A03、A04、C10）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MobileAuthIsolationPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t04_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t04:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "StudentPassphrase-2026!";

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
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
    }

    @AfterAll
    static void tearDownRedisPrefix() {
        clearScopedRedis();
    }

    @Test
    void enforcesStrictWebAndMobileClientIsolationAndCookieSeparation() throws Exception {
        clearScopedRedis();

        seedUser("002023001001", "王同学", "student", "student");
        seedUser("T20001", "陈老师", "teacher", "teacher");
        seedUser("A20001", "管理员", "admin", "admin");

        HttpClient client = HttpClient.newHttpClient();

        // A03: Student cannot log into Web
        HttpResponse<String> stuWeb = postLogin(client, "/api/web/auth/login", WEB_ORIGIN, "002023001001");
        assertTrue(stuWeb.body().contains("\"code\":100010"), stuWeb.body());
        assertFalse(stuWeb.headers().firstValue("Set-Cookie").isPresent());

        // A04: Teacher and independent admin cannot log into Mobile
        HttpResponse<String> teaMob = postLogin(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "T20001");
        HttpResponse<String> admMob = postLogin(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "A20001");
        assertTrue(teaMob.body().contains("\"code\":100010"), teaMob.body());
        assertTrue(admMob.body().contains("\"code\":100010"), admMob.body());
        assertFalse(teaMob.headers().firstValue("Set-Cookie").isPresent());
        assertFalse(admMob.headers().firstValue("Set-Cookie").isPresent());

        // A02 & C10: Student logs into Mobile preserving leading zeros, Teacher logs into Web simultaneously
        HttpResponse<String> stuLogin = postLogin(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "  002023001001  ");
        assertEquals(200, stuLogin.statusCode());
        String stuCookie = stuLogin.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(stuCookie.contains("ll_mobile_refresh="));
        assertTrue(stuCookie.contains("HttpOnly"));
        assertTrue(stuCookie.contains("Path=/api/mobile/auth"));
        String stuToken = extractJsonString(stuLogin.body(), "accessToken");

        HttpResponse<String> teaLogin = postLogin(client, "/api/web/auth/login", WEB_ORIGIN, "T20001");
        assertEquals(200, teaLogin.statusCode());
        String teaCookie = teaLogin.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(teaCookie.contains("ll_web_refresh="));
        assertTrue(teaCookie.contains("HttpOnly"));
        assertTrue(teaCookie.contains("Path=/api/web/auth"));
        String teaToken = extractJsonString(teaLogin.body(), "accessToken");

        // Verify /auth/me on respective ends
        HttpResponse<String> stuMe = get(client, "/api/mobile/auth/me", stuToken);
        assertEquals(200, stuMe.statusCode());
        assertTrue(stuMe.body().contains("\"username\":\"002023001001\""), stuMe.body());
        assertTrue(stuMe.body().contains("\"realName\":\"王同学\""), stuMe.body());
        assertTrue(stuMe.body().contains("\"userType\":\"student\""), stuMe.body());

        // Mobile refresh rotates ll_mobile_refresh WITHOUT extending 14-day absolute expiry or disturbing Web
        String stuExp1 = extractJsonString(stuLogin.body(), "sessionExpiresAt");
        String stuCookiePair = stuCookie.split(";", 2)[0];
        HttpResponse<String> stuRef = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/mobile/auth/refresh"))
                .header("Origin", MOBILE_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Cookie", stuCookiePair)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, stuRef.statusCode());
        assertEquals(stuExp1, extractJsonString(stuRef.body(), "sessionExpiresAt"));
        stuToken = extractJsonString(stuRef.body(), "accessToken");

        HttpResponse<String> teaMe = get(client, "/api/web/auth/me", teaToken);
        assertEquals(200, teaMe.statusCode());
        assertTrue(teaMe.body().contains("\"userType\":\"teacher\""), teaMe.body());

        // Cross-client tokens must be rejected with 403!
        assertEquals(403, get(client, "/api/web/auth/me", stuToken).statusCode());
        assertEquals(403, get(client, "/api/mobile/auth/me", teaToken).statusCode());

        // Student logout immediately revokes student session without affecting teacher Web session
        HttpResponse<String> stuLogout = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/mobile/auth/logout"))
                .header("Origin", MOBILE_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Authorization", "Bearer " + stuToken)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, stuLogout.statusCode());
        String clearStuCookie = stuLogout.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(clearStuCookie.contains("ll_mobile_refresh="));
        assertTrue(clearStuCookie.contains("Path=/api/mobile/auth"));
        assertTrue(clearStuCookie.contains("Max-Age=0"));

        assertEquals(401, get(client, "/api/mobile/auth/me", stuToken).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", teaToken).statusCode());

        // P0-12: Cross-client rejections write ACCESS_DENIED audit rows with CLIENT_TYPE_MISMATCH and zero secrets
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'ACCESS_DENIED' AND reason_code = 'CLIENT_TYPE_MISMATCH'");
            rs.next();
            assertEquals(2, rs.getInt(1));

            ResultSet leak = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%" + stuToken + "%' OR detail::text LIKE '%" + teaToken + "%'");
            leak.next();
            assertEquals(0, leak.getInt(1));
        }
    }

    private void seedUser(String username, String realName, String userType, String roleCode) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, ?, ?, 'ENABLED', false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
                ps.setString(4, userType);
                ResultSet rs = ps.executeQuery();
                rs.next();
                userId = rs.getLong(1);
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = ?")) {
                ps.setLong(1, userId);
                ps.setString(2, roleCode);
                ps.executeUpdate();
            }
        }
    }

    private HttpResponse<String> postLogin(HttpClient client, String path, String origin, String username) throws Exception {
        String body = String.format("{\"username\":\"%s\",\"password\":\"%s\"}", username, PASS);
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(HttpClient client, String path, String bearer) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + bearer)
                .GET()
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void clearScopedRedis() {
        Config config = new Config();
        config.useSingleServer().setAddress("redis://" + envOrDefault("REDIS_HOST", "127.0.0.1") + ":" + envOrDefault("REDIS_PORT", "6379"));
        RedissonClient client = Redisson.create(config);
        try {
            client.getKeys().deleteByPattern(REDIS_PREFIX + "*");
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
