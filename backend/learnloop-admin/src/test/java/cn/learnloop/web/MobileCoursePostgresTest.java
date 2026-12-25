package cn.learnloop.web;

import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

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
 * M2.1 T03 Mobile H5 学生端课程可见性隔离、退课与紧急收权补偿集成测试（覆盖 A03、B08–B09、G02–G03、G07）。
 * <p>并行阶段仅编译，不执行；主会话串行接入后配合 DB_PASSWORD 运行。</p>
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MobileCoursePostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m2_mob_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m2mob:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "MobPass-2026!";

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newHttpClient();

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
                stmt.executeUpdate("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '"
                        + TEMP_DB + "' AND pid <> pg_backend_pid()");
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
    static void tearDownRedis() {
        try {
            RedissonClient client = TestRedisClientFactory.create();
            try {
                client.getKeys().deleteByPattern(REDIS_PREFIX + "*");
            } finally {
                client.shutdown();
            }
        } catch (Exception ignored) {
        }
    }

    @Test
    void studentVisibilityIsolationAndSelfLeaveWithOutbox() throws Exception {
        seedUser("mob_t1", "王老师", "teacher", "teacher");
        long s1 = seedUser("003001", "学生甲", "student", "student");
        long s2 = seedUser("003002", "学生乙", "student", "student");

        String teacherToken = login("/api/web/auth/login", WEB_ORIGIN, "mob_t1");
        String s1Token = login("/api/mobile/auth/login", MOBILE_ORIGIN, "003001");

        long prepCourseId = createCourse(teacherToken, "筹备课", "1班");
        long openCourseId = createCourse(teacherToken, "进行课", "1班");
        long archivedCourseId = createCourse(teacherToken, "归档课", "1班");
        openCourse(teacherToken, openCourseId, 1);
        openCourse(teacherToken, archivedCourseId, 1);
        archiveCourse(teacherToken, archivedCourseId, 2);

        insertStudentMember(prepCourseId, s1, "ACTIVE");
        insertStudentMember(openCourseId, s1, "ACTIVE");
        insertStudentMember(openCourseId, s2, "ACTIVE");
        insertStudentMember(archivedCourseId, s1, "ACTIVE");

        // Preparing course hidden from list, returns 403 on detail AND leave
        HttpResponse<String> listResp = get("/api/mobile/courses?pageNo=1&pageSize=20", s1Token);
        assertEquals(200, listResp.statusCode());
        JsonNode listNode = objectMapper.readTree(listResp.body());
        assertEquals(2, listNode.get("data").get("total").asInt());

        HttpResponse<String> prepDetailResp = get("/api/mobile/courses/" + prepCourseId, s1Token);
        assertEquals(403, prepDetailResp.statusCode());
        HttpResponse<String> prepLeaveResp = post("/api/mobile/courses/" + prepCourseId + "/leave", s1Token);
        assertEquals(403, prepLeaveResp.statusCode());

        // Archived course is read-only and rejects leave with 200002
        HttpResponse<String> archDetailResp = get("/api/mobile/courses/" + archivedCourseId, s1Token);
        assertEquals(200, archDetailResp.statusCode());
        assertTrue(objectMapper.readTree(archDetailResp.body()).get("data").get("readOnly").asBoolean());
        HttpResponse<String> archLeaveResp = post("/api/mobile/courses/" + archivedCourseId + "/leave", s1Token);
        assertEquals(200002, objectMapper.readTree(archLeaveResp.body()).get("code").asInt());

        // Ongoing detail shows teachers only and leaks ZERO info about fellow student s2
        HttpResponse<String> openDetailResp = get("/api/mobile/courses/" + openCourseId, s1Token);
        assertEquals(200, openDetailResp.statusCode());
        JsonNode detailData = objectMapper.readTree(openDetailResp.body()).get("data");
        assertTrue(detailData.has("teachers"));
        assertFalse(detailData.has("students"));
        assertFalse(openDetailResp.body().contains("003002"));
        assertFalse(openDetailResp.body().contains("学生乙"));
        assertTrue(detailData.get("canLeave").asBoolean());

        // Leave ongoing course -> LEFT + immediate 403 on subsequent detail + archived course still accessible
        HttpResponse<String> leaveResp = post("/api/mobile/courses/" + openCourseId + "/leave", s1Token);
        assertEquals(200, leaveResp.statusCode());
        assertEquals(0, objectMapper.readTree(leaveResp.body()).get("code").asInt());

        HttpResponse<String> afterLeaveDetail = get("/api/mobile/courses/" + openCourseId, s1Token);
        assertEquals(403, afterLeaveDetail.statusCode());
        assertEquals(200, get("/api/mobile/courses/" + archivedCourseId, s1Token).statusCode());

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            try (PreparedStatement ps = conn.prepareStatement("SELECT member_status FROM course_member WHERE course_id = ? AND user_id = ?")) {
                ps.setLong(1, openCourseId);
                ps.setLong(2, s1);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals("LEFT", rs.getString(1));
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM course_member_event WHERE course_id = ? AND user_id = ? AND event_type = 'STUDENT_LEFT'")) {
                ps.setLong(1, openCourseId);
                ps.setLong(2, s1);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1));
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT (SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_STUDENT_LEFT' AND target_user_id = ?)
                         + (SELECT COUNT(*) FROM sys_audit_outbox WHERE event_type = 'COURSE_STUDENT_LEFT')
                    """)) {
                ps.setLong(1, s1);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertTrue(rs.getInt(1) >= 1);
                }
            }
        }
    }

    private void archiveCourse(String token, long courseId, int version) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/archive")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"version\":" + version + "}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(resp.body()).get("code").asInt());
    }

    private long createCourse(String token, String name, String className) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"name\":\"%s\",\"className\":\"%s\",\"academicYear\":2026,\"term\":\"FIRST\"}".formatted(name, className)))
                .build(), HttpResponse.BodyHandlers.ofString());
        return Long.parseLong(objectMapper.readTree(resp.body()).get("data").get("id").asString());
    }

    private void openCourse(String token, long courseId, int version) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/open")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"version\":" + version + "}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(resp.body()).get("code").asInt());
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        return http.send(HttpRequest.newBuilder()
                .uri(URI.create(url(path)))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String token) throws Exception {
        return http.send(HttpRequest.newBuilder()
                .uri(URI.create(url(path)))
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private String login(String path, String origin, String username) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url(path)))
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, PASS)))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode node = objectMapper.readTree(resp.body());
        assertEquals(0, node.get("code").asInt());
        return node.get("data").get("accessToken").asString();
    }

    private void insertStudentMember(long courseId, long userId, String status) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                     VALUES (?, ?, 'STUDENT', ?, 'STUDENT_SINGLE_ADD')
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.setString(3, status);
            ps.executeUpdate();
        }
    }

    private long seedUser(String username, String realName, String userType, String roleCode) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long uid;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                    VALUES (?, ?, ?, ?, 'ENABLED', FALSE)
                    RETURNING id
                    """)) {
                ps.setString(1, username);
                ps.setString(2, passwordEncoder.encode(PASS));
                ps.setString(3, realName);
                ps.setString(4, userType);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    uid = rs.getLong(1);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user_role (user_id, role_id)
                    SELECT ?, id FROM sys_role WHERE role_code = ?
                    """)) {
                ps.setLong(1, uid);
                ps.setString(2, roleCode);
                ps.executeUpdate();
            }
            return uid;
        }
    }

    private String url(String path) {
        return "http://127.0.0.1:" + port + path;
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
