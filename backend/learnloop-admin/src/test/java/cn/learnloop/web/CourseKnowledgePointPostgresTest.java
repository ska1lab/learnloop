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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.2 T05 知识点树、前置关系、引用保护与课程删除保护端到端集成测试（覆盖 A05、C01–C04、G02、G04）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseKnowledgePointPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m22_kp_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m22kp:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "KpTest-2026!";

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
            // best-effort cleanup
        }
        if (dbUrl != null && dbUser != null && dbPassword != null) {
            String adminUrl = replaceDatabase(dbUrl, "postgres");
            try (Connection conn = DriverManager.getConnection(adminUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '"
                        + TEMP_DB + "' AND pid <> pg_backend_pid()");
                stmt.executeUpdate("DROP DATABASE IF EXISTS \"" + TEMP_DB + "\"");
            } catch (Exception ignored) {
                // best-effort cleanup
            }
        }
    }

    @BeforeEach
    void cleanTables() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    TRUNCATE TABLE
                        knowledge_point_prerequisite,
                        knowledge_point,
                        course_invitation,
                        course_member_event,
                        course_member,
                        course,
                        sys_audit_outbox,
                        sys_audit_log,
                        sys_session_token,
                        sys_session,
                        sys_user_role,
                        sys_student_profile,
                        sys_teacher_profile,
                        sys_user
                    RESTART IDENTITY CASCADE
                    """);
        }
        RedissonClient redisson = TestRedisClientFactory.create();
        try {
            redisson.getKeys().deleteByPattern(REDIS_PREFIX + "*");
        } finally {
            redisson.shutdown();
        }
    }

    @Test
    void c01HierarchyRootPointSiblingUniquenessAttributesSearchAndPatchWhitelist() throws Exception {
        long t1 = insertUser("T75001", "张老师", "teacher", "teacher");
        String token = loginWeb("T75001");
        String courseId = createCourse(token, "数据库原理", "软件1班");

        // Root-level POINT directly allowed
        JsonNode rootPoint = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {
                  "nodeType": "POINT",
                  "name": "关系代数概览",
                  "description": "理解选择、投影与连接",
                  "learningObjective": "能手写基本关系代数表达式",
                  "difficulty": "BASIC",
                  "estimatedMinutes": 30,
                  "isKeyPoint": true
                }
                """, "idem-root-1");
        assertEquals(0, rootPoint.get("code").asInt());
        String rootPointId = rootPoint.get("data").get("id").asText();
        assertEquals(1, rootPoint.get("data").get("depth").asInt());
        assertEquals("关系代数概览", rootPoint.get("data").get("fullPath").asText());
        assertEquals("BASIC", rootPoint.get("data").get("difficulty").asText());
        assertEquals(30, rootPoint.get("data").get("estimatedMinutes").asInt());
        assertTrue(rootPoint.get("data").get("isKeyPoint").asBoolean());

        // Idempotency replay returns same node; different payload returns 200902
        JsonNode replay = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {
                  "nodeType": "POINT",
                  "name": "关系代数概览",
                  "description": "理解选择、投影与连接",
                  "learningObjective": "能手写基本关系代数表达式",
                  "difficulty": "BASIC",
                  "estimatedMinutes": 30,
                  "isKeyPoint": true
                }
                """, "idem-root-1");
        assertEquals(0, replay.get("code").asInt());
        assertEquals(rootPointId, replay.get("data").get("id").asText());

        JsonNode idemConflict = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {"nodeType":"POINT","name":"不同名称"}
                """, "idem-root-1");
        assertEquals(200902, idemConflict.get("code").asInt());

        // Root duplicate name (trimmed/case-insensitive) rejected with 200301
        JsonNode rootDup = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {"nodeType":"CHAPTER","name":"  关系代数概览  "}
                """, null);
        assertEquals(200301, rootDup.get("code").asInt());

        // Create Level-1 CHAPTER -> Level-2 CHAPTER -> Level-3 POINT
        JsonNode ch1 = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {"nodeType":"CHAPTER","name":"第一章 SQL 基础","description":"入门章节"}
                """, null);
        String ch1Id = ch1.get("data").get("id").asText();

        JsonNode ch2 = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {"nodeType":"CHAPTER","parentId":"%s","name":"1.1 查询语句"}
                """.formatted(ch1Id), null);
        String ch2Id = ch2.get("data").get("id").asText();

        JsonNode p3 = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {"nodeType":"POINT","parentId":"%s","name":"SELECT 语法"}
                """.formatted(ch2Id), null);
        assertEquals(0, p3.get("code").asInt());
        String p3Id = p3.get("data").get("id").asText();
        assertEquals(3, p3.get("data").get("depth").asInt());
        assertEquals("第一章 SQL 基础 / 1.1 查询语句 / SELECT 语法", p3.get("data").get("fullPath").asText());
        assertTrue(p3.get("data").get("difficulty").isNull());
        assertTrue(p3.get("data").get("estimatedMinutes").isNull());

        // Reject Level-3 CHAPTER, child under POINT, Level-4, and child sibling duplicate name
        assertEquals(200302, postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {"nodeType":"CHAPTER","parentId":"%s","name":"不允许的三级章"}
                """.formatted(ch2Id), null).get("code").asInt());
        assertEquals(200302, postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {"nodeType":"POINT","parentId":"%s","name":"不能挂知识点下"}
                """.formatted(rootPointId), null).get("code").asInt());
        assertEquals(200302, postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {"nodeType":"POINT","parentId":"%s","name":"第四层"}
                """.formatted(p3Id), null).get("code").asInt());
        assertEquals(200301, postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {"nodeType":"POINT","parentId":"%s","name":"select 语法"}
                """.formatted(ch2Id), null).get("code").asInt());

        // Same name in different chapter is allowed
        JsonNode sameNameOtherChapter = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points", """
                {"nodeType":"POINT","parentId":"%s","name":"SELECT 语法"}
                """.formatted(ch1Id), null);
        assertEquals(0, sameNameOtherChapter.get("code").asInt());
        assertEquals("第一章 SQL 基础 / SELECT 语法", sameNameOtherChapter.get("data").get("fullPath").asText());

        // PATCH updates attribute + clears optional field via explicit null, rejects nodeType conversion
        JsonNode badPatch = patchJson(token,
                "/api/web/courses/" + courseId + "/knowledge-points/" + p3Id,
                "{\"version\":1,\"nodeType\":\"CHAPTER\"}");
        assertEquals(400, badPatch.get("code").asInt());

        JsonNode patched = patchJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + rootPointId, """
                {"version":1,"difficulty":null,"estimatedMinutes":45}
                """);
        assertEquals(0, patched.get("code").asInt());
        assertEquals(2, patched.get("data").get("version").asInt());
        assertTrue(patched.get("data").get("difficulty").isNull());
        assertEquals(45, patched.get("data").get("estimatedMinutes").asInt());

        // Search returns matched nodes with ancestor paths
        JsonNode searched = getJson(token, "/api/web/courses/" + courseId + "/knowledge-points?keyword="
                + URLEncoder.encode("select", StandardCharsets.UTF_8));
        assertEquals(0, searched.get("code").asInt());
        assertEquals(2, searched.get("data").get("matchedCount").asInt());
        assertEquals(1, searched.get("data").get("nodes").size()); // Only ch1 branch kept
        assertEquals("第一章 SQL 基础", searched.get("data").get("nodes").get(0).get("name").asText());
        assertFalse(searched.get("data").get("nodes").get(0).get("matched").asBoolean());
        assertTrue(t1 > 0);
    }

    @Test
    void c02MoveReorderPreservesStableIdAndRejectsCycleOverDepthCrossCourseAndDupName() throws Exception {
        insertUser("T75002", "李老师", "teacher", "teacher");
        String token = loginWeb("T75002");
        String c1 = createCourse(token, "数据结构", "1班");
        String c2 = createCourse(token, "操作系统", "1班");

        String ch1Id = postJson(token, "/api/web/courses/" + c1 + "/knowledge-points",
                "{\"nodeType\":\"CHAPTER\",\"name\":\"第一章\"}", null).get("data").get("id").asText();
        String ch1SubId = postJson(token, "/api/web/courses/" + c1 + "/knowledge-points",
                "{\"nodeType\":\"CHAPTER\",\"parentId\":\"" + ch1Id + "\",\"name\":\"1.1 子章\"}", null)
                .get("data").get("id").asText();
        String pAId = postJson(token, "/api/web/courses/" + c1 + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"parentId\":\"" + ch1SubId + "\",\"name\":\"基础点A\"}", null)
                .get("data").get("id").asText();
        String pBId = postJson(token, "/api/web/courses/" + c1 + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"parentId\":\"" + ch1SubId + "\",\"name\":\"进阶点B\"}", null)
                .get("data").get("id").asText();
        String ch2Id = postJson(token, "/api/web/courses/" + c1 + "/knowledge-points",
                "{\"nodeType\":\"CHAPTER\",\"name\":\"第二章\"}", null).get("data").get("id").asText();
        String ch2SubId = postJson(token, "/api/web/courses/" + c1 + "/knowledge-points",
                "{\"nodeType\":\"CHAPTER\",\"parentId\":\"" + ch2Id + "\",\"name\":\"2.1 子章\"}", null)
                .get("data").get("id").asText();
        String emptyChId = postJson(token, "/api/web/courses/" + c1 + "/knowledge-points",
                "{\"nodeType\":\"CHAPTER\",\"name\":\"空章节\"}", null).get("data").get("id").asText();
        String c2ChId = postJson(token, "/api/web/courses/" + c2 + "/knowledge-points",
                "{\"nodeType\":\"CHAPTER\",\"name\":\"他课章节\"}", null).get("data").get("id").asText();

        // Set B requires A to verify prerequisite reference survives move
        assertEquals(0, putJson(token, "/api/web/courses/" + c1 + "/knowledge-points/" + pBId + "/prerequisites",
                "{\"version\":1,\"pointIds\":[\"" + pAId + "\"]}").get("code").asInt());

        // Reorder B before A inside ch1Sub -> preserves ID & bumps B version to 3
        JsonNode reordered = putJson(token, "/api/web/courses/" + c1 + "/knowledge-points/" + pBId + "/position",
                "{\"version\":2,\"targetParentId\":\"" + ch1SubId + "\",\"targetIndex\":0}");
        assertEquals(0, reordered.get("code").asInt());
        assertEquals(pBId, reordered.get("data").get("id").asText());
        assertEquals(0, reordered.get("data").get("sortOrder").asInt());
        assertEquals(3, reordered.get("data").get("version").asInt());

        // Move B across chapters to root level -> preserves ID & prerequisite A
        JsonNode movedCross = putJson(token, "/api/web/courses/" + c1 + "/knowledge-points/" + pBId + "/position",
                "{\"version\":3,\"targetParentId\":null,\"targetIndex\":0}");
        assertEquals(0, movedCross.get("code").asInt());
        assertEquals(pBId, movedCross.get("data").get("id").asText());
        assertTrue(movedCross.get("data").get("parentId").isNull());
        assertEquals(1, movedCross.get("data").get("depth").asInt());
        assertEquals(1, movedCross.get("data").get("prerequisites").size());
        assertEquals(pAId, movedCross.get("data").get("prerequisites").get(0).get("id").asText());

        // Reject moving ch1 (has ch1Sub -> pA) under ch2 (would exceed depth 3)
        assertEquals(200302, putJson(token, "/api/web/courses/" + c1 + "/knowledge-points/" + ch1Id + "/position",
                "{\"version\":1,\"targetParentId\":\"" + ch2Id + "\",\"targetIndex\":0}").get("code").asInt());

        // Reject moving emptyCh under ch2Sub (level 2 -> chapter at level 3)
        assertEquals(200302, putJson(token, "/api/web/courses/" + c1 + "/knowledge-points/" + emptyChId + "/position",
                "{\"version\":1,\"targetParentId\":\"" + ch2SubId + "\",\"targetIndex\":0}").get("code").asInt());

        // Reject moving ch1 under its own descendant ch1Sub (cycle)
        assertEquals(200302, putJson(token, "/api/web/courses/" + c1 + "/knowledge-points/" + ch1Id + "/position",
                "{\"version\":1,\"targetParentId\":\"" + ch1SubId + "\",\"targetIndex\":0}").get("code").asInt());

        // Reject moving emptyCh under a POINT
        assertEquals(200302, putJson(token, "/api/web/courses/" + c1 + "/knowledge-points/" + emptyChId + "/position",
                "{\"version\":1,\"targetParentId\":\"" + pAId + "\",\"targetIndex\":0}").get("code").asInt());

        // Reject cross-course targetParentId -> HTTP 403 + COURSE_ACCESS_DENIED
        HttpResponse<String> crossResp = rawRequest("PUT", token,
                "/api/web/courses/" + c1 + "/knowledge-points/" + emptyChId + "/position",
                "{\"version\":1,\"targetParentId\":\"" + c2ChId + "\",\"targetIndex\":0}");
        assertEquals(403, crossResp.statusCode());
        assertTrue(countCourseAccessDeniedAudit() >= 1);

        // Reject moving node into target chapter that already has a same-name sibling (200301)
        String dupTargetPointId = postJson(token, "/api/web/courses/" + c1 + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"parentId\":\"" + ch2Id + "\",\"name\":\"基础点a\"}", null)
                .get("data").get("id").asText();
        assertNotNull(dupTargetPointId);
        assertEquals(200301, putJson(token, "/api/web/courses/" + c1 + "/knowledge-points/" + pAId + "/position",
                "{\"version\":1,\"targetParentId\":\"" + ch2Id + "\",\"targetIndex\":0}").get("code").asInt());

        // No-op move keeps version unchanged
        JsonNode noopMove = putJson(token, "/api/web/courses/" + c1 + "/knowledge-points/" + pBId + "/position",
                "{\"version\":4,\"targetParentId\":null,\"targetIndex\":0}");
        assertEquals(0, noopMove.get("code").asInt());
        assertEquals(4, noopMove.get("data").get("version").asInt());

        // Stale version conflict -> 200901
        assertEquals(200901, putJson(token, "/api/web/courses/" + c1 + "/knowledge-points/" + pBId + "/position",
                "{\"version\":1,\"targetParentId\":null,\"targetIndex\":0}").get("code").asInt());
    }

    @Test
    void c03C04A05PrerequisitesCycleReferenceProtectionArchiveRestoreAndCourseDeleteCheck() throws Exception {
        insertUser("T75003", "王老师", "teacher", "teacher");
        String token = loginWeb("T75003");
        String courseId = createCourse(token, "编译原理", "计科1班");

        String chId = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"CHAPTER\",\"name\":\"词法分析\"}", null).get("data").get("id").asText();
        String pA = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"parentId\":\"" + chId + "\",\"name\":\"正则表达式\"}", null)
                .get("data").get("id").asText();
        String pB = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"parentId\":\"" + chId + "\",\"name\":\"NFA 构造\"}", null)
                .get("data").get("id").asText();
        String pC = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"parentId\":\"" + chId + "\",\"name\":\"DFA 最小化\"}", null)
                .get("data").get("id").asText();

        // A05: preparing course with knowledge points CANNOT be deleted (200003)
        JsonNode delCourseBlocked = deleteJson(token, "/api/web/courses/" + courseId + "?version=1");
        assertEquals(200003, delCourseBlocked.get("code").asInt());

        // C03: B requires A; C requires B -> then A requires C (indirect 3-hop cycle) & A requires A (self) rejected
        assertEquals(0, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pB + "/prerequisites",
                "{\"version\":1,\"pointIds\":[\"" + pA + "\"]}").get("code").asInt());
        assertEquals(0, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pC + "/prerequisites",
                "{\"version\":1,\"pointIds\":[\"" + pB + "\"]}").get("code").asInt());

        assertEquals(200302, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pA + "/prerequisites",
                "{\"version\":1,\"pointIds\":[\"" + pA + "\"]}").get("code").asInt());
        assertEquals(200302, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pA + "/prerequisites",
                "{\"version\":1,\"pointIds\":[\"" + pC + "\"]}").get("code").asInt());
        // Chapter cannot be a prerequisite
        assertEquals(200302, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pA + "/prerequisites",
                "{\"version\":1,\"pointIds\":[\"" + chId + "\"]}").get("code").asInt());

        // C04: Non-empty chapter & referenced points (both target and prerequisite ends) rejected with 200303
        assertEquals(200303, deleteJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + chId + "?version=1")
                .get("code").asInt());
        assertEquals(200303, deleteJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pA + "?version=1")
                .get("code").asInt());
        assertEquals(200303, deleteJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pC + "?version=2")
                .get("code").asInt());

        // Archive pA -> preserves B -> A link, blocks newly adding pA to pC, allows restoring pA
        JsonNode archivedA = putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pA + "/status",
                "{\"version\":1,\"status\":\"ARCHIVED\"}");
        assertEquals(0, archivedA.get("code").asInt());
        assertEquals("ARCHIVED", archivedA.get("data").get("status").asText());
        assertEquals(1, archivedA.get("data").get("dependents").size());
        assertEquals(pB, archivedA.get("data").get("dependents").get(0).get("id").asText());

        // Tree hides archived by default and reveals when includeArchived=true
        JsonNode defaultTree = getJson(token, "/api/web/courses/" + courseId + "/knowledge-points");
        assertEquals(1, defaultTree.get("data").get("archivedCount").asInt());
        assertEquals(2, defaultTree.get("data").get("nodes").get(0).get("children").size());
        JsonNode fullTree = getJson(token, "/api/web/courses/" + courseId + "/knowledge-points?includeArchived=true");
        assertEquals(3, fullTree.get("data").get("nodes").get(0).get("children").size());

        // Newly adding archived pA to pC rejected (200302)
        assertEquals(200302, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pC + "/prerequisites",
                "{\"version\":2,\"pointIds\":[\"" + pB + "\",\"" + pA + "\"]}").get("code").asInt());

        // Archived node pA itself CANNOT add a NEW active prerequisite (200302)
        String pD = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"parentId\":\"" + chId + "\",\"name\":\"自动机基础\"}", null)
                .get("data").get("id").asText();
        assertEquals(200302, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pA + "/prerequisites",
                "{\"version\":2,\"pointIds\":[\"" + pD + "\"]}").get("code").asInt());

        // Active node pB CAN retain existing archived prerequisite pA while adding active prerequisite pD
        JsonNode bRetainedArchived = putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pB + "/prerequisites",
                "{\"version\":2,\"pointIds\":[\"" + pA + "\",\"" + pD + "\"]}");
        assertEquals(0, bRetainedArchived.get("code").asInt());
        assertEquals(2, bRetainedArchived.get("data").get("prerequisites").size());
        // Restore pB back to only pA and delete pD before continuing cleanup
        assertEquals(0, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pB + "/prerequisites",
                "{\"version\":3,\"pointIds\":[\"" + pA + "\"]}").get("code").asInt());
        assertEquals(0, deleteJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pD + "?version=1").get("code").asInt());

        // Restore pA -> now adding pA to pC succeeds (DAG diamond: C requires A & B)
        JsonNode restoredA = putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pA + "/status",
                "{\"version\":2,\"status\":\"ACTIVE\"}");
        assertEquals(0, restoredA.get("code").asInt());
        assertEquals("ACTIVE", restoredA.get("data").get("status").asText());
        JsonNode cUpdated = putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pC + "/prerequisites",
                "{\"version\":2,\"pointIds\":[\"" + pA + "\",\"" + pB + "\"]}");
        assertEquals(0, cUpdated.get("code").asInt());
        assertEquals(2, cUpdated.get("data").get("prerequisites").size());

        // Clear all prerequisites -> delete points -> delete empty chapter -> A05 delete blank preparing course succeeds!
        assertEquals(0, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pC + "/prerequisites",
                "{\"version\":3,\"pointIds\":[]}").get("code").asInt());
        assertEquals(0, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pB + "/prerequisites",
                "{\"version\":4,\"pointIds\":[]}").get("code").asInt());
        assertEquals(0, deleteJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pC + "?version=4").get("code").asInt());
        assertEquals(0, deleteJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pB + "?version=5").get("code").asInt());
        assertEquals(0, deleteJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + pA + "?version=3").get("code").asInt());
        assertEquals(0, deleteJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + chId + "?version=1").get("code").asInt());

        // Now blank preparing course can be deleted!
        assertEquals(0, deleteJson(token, "/api/web/courses/" + courseId + "?version=1").get("code").asInt());
    }

    @Test
    void archivedCourseIsReadOnlyForAllKnowledgeWriteOperations() throws Exception {
        insertUser("T75004", "赵老师", "teacher", "teacher");
        String token = loginWeb("T75004");
        String courseId = createCourse(token, "计算机网络", "1班");
        String p1 = postJson(token, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"TCP 拥塞控制\"}", null).get("data").get("id").asText();

        // Open then archive course
        assertEquals(0, postJson(token, "/api/web/courses/" + courseId + "/open", "{\"version\":1}", null).get("code").asInt());
        assertEquals(0, postJson(token, "/api/web/courses/" + courseId + "/archive", "{\"version\":2}", null).get("code").asInt());

        // Read succeeds with writable=false
        JsonNode tree = getJson(token, "/api/web/courses/" + courseId + "/knowledge-points");
        assertEquals(0, tree.get("code").asInt());
        assertFalse(tree.get("data").get("writable").asBoolean());

        // All write operations fail with 200002
        assertEquals(200002, postJson(token, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"新增\"}", null).get("code").asInt());
        assertEquals(200002, patchJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + p1,
                "{\"version\":1,\"name\":\"改名\"}").get("code").asInt());
        assertEquals(200002, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + p1 + "/position",
                "{\"version\":1,\"targetParentId\":null,\"targetIndex\":0}").get("code").asInt());
        assertEquals(200002, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + p1 + "/prerequisites",
                "{\"version\":1,\"pointIds\":[]}").get("code").asInt());
        assertEquals(200002, putJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + p1 + "/status",
                "{\"version\":1,\"status\":\"ARCHIVED\"}").get("code").asInt());
        assertEquals(200002, deleteJson(token, "/api/web/courses/" + courseId + "/knowledge-points/" + p1 + "?version=1").get("code").asInt());
    }

    @Test
    void g02DualPermissionAndCrossCourseIsolationWithAudit() throws Exception {
        insertUser("T75005", "教师甲", "teacher", "teacher");
        insertUser("T75006", "教师乙", "teacher", "teacher");
        insertUser("admin75", "独立管理员", "admin", "admin");

        String tokenA = loginWeb("T75005");
        String tokenB = loginWeb("T75006");
        String tokenAdmin = loginWeb("admin75");

        String c1 = createCourse(tokenA, "算法设计", "1班");
        String c2 = createCourse(tokenB, "算法设计", "2班");
        String pC2 = postJson(tokenB, "/api/web/courses/" + c2 + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"动态规划\"}", null).get("data").get("id").asText();

        // Admin has no course:knowledge:* permission -> 403
        assertEquals(403, rawRequest("GET", tokenAdmin, "/api/web/courses/" + c1 + "/knowledge-points", null).statusCode());

        // Non-member teacher A accessing c2 -> 403 + COURSE_ACCESS_DENIED + session preserved
        assertEquals(403, rawRequest("GET", tokenA, "/api/web/courses/" + c2 + "/knowledge-points", null).statusCode());

        // Cross-course IDOR: teacher A uses own c1 path with c2's pointId -> 403 + COURSE_ACCESS_DENIED
        assertEquals(403, rawRequest("GET", tokenA, "/api/web/courses/" + c1 + "/knowledge-points/" + pC2, null).statusCode());

        // Cross-course prerequisite IDOR
        String pC1 = postJson(tokenA, "/api/web/courses/" + c1 + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"贪心策略\"}", null).get("data").get("id").asText();
        assertEquals(403, rawRequest("PUT", tokenA,
                "/api/web/courses/" + c1 + "/knowledge-points/" + pC1 + "/prerequisites",
                "{\"version\":1,\"pointIds\":[\"" + pC2 + "\"]}").statusCode());

        // Session of teacher A is still valid after 403s
        assertEquals(0, getJson(tokenA, "/api/web/courses/" + c1 + "/knowledge-points").get("code").asInt());
        assertTrue(countCourseAccessDeniedAudit() >= 3);
    }

    @Test
    void g04ConcurrentReversePrerequisitesRemainAcyclicUnderCourseRowLock() throws Exception {
        insertUser("T75010", "主讲教师", "teacher", "teacher");
        long collabId = insertUser("T75011", "协作教师", "teacher", "teacher");

        String tokenOwner = loginWeb("T75010");
        String tokenCollab = loginWeb("T75011");

        String courseId = createCourse(tokenOwner, "离散数学", "1班");
        // Add T75011 as collaborator so two distinct teachers write concurrently on the same course
        addCollaboratorDirectly(Long.parseLong(courseId), collabId);

        String pA = postJson(tokenOwner, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"命题逻辑\"}", null).get("data").get("id").asText();
        String pB = postJson(tokenOwner, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"谓词逻辑\"}", null).get("data").get("id").asText();

        // Hold course row lock briefly from a third PG connection so both HTTP requests queue up on the exact same lock!
        try (Connection lockConn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            lockConn.setAutoCommit(false);
            try (PreparedStatement ps = lockConn.prepareStatement("SELECT id FROM course WHERE id = ? FOR UPDATE")) {
                ps.setLong(1, Long.parseLong(courseId));
                ps.executeQuery().close();
            }

            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                CyclicBarrier barrier = new CyclicBarrier(2);
                Callable<JsonNode> setARequiresB = () -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return putJson(tokenOwner,
                            "/api/web/courses/" + courseId + "/knowledge-points/" + pA + "/prerequisites",
                            "{\"version\":1,\"pointIds\":[\"" + pB + "\"]}");
                };
                Callable<JsonNode> setBRequiresA = () -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return putJson(tokenCollab,
                            "/api/web/courses/" + courseId + "/knowledge-points/" + pB + "/prerequisites",
                            "{\"version\":1,\"pointIds\":[\"" + pA + "\"]}");
                };

                Future<JsonNode> f1 = pool.submit(setARequiresB);
                Future<JsonNode> f2 = pool.submit(setBRequiresA);

                // Wait until both HTTP threads are actively blocked waiting for our course row lock
                waitUntilTwoWaitersOrTimeout(lockConn, Long.parseLong(courseId));
                lockConn.commit();

                JsonNode r1 = f1.get(15, TimeUnit.SECONDS);
                JsonNode r2 = f2.get(15, TimeUnit.SECONDS);

                int code1 = r1.get("code").asInt();
                int code2 = r2.get("code").asInt();
                assertTrue((code1 == 0 && code2 == 200302) || (code1 == 200302 && code2 == 0),
                        "Expected exactly one success (0) and one cycle rejection (200302), got: "
                                + code1 + " and " + code2);
            } finally {
                lockConn.rollback();
                pool.shutdownNow();
            }
        }

        // Verify database contains exactly 1 directed edge and NO reverse cycle
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM knowledge_point_prerequisite WHERE course_id = " + courseId)) {
            rs.next();
            assertEquals(1, rs.getInt(1), "Exactly one prerequisite edge must exist after concurrent reverse writes");
        }
    }

    private void waitUntilTwoWaitersOrTimeout(Connection holderConn, long courseId) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            try (Connection probe = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement ps = probe.prepareStatement("""
                         SELECT COUNT(*)
                         FROM pg_stat_activity
                         WHERE datname = ?
                           AND state = 'active'
                           AND wait_event_type = 'Lock'
                         """)) {
                ps.setString(1, TEMP_DB);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) >= 2) {
                        return;
                    }
                }
            }
            Thread.sleep(25);
        }
        assertNotNull(holderConn);
        assertTrue(courseId > 0);
    }

    private long insertUser(String username, String realName, String userType, String roleCode) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long uid;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                    VALUES (?, ?, ?, ?, 'ENABLED', FALSE)
                    RETURNING id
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
                ps.setString(2, roleCode);
                ps.executeUpdate();
            }
            return uid;
        }
    }

    private void addCollaboratorDirectly(long courseId, long teacherUserId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                     VALUES (?, ?, 'TEACHER', 'ACTIVE', 'TEACHER_ADD')
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, teacherUserId);
            ps.executeUpdate();
        }
    }

    private String loginWeb(String username) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/login"))
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}"))
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), "Login failed: " + resp.body());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.get("code").asInt(), "Login business failure: " + resp.body());
        return root.get("data").get("accessToken").asText();
    }

    private String createCourse(String token, String name, String className) throws Exception {
        JsonNode res = postJson(token, "/api/web/courses", """
                {
                  "name": "%s",
                  "className": "%s",
                  "academicYear": 2026,
                  "term": "FIRST"
                }
                """.formatted(name, className), null);
        assertEquals(0, res.get("code").asInt(), "Create course failed: " + res);
        return res.get("data").get("id").asText();
    }

    private JsonNode getJson(String token, String path) throws Exception {
        HttpResponse<String> resp = rawRequest("GET", token, path, null);
        assertEquals(200, resp.statusCode(), "GET " + path + " -> " + resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode postJson(String token, String path, String body, String idempotencyKey) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", WEB_ORIGIN)
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        HttpResponse<String> resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), "POST " + path + " -> " + resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode patchJson(String token, String path, String body) throws Exception {
        HttpResponse<String> resp = rawRequest("PATCH", token, path, body);
        assertEquals(200, resp.statusCode(), "PATCH " + path + " -> " + resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode putJson(String token, String path, String body) throws Exception {
        HttpResponse<String> resp = rawRequest("PUT", token, path, body);
        assertEquals(200, resp.statusCode(), "PUT " + path + " -> " + resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode deleteJson(String token, String path) throws Exception {
        HttpResponse<String> resp = rawRequest("DELETE", token, path, null);
        assertEquals(200, resp.statusCode(), "DELETE " + path + " -> " + resp.body());
        return objectMapper.readTree(resp.body());
    }

    private HttpResponse<String> rawRequest(String method, String token, String path, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", WEB_ORIGIN)
                .header("Authorization", "Bearer " + token);
        if (body != null) {
            builder.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            builder.method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private int countCourseAccessDeniedAudit() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_ACCESS_DENIED'")) {
            rs.next();
            return rs.getInt(1);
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
