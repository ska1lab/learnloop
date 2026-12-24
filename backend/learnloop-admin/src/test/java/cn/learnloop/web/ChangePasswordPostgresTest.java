package cn.learnloop.web;

import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.PasswordChangeTokenStore;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.2 T17 主动修改密码集成测试（覆盖原密码校验、连续失败限流、边界密码、
 * 凭据版本更新、多设备会话及旧受限凭据全部失效、跨端与参数隔离、审计脱敏）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChangePasswordPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t17_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t17:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";

    private static final String INIT_PASS = "InitialSelfPassphrase-2026!";
    private static final String TEACHER_NEW_PASS = "这是一段十五个汉字的新密码哦！"; // 15 chars = 45 UTF-8 bytes
    private static final String STUDENT_NEW_PASS = "StudentChangedPassphrase-2026!";

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private PasswordChangeTokenStore passwordChangeTokenStore;

    @Autowired
    private AuditLogService auditLogService;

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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
    }

    @AfterAll
    static void tearDownRedisPrefix() {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
    }

    @Test
    void validatesPolicyRateLimitsRevokesAllSessionsAndRestrictedTokensWithoutLeakingSecrets() throws Exception {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);

        long teacherId = seedUser("T40001", "改密教师", "teacher", new String[]{"teacher"});
        long studentId = seedUser("2026004001", "改密学生", "student", new String[]{"student"});
        long rateLimitTeacherId = seedUser("T40002", "限流教师", "teacher", new String[]{"teacher"});

        HttpClient client = HttpClient.newHttpClient();

        // Teacher logs in on 2 separate devices (warm both in Redis cache)
        LoginTokens tDevA = login(client, "/api/web/auth/login", WEB_ORIGIN, "T40001", INIT_PASS);
        LoginTokens tDevB = login(client, "/api/web/auth/login", WEB_ORIGIN, "T40001", INIT_PASS);
        assertEquals(200, get(client, "/api/web/auth/me", tDevA.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", tDevB.accessToken()).statusCode());

        // Pre-issue a restricted password-change token bound to old credential_version=1
        PasswordChangeTokenStore.IssuedToken oldRestrictedTeacher =
                passwordChangeTokenStore.issue(teacherId, ClientType.WEB, 1L);

        // Spoof & cross-client isolation
        assertTrue(postChange(client, "/api/web/profile/change-password?userId=" + studentId, tDevA.accessToken(), INIT_PASS, TEACHER_NEW_PASS)
                .body().contains("\"code\":400"));
        assertTrue(postRaw(client, "/api/web/profile/change-password", tDevA.accessToken(),
                "{\"oldPassword\":\"" + INIT_PASS + "\",\"newPassword\":\"" + TEACHER_NEW_PASS + "\",\"userId\":\"" + studentId + "\"}")
                .body().contains("\"code\":400"));
        assertEquals(403, postChange(client, "/api/mobile/profile/change-password", tDevA.accessToken(), INIT_PASS, TEACHER_NEW_PASS).statusCode());

        // Policy boundaries (must NOT consume old-password rate limit)
        assertTrue(postChange(client, "/api/web/profile/change-password", tDevA.accessToken(), INIT_PASS, "short-14-chars")
                .body().contains("\"code\":100012"));
        assertTrue(postChange(client, "/api/web/profile/change-password", tDevA.accessToken(), INIT_PASS, "汉".repeat(25))
                .body().contains("\"code\":100012"));
        assertTrue(postChange(client, "/api/web/profile/change-password", tDevA.accessToken(), INIT_PASS, INIT_PASS)
                .body().contains("\"code\":100012"));
        assertTrue(postChange(client, "/api/web/profile/change-password", tDevA.accessToken(), INIT_PASS, "123456789012345")
                .body().contains("\"code\":100012"));

        // Teacher changes password with 15 Chinese chars (45 UTF-8 bytes)
        HttpResponse<String> tChange = postChange(client, "/api/web/profile/change-password", tDevA.accessToken(), INIT_PASS, TEACHER_NEW_PASS);
        assertEquals(200, tChange.statusCode(), tChange.body());
        assertTrue(tChange.body().contains("\"code\":0"), tChange.body());
        assertEquals("no-store", tChange.headers().firstValue("Cache-Control").orElse(""));
        assertTrue(tChange.headers().allValues("Set-Cookie").stream().anyMatch(c -> c.contains("ll_web_refresh=") && c.contains("Max-Age=0")));

        // Verify credential_version incremented & password_changed_at set
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery("SELECT credential_version, password_changed_at FROM sys_user WHERE id = " + teacherId);
            assertTrue(rs.next());
            assertEquals(2L, rs.getLong("credential_version"));
            assertNotNull(rs.getTimestamp("password_changed_at"));
        }

        // Both active sessions & refresh cookies immediately invalidated
        HttpResponse<String> tDevAMe = get(client, "/api/web/auth/me", tDevA.accessToken());
        assertEquals(401, tDevAMe.statusCode());
        assertTrue(tDevAMe.body().contains("\"code\":100003"), tDevAMe.body());

        HttpResponse<String> tDevBMe = get(client, "/api/web/auth/me", tDevB.accessToken());
        assertEquals(401, tDevBMe.statusCode());
        assertTrue(tDevBMe.body().contains("\"code\":100003"), tDevBMe.body());

        assertEquals(401, postRefresh(client, "/api/web/auth/refresh", WEB_ORIGIN, tDevA.refreshCookie()).statusCode());
        assertEquals(401, postRefresh(client, "/api/web/auth/refresh", WEB_ORIGIN, tDevB.refreshCookie()).statusCode());

        // Old restricted password-change token rejected (100005)
        HttpResponse<String> oldRestrictedRes = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/change-required-password"))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("X-Password-Change-Token", oldRestrictedTeacher.rawToken())
                .POST(HttpRequest.BodyPublishers.ofString("{\"newPassword\":\"AnotherPassphrase-2026!\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, oldRestrictedRes.statusCode());
        assertTrue(oldRestrictedRes.body().contains("\"code\":100005"), oldRestrictedRes.body());

        // Old password cannot login; new password logs in successfully
        assertTrue(loginRaw(client, "/api/web/auth/login", WEB_ORIGIN, "T40001", INIT_PASS).body().contains("\"code\":100010"));
        LoginTokens tNewLogin = login(client, "/api/web/auth/login", WEB_ORIGIN, "T40001", TEACHER_NEW_PASS);
        assertEquals(200, get(client, "/api/web/auth/me", tNewLogin.accessToken()).statusCode());

        // Student Mobile H5: 2 concurrent sessions revoked after password change + cross-client denied
        LoginTokens sDevA = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026004001", INIT_PASS);
        LoginTokens sDevB = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026004001", INIT_PASS);
        assertEquals(403, postChange(client, "/api/web/profile/change-password", sDevA.accessToken(), INIT_PASS, STUDENT_NEW_PASS).statusCode());

        HttpResponse<String> sChange = postChange(client, "/api/mobile/profile/change-password", sDevA.accessToken(), INIT_PASS, STUDENT_NEW_PASS);
        assertEquals(200, sChange.statusCode(), sChange.body());
        assertTrue(sChange.body().contains("\"code\":0"), sChange.body());
        assertTrue(sChange.headers().allValues("Set-Cookie").stream().anyMatch(c -> c.contains("ll_mobile_refresh=") && c.contains("Max-Age=0")));
        assertEquals(401, get(client, "/api/mobile/auth/me", sDevA.accessToken()).statusCode());
        assertEquals(401, get(client, "/api/mobile/auth/me", sDevB.accessToken()).statusCode());
        assertTrue(loginRaw(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026004001", INIT_PASS).body().contains("\"code\":100010"));
        LoginTokens sNewLogin = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026004001", STUDENT_NEW_PASS);
        assertEquals(200, get(client, "/api/mobile/auth/me", sNewLogin.accessToken()).statusCode());

        // Rate limit: 5 concurrent/sequential wrong oldPassword under pool-size=2 -> 101002, then 6th (even right) -> 429, session still valid
        LoginTokens rlTokens = login(client, "/api/web/auth/login", WEB_ORIGIN, "T40002", INIT_PASS);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch ready = new CountDownLatch(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Void>> futures = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                HttpResponse<String> res = postChange(client, "/api/web/profile/change-password", rlTokens.accessToken(), "WrongOldPass-2026!", TEACHER_NEW_PASS);
                assertEquals(200, res.statusCode(), res.body());
                assertTrue(res.body().contains("\"code\":101002"), res.body());
                return null;
            }));
        }
        ready.await();
        start.countDown();
        for (Future<Void> f : futures) {
            f.get();
        }
        pool.shutdownNow();

        // 5th failure triggers block
        HttpResponse<String> fail5 = postChange(client, "/api/web/profile/change-password", rlTokens.accessToken(), "WrongOldPass-2026!", TEACHER_NEW_PASS);
        assertEquals(200, fail5.statusCode());
        assertTrue(fail5.body().contains("\"code\":101002"), fail5.body());

        // 6th attempt blocked with HTTP 429 even with correct oldPassword; session stays alive and account remains ENABLED
        HttpResponse<String> blocked = postChange(client, "/api/web/profile/change-password", rlTokens.accessToken(), INIT_PASS, TEACHER_NEW_PASS);
        assertEquals(429, blocked.statusCode(), blocked.body());
        assertEquals(200, get(client, "/api/web/auth/me", rlTokens.accessToken()).statusCode());

        // Flush any remaining outbox rows and verify audit completeness & zero secret leakage
        auditLogService.flushOutboxBatch(50);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("ENABLED", querySingleString(stmt, "SELECT status FROM sys_user WHERE id = " + rateLimitTeacherId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'PASSWORD_CHANGED' AND result = 'SUCCESS' AND actor_user_id = " + teacherId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'PASSWORD_CHANGED' AND result = 'SUCCESS' AND actor_user_id = " + studentId));
            assertEquals(5, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'PASSWORD_CHANGED' AND reason_code = 'OLD_PASSWORD_WRONG' AND actor_user_id = " + rateLimitTeacherId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'PASSWORD_CHANGED' AND reason_code = 'RATE_LIMITED' AND actor_user_id = " + rateLimitTeacherId));
            assertTrue(queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'SESSION_REVOKED' AND reason_code = 'PASSWORD_CHANGED' AND target_user_id = " + teacherId) >= 2);
            assertTrue(queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'SESSION_REVOKED' AND reason_code = 'PASSWORD_CHANGED' AND target_user_id = " + studentId) >= 2);

            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%" + INIT_PASS
                            + "%' OR detail::text LIKE '%" + TEACHER_NEW_PASS
                            + "%' OR detail::text LIKE '%" + STUDENT_NEW_PASS
                            + "%' OR detail::text LIKE '%WrongOldPass%'"));
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_outbox WHERE payload::text LIKE '%" + INIT_PASS
                            + "%' OR payload::text LIKE '%" + TEACHER_NEW_PASS
                            + "%' OR payload::text LIKE '%" + STUDENT_NEW_PASS + "%'"));
        }
    }

    private long seedUser(String username, String realName, String userType, String[] roles) throws Exception {
        String hash = passwordEncoder.encode(INIT_PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) "
                            + "VALUES (?, ?, ?, ?, 'ENABLED', false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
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

    private HttpResponse<String> loginRaw(HttpClient client, String path, String origin, String username, String password) throws Exception {
        String body = "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private LoginTokens login(HttpClient client, String path, String origin, String username, String password) throws Exception {
        HttpResponse<String> res = loginRaw(client, path, origin, username, password);
        assertEquals(200, res.statusCode(), res.body());
        assertTrue(res.body().contains("\"loginState\":\"AUTHENTICATED\""), res.body());
        String accessToken = extractJsonString(res.body(), "accessToken");
        String cookieHeader = res.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("ll_web_refresh=") || c.startsWith("ll_mobile_refresh="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing refresh cookie"));
        String refreshCookie = cookieHeader.substring(0, cookieHeader.indexOf(';'));
        return new LoginTokens(accessToken, refreshCookie);
    }

    private HttpResponse<String> postChange(HttpClient client, String path, String bearer, String oldPass, String newPass) throws Exception {
        return postRaw(client, path, bearer, "{\"oldPassword\":\"" + oldPass + "\",\"newPassword\":\"" + newPass + "\"}");
    }

    private HttpResponse<String> postRaw(HttpClient client, String path, String bearer, String jsonBody) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Authorization", "Bearer " + bearer)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postRefresh(HttpClient client, String path, String origin, String cookie) throws Exception {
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
                .GET()
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private static int queryInt(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private static String querySingleString(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getString(1);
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

    private record LoginTokens(String accessToken, String refreshCookie) {
    }
}
