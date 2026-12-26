package cn.learnloop.web;

import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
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
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.3 T07 Step ②：发布预览、停用点复核、协作发布者保留与敏感审计失败整事务回滚测试（D01、D02、D03、G07）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseTaskPublishPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m23_pub_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m23pub:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "TaskPub-2026!";

    private static volatile Instant FIXED_NOW = Instant.parse("2026-12-26T06:00:00Z");

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @TestConfiguration
    static class PublishTestConfig {
        @Bean
        @Primary
        Clock testClock() {
            return new MutableUtcClock();
        }
    }

    static final class MutableUtcClock extends Clock {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return FIXED_NOW;
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) throws Exception {
        String baseUrl = envOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:5434/learnloop");
        dbUser = envOrDefault("DB_USERNAME", "learnloop");
        dbPassword = System.getenv("DB_PASSWORD");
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

        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("learnloop.auth.redis-key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.auth.bootstrap.enabled", () -> "false");
        registry.add("learnloop.demo.enabled", () -> "false");
        registry.add("spring.main.allow-bean-definition-overriding", () -> "true");
    }

    @AfterAll
    static void tearDown() {
        try {
            RedissonClient redisson = TestRedisClientFactory.create();
            try {
                redisson.getKeys().deleteByPattern(REDIS_PREFIX + "*");
            } finally {
                redisson.shutdown();
            }
        } catch (Exception ignored) {
        }
        if (dbUrl != null && dbUser != null && dbPassword != null) {
            String adminUrl = replaceDatabase(dbUrl, "postgres");
            try (Connection conn = DriverManager.getConnection(adminUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '"
                        + TEMP_DB + "' AND pid <> pg_backend_pid()");
                stmt.executeUpdate("DROP DATABASE IF EXISTS \"" + TEMP_DB + "\"");
            } catch (Exception ignored) {
            }
        }
    }

    @BeforeEach
    void cleanTables() throws Exception {
        FIXED_NOW = Instant.parse("2026-12-26T06:00:00Z");
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    TRUNCATE TABLE course_task_progress_event, course_task_progress,
                                   course_task_assignment, course_task_event,
                                   course_task_knowledge_point, course_task,
                                   knowledge_point_prerequisite, knowledge_point,
                                   course_invitation, course_member_event, course_member, course,
                                   sys_audit_outbox, sys_audit_log, sys_session_token, sys_session,
                                   sys_student_profile, sys_teacher_profile, sys_user_role, sys_user
                    RESTART IDENTITY CASCADE
                    """);
        }
    }

    @Test
    void validatesPreviewArchivedPointsCollaboratorPublisherAndRollsBackOnAuditFailure() throws Exception {
        long ownerId = insertUser("T77101", "负责人", "teacher", "ENABLED");
        long collabId = insertUser("T77102", "协作教师", "teacher", "ENABLED");
        long stuEnabledId = insertUser("2023007101", "启用学生", "student", "ENABLED");
        long stuDisabledId = insertUser("2023007102", "禁用学生", "student", "DISABLED");

        String ownerToken = loginWeb("T77101");
        String collabToken = loginWeb("T77102");

        // Create PREPARING course with collaborator, 1 enabled student, 1 disabled student
        JsonNode c = postJson(ownerToken, "/api/web/courses", """
                {"name":"操作系统","className":"软件3班","academicYear":2026,"term":"FIRST"}
                """);
        long courseId = c.path("data").path("id").asLong();
        int courseVer = c.path("data").path("version").asInt();
        postJson(ownerToken, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + collabId + "\",\"username\":\"T77102\",\"memberRole\":\"TEACHER\"}");
        postJson(ownerToken, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + stuEnabledId + "\",\"username\":\"2023007101\",\"memberRole\":\"STUDENT\"}");
        insertStudentMemberDirectly(courseId, stuDisabledId);

        long kp1Id = postJson(ownerToken, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"进程调度\"}").path("data").path("id").asLong();
        long kp2Id = postJson(ownerToken, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"死锁预防\"}").path("data").path("id").asLong();

        // D01: Create complete draft linked to both points, try publishing while course is PREPARING
        JsonNode draft = postJson(ownerToken, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"预习进程调度","taskType":"PREVIEW","instructions":"阅读讲义第三章",
                 "requirement":"REQUIRED","dueAt":"2026-12-28T15:59:00Z",
                 "pointIds":["%d","%d"]}
                """.formatted(kp1Id, kp2Id));
        long taskId = draft.path("data").path("id").asLong();

        JsonNode prepPreview = getJson(ownerToken, "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish-preview");
        assertFalse(prepPreview.path("data").path("canPublish").asBoolean());
        assertEquals("软件3班", prepPreview.path("data").path("className").asText());
        assertEquals(1L, prepPreview.path("data").path("eligibleStudentCount").asLong());
        assertEquals(200002, postJson(ownerToken, "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                "{\"version\":1}").path("code").asInt());

        // Open course -> ONGOING
        assertEquals(0, postJson(ownerToken, "/api/web/courses/" + courseId + "/open",
                "{\"version\":" + courseVer + "}").path("code").asInt());

        // D02: Archive kp2 -> preview flags blocker & publish rejects 200401
        assertEquals(0, putJson(ownerToken, "/api/web/courses/" + courseId + "/knowledge-points/" + kp2Id + "/status",
                "{\"version\":1,\"status\":\"ARCHIVED\"}").path("code").asInt());
        JsonNode archivedPreview = getJson(ownerToken, "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish-preview");
        assertFalse(archivedPreview.path("data").path("canPublish").asBoolean());
        assertEquals(1, archivedPreview.path("data").path("archivedKnowledgePoints").size());
        assertEquals(200401, postJson(ownerToken, "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                "{\"version\":1}").path("code").asInt());

        // Draft edit keeping existing archived kp2 still works? Remove kp2 now (v1 -> v2)
        JsonNode fixed = patchJson(collabToken, "/api/web/courses/" + courseId + "/tasks/" + taskId,
                "{\"version\":1,\"pointIds\":[\"" + kp1Id + "\"]}");
        assertEquals(0, fixed.path("code").asInt());
        assertEquals(2, fixed.path("data").path("version").asInt());

        // Real PG trigger forces audit insert failure -> entire publish tx (task, event, assignments) rolls back!
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    CREATE OR REPLACE FUNCTION fail_task_publish_audit() RETURNS trigger AS $$
                    BEGIN
                        IF NEW.event_type = 'COURSE_TASK_PUBLISHED' THEN
                            RAISE EXCEPTION 'simulated publish audit failure';
                        END IF;
                        RETURN NEW;
                    END;
                    $$ LANGUAGE plpgsql;
                    DROP TRIGGER IF EXISTS trg_fail_task_publish_audit ON sys_audit_log;
                    CREATE TRIGGER trg_fail_task_publish_audit
                        BEFORE INSERT ON sys_audit_log
                        FOR EACH ROW EXECUTE FUNCTION fail_task_publish_audit();
                    """);
        }
        try {
            HttpResponse<String> failedAuditResp = postRaw(collabToken,
                    "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                    "{\"version\":2}");
            assertTrue(failedAuditResp.statusCode() >= 500
                    || objectMapper.readTree(failedAuditResp.body()).path("code").asInt() != 0);
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                assertEquals("DRAFT", queryString(stmt, "SELECT status FROM course_task WHERE id = " + taskId));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id = " + taskId));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id = " + taskId));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_TASK_PUBLISHED'"));
            }
        } finally {
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("DROP TRIGGER IF EXISTS trg_fail_task_publish_audit ON sys_audit_log");
                stmt.executeUpdate("DROP FUNCTION IF EXISTS fail_task_publish_audit()");
            }
        }

        // Now allow audit -> collaborator publishes owner's draft (D03)
        JsonNode published = postJson(collabToken, "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                "{\"version\":2}");
        assertEquals(0, published.path("code").asInt(), published.toString());
        assertEquals("PUBLISHED", published.path("data").path("status").asText());
        assertEquals(3, published.path("data").path("version").asInt());
        assertEquals(String.valueOf(ownerId), published.path("data").path("createdBy").path("userId").asText());
        assertEquals(String.valueOf(collabId), published.path("data").path("publishedBy").path("userId").asText());
        assertEquals(1, published.path("data").path("assignedCount").asInt());

        // Verify DB assignments (enabled only, disabled NOT assigned), event, and sanitized audit detail
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id = " + taskId + " AND student_id = " + stuEnabledId + " AND required_for_student = TRUE"));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id = " + taskId + " AND student_id = " + stuDisabledId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id = " + taskId + " AND event_type = 'PUBLISHED'"));
            String detailJson = queryString(stmt, "SELECT detail::text FROM sys_audit_log WHERE event_type = 'COURSE_TASK_PUBLISHED'");
            assertFalse(detailJson.contains("预习进程调度"), "Security audit must not contain task title");
            assertFalse(detailJson.contains("阅读讲义第三章"), "Security audit must not contain instructions");
        }

        // D02: Archiving kp1 AFTER publication succeeds and keeps link intact
        assertEquals(0, putJson(ownerToken, "/api/web/courses/" + courseId + "/knowledge-points/" + kp1Id + "/status",
                "{\"version\":1,\"status\":\"ARCHIVED\"}").path("code").asInt());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_knowledge_point WHERE task_id = " + taskId + " AND point_id = " + kp1Id));
        }
    }

    private long insertUser(String username, String realName, String userType, String status) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long uid;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                    VALUES (?, ?, ?, ?, ?, FALSE) RETURNING id
                    """)) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
                ps.setString(4, userType);
                ps.setString(5, status);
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
                ps.setString(2, userType);
                ps.executeUpdate();
            }
            return uid;
        }
    }

    private void insertStudentMemberDirectly(long courseId, long studentId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                     VALUES (?, ?, 'STUDENT', 'ACTIVE', 'STUDENT_SINGLE_ADD')
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, studentId);
            ps.executeUpdate();
        }
    }

    private String loginWeb(String username) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/login"))
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), resp.body());
        return root.path("data").path("accessToken").asText();
    }

    private JsonNode getJson(String token, String path) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", WEB_ORIGIN)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode postJson(String token, String path, String body) throws Exception {
        HttpResponse<String> resp = postRaw(token, path, body);
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private HttpResponse<String> postRaw(String token, String path, String body) throws Exception {
        return http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode patchJson(String token, String path, String body) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode putJson(String token, String path, String body) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private static int queryInt(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static String queryString(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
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
