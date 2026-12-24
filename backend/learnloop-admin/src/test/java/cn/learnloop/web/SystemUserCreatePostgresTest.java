package cn.learnloop.web;

import cn.learnloop.system.system.service.auth.TemporaryPasswordGenerator;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.2 T11 用户创建、规范化查重、并发冲突、身份资料错配、事务回滚、越权开户、
 * 临时密码一次性交付及首次强制改密集成测试（对应 B01、B02、A07、A08）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SystemUserCreatePostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t11_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t11:" + TEST_ID + ":";
    private static final String TRUSTED_WEB_ORIGIN = "http://localhost:5173";
    private static final String TRUSTED_MOBILE_ORIGIN = "http://localhost:9000";
    private static final String SEED_PASS = "CreateTestSeedPass-2026!";
    private static final String NEW_PASS_TEACHER = "TeacherNewStrongPass-2026!";
    private static final String NEW_PASS_STUDENT = "StudentNewStrongPass-2026!";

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
    }

    @AfterAll
    static void tearDownRedisPrefix() {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
    }

    @Test
    void createsUsersEnforcesConstraintsRollsBackAndCompletesFirstLoginFlow() throws Exception {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);

        seedUser("admin_root", "根管理员", "admin", "ENABLED", new String[]{"admin"});
        long dualId = seedUser("T10002", "兼管教师", "teacher", "ENABLED", new String[]{"teacher", "admin"});
        long teacherId = seedUser("T10001", "普通教师", "teacher", "ENABLED", new String[]{"teacher"});
        long stuDisabledId = seedUser("0020260099", "禁用学生", "student", "DISABLED", new String[]{"student"});
        long stuActiveId = seedUser("2023001001", "在读学生", "student", "ENABLED", new String[]{"student"});

        HttpClient client = HttpClient.newHttpClient();
        String adminToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "admin_root", SEED_PASS);
        String dualToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "T10002", SEED_PASS);
        String teacherToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "T10001", SEED_PASS);
        String studentMobileToken = loginAuthenticated(client, "/api/mobile/auth/login", TRUSTED_MOBILE_ORIGIN, "2023001001", SEED_PASS);

        // B01: Independent admin creates student with leading zeros + profile
        HttpResponse<String> stuRes = postJson(client, "/api/web/system/users", adminToken, """
                {"username":"  0020260001  ","realName":"新生甲","userType":"student","college":"计算机学院",
                 "mobile":"13800138001","email":"stu1@example.edu.cn","remark":"开户备注",
                 "studentProfile":{"major":"软件工程","grade":"2026","className":"一班"}}
                """);
        assertEquals(200, stuRes.statusCode(), stuRes.body());
        assertTrue(stuRes.body().contains("\"code\":0"), stuRes.body());
        assertEquals("no-store", stuRes.headers().firstValue("Cache-Control").orElse(""));
        assertEquals("0020260001", extractJsonString(stuRes.body(), "username"));
        String stuId = extractJsonString(stuRes.body(), "id");
        String stuTempPass = extractJsonString(stuRes.body(), "temporaryPassword");
        assertNotNull(stuTempPass);
        assertEquals(TemporaryPasswordGenerator.LENGTH, stuTempPass.length());

        // B01: Student with empty profile object -> no row in sys_student_profile
        HttpResponse<String> bareStuRes = postJson(client, "/api/web/system/users", adminToken, """
                {"username":"0020260002","realName":"新生乙","userType":"student","studentProfile":{}}
                """);
        assertEquals(200, bareStuRes.statusCode(), bareStuRes.body());
        assertTrue(bareStuRes.body().contains("\"code\":0"), bareStuRes.body());
        assertEquals("no-store", bareStuRes.headers().firstValue("Cache-Control").orElse(""));
        String bareStuId = extractJsonString(bareStuRes.body(), "id");
        String bareStuTempPass = extractJsonString(bareStuRes.body(), "temporaryPassword");
        assertNotNull(bareStuTempPass);

        // B01: Create teacher & independent admin
        HttpResponse<String> tchRes = postJson(client, "/api/web/system/users", adminToken, """
                {"username":"T30001","realName":"新教师","userType":"teacher","college":"计算机学院",
                 "teacherProfile":{"professionalTitle":"副教授"}}
                """);
        assertEquals(200, tchRes.statusCode(), tchRes.body());
        assertTrue(tchRes.body().contains("\"code\":0"), tchRes.body());
        assertEquals("no-store", tchRes.headers().firstValue("Cache-Control").orElse(""));
        String tchId = extractJsonString(tchRes.body(), "id");
        String tchTempPass = extractJsonString(tchRes.body(), "temporaryPassword");
        assertNotNull(tchTempPass);
        assertEquals(TemporaryPasswordGenerator.LENGTH, tchTempPass.length());

        HttpResponse<String> newAdminRes = postJson(client, "/api/web/system/users", adminToken, """
                {"username":"admin_second","realName":"独立管二","userType":"admin","college":"信息中心"}
                """);
        assertEquals(200, newAdminRes.statusCode(), newAdminRes.body());
        assertTrue(newAdminRes.body().contains("\"code\":0"), newAdminRes.body());
        assertEquals("no-store", newAdminRes.headers().firstValue("Cache-Control").orElse(""));
        String newAdminId = extractJsonString(newAdminRes.body(), "id");
        String newAdminTempPass = extractJsonString(newAdminRes.body(), "temporaryPassword");
        assertNotNull(newAdminTempPass);

        // Verify DB state & detail does not leak temporary password
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rsStu = stmt.executeQuery("SELECT username, status, must_change_password, credential_version FROM sys_user WHERE id = " + stuId);
            assertTrue(rsStu.next());
            assertEquals("0020260001", rsStu.getString("username"));
            assertEquals("ENABLED", rsStu.getString("status"));
            assertTrue(rsStu.getBoolean("must_change_password"));
            assertEquals(1L, rsStu.getLong("credential_version"));

            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_student_profile WHERE user_id = " + stuId));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_student_profile WHERE user_id = " + bareStuId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_teacher_profile WHERE user_id = " + tchId));
            assertEquals("student", querySingleString(stmt, "SELECT r.role_code FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id WHERE ur.user_id = " + stuId));
            assertEquals("teacher", querySingleString(stmt, "SELECT r.role_code FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id WHERE ur.user_id = " + tchId));
            assertEquals("admin", querySingleString(stmt, "SELECT r.role_code FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id WHERE ur.user_id = " + newAdminId));
        }

        HttpResponse<String> detailRes = get(client, "/api/web/system/users/" + stuId, adminToken);
        assertEquals(200, detailRes.statusCode());
        assertFalse(detailRes.body().contains(stuTempPass));
        assertFalse(detailRes.body().contains("temporaryPassword"));

        // B02: Duplicate case-variant & disabled user username rejected with 101001
        HttpResponse<String> dupCase = postJson(client, "/api/web/system/users", adminToken, """
                {"username":"  t30001  ","realName":"重名教师","userType":"teacher"}
                """);
        assertEquals(200, dupCase.statusCode());
        assertTrue(dupCase.body().contains("\"code\":101001"), dupCase.body());

        HttpResponse<String> dupDisabled = postJson(client, "/api/web/system/users", adminToken, """
                {"username":"0020260099","realName":"复用禁用学号","userType":"student"}
                """);
        assertEquals(200, dupDisabled.statusCode());
        assertTrue(dupDisabled.body().contains("\"code\":101001"), dupDisabled.body());

        // B02 Concurrency: 4 threads race on case-variants of same username -> 1 succeeds, 3 return 101001 (never 503/500)
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch ready = new CountDownLatch(4);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger existsCount = new AtomicInteger();
        List<String> raceNames = List.of("RaceUser_01", "raceuser_01", "RACEUSER_01", " RaceUser_01 ");
        List<Future<Void>> futures = new ArrayList<>();
        for (String name : raceNames) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                HttpResponse<String> res = postJson(client, "/api/web/system/users", adminToken,
                        "{\"username\":\"" + name + "\",\"realName\":\"并发账号\",\"userType\":\"student\"}");
                assertEquals(200, res.statusCode(), res.body());
                if (res.body().contains("\"code\":0")) {
                    successCount.incrementAndGet();
                } else if (res.body().contains("\"code\":101001")) {
                    existsCount.incrementAndGet();
                } else {
                    throw new AssertionError("unexpected concurrent response: " + res.body());
                }
                return null;
            }));
        }
        ready.await();
        start.countDown();
        for (Future<Void> f : futures) {
            f.get();
        }
        pool.shutdownNow();
        assertEquals(1, successCount.get());
        assertEquals(3, existsCount.get());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_user WHERE lower(btrim(username)) = 'raceuser_01'"));
        }

        // Profile mismatch & restricted fields rejected with 400
        assertTrue(postJson(client, "/api/web/system/users", adminToken, """
                {"username":"bad_stu1","realName":"错配学生","userType":"student","teacherProfile":{"professionalTitle":"教授"}}
                """).body().contains("\"code\":400"));
        assertTrue(postJson(client, "/api/web/system/users", adminToken, """
                {"username":"bad_tch1","realName":"错配教师","userType":"teacher","studentProfile":{"major":"CS"}}
                """).body().contains("\"code\":400"));
        assertTrue(postJson(client, "/api/web/system/users", adminToken, """
                {"username":"bad_adm1","realName":"错配管理","userType":"admin","studentProfile":{"major":"CS"}}
                """).body().contains("\"code\":400"));
        assertTrue(postJson(client, "/api/web/system/users", adminToken, """
                {"username":"bad_adm2","realName":"错配管理二","userType":"admin","teacherProfile":{"professionalTitle":"教授"}}
                """).body().contains("\"code\":400"));
        assertTrue(postJson(client, "/api/web/system/users", adminToken, """
                {"username":"bad_role1","realName":"越权字段","userType":"student","roles":["admin"]}
                """).body().contains("\"code\":400"));
        assertTrue(postJson(client, "/api/web/system/users", adminToken, """
                {"username":"bad_pwd1","realName":"自填密码","userType":"student","password":"CustomPassword12345"}
                """).body().contains("\"code\":400"));
        assertTrue(postJson(client, "/api/web/system/users", adminToken, """
                {"username":"bad_stat1","realName":"自填状态","userType":"student","status":"DISABLED"}
                """).body().contains("\"code\":400"));

        // B04/B06/C09: Normal teacher, Mobile student, and dual-role teacher creating admin -> 403 + session retained
        assertEquals(403, postJson(client, "/api/web/system/users", teacherToken, """
                {"username":"unauth_t1","realName":"非法开户","userType":"student"}
                """).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", teacherToken).statusCode());

        assertEquals(403, postJson(client, "/api/web/system/users", studentMobileToken, """
                {"username":"unauth_s1","realName":"学生开户","userType":"student"}
                """).statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", studentMobileToken).statusCode());

        HttpResponse<String> dualCreateStu = postJson(client, "/api/web/system/users", dualToken, """
                {"username":"0020260088","realName":"兼管开学生","userType":"student"}
                """);
        assertEquals(200, dualCreateStu.statusCode());
        assertTrue(dualCreateStu.body().contains("\"code\":0"), dualCreateStu.body());

        // Concurrent dual-role teacher attempts creating admin under pool-size=2 -> all 4 return 403 and persist audit without deadlock
        ExecutorService denyPool = Executors.newFixedThreadPool(4);
        CountDownLatch denyReady = new CountDownLatch(4);
        CountDownLatch denyStart = new CountDownLatch(1);
        List<Future<Void>> denyFutures = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            denyFutures.add(denyPool.submit(() -> {
                denyReady.countDown();
                denyStart.await();
                HttpResponse<String> res = postJson(client, "/api/web/system/users", dualToken,
                        "{\"username\":\"dual_illegal_admin_" + idx + "\",\"realName\":\"非法管理员\",\"userType\":\"admin\"}");
                assertEquals(403, res.statusCode(), res.body());
                return null;
            }));
        }
        denyReady.await();
        denyStart.countDown();
        for (Future<Void> f : denyFutures) {
            f.get();
        }
        denyPool.shutdownNow();
        assertEquals(200, get(client, "/api/web/auth/me", dualToken).statusCode());

        // Real DB transaction rollback when USER_CREATED audit insert fails
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    CREATE OR REPLACE FUNCTION reject_rollback_audit() RETURNS trigger AS $$
                    BEGIN
                        IF NEW.event_type = 'USER_CREATED' AND NEW.detail->>'username' = 'rollback_audit_test' THEN
                            RAISE EXCEPTION 'simulated audit failure';
                        END IF;
                        RETURN NEW;
                    END;
                    $$ LANGUAGE plpgsql;
                    """);
            stmt.executeUpdate("""
                    CREATE TRIGGER trg_reject_rollback_audit
                    BEFORE INSERT ON sys_audit_log
                    FOR EACH ROW EXECUTE FUNCTION reject_rollback_audit();
                    """);
        }
        try {
            HttpResponse<String> rollbackRes = postJson(client, "/api/web/system/users", adminToken, """
                    {"username":"rollback_audit_test","realName":"回滚测试","userType":"student",
                     "studentProfile":{"major":"计算机","grade":"2026","className":"二班"}}
                    """);
            assertTrue(rollbackRes.statusCode() >= 500 || !rollbackRes.body().contains("\"code\":0"), rollbackRes.body());
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_user WHERE lower(btrim(username)) = 'rollback_audit_test'"));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_user_role ur JOIN sys_user u ON u.id = ur.user_id WHERE u.username = 'rollback_audit_test'"));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_student_profile sp JOIN sys_user u ON u.id = sp.user_id WHERE u.username = 'rollback_audit_test'"));
            }
        } finally {
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("DROP TRIGGER IF EXISTS trg_reject_rollback_audit ON sys_audit_log");
                stmt.executeUpdate("DROP FUNCTION IF EXISTS reject_rollback_audit()");
            }
        }

        // A07 & A08 (Web teacher): temp password -> PASSWORD_CHANGE_REQUIRED -> no cookie -> change -> old creds invalid -> new pass logs in
        HttpResponse<String> tchLogin1 = loginRaw(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "T30001", tchTempPass);
        assertEquals(200, tchLogin1.statusCode());
        assertTrue(tchLogin1.body().contains("\"loginState\":\"PASSWORD_CHANGE_REQUIRED\""), tchLogin1.body());
        assertTrue(tchLogin1.headers().allValues("Set-Cookie").isEmpty(), "must not set refresh cookie before password change");
        String tchChangeToken = extractJsonString(tchLogin1.body(), "changePasswordToken");
        assertNotNull(tchChangeToken);

        // Restricted token cannot access normal API
        assertEquals(401, get(client, "/api/web/auth/me", tchChangeToken).statusCode());

        HttpResponse<String> tchChangeRes = postChangePassword(client, "/api/web/auth/change-required-password", tchChangeToken, NEW_PASS_TEACHER);
        assertEquals(200, tchChangeRes.statusCode());
        assertTrue(tchChangeRes.body().contains("\"code\":0"), tchChangeRes.body());

        // Old change token & temp password no longer work
        assertEquals(401, postChangePassword(client, "/api/web/auth/change-required-password", tchChangeToken, "AnotherPassphrase-2026!").statusCode());
        assertTrue(loginRaw(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "T30001", tchTempPass).body().contains("\"code\":100010"));

        String newTeacherToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "T30001", NEW_PASS_TEACHER);
        assertEquals(200, get(client, "/api/web/auth/me", newTeacherToken).statusCode());

        // A07 & A08 (Mobile student with leading zeros)
        HttpResponse<String> stuLogin1 = loginRaw(client, "/api/mobile/auth/login", TRUSTED_MOBILE_ORIGIN, "0020260001", stuTempPass);
        assertEquals(200, stuLogin1.statusCode());
        assertTrue(stuLogin1.body().contains("\"loginState\":\"PASSWORD_CHANGE_REQUIRED\""), stuLogin1.body());
        assertTrue(stuLogin1.headers().allValues("Set-Cookie").isEmpty());
        String stuChangeToken = extractJsonString(stuLogin1.body(), "changePasswordToken");
        assertNotNull(stuChangeToken);

        HttpResponse<String> stuChangeRes = postChangePassword(client, "/api/mobile/auth/change-required-password", stuChangeToken, NEW_PASS_STUDENT);
        assertEquals(200, stuChangeRes.statusCode());
        assertTrue(stuChangeRes.body().contains("\"code\":0"), stuChangeRes.body());
        assertTrue(loginRaw(client, "/api/mobile/auth/login", TRUSTED_MOBILE_ORIGIN, "0020260001", stuTempPass).body().contains("\"code\":100010"));
        String newStuToken = loginAuthenticated(client, "/api/mobile/auth/login", TRUSTED_MOBILE_ORIGIN, "0020260001", NEW_PASS_STUDENT);
        assertEquals(200, get(client, "/api/mobile/auth/me", newStuToken).statusCode());

        // A07 & A08 (Independent admin created via POST)
        HttpResponse<String> admLogin1 = loginRaw(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "admin_second", newAdminTempPass);
        assertEquals(200, admLogin1.statusCode());
        assertTrue(admLogin1.body().contains("\"loginState\":\"PASSWORD_CHANGE_REQUIRED\""), admLogin1.body());
        String admChangeToken = extractJsonString(admLogin1.body(), "changePasswordToken");
        assertNotNull(admChangeToken);
        assertEquals(200, postChangePassword(client, "/api/web/auth/change-required-password", admChangeToken, "AdminSecondStrongPass-2026!").statusCode());
        String newAdmToken = loginAuthenticated(client, "/api/web/auth/login", TRUSTED_WEB_ORIGIN, "admin_second", "AdminSecondStrongPass-2026!");
        assertEquals(200, get(client, "/api/web/auth/me", newAdmToken).statusCode());

        // Audit verification: zero temp passwords or PII leaked into sys_audit_log
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(4, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'MANAGEMENT_SCOPE_DENIED' AND actor_user_id = " + dualId));
            assertEquals(4, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'MANAGEMENT_SCOPE_DENIED' AND actor_user_id = " + dualId + " AND detail->>'userType' = 'admin'"));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'ACCESS_DENIED' AND actor_user_id = " + teacherId));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'ACCESS_DENIED' AND actor_user_id = " + stuActiveId));
            assertTrue(queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'USER_CREATED'") >= 6);
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%" + stuTempPass
                            + "%' OR detail::text LIKE '%" + tchTempPass
                            + "%' OR detail::text LIKE '%" + bareStuTempPass
                            + "%' OR detail::text LIKE '%" + newAdminTempPass
                            + "%' OR detail::text LIKE '%13800138001%'"
                            + " OR detail::text LIKE '%stu1@example.edu.cn%'"
                            + " OR detail::text LIKE '%开户备注%'"));
            assertTrue(stuDisabledId > 0);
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

    private String loginAuthenticated(HttpClient client, String path, String origin, String username, String password) throws Exception {
        HttpResponse<String> res = loginRaw(client, path, origin, username, password);
        assertEquals(200, res.statusCode(), res.body());
        assertTrue(res.body().contains("\"loginState\":\"AUTHENTICATED\""), res.body());
        return extractJsonString(res.body(), "accessToken");
    }

    private HttpResponse<String> postChangePassword(HttpClient client, String path, String changeToken, String newPassword) throws Exception {
        String body = "{\"newPassword\":\"" + newPassword + "\"}";
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("X-Password-Change-Token", changeToken)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postJson(HttpClient client, String path, String bearer, String jsonBody) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Authorization", "Bearer " + bearer)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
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
