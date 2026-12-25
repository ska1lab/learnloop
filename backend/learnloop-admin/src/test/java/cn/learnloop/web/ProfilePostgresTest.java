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

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.file.Path;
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
 * M1.2 T16 双端个人中心查看、局部更新、清空、受限字段拦截、备注隔离与会话保留集成测试（对应 B10 资料部分）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProfilePostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t16_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t16:" + TEST_ID + ":";
    private static final String TRUSTED_ORIGIN = "http://localhost:5173";
    private static final String PASS = "ProfileTestPassphrase-2026!";

    @org.junit.jupiter.api.io.TempDir
    static Path avatarDir;

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) throws Exception {
        registry.add("learnloop.avatar.storage-dir", () -> avatarDir.toString());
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
    void supportsSelfProfileReadUpdateClearWithStrictFieldAndRemarkIsolation() throws Exception {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);

        LocalDateTime createdAt = LocalDateTime.of(2026, 12, 20, 8, 0, 0);
        long adminId = seedUser("prof_admin", "管理员甲", "admin", "信息中心", "管理员秘密备注",
                "13900001111", "admin@learnloop.test", new String[]{"admin"}, null, null, null, null, createdAt);
        long teacherId = seedUser("T30001", "王教授", "teacher", "计算机学院", "教师秘密备注",
                null, null, new String[]{"teacher", "admin"}, null, null, null, "教授", createdAt);
        long studentId = seedUser("2023003001", "李同学", "student", "计算机学院", "学生秘密备注",
                "13800002222", "stu@learnloop.test", new String[]{"student"}, "软件工程", "2023", "一班", null, createdAt);

        HttpClient client = HttpClient.newHttpClient();
        String adminToken = login(client, "/api/web/auth/login", "prof_admin");
        String teacherToken = login(client, "/api/web/auth/login", "T30001");
        String studentToken = login(client, "/api/mobile/auth/login", "2023003001");

        // B10: Echo identity-specific fields and strictly isolate remark & credentials
        HttpResponse<String> adminGet = get(client, "/api/web/profile", adminToken);
        assertEquals(200, adminGet.statusCode());
        assertTrue(adminGet.body().contains("\"realName\":\"管理员甲\""), adminGet.body());
        assertTrue(adminGet.body().contains("\"studentProfile\":null"), adminGet.body());
        assertTrue(adminGet.body().contains("\"teacherProfile\":null"), adminGet.body());
        assertNoSecretOrRemark(adminGet.body());

        HttpResponse<String> teacherGet = get(client, "/api/web/profile", teacherToken);
        assertEquals(200, teacherGet.statusCode());
        assertTrue(teacherGet.body().contains("\"professionalTitle\":\"教授\""), teacherGet.body());
        assertNoSecretOrRemark(teacherGet.body());

        HttpResponse<String> studentGet = get(client, "/api/mobile/profile", studentToken);
        assertEquals(200, studentGet.statusCode());
        assertTrue(studentGet.body().contains("\"major\":\"软件工程\""), studentGet.body());
        assertTrue(studentGet.body().contains("\"grade\":\"2023\""), studentGet.body());
        assertTrue(studentGet.body().contains("\"className\":\"一班\""), studentGet.body());
        assertNoSecretOrRemark(studentGet.body());

        // Cross-terminal token isolation
        assertEquals(403, get(client, "/api/mobile/profile", teacherToken).statusCode());
        assertEquals(403, get(client, "/api/web/profile", studentToken).statusCode());

        // Reject target-user query params on both GET and PATCH (Mobile & Web)
        HttpResponse<String> spoofGet = get(client, "/api/mobile/profile?userId=" + adminId, studentToken);
        assertEquals(200, spoofGet.statusCode());
        assertTrue(spoofGet.body().contains("\"code\":400"), spoofGet.body());

        HttpResponse<String> spoofWebGet = get(client, "/api/web/profile?user_id=" + studentId, teacherToken);
        assertEquals(200, spoofWebGet.statusCode());
        assertTrue(spoofWebGet.body().contains("\"code\":400"), spoofWebGet.body());

        HttpResponse<String> spoofPatch = patch(client, "/api/mobile/profile?userId=" + adminId, studentToken, "{\"mobile\":\"13700003333\"}");
        assertEquals(200, spoofPatch.statusCode());
        assertTrue(spoofPatch.body().contains("\"code\":400"), spoofPatch.body());

        // Reject restricted / unknown fields in PATCH body
        String[] badPayloads = {
                "{\"userId\":\"" + adminId + "\",\"mobile\":\"13700003333\"}",
                "{\"id\":\"" + adminId + "\"}",
                "{\"realName\":\"篡改姓名\"}",
                "{\"username\":\"hacked\"}",
                "{\"userType\":\"admin\"}",
                "{\"roles\":[\"student\",\"admin\"]}",
                "{\"status\":\"DISABLED\"}",
                "{\"college\":\"篡改学院\"}",
                "{\"remark\":\"篡改备注\"}",
                "{\"avatarUrl\":\"https://evil.example/a.png\"}",
                "{\"studentProfile\":{\"major\":\"篡改专业\"}}",
                "{\"mobile\":\"12345\"}",
                "{\"email\":\"invalid-email\"}"
        };
        for (String payload : badPayloads) {
            HttpResponse<String> res = patch(client, "/api/mobile/profile", studentToken, payload);
            assertEquals(200, res.statusCode(), payload);
            assertTrue(res.body().contains("\"code\":400"), payload + " => " + res.body());
        }

        // Partial update: mobile only preserves email
        HttpResponse<String> updMobile = patch(client, "/api/mobile/profile", studentToken, "{\"mobile\":\"13612345678\"}");
        assertEquals(200, updMobile.statusCode());
        assertTrue(updMobile.body().contains("\"code\":0"), updMobile.body());
        assertTrue(updMobile.body().contains("\"data\":null"), updMobile.body());

        HttpResponse<String> reread1 = get(client, "/api/mobile/profile", studentToken);
        assertTrue(reread1.body().contains("\"mobile\":\"13612345678\""), reread1.body());
        assertTrue(reread1.body().contains("\"email\":\"stu@learnloop.test\""), reread1.body());

        // Partial update: email only preserves mobile
        HttpResponse<String> updEmail = patch(client, "/api/mobile/profile", studentToken, "{\"email\":\"updated@learnloop.test\"}");
        assertEquals(200, updEmail.statusCode());
        assertTrue(updEmail.body().contains("\"code\":0"), updEmail.body());

        HttpResponse<String> reread2 = get(client, "/api/mobile/profile", studentToken);
        assertTrue(reread2.body().contains("\"mobile\":\"13612345678\""), reread2.body());
        assertTrue(reread2.body().contains("\"email\":\"updated@learnloop.test\""), reread2.body());

        // Clear mobile with explicit null, email preserved
        HttpResponse<String> clearMobile = patch(client, "/api/mobile/profile", studentToken, "{\"mobile\":null}");
        assertEquals(200, clearMobile.statusCode());
        assertTrue(clearMobile.body().contains("\"code\":0"), clearMobile.body());

        HttpResponse<String> reread3 = get(client, "/api/mobile/profile", studentToken);
        assertTrue(reread3.body().contains("\"mobile\":null"), reread3.body());
        assertTrue(reread3.body().contains("\"email\":\"updated@learnloop.test\""), reread3.body());

        // Clear email with blank string
        HttpResponse<String> clearEmail = patch(client, "/api/mobile/profile", studentToken, "{\"email\":\"   \"}");
        assertEquals(200, clearEmail.statusCode());
        HttpResponse<String> reread4 = get(client, "/api/mobile/profile", studentToken);
        assertTrue(reread4.body().contains("\"mobile\":null"), reread4.body());
        assertTrue(reread4.body().contains("\"email\":null"), reread4.body());

        // Empty PATCH is idempotent no-op
        HttpResponse<String> emptyPatch = patch(client, "/api/web/profile", teacherToken, "{}");
        assertEquals(200, emptyPatch.statusCode());
        assertTrue(emptyPatch.body().contains("\"code\":0"), emptyPatch.body());

        // Web teacher update and re-read
        HttpResponse<String> teacherUpd = patch(client, "/api/web/profile", teacherToken, "{\"mobile\":\"13511112222\",\"email\":\"teacher@learnloop.test\"}");
        assertEquals(200, teacherUpd.statusCode());
        assertTrue(teacherUpd.body().contains("\"code\":0"), teacherUpd.body());
        HttpResponse<String> teacherReread = get(client, "/api/web/profile", teacherToken);
        assertTrue(teacherReread.body().contains("\"mobile\":\"13511112222\""), teacherReread.body());
        assertTrue(teacherReread.body().contains("\"email\":\"teacher@learnloop.test\""), teacherReread.body());
        assertNoSecretOrRemark(teacherReread.body());

        // Active session remains valid after profile edits
        assertEquals(200, get(client, "/api/mobile/auth/me", studentToken).statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", teacherToken).statusCode());

        // Verify DB untouched for restricted fields, credential_version unchanged, audit has no PII/secret leak
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet stuRs = stmt.executeQuery(
                    "SELECT real_name, user_type, college, remark, credential_version, mobile, email FROM sys_user WHERE id = " + studentId);
            stuRs.next();
            assertEquals("李同学", stuRs.getString("real_name"));
            assertEquals("student", stuRs.getString("user_type"));
            assertEquals("计算机学院", stuRs.getString("college"));
            assertEquals("学生秘密备注", stuRs.getString("remark"));
            assertEquals(1L, stuRs.getLong("credential_version"));
            assertTrue(stuRs.getString("mobile") == null);
            assertTrue(stuRs.getString("email") == null);

            ResultSet adminRs = stmt.executeQuery("SELECT mobile FROM sys_user WHERE id = " + adminId);
            adminRs.next();
            assertEquals("13900001111", adminRs.getString("mobile"));

            ResultSet auditCount = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'USER_UPDATED' AND actor_user_id = " + studentId + " AND target_user_id = " + studentId);
            auditCount.next();
            assertEquals(4, auditCount.getInt(1));

            ResultSet piiLeak = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%13612345678%' OR detail::text LIKE '%updated@learnloop.test%' OR detail::text LIKE '%" + PASS + "%'");
            piiLeak.next();
            assertEquals(0, piiLeak.getInt(1));

            // Teacher row also untouched
            ResultSet teacherRs = stmt.executeQuery("SELECT remark FROM sys_user WHERE id = " + teacherId);
            teacherRs.next();
            assertEquals("教师秘密备注", teacherRs.getString("remark"));
        }
    }

    private static byte[] image(String type) throws Exception {
        var output = new ByteArrayOutputStream();
        var image = new BufferedImage(640, 320, BufferedImage.TYPE_INT_RGB);
        assertTrue(ImageIO.write(image, type, output));
        return output.toByteArray();
    }

    private HttpResponse<String> upload(String path, String bearer, String name, String mime, byte[] bytes) throws Exception {
        String part = "--LL48\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: " + mime + "\r\n\r\n";
        var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(part),
                HttpRequest.BodyPublishers.ofByteArray(bytes), HttpRequest.BodyPublishers.ofString("\r\n--LL48--\r\n"));
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + bearer)
                .header("Content-Type", "multipart/form-data; boundary=LL48")
                .POST(body).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<byte[]> avatar(String path, String bearer) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        return HttpClient.newHttpClient().send(request.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void studentUploadsAvatarAndReloadsProfileWithoutLosingContactInfo() throws Exception {
        seedUser("avatar_stu", "学生", "student", "学院", null, null, null,
                new String[]{"student"}, null, null, null, null, LocalDateTime.now());
        var client = HttpClient.newHttpClient();
        String token = login(client, "/api/mobile/auth/login", "avatar_stu");
        String profile = "/api/mobile/profile";
        String path = profile + "/avatar";
        assertTrue(get(client, profile, token).body().contains("\"avatarUrl\":null"));
        assertEquals(401, avatar(path, null).statusCode());
        assertEquals(404, avatar(path, token).statusCode());
        assertTrue(patch(client, profile, token, "{\"email\":\"student@example.com\"}").body().contains("\"code\":0"));
        String result = upload(path, token, "photo.jpg", "image/jpeg", image("jpg")).body();
        String url = extractJsonString(result, "avatarUrl");
        assertTrue(url != null && url.startsWith(path + "?v="), result);
        var response = avatar(url, token);
        assertEquals(200, response.statusCode());
        assertEquals("image/png", response.headers().firstValue("Content-Type").orElseThrow());
        assertTrue(response.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
        var decoded = ImageIO.read(new ByteArrayInputStream(response.body()));
        assertEquals(512, decoded.getWidth());
        assertEquals(256, decoded.getHeight());
        String reloaded = get(client, profile, token).body();
        assertTrue(reloaded.contains(url) && reloaded.contains("student@example.com"));
        assertTrue(get(client, "/api/mobile/auth/me", token).body().contains(url));
    }

    @Test
    void managesOnlyAllowedTargetsAndRejectsDisguisedOrUnsafeFiles() throws Exception {
        var now = LocalDateTime.now();
        long admin = seedUser("ava_admin", "甲", "admin", "学校", null, null, null,
                new String[]{"admin"}, null, null, null, null, now);
        long dual = seedUser("ava_dual", "乙", "teacher", "学校", null, null, null,
                new String[]{"teacher", "admin"}, null, null, null, null, now);
        long student = seedUser("ava_stu", "丙", "student", "学校", null, null, null,
                new String[]{"student"}, null, null, null, null, now);
        var client = HttpClient.newHttpClient();
        String token = login(client, "/api/web/auth/login", "ava_dual");
        String self = "/api/web/profile/avatar";
        String base = "/api/web/system/users/";
        String forbidden = base + admin + "/avatar";
        byte[] png = image("png");
        assertEquals(403, upload(forbidden, token, "a.png", "image/png", png).statusCode());
        assertEquals(403, avatar(forbidden, token).statusCode());
        assertEquals(403, upload(base + dual + "/avatar", token, "a.png", "image/png", png).statusCode());
        assertTrue(get(client, "/api/web/auth/me", token).body().contains("ava_dual"));
        try (var conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             var stmt = conn.createStatement();
             var rows = stmt.executeQuery("SELECT count(*) FROM sys_audit_log WHERE event_type='MANAGEMENT_SCOPE_DENIED'"
                     + " AND actor_user_id=" + dual + " AND target_user_id=" + admin)) {
            assertTrue(rows.next());
            assertEquals(2, rows.getInt(1));
        }
        for (var bad : java.util.List.of(
                upload(self, token, "../escape.png", "image/png", png),
                upload(self, token, "a.jpg", "image/jpeg", png),
                upload(self, token, "a.png", "image/webp", png),
                upload(self, token, "a.png", "image/png", java.util.Arrays.copyOf(png, 30)),
                upload(self, token, "a.png", "image/png", new byte[2097153]),
                upload(self + "?id=" + admin, token, "a.png", "image/png", png))) {
            assertTrue(bad.body().contains("\"code\":400"), bad.body());
        }
        assertEquals(404, avatar(self, token).statusCode());
        var uploaded = upload(self, token, "a.png", "image/png", png);
        String first = extractJsonString(uploaded.body(), "avatarUrl");
        assertEquals(200, avatar(first, token).statusCode());
        byte[] webp = java.util.Base64.getDecoder().decode("UklGRiQAAABXRUJQVlA4IBgAAAAwAQCdASoIAAgAAUAmJaQAA3AA/v02aAA=");
        var replaced = upload(self, token, "a.webp", "image/webp", webp);
        String latest = extractJsonString(replaced.body(), "avatarUrl");
        assertTrue(latest != null && get(client, "/api/web/profile", token).body().contains(latest), replaced.body());
        assertEquals(404, avatar(first, token).statusCode());
        assertEquals(8, ImageIO.read(new ByteArrayInputStream(avatar(latest, token).body())).getWidth());
        String path = base + student + "/avatar";
        String managed = extractJsonString(upload(path, token, "a.png", "image/png", png).body(), "avatarUrl");
        assertTrue(get(client, base + student, token).body().contains(managed));
        String mobile = login(client, "/api/mobile/auth/login", "ava_stu");
        String own = extractJsonString(get(client, "/api/mobile/profile", mobile).body(), "avatarUrl");
        assertTrue(java.util.Arrays.equals(avatar(managed, token).body(), avatar(own, mobile).body()));
    }

    private static void assertNoSecretOrRemark(String body) {
        assertFalse(body.contains("\"remark\""), body);
        assertFalse(body.contains("秘密备注"), body);
        assertFalse(body.contains("passwordHash"), body);
        assertFalse(body.contains("credentialVersion"), body);
        assertFalse(body.contains("mustChangePassword"), body);
    }

    private long seedUser(String username,
                          String realName,
                          String userType,
                          String college,
                          String remark,
                          String mobile,
                          String email,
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
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, college, status, remark, mobile, email, must_change_password, create_time, update_time) "
                            + "VALUES (?, ?, ?, ?, ?, 'ENABLED', ?, ?, ?, false, ?, ?) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
                ps.setString(4, userType);
                ps.setString(5, college);
                ps.setString(6, remark);
                ps.setString(7, mobile);
                ps.setString(8, email);
                ps.setObject(9, createTime);
                ps.setObject(10, createTime);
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

    private HttpResponse<String> patch(HttpClient client, String path, String bearer, String body) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + bearer)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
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
