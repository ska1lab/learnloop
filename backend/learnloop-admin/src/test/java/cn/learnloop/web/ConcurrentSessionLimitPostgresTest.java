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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 T08 并发会话数量上限与淘汰最早会话集成测试（覆盖 C08）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConcurrentSessionLimitPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t08_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t08:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "SessionLimitPass-2026!";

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
    void enforcesMaxSessionsForAllFourRoleCombinationsAndConcurrentLogins() throws Exception {
        clearScopedRedis();

        long adminId = seedUser("t08_admin", "admin", List.of("admin"));
        long dualId = seedUser("t08_dual", "teacher", List.of("teacher", "admin"));
        long teacherId = seedUser("t08_teacher", "teacher", List.of("teacher"));
        long studentId = seedUser("t08_student", "student", List.of("student"));

        HttpClient client = HttpClient.newHttpClient();

        // 1. Independent admin: max 2
        SessionPair a1 = login(client, "/api/web/auth/login", WEB_ORIGIN, "t08_admin");
        SessionPair a2 = login(client, "/api/web/auth/login", WEB_ORIGIN, "t08_admin");
        // Rotating a1 must NOT count as a 3rd login
        HttpResponse<String> a1Ref = refresh(client, "/api/web/auth/refresh", WEB_ORIGIN, a1.cookie);
        assertEquals(200, a1Ref.statusCode());
        String a1NewToken = extractJsonString(a1Ref.body(), "accessToken");
        String a1NewCookie = a1Ref.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        assertEquals(2, countActiveSessions(adminId));

        SessionPair a3 = login(client, "/api/web/auth/login", WEB_ORIGIN, "t08_admin");
        assertEquals(2, countActiveSessions(adminId));
        // Oldest session (a1) revoked for BOTH access and refresh
        assertEquals(401, get(client, "/api/web/auth/me", a1NewToken).statusCode());
        assertEquals(401, refresh(client, "/api/web/auth/refresh", WEB_ORIGIN, a1NewCookie).statusCode());
        // a2 and a3 still active
        assertEquals(200, get(client, "/api/web/auth/me", a2.token).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", a3.token).statusCode());

        // 2. Dual-role teacher: max 2 (concurrent burst of 5 logins)
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            Callable<SessionPair> task = () -> login(client, "/api/web/auth/login", WEB_ORIGIN, "t08_dual");
            pool.invokeAll(List.of(task, task, task, task, task));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(2, countActiveSessions(dualId));

        // 3. Normal teacher: max 3
        SessionPair t1 = login(client, "/api/web/auth/login", WEB_ORIGIN, "t08_teacher");
        SessionPair t2 = login(client, "/api/web/auth/login", WEB_ORIGIN, "t08_teacher");
        SessionPair t3 = login(client, "/api/web/auth/login", WEB_ORIGIN, "t08_teacher");
        assertEquals(3, countActiveSessions(teacherId));
        SessionPair t4 = login(client, "/api/web/auth/login", WEB_ORIGIN, "t08_teacher");
        assertEquals(3, countActiveSessions(teacherId));
        assertEquals(401, get(client, "/api/web/auth/me", t1.token).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", t2.token).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", t3.token).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", t4.token).statusCode());

        // 4. Student: max 3
        SessionPair s1 = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "t08_student");
        SessionPair s2 = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "t08_student");
        SessionPair s3 = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "t08_student");
        assertEquals(3, countActiveSessions(studentId));
        SessionPair s4 = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "t08_student");
        assertEquals(3, countActiveSessions(studentId));
        assertEquals(401, get(client, "/api/mobile/auth/me", s1.token).statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", s2.token).statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", s3.token).statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", s4.token).statusCode());

        // Audit logs recorded SESSION_REVOKED for evictions
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'SESSION_REVOKED' AND reason_code = 'SESSION_LIMIT_EVICTED'");
            rs.next();
            assertTrue(rs.getInt(1) >= 6, "Expected >= 6 SESSION_LIMIT_EVICTED audit rows");
        }
    }

    private record SessionPair(String token, String cookie) {
    }

    private SessionPair login(HttpClient client, String path, String origin, String username) throws Exception {
        String body = String.format("{\"username\":\"%s\",\"password\":\"%s\"}", username, PASS);
        HttpResponse<String> resp = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), resp.body());
        String token = extractJsonString(resp.body(), "accessToken");
        String cookie = resp.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        return new SessionPair(token, cookie);
    }

    private HttpResponse<String> refresh(HttpClient client, String path, String origin, String cookie) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("Cookie", cookie)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(HttpClient client, String path, String bearer) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + bearer)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private int countActiveSessions(long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM sys_session WHERE user_id = ? AND revoked_at IS NULL AND expires_at > (NOW() AT TIME ZONE 'UTC')")) {
            ps.setLong(1, userId);
            ResultSet rs = ps.executeQuery();
            rs.next();
            return rs.getInt(1);
        }
    }

    private long seedUser(String username, String userType, List<String> roles) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, ?, ?, 'ENABLED', false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, "上限测试_" + username);
                ps.setString(4, userType);
                ResultSet rs = ps.executeQuery();
                rs.next();
                userId = rs.getLong(1);
            }
            for (String role : roles) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = ?")) {
                    ps.setLong(1, userId);
                    ps.setString(2, role);
                    ps.executeUpdate();
                }
            }
            return userId;
        }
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
