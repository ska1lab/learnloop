package cn.learnloop.web;

import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.2 T12/T15 管理员维护用户资料、登录名与密码重置集成测试（B02、B06、C07、A07、A08）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SystemUserUpdatePostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t12_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t12:" + TEST_ID + ":";
    private static final String TRUSTED_WEB_ORIGIN = "http://localhost:5173";
    private static final String TRUSTED_MOBILE_ORIGIN = "http://localhost:9000";
    private static final String NEW_PASSWORD = "ResetChanged-2026!ok";
    private static final String SEED_PASS = "UpdateTestSeedPass-2026!";

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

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

    private HttpResponse<String> reset(HttpClient client, String bearer, long id) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/system/users/" + id + "/reset-password"))
                .header("Authorization", "Bearer " + bearer)
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
    }

    @ExtendWith(OutputCaptureExtension.class)
    @Test
    void resetRevokesEverySessionAndForcesChangeOnlyForLatestPassword(CapturedOutput output) throws Exception {
        long actor = seedUser("reset_operator", "兼管教师", "teacher", "ENABLED", new String[]{"teacher", "admin"});
        long id = seedUser("reset_target", "普通教师", "teacher", "ENABLED", new String[]{"teacher"});
        HttpClient client = HttpClient.newHttpClient();
        String login = "/api/web/auth/login";
        String bearer = loginAuthenticated(client, login, TRUSTED_WEB_ORIGIN, "reset_operator", SEED_PASS).accessToken();
        LoginSession first = loginAuthenticated(client, login, TRUSTED_WEB_ORIGIN, "reset_target", SEED_PASS);
        LoginSession second = loginAuthenticated(client, login, TRUSTED_WEB_ORIGIN, "reset_target", SEED_PASS);
        for (LoginSession session : List.of(first, second)) {
            assertEquals(200, get(client, "/api/web/auth/me", session.accessToken()).statusCode());
        }

        String temp = temporaryPassword(reset(client, bearer, id));
        for (LoginSession session : List.of(first, second)) {
            assertEquals(401, get(client, "/api/web/auth/me", session.accessToken()).statusCode());
            assertEquals(401, refresh(client, "/api/web/auth/refresh", TRUSTED_WEB_ORIGIN, session.refreshCookie()).statusCode());
        }
        assertTrue(loginRaw(client, login, TRUSTED_WEB_ORIGIN, "reset_target", SEED_PASS).body().contains("\"code\":100010"));
        String stale = restrictedLogin(client, temp);
        String latest = temporaryPassword(reset(client, bearer, id));
        assertTrue(!temp.equals(latest));
        assertTrue(loginRaw(client, login, TRUSTED_WEB_ORIGIN, "reset_target", temp).body().contains("\"code\":100010"));
        HttpResponse<String> rejected = changeRequired(client, stale);
        assertEquals(401, rejected.statusCode());
        assertTrue(rejected.body().contains("\"code\":100005"));
        HttpResponse<String> cancel = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/cancel-password-change"))
                .header("Origin", TRUSTED_WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("X-Password-Change-Token", stale)
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, cancel.statusCode());
        assertTrue(cancel.body().contains("\"code\":100005"));
        String current = restrictedLogin(client, latest);
        String storedHash;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            storedHash = querySingleString(stmt, "SELECT password_hash FROM sys_user WHERE id = " + id);
            assertTrue(passwordEncoder.matches(latest, storedHash));
        }
        String detail = get(client, "/api/web/system/users/" + id, bearer).body();
        assertTrue(detail.contains("\"mustChangePassword\":true"));
        assertTrue(!detail.contains("temporaryPassword"));
        assertTrue(changeRequired(client, current).body().contains("\"code\":0"));
        assertEquals(401, changeRequired(client, current).statusCode());
        assertTrue(loginRaw(client, login, TRUSTED_WEB_ORIGIN, "reset_target", latest).body().contains("\"code\":100010"));
        loginAuthenticated(client, login, TRUSTED_WEB_ORIGIN, "reset_target", NEW_PASSWORD);

        auditLogService.flushOutboxBatch(50);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(4, queryInt(stmt, "SELECT credential_version FROM sys_user WHERE id = " + id));
            String filter = " AND actor_user_id = " + actor + " AND target_user_id = " + id;
            assertEquals(2, queryInt(stmt, "SELECT count(*) FROM sys_audit_log WHERE event_type = 'PASSWORD_RESET'" + filter));
            assertEquals(2, queryInt(stmt, "SELECT count(*) FROM sys_audit_log WHERE event_type = 'SESSION_REVOKED' AND reason_code = 'PASSWORD_RESET'" + filter));
            String audit = querySingleString(stmt, "SELECT json_agg(l)::text FROM sys_audit_log l")
                    + querySingleString(stmt, "SELECT json_agg(o)::text FROM sys_audit_outbox o");
            for (String secret : List.of(temp, latest, storedHash, stale, current, NEW_PASSWORD, SEED_PASS, bearer, first.accessToken())) {
                assertTrue(!audit.contains(secret) && !output.getAll().contains(secret) && !detail.contains(secret));
            }
        }
    }

    private String temporaryPassword(HttpResponse<String> response) {
        assertEquals(200, response.statusCode());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""));
        assertEquals("no-cache", response.headers().firstValue("Pragma").orElse(""));
        String password = extractJsonString(response.body(), "temporaryPassword");
        assertNotNull(password);
        assertTrue(password.matches("[A-Za-z0-9]{20}"));
        assertEquals(response.body().indexOf(password), response.body().lastIndexOf(password));
        return password;
    }

    private String restrictedLogin(HttpClient client, String password) throws Exception {
        HttpResponse<String> result = loginRaw(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "reset_target", password);
        assertTrue(result.body().contains("\"loginState\":\"PASSWORD_CHANGE_REQUIRED\""));
        assertTrue(result.headers().allValues("Set-Cookie").isEmpty());
        assertNull(extractJsonString(result.body(), "accessToken"));
        String token = extractJsonString(result.body(), "changePasswordToken");
        assertNotNull(token);
        assertEquals(401, get(client, "/api/web/auth/me", token).statusCode());
        return token;
    }

    private HttpResponse<String> changeRequired(HttpClient client, String token) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/change-required-password"))
                .header("Origin", TRUSTED_WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("X-Password-Change-Token", token)
                .POST(HttpRequest.BodyPublishers.ofString("{\"newPassword\":\"" + NEW_PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void resetCommitsRevocationAndRedactedOutboxWhenAuditIsUnavailable() throws Exception {
        seedUser("reset_auditor", "管理员", "admin", "ENABLED", new String[]{"admin"});
        long id = seedUser("reset_student", "学生", "student", "ENABLED", new String[]{"student"});
        HttpClient client = HttpClient.newHttpClient();
        String actor = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "reset_auditor", SEED_PASS).accessToken();
        LoginSession session = loginAuthenticated(client, "/api/mobile/auth/login", TRUSTED_MOBILE_ORIGIN, "reset_student", SEED_PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.execute("ALTER TABLE sys_audit_log ADD CONSTRAINT block_reset_audit "
                    + "CHECK (event_type <> 'PASSWORD_RESET') NOT VALID");
            try {
                String password = temporaryPassword(reset(client, actor, id));
                assertEquals(401, get(client, "/api/mobile/auth/me", session.accessToken()).statusCode());
                assertEquals(401, refresh(client, "/api/mobile/auth/refresh", TRUSTED_MOBILE_ORIGIN, session.refreshCookie()).statusCode());
                String payload = querySingleString(stmt, "SELECT payload::text FROM sys_audit_outbox "
                        + "WHERE event_type = 'PASSWORD_RESET' AND payload->>'targetUserId' = '" + id + "'");
                assertTrue(!payload.contains(password) && !payload.contains(actor) && !payload.contains(session.accessToken()));
            } finally {
                stmt.execute("ALTER TABLE sys_audit_log DROP CONSTRAINT block_reset_audit");
            }
            stmt.executeUpdate("UPDATE sys_audit_outbox SET next_retry_at = timestamp '2000-01-01' WHERE event_type = 'PASSWORD_RESET'");
            auditLogService.flushOutboxBatch(50);
            auditLogService.flushOutboxBatch(50);
            assertEquals(1, queryInt(stmt, "SELECT count(*) FROM sys_audit_log WHERE event_type = 'PASSWORD_RESET' "
                    + "AND detail = '{\"count\":1}'::jsonb AND target_user_id = " + id));
        }
    }

    @Test
    void resetDisabledStudentLeavesStatusUnchangedAndNeverEnablesLogin() throws Exception {
        seedUser("reset_admin", "管理员", "admin", "ENABLED", new String[]{"admin"});
        long student = seedUser("reset_disabled", "学生", "student", "DISABLED", new String[]{"student"});
        HttpClient client = HttpClient.newHttpClient();
        String token = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "reset_admin", SEED_PASS).accessToken();
        String password = temporaryPassword(reset(client, token, student));
        assertTrue(loginRaw(client, "/api/mobile/auth/login", TRUSTED_MOBILE_ORIGIN, "reset_disabled", password)
                .body().contains("\"code\":100010"));
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(2, queryInt(stmt, "SELECT credential_version FROM sys_user WHERE status = 'DISABLED' "
                    + "AND must_change_password AND id = " + student));
        }
    }

    @Test
    void resetRejectsOutOfScopeTargetsAndPreservesBothSessions() throws Exception {
        long root = seedUser("reset_root", "管理员", "admin", "ENABLED", new String[]{"admin"});
        long dual = seedUser("reset_dual", "兼管", "teacher", "ENABLED", new String[]{"teacher", "admin"});
        long teacher = seedUser("reset_teacher", "教师", "teacher", "ENABLED", new String[]{"teacher"});
        HttpClient client = HttpClient.newHttpClient();
        String rootToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "reset_root", SEED_PASS).accessToken();
        String dualToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "reset_dual", SEED_PASS).accessToken();
        String teacherToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "reset_teacher", SEED_PASS).accessToken();
        assertEquals(403, reset(client, dualToken, root).statusCode());
        assertEquals(403, reset(client, dualToken, dual).statusCode());
        assertEquals(403, reset(client, teacherToken, root).statusCode());
        assertTrue(reset(client, rootToken, root).body().contains("\"code\":400"));
        for (String token : List.of(rootToken, dualToken, teacherToken)) {
            assertEquals(200, get(client, "/api/web/auth/me", token).statusCode());
        }
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT count(*) FROM sys_audit_log WHERE event_type = 'ACCESS_DENIED' "
                    + "AND reason_code = 'PERMISSION_DENIED' AND actor_user_id = " + teacher));
            assertEquals(2, queryInt(stmt, "SELECT count(*) FROM sys_audit_log WHERE event_type = 'MANAGEMENT_SCOPE_DENIED' AND actor_user_id = " + dual));
            assertEquals(1, queryInt(stmt, "SELECT credential_version FROM sys_user WHERE id = " + root));
        }
    }

    @Test
    void supportsPatchNullSemanticsPreservesIdAndDifferentiatesSessionRevocation() throws Exception {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);

        long adminId = seedUser("admin_root", "根管理员", "admin", "ENABLED", new String[]{"admin"});
        long dualId = seedUser("T20002", "兼管教师", "teacher", "ENABLED", new String[]{"teacher", "admin"});
        long dualPeerId = seedUser("T20003", "另一兼管教师", "teacher", "ENABLED", new String[]{"teacher", "admin"});
        long teacherId = seedUser("T20001", "普通教师", "teacher", "ENABLED", new String[]{"teacher"});
        long studentId = seedUser("2023001001", "在读学生", "student", "ENABLED", new String[]{"student"});
        long disabledId = seedUser("0020260099", "禁用学生", "student", "DISABLED", new String[]{"student"});
        long raceA = seedUser("race_a", "竞态A", "student", "ENABLED", new String[]{"student"});
        long raceB = seedUser("race_b", "竞态B", "student", "ENABLED", new String[]{"student"});

        HttpClient client = HttpClient.newHttpClient();
        String adminToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "admin_root", SEED_PASS).accessToken();
        String dualToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "T20002", SEED_PASS).accessToken();
        String teacherToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "T20001", SEED_PASS).accessToken();
        LoginSession studentSession = loginAuthenticated(client, "/api/mobile/auth/login", TRUSTED_MOBILE_ORIGIN, "2023001001", SEED_PASS);

        // 1. Ordinary profile update: auto-create absent student profile & set optional fields
        HttpResponse<String> setStu = patchJson(client, "/api/web/system/users/" + studentId, adminToken, """
                {
                  "realName": "张三新",
                  "college": "计算机学院",
                  "mobile": "13800138001",
                  "email": "stu1@example.edu.cn",
                  "remark": "保密备注ABC",
                  "studentProfile": { "major": "软件工程", "grade": "2023", "className": "一班" }
                }
                """);
        assertEquals(200, setStu.statusCode(), setStu.body());
        assertTrue(setStu.body().contains("\"code\":0"), setStu.body());
        assertEquals("no-store", setStu.headers().firstValue("Cache-Control").orElse(""));

        // Omitted fields preserved; explicit null clears only targeted optional fields (incl. studentProfile subfield)
        HttpResponse<String> clearPartial = patchJson(client, "/api/web/system/users/" + studentId, adminToken, """
                {
                  "mobile": null,
                  "email": "   ",
                  "studentProfile": { "major": null }
                }
                """);
        assertEquals(200, clearPartial.statusCode(), clearPartial.body());
        assertTrue(clearPartial.body().contains("\"code\":0"), clearPartial.body());

        // Ordinary profile update preserves active Mobile & Web sessions
        assertEquals(200, get(client, "/api/mobile/auth/me", studentSession.accessToken()).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", teacherToken).statusCode());

        // Teacher profile auto-insert & explicit clear via teacherProfile: null (also refreshes sys_user.update_time)
        String teacherUpdatedBefore;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            teacherUpdatedBefore = querySingleString(stmt, "SELECT update_time::text FROM sys_user WHERE id = " + teacherId);
        }
        Thread.sleep(20);
        assertTrue(patchJson(client, "/api/web/system/users/" + teacherId, dualToken,
                "{\"teacherProfile\":{\"professionalTitle\":\"副教授\"}}").body().contains("\"code\":0"));
        assertEquals(200, get(client, "/api/web/auth/me", teacherToken).statusCode());

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("张三新", querySingleString(stmt, "SELECT real_name FROM sys_user WHERE id = " + studentId));
            assertEquals("计算机学院", querySingleString(stmt, "SELECT college FROM sys_user WHERE id = " + studentId));
            assertNull(querySingleString(stmt, "SELECT mobile FROM sys_user WHERE id = " + studentId));
            assertNull(querySingleString(stmt, "SELECT email FROM sys_user WHERE id = " + studentId));
            assertEquals("保密备注ABC", querySingleString(stmt, "SELECT remark FROM sys_user WHERE id = " + studentId));
            assertNull(querySingleString(stmt, "SELECT major FROM sys_student_profile WHERE user_id = " + studentId));
            assertEquals("2023", querySingleString(stmt, "SELECT grade FROM sys_student_profile WHERE user_id = " + studentId));
            assertEquals("一班", querySingleString(stmt, "SELECT class_name FROM sys_student_profile WHERE user_id = " + studentId));
            assertEquals("副教授", querySingleString(stmt, "SELECT professional_title FROM sys_teacher_profile WHERE user_id = " + teacherId));
            String teacherUpdatedAfter = querySingleString(stmt, "SELECT update_time::text FROM sys_user WHERE id = " + teacherId);
            assertTrue(!teacherUpdatedAfter.equals(teacherUpdatedBefore),
                    "Expected sys_user.update_time to advance when teacherProfile changed");
        }

        // Clear teacherProfile via explicit null
        assertTrue(patchJson(client, "/api/web/system/users/" + teacherId, dualToken,
                "{\"teacherProfile\":null}").body().contains("\"code\":0"));
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertNull(querySingleString(stmt, "SELECT professional_title FROM sys_teacher_profile WHERE user_id = " + teacherId));
        }

        // 2. Reject required fields explicit null/blank, restricted fields & mismatched profiles (DB unchanged)
        String[] badPayloads = {
                "{\"username\":null}",
                "{\"username\":\"  \"}",
                "{\"realName\":null}",
                "{\"realName\":\"\"}",
                "{\"userType\":\"admin\"}",
                "{\"password\":\"HackedStrongPass-2026!\"}",
                "{\"roles\":[\"student\",\"admin\"]}",
                "{\"status\":\"DISABLED\"}",
                "{\"avatarUrl\":\"https://evil.example/x.png\"}",
                "{\"mustChangePassword\":true}",
                "{\"teacherProfile\":{\"professionalTitle\":\"教授\"}}"
        };
        for (String payload : badPayloads) {
            HttpResponse<String> res = patchJson(client, "/api/web/system/users/" + studentId, adminToken, payload);
            assertEquals(200, res.statusCode(), payload);
            assertTrue(res.body().contains("\"code\":400"), payload + " -> " + res.body());
        }
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("2023001001", querySingleString(stmt, "SELECT username FROM sys_user WHERE id = " + studentId));
            assertEquals("student", querySingleString(stmt, "SELECT user_type FROM sys_user WHERE id = " + studentId));
            assertEquals("ENABLED", querySingleString(stmt, "SELECT status FROM sys_user WHERE id = " + studentId));
            assertNull(querySingleString(stmt, "SELECT avatar_url FROM sys_user WHERE id = " + studentId));
        }

        // 3. B02: Duplicate username (active & disabled, incl. case variant) rejected with 101001
        HttpResponse<String> dupActive = patchJson(client, "/api/web/system/users/" + studentId, adminToken,
                "{\"username\":\" t20001 \"}");
        assertTrue(dupActive.body().contains("\"code\":101001"), dupActive.body());
        HttpResponse<String> dupDisabled = patchJson(client, "/api/web/system/users/" + studentId, adminToken,
                "{\"username\":\"0020260099\"}");
        assertTrue(dupDisabled.body().contains("\"code\":101001"), dupDisabled.body());
        // Student session still alive after failed rename
        assertEquals(200, get(client, "/api/mobile/auth/me", studentSession.accessToken()).statusCode());

        // Concurrent rename race: raceA and raceB try to claim case variants of "RaceTarget_01"
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger okCount = new AtomicInteger();
        AtomicInteger dupCount = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<?>> futures = new ArrayList<>();
        long[] racers = {raceA, raceB};
        String[] candidates = {"RaceTarget_01", "racetarget_01"};
        for (int i = 0; i < 2; i++) {
            final long targetId = racers[i];
            final String candidate = candidates[i];
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                HttpResponse<String> res = patchJson(client, "/api/web/system/users/" + targetId, adminToken,
                        "{\"username\":\"" + candidate + "\"}");
                if (res.body().contains("\"code\":0")) okCount.incrementAndGet();
                else if (res.body().contains("\"code\":101001")) dupCount.incrementAndGet();
                return null;
            }));
        }
        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();
        assertEquals(1, okCount.get(), "Exactly one concurrent rename must succeed");
        assertEquals(1, dupCount.get(), "Exactly one concurrent rename must fail with 101001");

        // 4. B06 & B04: Dual-role teacher denied on independent admin, peer dual-role teacher, and self
        for (long targetId : new long[]{adminId, dualPeerId, dualId}) {
            HttpResponse<String> denied = patchJson(client, "/api/web/system/users/" + targetId, dualToken,
                    "{\"realName\":\"越权修改\"}");
            assertEquals(403, denied.statusCode(), denied.body());
        }
        // Actor session preserved (C09)
        assertEquals(200, get(client, "/api/web/auth/me", dualToken).statusCode());

        // Plain teacher & mobile student get 403
        assertEquals(403, patchJson(client, "/api/web/system/users/" + studentId, teacherToken,
                "{\"realName\":\"普通教师越权\"}").statusCode());
        assertEquals(403, patchJson(client, "/api/web/system/users/" + studentId, studentSession.accessToken(),
                "{\"realName\":\"学生越权\"}").statusCode());

        // 5. Username change preserving leading zeros, internal ID, and related rows; revokes all sessions
        HttpResponse<String> renameRes = patchJson(client, "/api/web/system/users/" + studentId, adminToken,
                "{\"username\":\"  0020260088  \"}");
        assertEquals(200, renameRes.statusCode(), renameRes.body());
        assertTrue(renameRes.body().contains("\"code\":0"), renameRes.body());

        // Old Mobile access token immediately revoked (401/100003) and refresh cookie rejected
        HttpResponse<String> oldAccess = get(client, "/api/mobile/auth/me", studentSession.accessToken());
        assertEquals(401, oldAccess.statusCode(), oldAccess.body());
        assertTrue(oldAccess.body().contains("\"code\":100003"), oldAccess.body());
        assertEquals(401, refresh(client, "/api/mobile/auth/refresh", TRUSTED_MOBILE_ORIGIN, studentSession.refreshCookie()).statusCode());

        // Old username fails login; new username with leading zeros succeeds and keeps same internal ID
        assertTrue(loginRaw(client, "/api/mobile/auth/login", TRUSTED_MOBILE_ORIGIN, "2023001001", SEED_PASS)
                .body().contains("\"code\":100010"));
        LoginSession newStudentSession = loginAuthenticated(client, "/api/mobile/auth/login", TRUSTED_MOBILE_ORIGIN, "0020260088", SEED_PASS);
        HttpResponse<String> meRes = get(client, "/api/mobile/auth/me", newStudentSession.accessToken());
        assertEquals(200, meRes.statusCode(), meRes.body());
        assertTrue(meRes.body().contains("\"id\":\"" + studentId + "\""), meRes.body());
        assertTrue(meRes.body().contains("\"username\":\"0020260088\""), meRes.body());

        // 6. D05: Trigger rejecting USERNAME_CHANGED rolls back username & session revocation atomically
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.execute("""
                    CREATE OR REPLACE FUNCTION reject_teacher_rename_audit() RETURNS trigger AS $$
                    BEGIN
                        IF NEW.event_type = 'USERNAME_CHANGED' AND NEW.target_user_id = %d THEN
                            RAISE EXCEPTION 'simulated audit failure';
                        END IF;
                        RETURN NEW;
                    END;
                    $$ LANGUAGE plpgsql;
                    """.formatted(teacherId));
            stmt.execute("""
                    CREATE TRIGGER trg_reject_teacher_rename_audit
                    BEFORE INSERT ON sys_audit_log
                    FOR EACH ROW EXECUTE FUNCTION reject_teacher_rename_audit();
                    """);
        }
        HttpResponse<String> rollbackRes = patchJson(client, "/api/web/system/users/" + teacherId, adminToken,
                "{\"username\":\"T20099\"}");
        assertTrue(rollbackRes.statusCode() == 503 || rollbackRes.body().contains("\"code\":503")
                || rollbackRes.body().contains("\"code\":500"), rollbackRes.body());
        // Teacher username and active session remain untouched after rollback
        assertEquals(200, get(client, "/api/web/auth/me", teacherToken).statusCode());

        auditLogService.flushOutboxBatch(50);

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("T20001", querySingleString(stmt, "SELECT username FROM sys_user WHERE id = " + teacherId));
            // Student profile & role rows preserved with original user_id
            assertEquals("1", querySingleString(stmt, "SELECT COUNT(*) FROM sys_student_profile WHERE user_id = " + studentId));
            assertEquals("1", querySingleString(stmt, "SELECT COUNT(*) FROM sys_user_role WHERE user_id = " + studentId));

            // Audit verification: B06, USERNAME_CHANGED, SESSION_REVOKED, USER_UPDATED without PII plaintext
            assertEquals(3, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'MANAGEMENT_SCOPE_DENIED' AND actor_user_id = " + dualId));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'USER_UPDATED' AND target_user_id = " + studentId
                            + " AND detail->>'updatedFields' = 'mobile,email,major'"));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'USERNAME_CHANGED' AND target_user_id = " + studentId
                            + " AND detail->>'oldUsername' = '2023001001' AND detail->>'newUsername' = '0020260088'"));
            assertTrue(queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'SESSION_REVOKED' AND target_user_id = " + studentId
                            + " AND reason_code = 'USERNAME_CHANGED'") >= 1);
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%保密备注ABC%'"
                            + " OR detail::text LIKE '%13800138001%'"
                            + " OR detail::text LIKE '%stu1@example.edu.cn%'"));
            assertTrue(disabledId > 0);
        }
    }

    private long seedUser(String username, String realName, String userType, String status, String[] roles) throws Exception {
        String hash = passwordEncoder.encode(SEED_PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) "
                            + "VALUES (?, ?, ?, ?, ?, false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
                ps.setString(4, userType);
                ps.setString(5, status);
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

    private record LoginSession(String accessToken, String refreshCookie) {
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

    private LoginSession loginAuthenticated(HttpClient client, String path, String origin, String username, String password) throws Exception {
        HttpResponse<String> res = loginRaw(client, path, origin, username, password);
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("\"loginState\":\"AUTHENTICATED\""));
        String cookie = res.headers().allValues("Set-Cookie").stream()
                .map(c -> c.split(";", 2)[0])
                .findFirst()
                .orElse(null);
        assertNotNull(cookie);
        return new LoginSession(extractJsonString(res.body(), "accessToken"), cookie);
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

    private HttpResponse<String> patchJson(HttpClient client, String path, String bearer, String jsonBody) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Authorization", "Bearer " + bearer)
                .method("PATCH", HttpRequest.BodyPublishers.ofString(jsonBody))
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
}
