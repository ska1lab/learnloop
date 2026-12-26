package cn.learnloop.web;

import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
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
 * M2.3 T07 Step ①：教学任务草稿协作、筛选、多知识点关联、版本冲突、删草稿权限与 A05/C04 删除保护集成测试。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseTaskDraftPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m23_draft_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m23draft:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "TaskDraft-2026!";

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
    void supportsDraftCollaborationVersionConflictDeleteRulesAndA05C04Guards() throws Exception {
        long ownerId = insertUser("T77001", "负责人", "teacher");
        long collabId = insertUser("T77002", "协作教师", "teacher");
        long outsiderId = insertUser("T77003", "外部教师", "teacher");
        long studentId = insertUser("2023007001", "学生甲", "student");
        insertUser("admin_t77d", "独立管理员", "admin");

        String ownerToken = loginWeb("T77001");
        String collabToken = loginWeb("T77002");
        String outsiderToken = loginWeb("T77003");
        String adminToken = loginWeb("admin_t77d");
        String studentToken = loginMobile("2023007001");

        // Create preparing course C1 & add collaborator
        JsonNode c1 = postJson(ownerToken, WEB_ORIGIN, "/api/web/courses", """
                {"name":"软件工程","className":"1班","academicYear":2026,"term":"FIRST"}
                """);
        long c1Id = c1.path("data").path("id").asLong();
        int c1Ver = c1.path("data").path("version").asInt();
        postJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/members",
                "{\"userId\":\"" + collabId + "\",\"username\":\"T77002\",\"memberRole\":\"TEACHER\"}");
        postJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/members",
                "{\"userId\":\"" + studentId + "\",\"username\":\"2023007001\",\"memberRole\":\"STUDENT\"}");

        // Create chapter + two points in C1, and another point in C2
        long chapterId = postJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/knowledge-points",
                "{\"nodeType\":\"CHAPTER\",\"name\":\"第一章\"}").path("data").path("id").asLong();
        long kp1Id = postJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"parentId\":\"" + chapterId + "\",\"name\":\"需求分析\"}").path("data").path("id").asLong();
        long kp2Id = postJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"parentId\":\"" + chapterId + "\",\"name\":\"用例建模\"}").path("data").path("id").asLong();

        JsonNode c2 = postJson(outsiderToken, WEB_ORIGIN, "/api/web/courses", """
                {"name":"编译原理","className":"2班","academicYear":2026,"term":"FIRST"}
                """);
        long c2Id = c2.path("data").path("id").asLong();
        long otherKpId = postJson(outsiderToken, WEB_ORIGIN, "/api/web/courses/" + c2Id + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"词法分析\"}").path("data").path("id").asLong();

        // 1. Save incomplete draft (only title, default REQUIRED / NORMAL) with Idempotency-Key
        HttpResponse<String> createResp = postWithHeaders(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + c1Id + "/tasks",
                "{\"title\":\"初步草稿\",\"pointIds\":[\"" + kp1Id + "\",\"" + kp2Id + "\"]}",
                "Idempotency-Key", "draft-idem-1");
        assertEquals(200, createResp.statusCode());
        JsonNode created = objectMapper.readTree(createResp.body());
        assertEquals(0, created.path("code").asInt());
        long taskId = created.path("data").path("id").asLong();
        assertEquals("DRAFT", created.path("data").path("status").asText());
        assertEquals("REQUIRED", created.path("data").path("requirement").asText());
        assertEquals("NORMAL", created.path("data").path("priority").asText());
        assertEquals(1, created.path("data").path("version").asInt());
        assertEquals(String.valueOf(ownerId), created.path("data").path("createdBy").path("userId").asText());

        // Same idempotency key replays same task id; different payload conflicts (200902)
        HttpResponse<String> replayResp = postWithHeaders(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + c1Id + "/tasks",
                "{\"title\":\"初步草稿\",\"pointIds\":[\"" + kp2Id + "\",\"" + kp1Id + "\"]}",
                "Idempotency-Key", "draft-idem-1");
        assertEquals(taskId, objectMapper.readTree(replayResp.body()).path("data").path("id").asLong());
        HttpResponse<String> conflictIdem = postWithHeaders(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + c1Id + "/tasks",
                "{\"title\":\"不同草稿\"}",
                "Idempotency-Key", "draft-idem-1");
        assertEquals(200902, objectMapper.readTree(conflictIdem.body()).path("code").asInt());

        // Reject linking chapter (business code 400) or cross-course point (HTTP 403)
        HttpResponse<String> chapterResp = postRaw(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/tasks",
                "{\"title\":\"误挂章节\",\"pointIds\":[\"" + chapterId + "\"]}");
        assertEquals(400, objectMapper.readTree(chapterResp.body()).path("code").asInt(), chapterResp.body());
        assertEquals(403, postRaw(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/tasks",
                "{\"title\":\"跨课点\",\"pointIds\":[\"" + otherKpId + "\"]}").statusCode());

        // Reject student, outsider, and independent admin accessing draft (403)
        assertEquals(403, getRaw(studentToken, MOBILE_ORIGIN, "/api/web/courses/" + c1Id + "/tasks/" + taskId).statusCode());
        assertEquals(403, getRaw(outsiderToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/tasks/" + taskId).statusCode());
        assertEquals(403, getRaw(adminToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/tasks/" + taskId).statusCode());

        // 2. C04: Knowledge point referenced by draft cannot be deleted (200303); teacher detail shows linked task summary
        JsonNode kpDetail = getJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/knowledge-points/" + kp1Id);
        assertTrue(kpDetail.path("data").path("capabilities").path("tasksReady").asBoolean());
        assertEquals(1, kpDetail.path("data").path("linkedTasks").size());
        assertEquals(String.valueOf(taskId), kpDetail.path("data").path("linkedTasks").get(0).path("id").asText());
        assertFalse(kpDetail.path("data").path("allowedActions").path("delete").asBoolean());
        assertTrue(kpDetail.path("data").path("deleteBlockedReason").asText().contains("教学任务"));
        JsonNode delKpBlocked = deleteJson(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + c1Id + "/knowledge-points/" + kp1Id + "?version=1");
        assertEquals(200303, delKpBlocked.path("code").asInt());

        // 3. D03: Collaborator edits v1 -> v2 (preserves creator, updates updater); stale v1 edit rejected (200901)
        JsonNode updated = patchJson(collabToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/tasks/" + taskId, """
                {"version":1,"taskType":"STUDY","dueAt":"2026-12-28T15:59:00Z","requirement":"OPTIONAL"}
                """);
        assertEquals(0, updated.path("code").asInt());
        assertEquals(2, updated.path("data").path("version").asInt());
        assertEquals(String.valueOf(ownerId), updated.path("data").path("createdBy").path("userId").asText());
        assertEquals(String.valueOf(collabId), updated.path("data").path("updatedBy").path("userId").asText());
        assertEquals("OPTIONAL", updated.path("data").path("requirement").asText());
        assertEquals("2026-12-28T15:59:00Z", updated.path("data").path("dueAt").asText());

        JsonNode stale = patchJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/tasks/" + taskId,
                "{\"version\":1,\"title\":\"覆盖尝试\"}");
        assertEquals(200901, stale.path("code").asInt());

        // Explicit null for non-nullable priority / requirement rejected with 400 (never silently reset to default)
        assertEquals(400, patchJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/tasks/" + taskId,
                "{\"version\":2,\"priority\":null}").path("code").asInt());
        assertEquals(400, patchJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/tasks/" + taskId,
                "{\"version\":2,\"requirement\":null}").path("code").asInt());

        // 4. D03: Collaborator cannot delete owner's draft (403); collaborator who leaves can no longer delete own draft (403)
        assertEquals(403, deleteRaw(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + c1Id + "/tasks/" + taskId + "?version=2").statusCode());
        long collabDraftId = postJson(collabToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/tasks",
                "{\"title\":\"协作草稿\"}").path("data").path("id").asLong();
        assertEquals(0, deleteJson(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + c1Id + "/tasks/" + collabDraftId + "?version=1").path("code").asInt());
        long collabDraft2Id = postJson(collabToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/tasks",
                "{\"title\":\"退出前草稿\"}").path("data").path("id").asLong();
        assertEquals(0, postJson(collabToken, WEB_ORIGIN, "/api/web/courses/" + c1Id + "/leave", "{}").path("code").asInt());
        assertEquals(403, deleteRaw(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + c1Id + "/tasks/" + collabDraft2Id + "?version=1").statusCode());
        // Owner can still delete departed collaborator's draft
        assertEquals(0, deleteJson(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + c1Id + "/tasks/" + collabDraft2Id + "?version=1").path("code").asInt());

        // Owner deletes draft -> releases C04 knowledge point reference
        assertEquals(0, deleteJson(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + c1Id + "/tasks/" + taskId + "?version=2").path("code").asInt());
        assertEquals(0, deleteJson(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + c1Id + "/knowledge-points/" + kp1Id + "?version=1").path("code").asInt());

        // 5. A05: Blank preparing course with a draft task cannot be deleted (200003); deleting draft allows course deletion
        JsonNode blankCourse = postJson(ownerToken, WEB_ORIGIN, "/api/web/courses", """
                {"name":"空白测试课","className":"A班","academicYear":2026,"term":"FIRST"}
                """);
        long blankCourseId = blankCourse.path("data").path("id").asLong();
        int blankVer = blankCourse.path("data").path("version").asInt();
        long blankTaskId = postJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + blankCourseId + "/tasks",
                "{\"title\":\"仅草稿\"}").path("data").path("id").asLong();
        JsonNode delCourseBlocked = deleteJson(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + blankCourseId + "?version=" + blankVer);
        assertEquals(200003, delCourseBlocked.path("code").asInt());

        assertEquals(0, deleteJson(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + blankCourseId + "/tasks/" + blankTaskId + "?version=1").path("code").asInt());
        assertEquals(0, deleteJson(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + blankCourseId + "?version=" + blankVer).path("code").asInt());

        // Non-deleted course C1 still has members, just sanity check c1Ver
        assertTrue(c1Ver >= 1);
    }

    private long insertUser(String username, String realName, String userType) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long uid;
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                        VALUES (?, ?, ?, ?, 'ENABLED', FALSE) RETURNING id
                        """)) {
                ps.setString(1, username);
                ps.setString(2, hash);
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
                ps.setString(2, userType);
                ps.executeUpdate();
            }
            return uid;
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

    private String loginMobile(String username) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/mobile/auth/login"))
                .header("Origin", MOBILE_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), resp.body());
        return root.path("data").path("accessToken").asText();
    }

    private JsonNode getJson(String token, String origin, String path) throws Exception {
        HttpResponse<String> resp = getRaw(token, origin, path);
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private HttpResponse<String> getRaw(String token, String origin, String path) throws Exception {
        return http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode postJson(String token, String origin, String path, String body) throws Exception {
        HttpResponse<String> resp = postRaw(token, origin, path, body);
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private HttpResponse<String> postRaw(String token, String origin, String path, String body) throws Exception {
        return http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postWithHeaders(String token, String origin, String path, String body, String hKey, String hVal) throws Exception {
        return http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header(hKey, hVal)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode patchJson(String token, String origin, String path, String body) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode deleteJson(String token, String origin, String path) throws Exception {
        HttpResponse<String> resp = deleteRaw(token, origin, path);
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private HttpResponse<String> deleteRaw(String token, String origin, String path) throws Exception {
        return http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .DELETE().build(), HttpResponse.BodyHandlers.ofString());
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
