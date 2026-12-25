package cn.learnloop.web;

import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.OpaqueTokenService;
import cn.learnloop.system.system.service.auth.SessionCacheService;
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
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.3 T21 在线会话查询及管理员强制下线集成测试（对应 B06、C06 关联规则、D03 缓存一致性、D07 脱敏）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SystemSessionPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t21_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t21:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "AdminSessionTestPass-2026!";

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private SessionCacheService sessionCacheService;

    @Autowired
    private OpaqueTokenService opaqueTokenService;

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
    void enforcesScopeSeparationPermissionSplitSelectiveVsAllRevokeAndCacheConsistency() throws Exception {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);

        long adminId = seedUser("sys_admin_t21", "独立管理", "admin", new String[]{"admin"});
        long listOnlyAdminId = seedUser("sys_viewer_t21", "只读会话管理员", "admin", new String[]{"admin"});
        long dualTeacherId = seedUser("T60001", "兼管教师", "teacher", new String[]{"teacher", "admin"});
        long plainTeacherId = seedUser("T60002", "普通教师", "teacher", new String[]{"teacher"});
        long stuAId = seedUser("2026006001", "学生甲", "student", new String[]{"student"});
        long stuBId = seedUser("2026006002", "学生乙", "student", new String[]{"student"});

        HttpClient client = HttpClient.newHttpClient();
        // Temporarily revoke system:session:revoke from admin role while viewerSession logs in so its session carries list-only permission
        LoginSession viewerSession = loginWithTemporaryRevokePermissionRemoved(
                client, "sys_viewer_t21", "Chrome/131 Windows");
        LoginSession adminSession = login(client, "/api/web/auth/login", WEB_ORIGIN, "sys_admin_t21", "Chrome/131 Windows");
        LoginSession dualSession = login(client, "/api/web/auth/login", WEB_ORIGIN, "T60001", "Edge/131 Windows");
        LoginSession teacherSession = login(client, "/api/web/auth/login", WEB_ORIGIN, "T60002", "Firefox/132 Linux");
        LoginSession stuASession1 = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026006001", "iPhone Safari/604.1");
        LoginSession stuASession2 = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026006001", "Android Chrome/131.0");
        LoginSession stuBSession1 = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026006002", "Android Chrome/131.0");
        LoginSession stuBSession2 = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026006002", "iPhone Safari/604.1");

        // Warm Redis cache for student A session 1
        assertEquals(200, get(client, "/api/mobile/auth/me", stuASession1.accessToken()).statusCode());

        // 1. Permission separation: plain teacher & student -> 403; list-only admin -> GET 200, DELETE 403
        assertEquals(403, get(client, "/api/web/system/sessions", teacherSession.accessToken()).statusCode());
        assertEquals(403, get(client, "/api/web/system/sessions", stuASession1.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/web/system/sessions", viewerSession.accessToken()).statusCode());
        assertEquals(403, delete(client, "/api/web/system/sessions/" + stuASession1.sessionId(), viewerSession.accessToken()).statusCode());
        assertEquals(403, delete(client, "/api/web/system/users/" + stuAId + "/sessions", viewerSession.accessToken()).statusCode());

        // 2. Scope isolation in listing & totals
        HttpResponse<String> adminPage = get(client, "/api/web/system/sessions?pageNo=1&pageSize=20", adminSession.accessToken());
        assertEquals(200, adminPage.statusCode(), adminPage.body());
        assertEquals("no-store", adminPage.headers().firstValue("Cache-Control").orElse(""));
        assertTrue(adminPage.body().contains("\"total\":8"), adminPage.body());
        assertTrue(adminPage.body().contains("\"id\":\"" + adminSession.sessionId() + "\""), adminPage.body());
        assertTrue(adminPage.body().contains("\"id\":\"" + dualSession.sessionId() + "\""), adminPage.body());
        assertTrue(adminPage.body().contains("\"maskedIp\":\"127.0.*.*\""), adminPage.body());
        assertNoSecretLeak(adminPage.body(), adminSession, stuASession1, stuASession2);

        // Filters (clientType, keyword, userId)
        HttpResponse<String> mobileOnly = get(client, "/api/web/system/sessions?clientType=Mobile", adminSession.accessToken());
        assertTrue(mobileOnly.body().contains("\"total\":4"), mobileOnly.body());
        HttpResponse<String> keywordPage = get(client, "/api/web/system/sessions?keyword=2026006001", adminSession.accessToken());
        assertTrue(keywordPage.body().contains("\"total\":2"), keywordPage.body());

        // Dual-role teacher sees ONLY plain teacher + students (5 sessions), NEVER any admin or self
        HttpResponse<String> dualPage = get(client, "/api/web/system/sessions?pageNo=1&pageSize=20", dualSession.accessToken());
        assertEquals(200, dualPage.statusCode(), dualPage.body());
        assertTrue(dualPage.body().contains("\"total\":5"), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + adminSession.sessionId() + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + viewerSession.sessionId() + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + dualSession.sessionId() + "\""), dualPage.body());
        assertTrue(dualPage.body().contains("\"id\":\"" + teacherSession.sessionId() + "\""), dualPage.body());

        HttpResponse<String> dualFilterAdmin = get(client, "/api/web/system/sessions?userId=" + adminId, dualSession.accessToken());
        assertTrue(dualFilterAdmin.body().contains("\"total\":0"), dualFilterAdmin.body());
        assertTrue(dualFilterAdmin.body().contains("\"list\":[]"), dualFilterAdmin.body());

        // 3. B06: Dual-role teacher attempts to revoke admin session (active), all admin sessions, or self -> 403 + audit, all sessions preserved
        assertEquals(403, delete(client, "/api/web/system/sessions/" + adminSession.sessionId(), dualSession.accessToken()).statusCode());
        assertEquals(403, delete(client, "/api/web/system/users/" + adminId + "/sessions", dualSession.accessToken()).statusCode());
        assertEquals(403, delete(client, "/api/web/system/sessions/" + dualSession.sessionId(), dualSession.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", dualSession.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", adminSession.accessToken()).statusCode());

        // 4. Independent admin self-protection -> 400; missing session -> 404; missing user -> 101003
        assertTrue(delete(client, "/api/web/system/sessions/" + adminSession.sessionId(), adminSession.accessToken())
                .body().contains("\"code\":400"));
        assertTrue(delete(client, "/api/web/system/users/" + adminId + "/sessions", adminSession.accessToken())
                .body().contains("\"code\":400"));
        assertTrue(delete(client, "/api/web/system/sessions/999999999", adminSession.accessToken())
                .body().contains("\"code\":404"));
        assertTrue(delete(client, "/api/web/system/users/999999999/sessions", adminSession.accessToken())
                .body().contains("\"code\":101003"));

        // 5. Selective revoke of student A session 1 -> session 1 fails (including stale Redis cache D03!), session 2 & student B stay alive
        HttpResponse<String> revokeOne = delete(client, "/api/web/system/sessions/" + stuASession1.sessionId(), adminSession.accessToken());
        assertEquals(200, revokeOne.statusCode(), revokeOne.body());
        assertTrue(revokeOne.body().contains("\"code\":0"), revokeOne.body());

        // Inject a stale cache entry simulating Redis recovery with stale pre-revocation token
        String stuA1HashHex = opaqueTokenService.toHex(opaqueTokenService.sha256(stuASession1.accessToken()));
        sessionCacheService.put(stuA1HashHex, new SessionCacheService.CachedAccessToken(
                stuAId, Long.parseLong(stuASession1.sessionId()), "Mobile", "student",
                Set.of("student"), Set.of(),
                Instant.now().plusSeconds(1800).getEpochSecond(),
                Instant.now().plusSeconds(86400).getEpochSecond(),
                1L
        ), Duration.ofMinutes(10));

        HttpResponse<String> stuA1Me = get(client, "/api/mobile/auth/me", stuASession1.accessToken());
        assertEquals(401, stuA1Me.statusCode());
        assertTrue(stuA1Me.body().contains("\"code\":100003"), stuA1Me.body());
        assertEquals(401, refresh(client, "/api/mobile/auth/refresh", MOBILE_ORIGIN, stuASession1.refreshCookie()).statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", stuASession2.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", stuBSession1.accessToken()).statusCode());

        // 6. All-user revoke of student B -> BOTH stuBSession1 & stuBSession2 fail immediately; stuASession2 & plainTeacher remain alive
        HttpResponse<String> revokeAllB = delete(client, "/api/web/system/users/" + stuBId + "/sessions", adminSession.accessToken());
        assertEquals(200, revokeAllB.statusCode(), revokeAllB.body());
        assertTrue(revokeAllB.body().contains("\"code\":0"), revokeAllB.body());
        assertEquals(401, get(client, "/api/mobile/auth/me", stuBSession1.accessToken()).statusCode());
        assertEquals(401, get(client, "/api/mobile/auth/me", stuBSession2.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", stuASession2.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", teacherSession.accessToken()).statusCode());

        // 7. Dual-role teacher can revoke plain teacher's session within NON_ADMIN_USERS scope
        assertEquals(200, delete(client, "/api/web/system/sessions/" + teacherSession.sessionId(), dualSession.accessToken()).statusCode());
        assertEquals(401, get(client, "/api/web/auth/me", teacherSession.accessToken()).statusCode());

        // 8. Verify audit completeness & zero secret/raw-IP leakage
        auditLogService.flushOutboxBatch(50);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_outbox"));
            assertEquals(3, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'MANAGEMENT_SCOPE_DENIED' AND actor_user_id = " + dualTeacherId));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'SESSION_REVOKED' AND reason_code = 'ADMIN_FORCE_LOGOUT' AND actor_user_id = " + adminId + " AND target_user_id = " + stuAId));
            assertEquals(2, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'SESSION_REVOKED' AND reason_code = 'ADMIN_FORCE_LOGOUT_ALL' AND actor_user_id = " + adminId + " AND target_user_id = " + stuBId));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'SESSION_REVOKED' AND reason_code = 'ADMIN_FORCE_LOGOUT' AND actor_user_id = " + dualTeacherId + " AND target_user_id = " + plainTeacherId));
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%" + stuASession1.accessToken()
                            + "%' OR detail::text LIKE '%" + PASS + "%' OR detail::text LIKE '%127.0.0.1%'"));
        }

        // Keep unused variable check happy
        assertTrue(listOnlyAdminId > 0);
    }

    private static void assertNoSecretLeak(String body, LoginSession... sessions) {
        assertFalse(body.contains("accessToken"), body);
        assertFalse(body.contains("refreshToken"), body);
        assertFalse(body.contains("tokenHash"), body);
        assertFalse(body.contains("TokenHash"), body);
        assertFalse(body.contains("userAgent"), body);
        assertFalse(body.contains("127.0.0.1"), body);
        for (LoginSession s : sessions) {
            assertFalse(body.contains(s.accessToken()), body);
        }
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

    /** 临时移除 admin 角色的 system:session:revoke 供测试账号登录获取只读会话权限快照，随后立即恢复。 */
    private LoginSession loginWithTemporaryRevokePermissionRemoved(HttpClient client,
                                                                   String username,
                                                                   String userAgent) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(
                    "DELETE FROM sys_role_permission "
                            + "WHERE role_id = (SELECT id FROM sys_role WHERE role_code = 'admin') "
                            + "AND permission_id = (SELECT id FROM sys_permission WHERE permission_code = 'system:session:revoke')"
            );
        }
        try {
            return login(client, "/api/web/auth/login", WEB_ORIGIN, username, userAgent);
        } finally {
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate(
                        "INSERT INTO sys_role_permission (role_id, permission_id) "
                                + "SELECT r.id, p.id FROM sys_role r JOIN sys_permission p "
                                + "ON p.permission_code = 'system:session:revoke' WHERE r.role_code = 'admin' "
                                + "ON CONFLICT (role_id, permission_id) DO NOTHING"
                );
            }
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
        String cookieHeader = res.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("ll_web_refresh=") || c.startsWith("ll_mobile_refresh="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing refresh cookie"));
        return new LoginSession(
                extractJsonString(res.body(), "sessionId"),
                extractJsonString(res.body(), "accessToken"),
                cookieHeader.substring(0, cookieHeader.indexOf(';'))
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
