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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.2 T06 Mobile H5 学生端知识点导航、搜索区分同名节点、前置关系查阅、筹备不可见、归档只读与跨课隔离集成测试
 * （覆盖 C02、C03、G02）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MobileKnowledgePointPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m22_mkp_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m22mkp:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "MkpPass-2026!";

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
        registry.add("learnloop.demo.enabled", () -> "false");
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
    void studentCanBrowseSearchAndInspectPrerequisitesWithStrictCourseAndStatusIsolation() throws Exception {
        seedUser("mkp_teacher1", "主讲一", "teacher", "ENABLED", "teacher");
        seedUser("mkp_teacher2", "主讲二", "teacher", "ENABLED", "teacher");
        long s1 = seedUser("20260001", "学生甲", "student", "ENABLED", "student");
        seedUser("20260002", "非成员学生", "student", "ENABLED", "student");
        seedUser("mkp_admin", "独立管理", "admin", "ENABLED", "admin");

        String t1Token = login("/api/web/auth/login", WEB_ORIGIN, "mkp_teacher1");
        String t2Token = login("/api/web/auth/login", WEB_ORIGIN, "mkp_teacher2");
        String s1Token = login("/api/mobile/auth/login", MOBILE_ORIGIN, "20260001");
        String s2Token = login("/api/mobile/auth/login", MOBILE_ORIGIN, "20260002");
        String adminToken = login("/api/web/auth/login", WEB_ORIGIN, "mkp_admin");

        // C1: PREPARING initially (hidden from enrolled student)
        long c1 = createCourse(t1Token, "数据库原理", "软件1班");
        insertCourseMember(c1, s1, "STUDENT", "ACTIVE");
        long ch1 = createKnowledgeNode(t1Token, c1, "CHAPTER", null, "第一章 基础", null, null, false);
        long ch2 = createKnowledgeNode(t1Token, c1, "CHAPTER", null, "第二章 进阶", null, null, false);
        long sameName1 = createKnowledgeNode(t1Token, c1, "POINT", ch1, "索引", "BASIC", 20, false);
        long sameName2 = createKnowledgeNode(t1Token, c1, "POINT", ch2, "索引", "CHALLENGE", 50, true);
        long archivedPt = createKnowledgeNode(t1Token, c1, "POINT", ch1, "教师停用点", "BASIC", 10, false);
        setPrerequisites(t1Token, c1, sameName2, List.of(sameName1, archivedPt));
        archiveKnowledgeNode(t1Token, c1, archivedPt, 1);

        // C2: other course with student NOT enrolled
        long c2 = createCourse(t2Token, "数据库原理", "软件2班");
        openCourse(t2Token, c2);
        long c2Point = createKnowledgeNode(t2Token, c2, "POINT", null, "外课知识点", "BASIC", 15, false);

        // PREPARING course must return 403 + COURSE_ACCESS_DENIED
        assertEquals(403, getRaw("/api/mobile/courses/" + c1 + "/knowledge-points", s1Token).statusCode());
        assertEquals(403, getRaw("/api/mobile/courses/" + c1 + "/knowledge-points/" + sameName1, s1Token).statusCode());

        // Open C1 -> visible to s1, still 403 to non-member s2, teacher, and admin
        openCourse(t1Token, c1);
        assertEquals(403, getRaw("/api/mobile/courses/" + c1 + "/knowledge-points", s2Token).statusCode());
        assertEquals(403, getRaw("/api/mobile/courses/" + c1 + "/knowledge-points", t1Token).statusCode());
        assertEquals(403, getRaw("/api/mobile/courses/" + c1 + "/knowledge-points", adminToken).statusCode());

        // Tree excludes ARCHIVED point (2 chapters + 2 active points)
        JsonNode tree = getJson("/api/mobile/courses/" + c1 + "/knowledge-points", s1Token);
        assertEquals(0, tree.get("code").asInt());
        assertFalse(tree.get("data").get("readOnly").asBoolean());
        assertEquals(2, tree.get("data").get("chapterCount").asInt());
        assertEquals(2, tree.get("data").get("pointCount").asInt());
        assertFalse(tree.get("data").toString().contains("教师停用点"));

        // Search same-name nodes distinguishes both by fullPath
        String kw = URLEncoder.encode("索引", StandardCharsets.UTF_8);
        JsonNode search = getJson("/api/mobile/courses/" + c1 + "/knowledge-points?keyword=" + kw, s1Token);
        assertEquals(0, search.get("code").asInt());
        assertEquals(2, search.get("data").get("matchedCount").asInt());
        assertTrue(search.get("data").toString().contains("第一章 基础 / 索引"));
        assertTrue(search.get("data").toString().contains("第二章 进阶 / 索引"));

        // Detail shows only ACTIVE prerequisites (archived prereq filtered out), dependents, and T08 linkedTasks (empty when no published task links it)
        JsonNode detail = getJson("/api/mobile/courses/" + c1 + "/knowledge-points/" + sameName2, s1Token);
        assertEquals(0, detail.get("code").asInt());
        JsonNode data = detail.get("data");
        assertEquals("第二章 进阶 / 索引", data.get("fullPath").asText());
        assertEquals(1, data.get("prerequisites").size());
        assertEquals(String.valueOf(sameName1), data.get("prerequisites").get(0).get("id").asText());
        assertTrue(data.has("linkedTasks"));
        assertTrue(data.get("linkedTasks").isArray());
        assertEquals(0, data.get("linkedTasks").size());
        assertFalse(data.has("version"));

        // Can freely inspect prerequisite target too (no lock order)
        JsonNode prereqDetail = getJson("/api/mobile/courses/" + c1 + "/knowledge-points/" + sameName1, s1Token);
        assertEquals(0, prereqDetail.get("code").asInt());
        assertEquals(1, prereqDetail.get("data").get("dependents").size());
        assertEquals(String.valueOf(sameName2), prereqDetail.get("data").get("dependents").get(0).get("id").asText());

        // Same-course ARCHIVED point or CHAPTER ID returns 200302; cross-course point returns 403 + audit
        JsonNode archivedDetail = getJson("/api/mobile/courses/" + c1 + "/knowledge-points/" + archivedPt, s1Token);
        assertEquals(200302, archivedDetail.get("code").asInt());
        JsonNode chapterDetail = getJson("/api/mobile/courses/" + c1 + "/knowledge-points/" + ch1, s1Token);
        assertEquals(200302, chapterDetail.get("code").asInt());
        assertEquals(403, getRaw("/api/mobile/courses/" + c1 + "/knowledge-points/" + c2Point, s1Token).statusCode());
        assertEquals(403, getRaw("/api/mobile/courses/" + c2 + "/knowledge-points", s1Token).statusCode());

        // Archived course remains readable with readOnly=true
        archiveCourse(t1Token, c1);
        JsonNode archivedTree = getJson("/api/mobile/courses/" + c1 + "/knowledge-points", s1Token);
        assertEquals(0, archivedTree.get("code").asInt());
        assertTrue(archivedTree.get("data").get("readOnly").asBoolean());
        JsonNode archivedCourseDetail = getJson("/api/mobile/courses/" + c1 + "/knowledge-points/" + sameName2, s1Token);
        assertEquals(0, archivedCourseDetail.get("code").asInt());
        assertTrue(archivedCourseDetail.get("data").get("readOnly").asBoolean());
    }

    private long createCourse(String token, String name, String className) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "name", name, "className", className, "academicYear", 2026, "term", "FIRST"));
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        JsonNode json = objectMapper.readTree(resp.body());
        assertEquals(0, json.get("code").asInt(), resp.body());
        return Long.parseLong(json.get("data").get("id").asText());
    }

    private void openCourse(String token, long courseId) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/open")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"version\":1}")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(resp.body()).get("code").asInt(), resp.body());
    }

    private void archiveCourse(String token, long courseId) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/archive")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"version\":2}")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(resp.body()).get("code").asInt(), resp.body());
    }

    private long createKnowledgeNode(String token, long courseId, String nodeType, Long parentId,
                                     String name, String difficulty, Integer minutes, boolean isKeyPoint) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("nodeType", nodeType);
        if (parentId != null) payload.put("parentId", String.valueOf(parentId));
        payload.put("name", name);
        if ("POINT".equals(nodeType)) {
            if (difficulty != null) payload.put("difficulty", difficulty);
            if (minutes != null) payload.put("estimatedMinutes", minutes);
            payload.put("isKeyPoint", isKeyPoint);
        }
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/knowledge-points")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode json = objectMapper.readTree(resp.body());
        assertEquals(0, json.get("code").asInt(), resp.body());
        return Long.parseLong(json.get("data").get("id").asText());
    }

    private void setPrerequisites(String token, long courseId, long pointId, List<Long> prereqIds) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "version", 1,
                "pointIds", prereqIds.stream().map(String::valueOf).toList()
        ));
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/knowledge-points/" + pointId + "/prerequisites")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(resp.body()).get("code").asInt(), resp.body());
    }

    private void archiveKnowledgeNode(String token, long courseId, long pointId, int version) throws Exception {
        String body = "{\"version\":" + version + ",\"status\":\"ARCHIVED\"}";
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/knowledge-points/" + pointId + "/status")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(resp.body()).get("code").asInt(), resp.body());
    }

    private HttpResponse<String> getRaw(String path, String token) throws Exception {
        return http.send(HttpRequest.newBuilder()
                .uri(URI.create(url(path)))
                .header("Authorization", "Bearer " + token)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode getJson(String path, String token) throws Exception {
        return objectMapper.readTree(getRaw(path, token).body());
    }

    private String login(String path, String origin, String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", PASS));
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url(path)))
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        JsonNode json = objectMapper.readTree(resp.body());
        assertEquals(0, json.get("code").asInt(), resp.body());
        return json.get("data").get("accessToken").asText();
    }

    private long seedUser(String username, String realName, String userType, String status, String roleCode) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long uid;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                    VALUES (?, ?, ?, ?, ?, FALSE)
                    RETURNING id
                    """)) {
                ps.setString(1, username);
                ps.setString(2, passwordEncoder.encode(PASS));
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
                ps.setString(2, roleCode);
                ps.executeUpdate();
            }
            return uid;
        }
    }

    private void insertCourseMember(long courseId, long userId, String role, String status) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                     VALUES (?, ?, ?, ?, 'STUDENT_SINGLE_ADD')
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.setString(3, role);
            ps.setString(4, status);
            ps.executeUpdate();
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
        int q = jdbcUrl.indexOf('?', lastSlash);
        String prefix = jdbcUrl.substring(0, lastSlash + 1);
        String suffix = q >= 0 ? jdbcUrl.substring(q) : "";
        return prefix + dbName + suffix;
    }
}
