package cn.learnloop.web;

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
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.3 T22 安全审计查询与管理范围隔离集成测试（对应 D06、D07 及严格只读约束）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SystemAuditPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t22_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t22:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "AuditQueryTestPass-2026!";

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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
    }

    @AfterAll
    static void tearDownRedisPrefix() {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
    }

    @Test
    void enforcesThreeDimensionalScopeIsolationSanitizationAndReadOnlyContract() throws Exception {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);

        long adminAId = seedUser("sys_admin_t22_a", "独立管理甲", "admin", new String[]{"admin"});
        long listOnlyAdminId = seedUser("sys_audit_viewer", "只读审计管理员", "admin", new String[]{"admin"});
        long dualT1Id = seedUser("T70001", "兼管教师甲", "teacher", new String[]{"teacher", "admin"});
        long dualT2Id = seedUser("T70002", "兼管教师乙", "teacher", new String[]{"teacher", "admin"});
        long plainTeacherId = seedUser("T70003", "普通教师", "teacher", new String[]{"teacher"});
        long promotedTeacherId = seedUser("T70004", "升权教师", "teacher", new String[]{"teacher", "admin"});
        long stu1Id = seedUser("2026007001", "学生甲", "student", new String[]{"student"});
        long stu2Id = seedUser("2026007002", "学生乙", "student", new String[]{"student"});
        long deletedStuId = seedUser("2026007003", "已删学生", "student", new String[]{"student"});
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("UPDATE sys_user SET deleted = TRUE WHERE id = " + deletedStuId);
        }

        LocalDateTime base = LocalDateTime.of(2026, 12, 24, 1, 0, 0);

        // Visible to dualT1 (exact 6 events: 5 on ordinary users + 1 USER_IMPORTED with null target)
        long visCreatedStu = insertAudit("USER_CREATED", dualT1Id, stu1Id, "Web", "10.20.30.40", "SUCCESS",
                null, "{\"username\":\"2026007001\",\"userType\":\"student\",\"passwordHash\":\"LEAK_PW\",\"token\":\"LEAK_TK\"}",
                base.plusMinutes(1));
        long visUpdatedTeacher = insertAudit("USER_UPDATED", dualT1Id, plainTeacherId, "Web", "10.20.30.41", "SUCCESS",
                "ADMIN_USER_UPDATED", "{\"reason\":\"ADMIN_USER_UPDATED\"}", base.plusMinutes(2));
        long visRenamedStu = insertAudit("USERNAME_CHANGED", dualT1Id, stu1Id, "Web", "10.20.30.42", "SUCCESS",
                "ADMIN_USERNAME_CHANGED", "{\"oldUsername\":\"2026007001\",\"newUsername\":\"2026007001\"}", base.plusMinutes(3));
        long visDisabledStu = insertAudit("USER_DISABLED", dualT1Id, stu1Id, "Web", "10.20.30.43", "SUCCESS",
                "ADMIN_USER_DISABLED", "{\"reason\":\"ADMIN_USER_DISABLED\"}", base.plusMinutes(4));
        long visResetStu = insertAudit("PASSWORD_RESET", dualT1Id, stu1Id, "Web", "10.20.30.44", "SUCCESS",
                "ADMIN_PASSWORD_RESET", "{\"count\":1}", base.plusMinutes(5));
        long visImportNullTarget = insertAudit("USER_IMPORTED", dualT1Id, null, "Web", "10.20.30.45", "SUCCESS",
                "BATCH_IMPORT", "{\"count\":10}", base.plusMinutes(6));

        // Hidden from dualT1:
        long hidPromotedTarget = insertAudit("USER_UPDATED", dualT1Id, promotedTeacherId, "Web", "10.20.30.46", "SUCCESS",
                "ADMIN_USER_UPDATED", "{\"reason\":\"before_promotion\"}", base.plusMinutes(7));
        long hidSelfProfile = insertAudit("USER_UPDATED", dualT1Id, dualT1Id, "Web", "10.20.30.47", "SUCCESS",
                "SELF_PROFILE_UPDATED", "{\"reason\":\"SELF_PROFILE_UPDATED\"}", base.plusMinutes(8));
        long hidOtherDualTeacher = insertAudit("USER_CREATED", dualT2Id, stu2Id, "Web", "10.20.30.48", "SUCCESS",
                null, "{\"username\":\"2026007002\"}", base.plusMinutes(9));
        long hidOtherImportNullTarget = insertAudit("USER_IMPORTED", dualT2Id, null, "Web", "10.20.30.48", "SUCCESS",
                "BATCH_IMPORT", "{\"count\":5}", base.plusMinutes(9).plusSeconds(10));
        long hidDeletedTarget = insertAudit("USER_UPDATED", dualT1Id, deletedStuId, "Web", "10.20.30.48", "SUCCESS",
                "ADMIN_USER_UPDATED", "{\"reason\":\"ADMIN_USER_UPDATED\"}", base.plusMinutes(9).plusSeconds(20));
        long hidAdminCreate = insertAudit("USER_CREATED", adminAId, plainTeacherId, "Web", "10.20.30.49", "SUCCESS",
                null, "{\"username\":\"T70003\"}", base.plusMinutes(10));
        long hidRoleGranted = insertAudit("ROLE_GRANTED", adminAId, promotedTeacherId, "Web", "10.20.30.50", "SUCCESS",
                "ADMIN_ROLE_GRANTED", "{\"roleCode\":\"admin\"}", base.plusMinutes(11));
        long hidSessionRevoked = insertAudit("SESSION_REVOKED", dualT1Id, stu1Id, "Web", "10.20.30.51", "SUCCESS",
                "ADMIN_FORCE_LOGOUT", "{\"reason\":\"ADMIN_FORCE_LOGOUT\"}", base.plusMinutes(12));
        long hidAdminLogin = insertAudit("LOGIN_SUCCESS", adminAId, adminAId, "Web", "10.20.30.52", "SUCCESS",
                null, "{\"username\":\"sys_admin_t22_a\"}", base.plusMinutes(13));
        long hidLoginFailure = insertAudit("LOGIN_FAILURE", null, stu1Id, "Mobile", "10.20.30.53", "FAILURE",
                "INVALID_PASSWORD", "{\"username\":\"2026007001\",\"reason\":\"INVALID_PASSWORD\"}", base.plusMinutes(14));
        long hidRateLimited = insertAudit("LOGIN_RATE_LIMITED", null, null, "Web", "10.20.30.54", "FAILURE",
                "RATE_LIMITED", "{\"username\":\"unknown\"}", base.plusMinutes(15));
        long hidTokenReuse = insertAudit("TOKEN_REUSE_DETECTED", stu1Id, stu1Id, "Mobile", "10.20.30.55", "SUCCESS",
                "TOKEN_REUSE_DETECTED", "{\"reason\":\"TOKEN_REUSE_DETECTED\"}", base.plusMinutes(16));
        long hidAccessDenied = insertAudit("ACCESS_DENIED", plainTeacherId, null, "Web", "10.20.30.56", "FAILURE",
                "FORBIDDEN", "{\"path\":\"/api/web/system/users\"}", base.plusMinutes(17));
        long hidScopeDenied = insertAudit("MANAGEMENT_SCOPE_DENIED", dualT1Id, adminAId, "Web", "10.20.30.57", "FAILURE",
                "TARGET_OUT_OF_MANAGEMENT_SCOPE", "{\"reason\":\"TARGET_OUT_OF_MANAGEMENT_SCOPE\"}", base.plusMinutes(18));

        // Ensure seeded users are referenced cleanly
        assertTrue(listOnlyAdminId > 0 && visRenamedStu > 0 && visDisabledStu > 0 && visResetStu > 0
                && hidLoginFailure > 0 && hidRateLimited > 0 && hidTokenReuse > 0 && hidAccessDenied > 0);

        HttpClient client = HttpClient.newHttpClient();
        String listOnlyToken = loginWithTemporaryQueryPermissionRemoved(client, "sys_audit_viewer");
        String adminAToken = login(client, "/api/web/auth/login", WEB_ORIGIN, "sys_admin_t22_a");
        String dualT1Token = login(client, "/api/web/auth/login", WEB_ORIGIN, "T70001");
        String plainTeacherToken = login(client, "/api/web/auth/login", WEB_ORIGIN, "T70003");
        String stu1Token = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "2026007001");

        // 1. Permission separation & ordinary users (all retain sessions on 403)
        assertEquals(403, get(client, "/api/web/system/audit-logs", plainTeacherToken).statusCode());
        assertEquals(403, get(client, "/api/web/system/audit-logs/" + visCreatedStu, plainTeacherToken).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", plainTeacherToken).statusCode());

        assertEquals(403, get(client, "/api/web/system/audit-logs", stu1Token).statusCode());
        assertEquals(403, get(client, "/api/web/system/audit-logs/" + visCreatedStu, stu1Token).statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", stu1Token).statusCode());

        assertEquals(200, get(client, "/api/web/system/audit-logs", listOnlyToken).statusCode());
        assertEquals(403, get(client, "/api/web/system/audit-logs/" + visCreatedStu, listOnlyToken).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", listOnlyToken).statusCode());

        // 2. Independent admin sees full platform events, filters, totals, descending order & sanitized detail
        HttpResponse<String> adminPage = get(client, "/api/web/system/audit-logs?pageNo=1&pageSize=50", adminAToken);
        assertEquals(200, adminPage.statusCode(), adminPage.body());
        assertEquals("no-store", adminPage.headers().firstValue("Cache-Control").orElse(""));
        assertTrue(adminPage.body().contains("\"id\":\"" + hidRoleGranted + "\""), adminPage.body());
        assertTrue(adminPage.body().contains("\"id\":\"" + hidAdminLogin + "\""), adminPage.body());
        assertTrue(adminPage.body().contains("\"id\":\"" + hidScopeDenied + "\""), adminPage.body());
        assertTrue(adminPage.body().contains("\"id\":\"" + visImportNullTarget + "\""), adminPage.body());
        assertTrue(adminPage.body().contains("\"maskedIp\":\"10.20.*.*\""), adminPage.body());
        assertNoSecretLeak(adminPage.body(), adminAToken, dualT1Token);
        // Verify descending order: hidScopeDenied (min 18) appears before visCreatedStu (min 1)
        assertTrue(adminPage.body().indexOf("\"id\":\"" + hidScopeDenied + "\"")
                < adminPage.body().indexOf("\"id\":\"" + visCreatedStu + "\""));

        // Filters for independent admin (4 seeded failures + 5 real ACCESS_DENIED from step 1 = 9 total)
        HttpResponse<String> failOnly = get(client, "/api/web/system/audit-logs?result=FAILURE", adminAToken);
        assertTrue(failOnly.body().contains("\"total\":9"), failOnly.body());
        HttpResponse<String> seededFailOnly = get(client,
                "/api/web/system/audit-logs?result=FAILURE&occurredFrom=2026-12-24T01:00:00Z&occurredTo=2026-12-24T01:20:00Z", adminAToken);
        assertTrue(seededFailOnly.body().contains("\"total\":4"), seededFailOnly.body());
        HttpResponse<String> roleFilter = get(client, "/api/web/system/audit-logs?eventType=ROLE_GRANTED", adminAToken);
        assertTrue(roleFilter.body().contains("\"total\":1"), roleFilter.body());
        HttpResponse<String> windowFilter = get(client,
                "/api/web/system/audit-logs?occurredFrom=2026-12-24T01:02:00Z&occurredTo=2026-12-24T01:04:00Z", adminAToken);
        assertTrue(windowFilter.body().contains("\"total\":3"), windowFilter.body());
        HttpResponse<String> actorKeyword = get(client, "/api/web/system/audit-logs?actorKeyword=sys_admin_t22_a", adminAToken);
        assertTrue(actorKeyword.body().contains("\"id\":\"" + hidAdminCreate + "\""), actorKeyword.body());
        assertFalse(actorKeyword.body().contains("\"id\":\"" + visCreatedStu + "\""), actorKeyword.body());

        // Detail sanitization (D07) on row with rogue keys in DB
        HttpResponse<String> adminDetail = get(client, "/api/web/system/audit-logs/" + visCreatedStu, adminAToken);
        assertEquals(200, adminDetail.statusCode(), adminDetail.body());
        assertEquals("no-store", adminDetail.headers().firstValue("Cache-Control").orElse(""));
        assertTrue(adminDetail.body().contains("\"username\":\"2026007001\""), adminDetail.body());
        assertTrue(adminDetail.body().contains("\"maskedIp\":\"10.20.*.*\""), adminDetail.body());
        assertNoSecretLeak(adminDetail.body(), adminAToken, dualT1Token);

        // Non-existent ID returns 404 for independent admin
        HttpResponse<String> adminMissing = get(client, "/api/web/system/audit-logs/999999999", adminAToken);
        assertEquals(200, adminMissing.statusCode());
        assertTrue(adminMissing.body().contains("\"code\":404"), adminMissing.body());

        // 3. D06: Dual-role teacher sees ONLY exact 6 allowed events (3D isolation)
        HttpResponse<String> dualPage = get(client, "/api/web/system/audit-logs?pageNo=1&pageSize=50", dualT1Token);
        assertEquals(200, dualPage.statusCode(), dualPage.body());
        assertTrue(dualPage.body().contains("\"total\":6"), dualPage.body());
        assertTrue(dualPage.body().contains("\"id\":\"" + visCreatedStu + "\""), dualPage.body());
        assertTrue(dualPage.body().contains("\"id\":\"" + visUpdatedTeacher + "\""), dualPage.body());
        assertTrue(dualPage.body().contains("\"id\":\"" + visImportNullTarget + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + hidPromotedTarget + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + hidSelfProfile + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + hidOtherDualTeacher + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + hidOtherImportNullTarget + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + hidDeletedTarget + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + hidAdminCreate + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + hidRoleGranted + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + hidSessionRevoked + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + hidAdminLogin + "\""), dualPage.body());
        assertFalse(dualPage.body().contains("\"id\":\"" + hidScopeDenied + "\""), dualPage.body());
        assertNoSecretLeak(dualPage.body(), adminAToken, dualT1Token);

        // Restricted filters return list=[] & total=0
        for (String restrictedQuery : new String[]{
                "?eventType=ROLE_GRANTED",
                "?eventType=SESSION_REVOKED",
                "?actorUserId=" + adminAId,
                "?actorUserId=" + dualT2Id,
                "?targetUserId=" + promotedTeacherId
        }) {
            HttpResponse<String> res = get(client, "/api/web/system/audit-logs" + restrictedQuery, dualT1Token);
            assertEquals(200, res.statusCode(), res.body());
            assertTrue(res.body().contains("\"total\":0"), restrictedQuery + " -> " + res.body());
            assertTrue(res.body().contains("\"list\":[]"), restrictedQuery + " -> " + res.body());
        }

        // Visible detail succeeds for dual-role teacher
        HttpResponse<String> dualVisibleDetail = get(client, "/api/web/system/audit-logs/" + visCreatedStu, dualT1Token);
        assertEquals(200, dualVisibleDetail.statusCode(), dualVisibleDetail.body());
        assertNoSecretLeak(dualVisibleDetail.body(), adminAToken, dualT1Token);

        // Restricted details AND non-existent ID all return 403 (anti-enumeration Q3) + preserve session
        for (long probeId : new long[]{hidRoleGranted, hidPromotedTarget, hidOtherDualTeacher, hidAdminLogin, hidSessionRevoked, 999999999L}) {
            HttpResponse<String> probeRes = get(client, "/api/web/system/audit-logs/" + probeId, dualT1Token);
            assertEquals(403, probeRes.statusCode(), "probeId=" + probeId + " -> " + probeRes.body());
        }
        assertEquals(200, get(client, "/api/web/auth/me", dualT1Token).statusCode());

        // New MANAGEMENT_SCOPE_DENIED records were created with target_user_id IS NULL and remain invisible to dualT1
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(6, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'MANAGEMENT_SCOPE_DENIED' "
                            + "AND actor_user_id = " + dualT1Id + " AND target_user_id IS NULL"));
        }
        HttpResponse<String> dualAfterProbe = get(client, "/api/web/system/audit-logs?pageNo=1&pageSize=50", dualT1Token);
        assertTrue(dualAfterProbe.body().contains("\"total\":6"), dualAfterProbe.body());

        // 4. Strictly read-only: no create/update/delete/export endpoints
        assertTrue(sendMethod(client, "POST", "/api/web/system/audit-logs", adminAToken).body().contains("\"code\":405"));
        assertTrue(sendMethod(client, "PUT", "/api/web/system/audit-logs/" + visCreatedStu, adminAToken).body().contains("\"code\":405"));
        assertTrue(sendMethod(client, "PATCH", "/api/web/system/audit-logs/" + visCreatedStu, adminAToken).body().contains("\"code\":405"));
        assertTrue(sendMethod(client, "DELETE", "/api/web/system/audit-logs/" + visCreatedStu, adminAToken).body().contains("\"code\":405"));
        HttpResponse<String> exportRes = get(client, "/api/web/system/audit-logs/export", adminAToken);
        assertFalse(exportRes.body().contains("\"code\":0"), exportRes.body());
    }

    private static void assertNoSecretLeak(String body, String... tokens) {
        assertFalse(body.contains("passwordHash"), body);
        assertFalse(body.contains("temporaryPassword"), body);
        assertFalse(body.contains("LEAK_PW"), body);
        assertFalse(body.contains("LEAK_TK"), body);
        assertFalse(body.contains("10.20.30."), body);
        assertFalse(body.contains("127.0.0.1"), body);
        assertFalse(body.contains(PASS), body);
        for (String tok : tokens) {
            assertFalse(body.contains(tok), body);
        }
    }

    private long insertAudit(String eventType,
                             Long actorUserId,
                             Long targetUserId,
                             String clientType,
                             String ip,
                             String result,
                             String reasonCode,
                             String detailJson,
                             LocalDateTime occurredAt) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO sys_audit_log (event_id, event_type, actor_user_id, target_user_id, session_id, "
                             + "client_type, ip_address, result, reason_code, detail, occurred_at) "
                             + "VALUES (?, ?, ?, ?, NULL, ?, CAST(? AS inet), ?, ?, CAST(? AS jsonb), ?) RETURNING id")) {
            ps.setString(1, UUID.randomUUID().toString());
            ps.setString(2, eventType);
            if (actorUserId == null) {
                ps.setNull(3, java.sql.Types.BIGINT);
            } else {
                ps.setLong(3, actorUserId);
            }
            if (targetUserId == null) {
                ps.setNull(4, java.sql.Types.BIGINT);
            } else {
                ps.setLong(4, targetUserId);
            }
            ps.setString(5, clientType);
            ps.setString(6, ip);
            ps.setString(7, result);
            ps.setString(8, reasonCode);
            ps.setString(9, detailJson);
            ps.setObject(10, occurredAt);
            ResultSet rs = ps.executeQuery();
            assertTrue(rs.next());
            return rs.getLong(1);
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

    private String loginWithTemporaryQueryPermissionRemoved(HttpClient client, String username) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(
                    "DELETE FROM sys_role_permission "
                            + "WHERE role_id = (SELECT id FROM sys_role WHERE role_code = 'admin') "
                            + "AND permission_id = (SELECT id FROM sys_permission WHERE permission_code = 'system:audit:query')"
            );
        }
        try {
            return login(client, "/api/web/auth/login", WEB_ORIGIN, username);
        } finally {
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate(
                        "INSERT INTO sys_role_permission (role_id, permission_id) "
                                + "SELECT r.id, p.id FROM sys_role r JOIN sys_permission p "
                                + "ON p.permission_code = 'system:audit:query' WHERE r.role_code = 'admin' "
                                + "ON CONFLICT (role_id, permission_id) DO NOTHING"
                );
            }
        }
    }

    private String login(HttpClient client, String path, String origin, String username) throws Exception {
        String body = "{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}";
        HttpResponse<String> res = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode(), res.body());
        return extractJsonString(res.body(), "accessToken");
    }

    private HttpResponse<String> get(HttpClient client, String path, String bearer) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + bearer)
                .GET()
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendMethod(HttpClient client, String method, String path, String bearer) throws Exception {
        HttpRequest.BodyPublisher publisher = "DELETE".equals(method)
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString("{}");
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + bearer)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .method(method, publisher)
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
}
