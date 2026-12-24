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
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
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
 * M1.2 T10 用户查询、范围隔离、详情与 403 审计/会话保留集成测试（对应 B04、B06、C09）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SystemUserQueryPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t10_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t10:" + TEST_ID + ":";
    private static final String TRUSTED_ORIGIN = "http://localhost:5173";
    private static final String PASS = "QueryTestPassphrase-2026!";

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
    void enforcesScopesFiltersPaginationDetailsAndAuditWhilePreservingSessions() throws Exception {
        clearScopedRedis();

        LocalDateTime base = LocalDateTime.of(2026, 12, 20, 8, 0, 0);
        long admin1Id = seedUser("admin_one", "独立管一", "admin", "ENABLED", "信息中心", null,
                new String[]{"admin"}, null, null, null, null, base.plusHours(1));
        long admin2Id = seedUser("admin_two", "独立管二", "admin", "ENABLED", "信息中心", "二管备注",
                new String[]{"admin"}, null, null, null, null, base.plusHours(2));
        long dualId = seedUser("T20001", "兼管教师", "teacher", "ENABLED", "计算机学院", "兼管备注",
                new String[]{"teacher", "admin"}, null, null, null, "教授", base.plusHours(3));
        long teacherId = seedUser("T20002", "普通教师", "teacher", "ENABLED", "计算机学院", "普通教师备注",
                new String[]{"teacher"}, null, null, null, "副教授", base.plusHours(4));
        long student1Id = seedUser("2023001001", "学生甲", "student", "ENABLED", "计算机学院", "学生甲备注",
                new String[]{"student"}, "软件工程", "2023", "一班", null, base.plusHours(5));
        seedUser("2023001002", "学生_100%", "student", "DISABLED", "数理学院", null,
                new String[]{"student"}, "数据科学", "2024", "二班", null, base.plusHours(6));

        HttpClient client = HttpClient.newHttpClient();

        String adminToken = login(client, "/api/web/auth/login", "admin_one");
        String dualToken = login(client, "/api/web/auth/login", "T20001");
        String teacherToken = login(client, "/api/web/auth/login", "T20002");
        String studentMobileToken = login(client, "/api/mobile/auth/login", "2023001001");

        // B04 + C09: Normal teacher denied list & detail -> 403 + ACCESS_DENIED audit, session remains valid
        HttpResponse<String> teacherList = get(client, "/api/web/system/users?pageNo=1&pageSize=10", teacherToken);
        assertEquals(403, teacherList.statusCode());
        assertTrue(teacherList.body().contains("\"code\":403"), teacherList.body());

        HttpResponse<String> teacherDetail = get(client, "/api/web/system/users/" + student1Id, teacherToken);
        assertEquals(403, teacherDetail.statusCode());
        assertTrue(teacherDetail.body().contains("\"code\":403"), teacherDetail.body());
        assertEquals(200, get(client, "/api/web/auth/me", teacherToken).statusCode());

        // Cross-client isolation: Mobile student token cannot call Web management API
        HttpResponse<String> mobileCall = get(client, "/api/web/system/users", studentMobileToken);
        assertEquals(403, mobileCall.statusCode());
        assertEquals(200, get(client, "/api/mobile/auth/me", studentMobileToken).statusCode());

        // Independent admin: full list (6 users), ordered by create_time DESC, id DESC, pagination & no secret leak
        HttpResponse<String> adminPage1 = get(client, "/api/web/system/users?pageNo=1&pageSize=2", adminToken);
        assertEquals(200, adminPage1.statusCode());
        assertTrue(adminPage1.body().contains("\"total\":6"), adminPage1.body());
        assertTrue(adminPage1.body().contains("\"2023001002\""), adminPage1.body());
        assertTrue(adminPage1.body().contains("\"2023001001\""), adminPage1.body());
        assertFalse(adminPage1.body().contains("passwordHash"), adminPage1.body());
        assertFalse(adminPage1.body().contains("credentialVersion"), adminPage1.body());
        assertFalse(adminPage1.body().contains("\"mobile\""), adminPage1.body());
        assertFalse(adminPage1.body().contains("\"email\""), adminPage1.body());
        assertFalse(adminPage1.body().contains(PASS), adminPage1.body());
        assertTrue(adminPage1.body().contains("2026-12-20T14:00:00Z"), adminPage1.body());

        // Wildcard escaping on keyword: "_100%" must only match student_100% (total=1)
        HttpResponse<String> wildcardRes = get(client, "/api/web/system/users?keyword=" + enc("_100%"), adminToken);
        assertEquals(200, wildcardRes.statusCode());
        assertTrue(wildcardRes.body().contains("\"total\":1"), wildcardRes.body());
        assertTrue(wildcardRes.body().contains("\"2023001002\""), wildcardRes.body());

        // Teaching profile & status & role filters
        HttpResponse<String> stuFilter = get(
                client,
                "/api/web/system/users?userType=student&status=ENABLED&college=" + enc("计算机")
                        + "&major=" + enc("软件") + "&grade=2023&className=" + enc("一班"),
                adminToken
        );
        assertEquals(200, stuFilter.statusCode());
        assertTrue(stuFilter.body().contains("\"total\":1"), stuFilter.body());
        assertTrue(stuFilter.body().contains("\"2023001001\""), stuFilter.body());

        HttpResponse<String> teacherTitleFilter = get(
                client,
                "/api/web/system/users?userType=teacher&professionalTitle=" + enc("副教授"),
                adminToken
        );
        assertEquals(200, teacherTitleFilter.statusCode());
        assertTrue(teacherTitleFilter.body().contains("\"total\":1"), teacherTitleFilter.body());
        assertTrue(teacherTitleFilter.body().contains("\"T20002\""), teacherTitleFilter.body());

        // Dual-role teacher counted once when filtering roleCode=admin
        HttpResponse<String> adminRoleFilter = get(client, "/api/web/system/users?roleCode=admin", adminToken);
        assertEquals(200, adminRoleFilter.statusCode());
        assertTrue(adminRoleFilter.body().contains("\"total\":3"), adminRoleFilter.body());
        assertTrue(adminRoleFilter.body().contains("\"T20001\""), adminRoleFilter.body());

        // Independent admin detail includes remark for other independent admin and dual-role teacher
        HttpResponse<String> adminDetail = get(client, "/api/web/system/users/" + admin2Id, adminToken);
        assertEquals(200, adminDetail.statusCode());
        assertTrue(adminDetail.body().contains("\"二管备注\""), adminDetail.body());
        assertFalse(adminDetail.body().contains("passwordHash"), adminDetail.body());

        // B06: Dual-role teacher sees ONLY non-admin users (normal teacher + 2 students = 3 total)
        HttpResponse<String> dualList = get(client, "/api/web/system/users?pageNo=1&pageSize=10", dualToken);
        assertEquals(200, dualList.statusCode());
        assertTrue(dualList.body().contains("\"total\":3"), dualList.body());
        assertTrue(dualList.body().contains("\"T20002\""), dualList.body());
        assertTrue(dualList.body().contains("\"2023001001\""), dualList.body());
        assertTrue(dualList.body().contains("\"2023001002\""), dualList.body());
        assertFalse(dualList.body().contains("\"admin_one\""), dualList.body());
        assertFalse(dualList.body().contains("\"admin_two\""), dualList.body());
        assertFalse(dualList.body().contains("\"T20001\""), dualList.body());

        // Dual-role teacher pagination slicing (page 2 of 2 per page -> oldest in scope is T20002)
        HttpResponse<String> dualPage2 = get(client, "/api/web/system/users?pageNo=2&pageSize=2", dualToken);
        assertEquals(200, dualPage2.statusCode());
        assertTrue(dualPage2.body().contains("\"total\":3"), dualPage2.body());
        assertTrue(dualPage2.body().contains("\"T20002\""), dualPage2.body());
        assertFalse(dualPage2.body().contains("\"2023001002\""), dualPage2.body());
        assertFalse(dualPage2.body().contains("\"admin_one\""), dualPage2.body());

        // Dual-role teacher filtering teaching profile excludes dual-role teacher itself (professor)
        HttpResponse<String> dualTitleFilter = get(client, "/api/web/system/users?professionalTitle=" + enc("教授"), dualToken);
        assertEquals(200, dualTitleFilter.statusCode());
        assertTrue(dualTitleFilter.body().contains("\"total\":1"), dualTitleFilter.body());
        assertTrue(dualTitleFilter.body().contains("\"T20002\""), dualTitleFilter.body());
        assertFalse(dualTitleFilter.body().contains("\"T20001\""), dualTitleFilter.body());

        // Dual-role teacher filtering userType=admin or roleCode=admin leaks 0 rows and total=0
        HttpResponse<String> dualAdminFilter = get(client, "/api/web/system/users?userType=admin", dualToken);
        assertEquals(200, dualAdminFilter.statusCode());
        assertTrue(dualAdminFilter.body().contains("\"total\":0"), dualAdminFilter.body());
        assertTrue(dualAdminFilter.body().contains("\"list\":[]"), dualAdminFilter.body());

        HttpResponse<String> dualAdminRoleFilter = get(client, "/api/web/system/users?roleCode=admin", dualToken);
        assertEquals(200, dualAdminRoleFilter.statusCode());
        assertTrue(dualAdminRoleFilter.body().contains("\"total\":0"), dualAdminRoleFilter.body());

        // Dual-role teacher allowed to view student & normal teacher detail
        HttpResponse<String> dualStudentDetail = get(client, "/api/web/system/users/" + student1Id, dualToken);
        assertEquals(200, dualStudentDetail.statusCode());
        assertTrue(dualStudentDetail.body().contains("\"学生甲备注\""), dualStudentDetail.body());
        HttpResponse<String> dualTeacherDetail = get(client, "/api/web/system/users/" + teacherId, dualToken);
        assertEquals(200, dualTeacherDetail.statusCode());
        assertTrue(dualTeacherDetail.body().contains("\"普通教师备注\""), dualTeacherDetail.body());

        // B06 + C09: Dual-role teacher denied viewing independent admin AND self (admin-roled teacher) -> 403 + audit, session retained
        HttpResponse<String> dualDeniedAdmin = get(client, "/api/web/system/users/" + admin1Id, dualToken);
        assertEquals(403, dualDeniedAdmin.statusCode());
        HttpResponse<String> dualDeniedSelf = get(client, "/api/web/system/users/" + dualId, dualToken);
        assertEquals(403, dualDeniedSelf.statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", dualToken).statusCode());

        // Validation & not-found error codes
        HttpResponse<String> notFound = get(client, "/api/web/system/users/999999", adminToken);
        assertEquals(200, notFound.statusCode());
        assertTrue(notFound.body().contains("\"code\":101003"), notFound.body());

        HttpResponse<String> badEnum = get(client, "/api/web/system/users?userType=root", adminToken);
        assertEquals(200, badEnum.statusCode());
        assertTrue(badEnum.body().contains("\"code\":400"), badEnum.body());

        HttpResponse<String> badPageSize = get(client, "/api/web/system/users?pageSize=101", adminToken);
        assertEquals(200, badPageSize.statusCode());
        assertTrue(badPageSize.body().contains("\"code\":400"), badPageSize.body());

        HttpResponse<String> badId = get(client, "/api/web/system/users/not-a-number", adminToken);
        assertEquals(200, badId.statusCode());
        assertTrue(badId.body().contains("\"code\":400"), badId.body());

        // Verify audit logs (ACCESS_DENIED + MANAGEMENT_SCOPE_DENIED) and zero credential leakage
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet permDenied = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'ACCESS_DENIED' AND reason_code = 'PERMISSION_DENIED' AND actor_user_id = " + teacherId);
            permDenied.next();
            assertEquals(2, permDenied.getInt(1));

            ResultSet crossClient = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'ACCESS_DENIED' AND reason_code = 'CLIENT_TYPE_MISMATCH' AND actor_user_id = " + student1Id);
            crossClient.next();
            assertEquals(1, crossClient.getInt(1));

            ResultSet scopeDenied = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'MANAGEMENT_SCOPE_DENIED' AND actor_user_id = " + dualId + " AND target_user_id IN (" + admin1Id + ", " + dualId + ")");
            scopeDenied.next();
            assertEquals(2, scopeDenied.getInt(1));

            ResultSet leak = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%" + dualToken + "%' OR detail::text LIKE '%" + teacherToken + "%' OR detail::text LIKE '%" + PASS + "%'");
            leak.next();
            assertEquals(0, leak.getInt(1));
        }
    }

    private long seedUser(String username,
                          String realName,
                          String userType,
                          String status,
                          String college,
                          String remark,
                          String[] roles,
                          String major,
                          String grade,
                          String className,
                          String professionalTitle,
                          LocalDateTime createTime) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, college, status, remark, must_change_password, create_time, update_time) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, false, ?, ?) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
                ps.setString(4, userType);
                ps.setString(5, college);
                ps.setString(6, status);
                ps.setString(7, remark);
                ps.setObject(8, createTime);
                ps.setObject(9, createTime);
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
            if ("student".equals(userType)) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO sys_student_profile (user_id, major, grade, class_name) VALUES (?, ?, ?, ?)")) {
                    ps.setLong(1, userId);
                    ps.setString(2, major);
                    ps.setString(3, grade);
                    ps.setString(4, className);
                    ps.executeUpdate();
                }
            } else if ("teacher".equals(userType)) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO sys_teacher_profile (user_id, professional_title) VALUES (?, ?)")) {
                    ps.setLong(1, userId);
                    ps.setString(2, professionalTitle);
                    ps.executeUpdate();
                }
            }
            return userId;
        }
    }

    private String login(HttpClient client, String path, String username) throws Exception {
        String body = "{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}";
        HttpResponse<String> res = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", TRUSTED_ORIGIN)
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

    private static String enc(String val) {
        return URLEncoder.encode(val, StandardCharsets.UTF_8);
    }

    private static void clearScopedRedis() {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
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
