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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.3 T20 个人登录设备查询、指定会话撤销、跨用户越权拦截与退出全部设备集成测试（对应 C05 及设备管理补充验收）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MySessionPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t20_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t20:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "MyDeviceTestPassphrase-2026!";

    private static final String UA_CHROME_WIN = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36";
    private static final String UA_EDGE_WIN = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0";
    private static final String UA_FIREFOX_LINUX = "Mozilla/5.0 (X11; Linux x86_64; rv:132.0) Gecko/20100101 Firefox/132.0";
    private static final String UA_SAFARI_IOS = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Version/18.0 Safari/604.1";
    private static final String UA_CHROME_ANDROID = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36";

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
    void supportsDeviceListingSelectiveRevokeCrossUserDenyAndLogoutAllAcrossWebAndMobile() throws Exception {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);

        long teacherId = seedUser("T50001", "设备教师甲", "teacher", new String[]{"teacher"});
        long otherTeacherId = seedUser("T50002", "设备教师乙", "teacher", new String[]{"teacher"});
        long studentId = seedUser("2026005001", "设备学生甲", "student", new String[]{"student"});

        HttpClient client = HttpClient.newHttpClient();

        // Teacher logs in on 3 devices (regular limit = 3)
        LoginSession tDev1 = login(client, "/api/web/auth/login", WEB_ORIGIN, "T50001", UA_CHROME_WIN);
        LoginSession tDev2 = login(client, "/api/web/auth/login", WEB_ORIGIN, "T50001", UA_EDGE_WIN);
        LoginSession tDev3 = login(client, "/api/web/auth/login", WEB_ORIGIN, "T50001", UA_FIREFOX_LINUX);
        LoginSession otherTeacherSession = login(client, "/api/web/auth/login", WEB_ORIGIN, "T50002", UA_CHROME_WIN);

        // Warm Redis cache for teacher sessions
        assertEquals(200, get(client, "/api/web/auth/me", tDev1.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", tDev2.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", tDev3.accessToken()).statusCode());

        // List own sessions from tDev1: contains only 3 own active sessions, sanitized, current marked on tDev1
        HttpResponse<String> listRes = get(client, "/api/web/profile/sessions", tDev1.accessToken());
        assertEquals(200, listRes.statusCode(), listRes.body());
        assertEquals("no-store", listRes.headers().firstValue("Cache-Control").orElse(""));
        assertTrue(listRes.body().contains("\"id\":\"" + tDev1.sessionId() + "\""), listRes.body());
        assertTrue(listRes.body().contains("\"id\":\"" + tDev2.sessionId() + "\""), listRes.body());
        assertTrue(listRes.body().contains("\"id\":\"" + tDev3.sessionId() + "\""), listRes.body());
        assertFalse(listRes.body().contains("\"id\":\"" + otherTeacherSession.sessionId() + "\""), listRes.body());
        assertTrue(listRes.body().contains("Chrome · Windows"), listRes.body());
        assertTrue(listRes.body().contains("Edge · Windows"), listRes.body());
        assertTrue(listRes.body().contains("Firefox · Linux"), listRes.body());
        assertTrue(listRes.body().contains("\"maskedIp\":\"127.0.*.*\""), listRes.body());
        assertNoSecretLeak(listRes.body(), tDev1, tDev2, tDev3);

        // Verify current marker strictly matches tDev1 session
        assertEquals(1, countOccurrences(listRes.body(), "\"current\":true"));
        assertTrue(listRes.body().contains("\"id\":\"" + tDev1.sessionId() + "\"")
                && sessionObjectContains(listRes.body(), tDev1.sessionId(), "\"current\":true"), listRes.body());
        assertTrue(sessionObjectContains(listRes.body(), tDev2.sessionId(), "\"current\":false"), listRes.body());

        // Spoof query param & cross-client token isolation
        HttpResponse<String> spoofList = get(client, "/api/web/profile/sessions?userId=" + otherTeacherId, tDev1.accessToken());
        assertEquals(200, spoofList.statusCode());
        assertTrue(spoofList.body().contains("\"code\":400"), spoofList.body());

        // Cross-user revoke & nonexistent session revoke -> HTTP 403 + ACCESS_DENIED, both users' sessions stay alive
        HttpResponse<String> crossRevoke = delete(client, "/api/web/profile/sessions/" + otherTeacherSession.sessionId(), tDev1.accessToken());
        assertEquals(403, crossRevoke.statusCode(), crossRevoke.body());
        HttpResponse<String> missingRevoke = delete(client, "/api/web/profile/sessions/999999999", tDev1.accessToken());
        assertEquals(403, missingRevoke.statusCode(), missingRevoke.body());
        assertEquals(200, get(client, "/api/web/auth/me", tDev1.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", otherTeacherSession.accessToken()).statusCode());

        // Selective revoke of tDev2: tDev2 immediately fails (access + refresh), tDev1 & tDev3 stay healthy
        HttpResponse<String> revoke2 = delete(client, "/api/web/profile/sessions/" + tDev2.sessionId(), tDev1.accessToken());
        assertEquals(200, revoke2.statusCode(), revoke2.body());
        assertTrue(revoke2.body().contains("\"code\":0"), revoke2.body());
        assertTrue(revoke2.body().contains("\"data\":null"), revoke2.body());
        assertFalse(revoke2.headers().allValues("Set-Cookie").stream().anyMatch(c -> c.contains("Max-Age=0")));

        HttpResponse<String> dev2Me = get(client, "/api/web/auth/me", tDev2.accessToken());
        assertEquals(401, dev2Me.statusCode());
        assertTrue(dev2Me.body().contains("\"code\":100003"), dev2Me.body());
        assertEquals(401, refresh(client, "/api/web/auth/refresh", WEB_ORIGIN, tDev2.refreshCookie()).statusCode());

        // Repeat revoke of tDev2 is idempotent 200
        HttpResponse<String> revoke2Again = delete(client, "/api/web/profile/sessions/" + tDev2.sessionId(), tDev1.accessToken());
        assertEquals(200, revoke2Again.statusCode());
        assertTrue(revoke2Again.body().contains("\"code\":0"), revoke2Again.body());

        // Unselected sessions remain valid and refreshable
        assertEquals(200, get(client, "/api/web/auth/me", tDev1.accessToken()).statusCode());
        HttpResponse<String> dev3Refresh = refresh(client, "/api/web/auth/refresh", WEB_ORIGIN, tDev3.refreshCookie());
        assertEquals(200, dev3Refresh.statusCode(), dev3Refresh.body());
        String dev3NewAccess = extractJsonString(dev3Refresh.body(), "accessToken");
        String dev3NewCookie = extractRefreshCookie(dev3Refresh);
        assertNotNull(dev3NewAccess);

        // Pre-issue restricted password-change token for teacher at current credential_version
        long teacherCredVersion = queryLong("SELECT credential_version FROM sys_user WHERE id = " + teacherId);
        PasswordChangeTokenStore.IssuedToken restrictedTeacher =
                passwordChangeTokenStore.issue(teacherId, ClientType.WEB, teacherCredVersion);

        // Student logs in on 2 Mobile H5 devices (verify Web logout-all does NOT affect Mobile or other teachers)
        LoginSession sDev1 = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026005001", UA_SAFARI_IOS);
        LoginSession sDev2 = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026005001", UA_CHROME_ANDROID);
        assertEquals(403, get(client, "/api/web/profile/sessions", sDev1.accessToken()).statusCode());
        assertEquals(403, postEmpty(client, "/api/web/auth/logout-all", sDev1.accessToken()).statusCode());
        assertEquals(403, get(client, "/api/mobile/profile/sessions", tDev1.accessToken()).statusCode());

        // Teacher logout-all: clears cookie, increments credential_version, invalidates ALL teacher sessions + restricted token
        HttpResponse<String> logoutAllRes = postEmpty(client, "/api/web/auth/logout-all", tDev1.accessToken());
        assertEquals(200, logoutAllRes.statusCode(), logoutAllRes.body());
        assertTrue(logoutAllRes.body().contains("\"code\":0"), logoutAllRes.body());
        assertEquals("no-store", logoutAllRes.headers().firstValue("Cache-Control").orElse(""));
        assertTrue(logoutAllRes.headers().allValues("Set-Cookie").stream()
                .anyMatch(c -> c.contains("ll_web_refresh=") && c.contains("Max-Age=0")));

        assertEquals(teacherCredVersion + 1, queryLong("SELECT credential_version FROM sys_user WHERE id = " + teacherId));
        assertEquals(401, get(client, "/api/web/auth/me", tDev1.accessToken()).statusCode());
        assertEquals(401, get(client, "/api/web/auth/me", dev3NewAccess).statusCode());
        assertEquals(401, refresh(client, "/api/web/auth/refresh", WEB_ORIGIN, tDev1.refreshCookie()).statusCode());
        assertEquals(401, refresh(client, "/api/web/auth/refresh", WEB_ORIGIN, dev3NewCookie).statusCode());

        HttpResponse<String> oldRestrictedRes = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/change-required-password"))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("X-Password-Change-Token", restrictedTeacher.rawToken())
                .POST(HttpRequest.BodyPublishers.ofString("{\"newPassword\":\"AnotherStrongPass-2026!\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, oldRestrictedRes.statusCode());
        assertTrue(oldRestrictedRes.body().contains("\"code\":100005"), oldRestrictedRes.body());

        // Other teacher and student sessions remain completely unaffected
        assertEquals(200, get(client, "/api/web/auth/me", otherTeacherSession.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", sDev1.accessToken()).statusCode());

        // Student Mobile H5: list devices -> revoke current session clears mobile cookie, sDev2 remains active
        HttpResponse<String> sList = get(client, "/api/mobile/profile/sessions", sDev1.accessToken());
        assertEquals(200, sList.statusCode(), sList.body());
        assertTrue(sList.body().contains("Safari · iOS"), sList.body());
        assertTrue(sList.body().contains("Chrome · Android"), sList.body());
        assertTrue(sessionObjectContains(sList.body(), sDev1.sessionId(), "\"current\":true"), sList.body());
        assertNoSecretLeak(sList.body(), sDev1, sDev2);

        HttpResponse<String> sRevokeCurrent = delete(client, "/api/mobile/profile/sessions/" + sDev1.sessionId(), sDev1.accessToken());
        assertEquals(200, sRevokeCurrent.statusCode(), sRevokeCurrent.body());
        assertTrue(sRevokeCurrent.headers().allValues("Set-Cookie").stream()
                .anyMatch(c -> c.contains("ll_mobile_refresh=") && c.contains("Max-Age=0")));
        assertEquals(401, get(client, "/api/mobile/auth/me", sDev1.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", sDev2.accessToken()).statusCode());

        // Flush outbox and verify audit completeness & zero secret leakage
        auditLogService.flushOutboxBatch(50);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_outbox"));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'SESSION_REVOKED' AND reason_code = 'USER_REVOKE_SESSION' AND actor_user_id = " + teacherId));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'LOGOUT' AND reason_code = 'LOGOUT_ALL' AND actor_user_id = " + teacherId));
            assertEquals(2, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'ACCESS_DENIED' AND reason_code = 'SESSION_OWNER_MISMATCH' AND actor_user_id = " + teacherId));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'LOGOUT' AND reason_code = 'LOGOUT' AND actor_user_id = " + studentId));
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%" + tDev1.accessToken()
                            + "%' OR detail::text LIKE '%" + PASS
                            + "%' OR detail::text LIKE '%127.0.0.1%'"));
        }
    }

    private static void assertNoSecretLeak(String body, LoginSession... sessions) {
        assertFalse(body.contains("accessToken"), body);
        assertFalse(body.contains("refreshToken"), body);
        assertFalse(body.contains("TokenHash"), body);
        assertFalse(body.contains("tokenHash"), body);
        assertFalse(body.contains("userAgent"), body);
        assertFalse(body.contains("127.0.0.1"), body);
        for (LoginSession s : sessions) {
            assertFalse(body.contains(s.accessToken()), body);
        }
    }

    private static boolean sessionObjectContains(String json, String sessionId, String fragment) {
        String marker = "\"id\":\"" + sessionId + "\"";
        int idx = json.indexOf(marker);
        if (idx < 0) {
            return false;
        }
        int end = json.indexOf('}', idx);
        return end > idx && json.substring(idx, end).contains(fragment);
    }

    private static int countOccurrences(String text, String sub) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(sub, idx)) >= 0) {
            count++;
            idx += sub.length();
        }
        return count;
    }

    private long seedUser(String username, String realName, String userType, String[] roles) throws Exception {
        String hash = passwordEncoder.encode(PASS);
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

    private LoginSession login(HttpClient client, String path, String origin, String username, String userAgent) throws Exception {
        String body = "{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}";
        HttpResponse<String> res = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("User-Agent", userAgent)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode(), res.body());
        return new LoginSession(
                extractJsonString(res.body(), "sessionId"),
                extractJsonString(res.body(), "accessToken"),
                extractRefreshCookie(res)
        );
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
                .GET()
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> delete(HttpClient client, String path, String bearer) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + bearer)
                .DELETE()
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postEmpty(HttpClient client, String path, String bearer) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + bearer)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String extractRefreshCookie(HttpResponse<String> res) {
        String cookieHeader = res.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("ll_web_refresh=") || c.startsWith("ll_mobile_refresh="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing refresh cookie"));
        return cookieHeader.substring(0, cookieHeader.indexOf(';'));
    }

    private static long queryLong(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private static int queryInt(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getInt(1);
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

    private record LoginSession(String sessionId, String accessToken, String refreshCookie) {
    }
}
