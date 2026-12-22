package cn.learnloop.web;

import cn.learnloop.common.pojo.CommonResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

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
 * M1.1 T03 教师登录与多角色权限并集测试（对应 A01）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TeacherMultiRolePostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t03_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t03:" + TEST_ID + ":";
    private static final String TRUSTED_ORIGIN = "http://localhost:5173";
    private static final String PASS = "TeacherPassphrase-2026!";

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @TestConfiguration
    static class PermissionProbeConfig {
        @RestController
        static class AdminPermissionProbeController {
            @GetMapping("/api/web/test-probe/admin-users")
            @PreAuthorize("@ss.hasPermission('system:user:list')")
            public CommonResult<String> adminOnly() {
                return CommonResult.success("allowed");
            }
        }
    }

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
    void distinguishesNormalTeacherAndDualRoleTeacherAndIgnoresForgedRoles() throws Exception {
        clearScopedRedis();

        seedTeacher("T10001", "张老师", false);
        seedTeacher("T10002", "李老师", true);

        HttpClient client = HttpClient.newHttpClient();

        // Normal teacher attempts to forge role/userType/permissions in login JSON
        String forgedBody = "{\"username\":\"T10001\",\"password\":\"" + PASS + "\",\"role\":\"admin\",\"roles\":[\"admin\"],\"userType\":\"admin\",\"clientType\":\"Web\"}";
        HttpResponse<String> login1 = postJson(client, "/api/web/auth/login", forgedBody);
        assertEquals(200, login1.statusCode());
        String token1 = extractJsonString(login1.body(), "accessToken");

        HttpResponse<String> me1 = get(client, "/api/web/auth/me", token1);
        assertEquals(200, me1.statusCode());
        assertTrue(me1.body().contains("\"realName\":\"张老师\""), me1.body());
        assertTrue(me1.body().contains("\"userType\":\"teacher\""), me1.body());
        assertTrue(me1.body().contains("\"roles\":[\"teacher\"]"), me1.body());
        assertTrue(me1.body().contains("\"permissions\":[]"), me1.body());
        assertFalse(me1.body().contains("system:user:list"), me1.body());

        // Normal teacher denied admin-permission endpoint -> 403
        HttpResponse<String> probe1 = get(client, "/api/web/test-probe/admin-users", token1);
        assertEquals(403, probe1.statusCode());

        // Dual-role teacher retains teacher business identity and receives union of role permissions
        String normalBody = "{\"username\":\"T10002\",\"password\":\"" + PASS + "\"}";
        HttpResponse<String> login2 = postJson(client, "/api/web/auth/login", normalBody);
        assertEquals(200, login2.statusCode());
        String token2 = extractJsonString(login2.body(), "accessToken");

        HttpResponse<String> me2 = get(client, "/api/web/auth/me", token2);
        assertEquals(200, me2.statusCode());
        assertTrue(me2.body().contains("\"realName\":\"李老师\""), me2.body());
        assertTrue(me2.body().contains("\"userType\":\"teacher\""), me2.body());
        assertTrue(me2.body().contains("\"admin\""), me2.body());
        assertTrue(me2.body().contains("\"teacher\""), me2.body());
        assertTrue(me2.body().contains("\"system:user:list\""), me2.body());

        // Dual-role teacher allowed admin-permission endpoint -> 200
        HttpResponse<String> probe2 = get(client, "/api/web/test-probe/admin-users", token2);
        assertEquals(200, probe2.statusCode());
        assertTrue(probe2.body().contains("\"allowed\""));

        // P0-12: Method-level @PreAuthorize denial writes ACCESS_DENIED audit row with no token/password leak
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'ACCESS_DENIED' AND reason_code = 'PERMISSION_DENIED'");
            rs.next();
            assertEquals(1, rs.getInt(1));

            ResultSet leak = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%" + token1 + "%' OR detail::text LIKE '%" + PASS + "%'");
            leak.next();
            assertEquals(0, leak.getInt(1));
        }
    }

    private void seedTeacher(String username, String realName, boolean withAdminRole) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, ?, 'teacher', 'ENABLED', false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
                ResultSet rs = ps.executeQuery();
                rs.next();
                userId = rs.getLong(1);
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = 'teacher'")) {
                ps.setLong(1, userId);
                ps.executeUpdate();
            }
            if (withAdminRole) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = 'admin'")) {
                    ps.setLong(1, userId);
                    ps.executeUpdate();
                }
            }
        }
    }

    private HttpResponse<String> postJson(HttpClient client, String path, String body) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", TRUSTED_ORIGIN)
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
