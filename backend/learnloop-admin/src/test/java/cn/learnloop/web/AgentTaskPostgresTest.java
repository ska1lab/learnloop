package cn.learnloop.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.agent.config.AgentProperties;
import cn.learnloop.system.agent.record.AuthorizedMistakeTool;
import cn.learnloop.system.agent.record.RecordRequest;
import cn.learnloop.system.ai.indexing.service.IndexJobClaimService;
import cn.learnloop.system.ai.indexing.service.IndexJobRunner;
import cn.learnloop.web.support.TestRedisClientFactory;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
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
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M4 MVP-01 教师任务生成与人工确认端到端集成测试（真实 PostgreSQL 17 + pgvector + Redis，
 * 本地受控 Embedding/Chat HTTP 替身，不调用真实供应商）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AgentTaskPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m4_agent_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m4agent:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "AgentTask-2026!";
    private static final int DIMENSIONS = 128;
    private static final String SECRET = "{{SECRET_agentkey1}}";
    private static final String MASTER_KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path STORAGE_DIR = createStorageDir();

    private static final AtomicInteger EMBED_HITS = new AtomicInteger();
    private static final AtomicInteger CHAT_HITS = new AtomicInteger();
    private static final AtomicReference<String> CHAT_MODE = new AtomicReference<>("NORMAL");
    private static final AtomicReference<CountDownLatch> CHAT_ARRIVED = new AtomicReference<>();
    private static final AtomicReference<CountDownLatch> CHAT_RELEASE = new AtomicReference<>();
    private static final List<String> CHAT_REQUESTS = Collections.synchronizedList(new ArrayList<>());

    private static HttpServer aiServer;
    private static String aiBaseUrl;
    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private IndexJobClaimService indexClaimService;

    @Autowired
    private IndexJobRunner indexJobRunner;

    @Autowired
    private AgentProperties agentProperties;

    @Autowired
    private AuthorizedMistakeTool mistakeTool;

    private final HttpClient http = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) throws Exception {
        startAiServer();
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
                // best effort cleanup
            }
        }));
        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "10");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.demo.enabled", () -> "false");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
        registry.add("learnloop.material.storage-dir", () -> STORAGE_DIR.toString());
        registry.add("learnloop.material.maintenance.enabled", () -> "false");
        registry.add("learnloop.indexing.enabled", () -> "false");
        registry.add("learnloop.qa.enabled", () -> "false");
        registry.add("learnloop.qa.maintenance.enabled", () -> "false");
        registry.add("learnloop.ai.security.master-keys", () -> "v1:" + MASTER_KEY);
        registry.add("learnloop.ai.security.active-key-version", () -> "v1");
        registry.add("learnloop.ai.outbound.approved-targets[0]", () -> aiBaseUrl);
        registry.add("learnloop.ai.outbound.allow-local-targets", () -> "true");
        registry.add("learnloop.ai.registry.drain-timeout", () -> "PT1S");
    }

    private static void startAiServer() throws IOException {
        if (aiServer != null) {
            return;
        }
        aiServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        aiServer.setExecutor(Executors.newCachedThreadPool());
        aiServer.createContext("/v1/embeddings", AgentTaskPostgresTest::handleEmbedding);
        aiServer.createContext("/v1/chat/completions", AgentTaskPostgresTest::handleChat);
        aiServer.start();
        aiBaseUrl = "http://127.0.0.1:" + aiServer.getAddress().getPort() + "/v1";
    }

    private static void handleEmbedding(HttpExchange exchange) throws IOException {
        try {
            EMBED_HITS.incrementAndGet();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String model = extractModel(body);
            if (model.isBlank() || "unknown".equals(model) || "null".equals(model)) {
                respond(exchange, 404, "{\"error\":{\"message\":\"model not found\",\"type\":\"invalid_request_error\"}}");
                return;
            }
            JsonNode root = JSON.readTree(body);
            JsonNode inputNode = root.path("input");
            List<String> inputs = new ArrayList<>();
            if (inputNode.isArray()) {
                for (JsonNode node : inputNode) {
                    inputs.add(node.isString() ? node.asString() : node.toString());
                }
            } else if (inputNode.isString()) {
                inputs.add(inputNode.asString());
            } else {
                inputs.add(body);
            }
            StringBuilder data = new StringBuilder();
            for (int i = 0; i < inputs.size(); i++) {
                if (i > 0) {
                    data.append(',');
                }
                data.append("{\"object\":\"embedding\",\"index\":").append(i).append(",\"embedding\":[")
                        .append(vectorLiteral()).append("]}");
            }
            String response = """
                    {"object":"list","data":[%s],"model":"%s-obs",
                     "usage":{"prompt_tokens":%d,"total_tokens":%d}}
                    """.formatted(data, model, inputs.size() * 4, inputs.size() * 4);
            respond(exchange, 200, response);
        } catch (IOException ignored) {
            // client disconnected
        }
    }

    private static String vectorLiteral() {
        List<String> values = new ArrayList<>(Collections.nCopies(DIMENSIONS, "0.0"));
        values.set(0, "1.0");
        return String.join(",", values);
    }

    private static void handleChat(HttpExchange exchange) throws IOException {
        try {
            CHAT_HITS.incrementAndGet();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            CHAT_REQUESTS.add(body);
            String mode = CHAT_MODE.get();
            boolean streaming = body.contains("\"stream\":true");
            if ("SLOW".equals(mode)) {
                CountDownLatch arrived = CHAT_ARRIVED.get();
                CountDownLatch release = CHAT_RELEASE.get();
                if (arrived != null) {
                    arrived.countDown();
                }
                if (release != null) {
                    try {
                        release.await(15, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
            if ("ERROR".equals(mode)) {
                respond(exchange, 500, "{\"error\":{\"message\":\"boom\",\"type\":\"server_error\"}}");
                return;
            }
            String model = extractModel(body);
            String content;
            if ("NOTE".equals(mode)) {
                content = "{\"note\":\"整理后的笔记\"}";
            } else if ("MISTAKE".equals(mode)) {
                content = "{\"cause\":\"遗漏需求\",\"approach\":\"先获取需求\",\"advice\":\"检查范围\",\"citations\":[1]}";
            } else if ("INSUFFICIENT".equals(mode)) {
                content = "{\"action\":\"insufficient_evidence\"}";
            } else if ("INVALID".equals(mode)) {
                content = "not-a-json-object";
            } else if ("BAD_CITATION".equals(mode)) {
                content = "{\"action\":\"final\",\"title\":\"任务\",\"instructions\":\"说明\",\"citations\":[99]}";
            } else if ("MALICIOUS_TOOL".equals(mode)) {
                content = "{\"action\":\"tool\",\"tool\":\"publish_task\",\"arguments\":{\"query\":\"x\"}}";
            } else if ("MALICIOUS_ARG".equals(mode)) {
                content = "{\"action\":\"tool\",\"tool\":\"course_evidence_search\","
                        + "\"arguments\":{\"query\":\"x\",\"courseId\":\"1\"}}";
            } else if ("TOOL_LIMIT".equals(mode)) {
                content = "{\"action\":\"tool\",\"tool\":\"course_evidence_search\","
                        + "\"arguments\":{\"query\":\"more\"}}";
            } else if ("TOOL_ONCE".equals(mode) && CHAT_HITS.get() == 1) {
                content = "{\"action\":\"tool\",\"tool\":\"course_evidence_search\","
                        + "\"arguments\":{\"query\":\"补充检索\"}}";
            } else if ("FEEDBACK_MISSING".equals(mode)
                    || ("FEEDBACK_REPAIR".equals(mode) && CHAT_HITS.get() == 1)) {
                content = "{\"action\":\"final\",\"feedback\":\"未引用的初稿\"}";
            } else if ("FEEDBACK_NORMAL".equals(mode) || "FEEDBACK_REPAIR".equals(mode)) {
                content = "{\"action\":\"final\",\"feedback\":\"请补充需求边界与异常流程说明。\",\"citations\":[1]}";
            } else if ("FEEDBACK_SCORE".equals(mode)) {
                content = "{\"action\":\"final\",\"feedback\":\"建议给 85 分，结构清晰。\",\"citations\":[1]}";
            } else {
                content = "{\"action\":\"final\",\"title\":\"需求分析预习任务\","
                        + "\"instructions\":\"阅读本课资料并总结需求分析步骤\",\"citations\":[1]}";
            }
            String contentJson = content;
            if (streaming) {
                respondSse(exchange, model, contentJson);
                return;
            }
            Map<String, Object> responseMap = new LinkedHashMap<>();
            responseMap.put("id", "chatcmpl-it");
            responseMap.put("object", "chat.completion");
            responseMap.put("created", 123);
            responseMap.put("model", model + "-obs");
            responseMap.put("choices", List.of(Map.of(
                    "index", 0,
                    "message", Map.of("role", "assistant", "content", contentJson),
                    "finish_reason", "stop")));
            responseMap.put("usage", Map.of("prompt_tokens", 10, "completion_tokens", 5, "total_tokens", 15));
            respond(exchange, 200, JSON.writeValueAsString(responseMap));
        } catch (IOException ignored) {
            // client disconnected
        }
    }

    private static void respondSse(HttpExchange exchange, String model, String contentJson) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        String chunk1 = JSON.writeValueAsString(Map.of(
                "id", "chatcmpl-stream",
                "object", "chat.completion.chunk",
                "created", 123,
                "model", model + "-obs",
                "choices", List.of(Map.of(
                        "index", 0,
                        "delta", Map.of("role", "assistant", "content", contentJson),
                        "finish_reason", "stop")),
                "usage", Map.of("prompt_tokens", 10, "completion_tokens", 5, "total_tokens", 15)));
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(("data: " + chunk1 + "\n\ndata: [DONE]\n\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    private static String extractModel(String body) {
        int idx = body.indexOf("\"model\"");
        if (idx < 0) {
            return "unknown";
        }
        int start = body.indexOf('"', body.indexOf(':', idx) + 1) + 1;
        int end = body.indexOf('"', start);
        return start > 0 && end > start ? body.substring(start, end) : "unknown";
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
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
            // best effort
        }
        try (var paths = Files.walk(STORAGE_DIR)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best effort
                }
            });
        } catch (Exception ignored) {
            // best effort
        }
        if (aiServer != null) {
            aiServer.stop(0);
        }
    }

    @BeforeEach
    void cleanTablesAndProperties() throws Exception {
        EMBED_HITS.set(0);
        CHAT_HITS.set(0);
        CHAT_MODE.set("NORMAL");
        CHAT_ARRIVED.set(null);
        CHAT_RELEASE.set(null);
        CHAT_REQUESTS.clear();
        agentProperties.setEnabled(true);
        agentProperties.setPerUserPerMinute(1000);
        agentProperties.setPerUserConcurrency(1);
        agentProperties.setGlobalConcurrency(4);
        agentProperties.setRunTimeout(Duration.ofSeconds(60));
        agentProperties.setMaxToolRounds(3);
        agentProperties.setMaxToolCalls(4);
        agentProperties.setMaxEvidence(8);
        agentProperties.setDraftTtl(Duration.ofHours(24));
        agentProperties.setMaxRequirementLength(2000);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    TRUNCATE TABLE
                        agent_draft_evidence, agent_draft, agent_tool_call, agent_run, course_ai_setting,
                        rag_qa_turn_history, rag_qa_citation, rag_qa_evidence, rag_qa_turn,
                        rag_conversation_material, rag_conversation,
                        rag_chunk_embedding, rag_document_chunk, rag_chunk_set,
                        rag_course_rebuild_target, rag_course_index_state, rag_index_job,
                        course_material_knowledge_point, course_material_access_log,
                        course_material_idempotency, course_material_quota,
                        course_material_version, course_material_file, course_material,
                        knowledge_point_prerequisite, knowledge_point,
                        course_invitation, course_member_event, course_member,
                        course_task_progress_event, course_task_event, course_task_progress,
                        course_task_assignment, course_task_knowledge_point, course_task,
                        course, ai_invocation_log, ai_idempotency_record,
                        ai_model_config_version, ai_model_config, ai_embedding_space,
                        ai_runtime_control, sys_audit_outbox, sys_audit_log,
                        sys_session_token, sys_session, sys_user_role,
                        sys_student_profile, sys_teacher_profile, sys_user
                    RESTART IDENTITY CASCADE
                    """);
            stmt.executeUpdate("""
                    INSERT INTO ai_runtime_control (id, global_disabled, version, updated_at)
                    VALUES (1, FALSE, 1, CURRENT_TIMESTAMP AT TIME ZONE 'UTC')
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
    void learningRecordsArePrivateAndCourseScoped() throws Exception {
        seedUser("lr_teacher", "Teacher", "teacher", "teacher");
        long owner = seedUser("lr_owner", "Owner", "student", "student");
        long peer = seedUser("lr_peer", "Peer", "student", "student");
        String teacher = login(WEB_ORIGIN, "lr_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "lr_owner", "/api/mobile/auth/login");
        String other = login(MOBILE_ORIGIN, "lr_peer", "/api/mobile/auth/login");
        long course = createOpenCourse(teacher, "Private", "A", owner);
        insertStudentMember(course, peer);
        long second = createOpenCourse(teacher, "Second", "B", owner);
        long point = createPoint(teacher, course, "知识点");
        String path = "/api/mobile/courses/" + course + "/learning-records";
        String note = "{\"type\":\"NOTE\",\"title\":\"笔记\",\"body\":\"私人内容\"}";
        String id = okData(send(student, MOBILE_ORIGIN, "POST", path, note, Map.of())).path("id").asString();
        String item = path + "/" + id;
        assertEquals("私人内容", okData(send(student, MOBILE_ORIGIN, "GET", item, null, Map.of())).path("body").asString());
        assertTrue(okData(send(other, MOBILE_ORIGIN, "GET", path, null, Map.of())).path("items").isEmpty());
        var summary = okData(send(student, MOBILE_ORIGIN, "GET", path, null, Map.of()));
        assertFalse(summary.path("readOnly").asBoolean(true));
        assertEquals(id, summary.path("items").get(0).path("id").asString());
        assertTrue(okData(send(student, MOBILE_ORIGIN, "GET", item, null, Map.of())).path("updateTime").asString().endsWith("Z"));
        for (String token : List.of(other, teacher)) {
            var denied = send(token, MOBILE_ORIGIN, "GET", item, null, Map.of());
            assertNotEquals(0, json(denied).path("code").asInt());
            assertFalse(json(denied).toString().contains("私人内容"));
        }
        String update = note.replace("私人内容", "更新").replace("}", ",\"version\":1,\"pointId\":" + point + "}");
        assertEquals("更新", okData(send(student, MOBILE_ORIGIN, "PUT", item, update, Map.of())).path("body").asString());
        for (String invalid : List.of(note.replace("NOTE", "MISTAKE"), note.replace("}", ",\"pointIds\":[1,2]}"),
                note.replace("}", ",\"pointId\":" + createPoint(teacher, second, "他课") + "}"))) {
            assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "POST", path, invalid, Map.of())).path("code").asInt());
        }
        assertOk(send(student, MOBILE_ORIGIN, "DELETE", item + "?version=2", null, Map.of()));
        assertTrue(okData(send(student, MOBILE_ORIGIN, "GET", path, null, Map.of())).path("items").isEmpty());
        assertEquals(1, queryInt("SELECT count(*) FROM learning_record WHERE deleted AND creator='" + owner + "' AND updater=creator AND update_time>create_time"));
    }

    @Test
    void learningRecordsPointFilterKeepsOwnScopeAndValidatesPoint() throws Exception {
        seedUser("lr_teacher", "Teacher", "teacher", "teacher");
        long owner = seedUser("lr_owner", "Owner", "student", "student");
        long peer = seedUser("lr_peer", "Peer", "student", "student");
        String teacher = login(WEB_ORIGIN, "lr_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "lr_owner", "/api/mobile/auth/login");
        String other = login(MOBILE_ORIGIN, "lr_peer", "/api/mobile/auth/login");
        long course = createOpenCourse(teacher, "Filter", "A", owner);
        insertStudentMember(course, peer);
        long second = createOpenCourse(teacher, "SecondFilter", "B", owner);
        long point1 = createPoint(teacher, course, "同名知识点");
        long point2 = createPoint(teacher, course, "其他知识点");
        long pointArchived = createPoint(teacher, course, "已归档知识点");
        long pointDeleted = createPoint(teacher, course, "已删除知识点");
        long pointChapter = createPoint(teacher, course, "章节节点");
        long pointOther = createPoint(teacher, second, "同名知识点");
        String path = "/api/mobile/courses/" + course + "/learning-records";
        String path2 = "/api/mobile/courses/" + second + "/learning-records";

        okData(send(student, MOBILE_ORIGIN, "POST", path,
                "{\"type\":\"NOTE\",\"title\":\"P1笔记\",\"body\":\"正文一\",\"pointId\":" + point1 + "}", Map.of()));
        okData(send(student, MOBILE_ORIGIN, "POST", path,
                "{\"type\":\"MISTAKE\",\"title\":\"P1错题\",\"body\":\"错题正文\",\"wrongAnswer\":\"错误答案\",\"analysis\":\"分析\",\"pointId\":"
                        + point1 + "}", Map.of()));
        okData(send(student, MOBILE_ORIGIN, "POST", path,
                "{\"type\":\"NOTE\",\"title\":\"P2笔记\",\"body\":\"正文二\",\"pointId\":" + point2 + "}", Map.of()));
        okData(send(student, MOBILE_ORIGIN, "POST", path,
                "{\"type\":\"NOTE\",\"title\":\"无点笔记\",\"body\":\"无点正文\"}", Map.of()));
        okData(send(student, MOBILE_ORIGIN, "POST", path2,
                "{\"type\":\"NOTE\",\"title\":\"他课笔记\",\"body\":\"他课正文\",\"pointId\":" + pointOther + "}", Map.of()));
        okData(send(other, MOBILE_ORIGIN, "POST", path,
                "{\"type\":\"NOTE\",\"title\":\"同伴笔记\",\"body\":\"同伴正文\",\"pointId\":" + point1 + "}", Map.of()));
        okData(send(student, MOBILE_ORIGIN, "POST", path,
                "{\"type\":\"NOTE\",\"title\":\"归档点笔记\",\"body\":\"归档点正文\",\"pointId\":" + pointArchived + "}", Map.of()));
        okData(send(student, MOBILE_ORIGIN, "POST", path,
                "{\"type\":\"NOTE\",\"title\":\"删除点笔记\",\"body\":\"删除点正文\",\"pointId\":" + pointDeleted + "}", Map.of()));
        okData(send(student, MOBILE_ORIGIN, "POST", path,
                "{\"type\":\"NOTE\",\"title\":\"章节点笔记\",\"body\":\"章节点正文\",\"pointId\":" + pointChapter + "}", Map.of()));
        assertEquals(1, exec("UPDATE knowledge_point SET status='ARCHIVED' WHERE id=" + pointArchived));
        assertEquals(1, exec("UPDATE knowledge_point SET deleted=TRUE WHERE id=" + pointDeleted));
        assertEquals(1, exec("UPDATE knowledge_point SET node_type='CHAPTER', learning_objective=NULL, difficulty=NULL, "
                + "estimated_minutes=NULL, is_key_point=FALSE, status='ACTIVE' WHERE id=" + pointChapter));

        // 缺省行为不变：本人本课全部记录，不含同伴与他课
        JsonNode all = okData(send(student, MOBILE_ORIGIN, "GET", path, null, Map.of()));
        assertFalse(all.path("readOnly").asBoolean());
        assertEquals(7, all.path("items").size(), all.toString());
        assertFalse(all.toString().contains("同伴笔记"));
        assertFalse(all.toString().contains("他课笔记"));

        // 仅返回本人 + 本课 + 知识点匹配记录，NOTE/MISTAKE 均保留
        JsonNode filtered = okData(send(student, MOBILE_ORIGIN, "GET", path + "?pointId=" + point1, null, Map.of()));
        assertEquals(2, filtered.path("items").size(), filtered.toString());
        List<String> titles = new ArrayList<>();
        for (JsonNode item : filtered.path("items")) {
            titles.add(item.path("title").asString());
        }
        assertTrue(titles.contains("P1笔记"));
        assertTrue(titles.contains("P1错题"));
        assertFalse(filtered.toString().contains("P2笔记"));
        assertFalse(filtered.toString().contains("无点笔记"));
        assertFalse(filtered.toString().contains("同伴笔记"));
        // 同名知识点跨课程按课程隔离
        JsonNode otherFiltered = okData(send(student, MOBILE_ORIGIN, "GET", path2 + "?pointId=" + pointOther, null, Map.of()));
        assertEquals(1, otherFiltered.path("items").size());
        assertEquals("他课笔记", otherFiltered.path("items").get(0).path("title").asString());

        // 列表筛选只读校验不得对知识点行加锁：持有点行 FOR UPDATE 时 GET 仍应立即返回
        try (Connection rowLock = jdbc()) {
            rowLock.setAutoCommit(false);
            try (PreparedStatement lockPoint = rowLock.prepareStatement(
                    "SELECT id FROM knowledge_point WHERE id = ? FOR UPDATE")) {
                lockPoint.setLong(1, point1);
                try (ResultSet rs = lockPoint.executeQuery()) {
                    assertTrue(rs.next());
                }
            }
            ExecutorService probe = Executors.newSingleThreadExecutor();
            try {
                Future<HttpResponse<byte[]>> pending = probe.submit(
                        () -> send(student, MOBILE_ORIGIN, "GET", path + "?pointId=" + point1, null, Map.of()));
                JsonNode nonBlocking = okData(pending.get(5, TimeUnit.SECONDS));
                assertEquals(2, nonBlocking.path("items").size(), nonBlocking.toString());
            } finally {
                rowLock.rollback();
                probe.shutdownNow();
            }
        }

        // 跨课知识点/不存在知识点 -> 403 + COURSE_ACCESS_DENIED 审计；无课权限账号先被课程授权拦截
        int auditBefore = queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='COURSE_ACCESS_DENIED'");
        HttpResponse<byte[]> cross = send(student, MOBILE_ORIGIN, "GET", path + "?pointId=" + pointOther, null, Map.of());
        assertEquals(403, cross.statusCode(), new String(cross.body(), StandardCharsets.UTF_8));
        assertNotEquals(0, json(cross).path("code").asInt());
        assertFalse(new String(cross.body(), StandardCharsets.UTF_8).contains("P1笔记"));
        HttpResponse<byte[]> missing = send(student, MOBILE_ORIGIN, "GET", path + "?pointId=999999999", null, Map.of());
        assertEquals(403, missing.statusCode(), new String(missing.body(), StandardCharsets.UTF_8));
        assertFalse(new String(missing.body(), StandardCharsets.UTF_8).contains("P1笔记"));
        HttpResponse<byte[]> outsider = send(other, MOBILE_ORIGIN, "GET", path2 + "?pointId=" + pointOther, null, Map.of());
        assertEquals(403, outsider.statusCode(), new String(outsider.body(), StandardCharsets.UTF_8));
        assertTrue(queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='COURSE_ACCESS_DENIED'") >= auditBefore + 3);

        // 归档/删除/非 POINT/格式非法 -> 既有 400 文案，且不泄露记录
        for (String raw : List.of(String.valueOf(pointArchived), String.valueOf(pointDeleted),
                String.valueOf(pointChapter), "abc", "0", "-1", "")) {
            HttpResponse<byte[]> bad = send(student, MOBILE_ORIGIN, "GET", path + "?pointId=" + raw, null, Map.of());
            String body = new String(bad.body(), StandardCharsets.UTF_8);
            assertEquals(200, bad.statusCode(), "pointId=" + raw + " body=" + body);
            assertEquals(400, json(bad).path("code").asInt());
            assertEquals("请选择有效的本课知识点", json(bad).path("msg").asString());
            assertFalse(body.contains("笔记"));
        }

        // 归档课程仍可只读查看与按知识点筛选
        JsonNode secondDetail = okData(send(teacher, WEB_ORIGIN, "GET", "/api/web/courses/" + second, null, Map.of()));
        assertOk(send(teacher, WEB_ORIGIN, "POST", "/api/web/courses/" + second + "/archive",
                "{\"version\":" + secondDetail.path("version").asInt() + "}", Map.of()));
        JsonNode archivedAll = okData(send(student, MOBILE_ORIGIN, "GET", path2, null, Map.of()));
        assertTrue(archivedAll.path("readOnly").asBoolean());
        assertEquals(1, archivedAll.path("items").size());
        JsonNode archivedFiltered = okData(send(student, MOBILE_ORIGIN, "GET", path2 + "?pointId=" + pointOther, null, Map.of()));
        assertTrue(archivedFiltered.path("readOnly").asBoolean());
        assertEquals(1, archivedFiltered.path("items").size());
        assertEquals("他课笔记", archivedFiltered.path("items").get(0).path("title").asString());
    }

    @Test
    void learningRecordsNoteDecisionsKeepOriginal() throws Exception {
        seedUser("lr_admin", "Admin", "admin", "admin");
        seedUser("lr_teacher", "Teacher", "teacher", "teacher");
        long owner = seedUser("lr_student", "Student", "student", "student");
        String teacher = login(WEB_ORIGIN, "lr_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "lr_student", "/api/mobile/auth/login");
        configureChatModel(login(WEB_ORIGIN, "lr_admin", "/api/web/auth/login"), "lr-chat", "chat-a");
        CHAT_MODE.set("NOTE");
        CHAT_HITS.set(0);
        long course = createOpenCourse(teacher, "Notes", "Class", owner);
        String path = "/api/mobile/courses/" + course + "/learning-records";
        String note = "{\"type\":\"NOTE\",\"title\":\"笔记\",\"body\":\"原始内容\"}";
        String item = path + "/" + okData(send(student, MOBILE_ORIGIN, "POST", path, note, Map.of())).path("id").asString();
        String consent = "{\"authorized\":true,\"version\":1}";
        assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "POST", item + "/generate", "{}", Map.of())).path("code").asInt());
        assertEquals(0, CHAT_HITS.get());
        String drafts = path + "/drafts/";
        var preview = okData(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of()));
        assertEquals("整理后的笔记", preview.path("text").asString());
        String reject = drafts + preview.path("id").asString() + "/reject";
        assertOk(send(student, MOBILE_ORIGIN, "POST", reject, "{}", Map.of()));
        assertOk(send(student, MOBILE_ORIGIN, "POST", reject, "{}", Map.of()));
        var before = okData(send(student, MOBILE_ORIGIN, "GET", item, null, Map.of()));
        assertEquals(1, before.path("version").asInt());
        assertEquals("原始内容", before.path("body").asString());
        var next = okData(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of()));
        String confirm = drafts + next.path("id").asString() + "/confirm";
        String decision = "{\"text\":\"编辑采纳\",\"version\":1}";
        assertOk(send(student, MOBILE_ORIGIN, "POST", confirm, decision, Map.of()));
        assertOk(send(student, MOBILE_ORIGIN, "POST", confirm, decision, Map.of()));
        assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "POST", confirm, decision.replace("编辑", "重复"), Map.of())).path("code").asInt());
        var after = okData(send(student, MOBILE_ORIGIN, "GET", item, null, Map.of()));
        assertEquals(2, after.path("version").asInt());
        assertEquals("原始内容", after.path("body").asString());
        assertEquals("编辑采纳", after.path("generated").asString());
        var pending = okData(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent.replace("1", "2"), Map.of()));
        String stale = drafts + pending.path("id").asString() + "/confirm";
        assertOk(send(student, MOBILE_ORIGIN, "PUT", item, note.replace("}", ",\"version\":2}"), Map.of()));
        assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "POST", stale, decision.replace("1", "2"), Map.of())).path("code").asInt());
        CHAT_MODE.set("INVALID");
        assertEquals(400410, json(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent.replace("1", "3"), Map.of())).path("code").asInt());
        assertEquals(3, okData(send(student, MOBILE_ORIGIN, "GET", item, null, Map.of())).path("version").asInt());
        assertEquals(0, EMBED_HITS.get());

        // V28: course switch disabled blocks NOTE_ORGANIZE generation and pending confirmation; manual edits remain.
        CHAT_MODE.set("NOTE");
        var beforeDisable = okData(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent.replace("1", "3"), Map.of()));
        String disabledDraft = beforeDisable.path("id").asString();
        exec("INSERT INTO course_ai_setting (course_id, agent_enabled) VALUES (" + course + ", FALSE) "
                + "ON CONFLICT (course_id) DO UPDATE SET agent_enabled=FALSE");
        assertEquals(400407, json(send(student, MOBILE_ORIGIN, "POST", item + "/generate",
                consent.replace("1", "3"), Map.of())).path("code").asInt());
        assertEquals(400407, json(send(student, MOBILE_ORIGIN, "POST",
                drafts + disabledDraft + "/confirm", "{\"text\":\"停用\",\"version\":3}", Map.of())).path("code").asInt());
        assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id=" + disabledDraft));
        assertOk(send(student, MOBILE_ORIGIN, "PUT", item, note.replace("}", ",\"version\":3}"), Map.of()));
        exec("UPDATE course_ai_setting SET agent_enabled=TRUE WHERE course_id=" + course);
    }

    @Test
    void learningRecordsInvalidateReplacedAndStaleDrafts() throws Exception {
        seedUser("lr_admin", "Admin", "admin", "admin");
        seedUser("lr_teacher", "Teacher", "teacher", "teacher");
        long owner = seedUser("lr_student", "Student", "student", "student");
        String teacher = login(WEB_ORIGIN, "lr_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "lr_student", "/api/mobile/auth/login");
        configureChatModel(login(WEB_ORIGIN, "lr_admin", "/api/web/auth/login"), "lr-chat", "chat-a");
        long course = createOpenCourse(teacher, "Notes", "Class", owner);
        String path = "/api/mobile/courses/" + course + "/learning-records";
        String consent = "{\"authorized\":true,\"version\":1}";
        for (String reason : List.of("MEMBER_CHANGED", "POINT_CHANGED", "REGENERATED")) {
            CHAT_MODE.set("NOTE");
            long point = createPoint(teacher, course, reason);
            String note = "{\"type\":\"NOTE\",\"title\":\"笔记\",\"body\":\"原文\",\"pointId\":" + point + "}";
            String item = path + "/" + okData(send(student, MOBILE_ORIGIN, "POST", path, note, Map.of())).path("id").asString();
            long draft = okData(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of())).path("id").asLong();
            switch (reason) {
                case "MEMBER_CHANGED" -> exec("UPDATE course_member SET joined_at=joined_at+interval '1 second' WHERE course_id=" + course + " AND user_id=" + owner);
                case "POINT_CHANGED" -> exec("UPDATE knowledge_point SET deleted=true WHERE id=" + point);
                default -> {
                    CHAT_MODE.set("INVALID");
                    assertEquals(400410, json(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of())).path("code").asInt());
                }
            }
            String confirm = path + "/drafts/" + draft + "/confirm";
            assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "POST", confirm, "{\"text\":\"旧建议\",\"version\":1}", Map.of())).path("code").asInt());
            assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id=" + draft));
            assertEquals(reason, queryString("SELECT invalidated_reason FROM agent_draft WHERE id=" + draft));
            assertEquals(1, okData(send(student, MOBILE_ORIGIN, "GET", item, null, Map.of())).path("version").asInt());
        }
        assertEquals(3, queryInt("SELECT count(*) FROM sys_audit_log WHERE event_type='AGENT_DRAFT_INVALIDATED'"));
    }

    @Test
    void learningRecordsDecisionsAreAtomicAndFailuresKeepOriginal() throws Exception {
        seedUser("lr_admin", "Admin", "admin", "admin");
        seedUser("lr_teacher", "Teacher", "teacher", "teacher");
        long owner = seedUser("lr_student", "Student", "student", "student");
        String teacher = login(WEB_ORIGIN, "lr_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "lr_student", "/api/mobile/auth/login");
        configureChatModel(login(WEB_ORIGIN, "lr_admin", "/api/web/auth/login"), "lr-chat", "chat-a");
        long course = createOpenCourse(teacher, "Notes", "Class", owner);
        String path = "/api/mobile/courses/" + course + "/learning-records";
        String note = "{\"type\":\"NOTE\",\"title\":\"笔记\",\"body\":\"原文\"}";
        String item = path + "/" + okData(send(student, MOBILE_ORIGIN, "POST", path, note, Map.of())).path("id").asString();
        String consent = "{\"authorized\":true,\"version\":1}";
        CHAT_MODE.set("ERROR");
        assertEquals(400416, json(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of())).path("code").asInt());
        CHAT_MODE.set("SLOW");
        CountDownLatch release = new CountDownLatch(1);
        CHAT_RELEASE.set(release);
        var timeout = agentProperties.getRunTimeout();
        try {
            agentProperties.setRunTimeout(Duration.ofMillis(500));
            assertEquals(400413, json(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of())).path("code").asInt());
        } finally {
            release.countDown();
            CHAT_RELEASE.set(null);
            agentProperties.setRunTimeout(timeout);
        }
        CHAT_MODE.set("NOTE");
        long id = okData(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of())).path("id").asLong();
        String draft = path + "/drafts/" + id;
        String decision = "{\"text\":\"采纳\",\"version\":1}";
        try {
            exec("CREATE FUNCTION fail_record_audit() RETURNS trigger AS $$ BEGIN IF NEW.event_type='AGENT_DRAFT_CONFIRMED' THEN "
                    + "RAISE EXCEPTION 'injected failure'; END IF; RETURN NEW; END; $$ LANGUAGE plpgsql");
            exec("CREATE TRIGGER fail_record BEFORE INSERT ON sys_audit_log FOR EACH ROW EXECUTE FUNCTION fail_record_audit()");
            assertEquals(503, send(student, MOBILE_ORIGIN, "POST", draft + "/confirm", decision, Map.of()).statusCode());
            assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id=" + id));
            assertEquals(1, queryInt("SELECT count(*) FROM learning_record WHERE version=1 AND accepted_draft_id IS NULL"));
        } finally {
            exec("DROP TRIGGER IF EXISTS fail_record ON sys_audit_log");
            exec("DROP FUNCTION IF EXISTS fail_record_audit()");
        }
        try (var pool = Executors.newFixedThreadPool(2)) {
            var accept = pool.submit(() -> send(student, MOBILE_ORIGIN, "POST", draft + "/confirm", decision, Map.of()));
            var reject = pool.submit(() -> send(student, MOBILE_ORIGIN, "POST", draft + "/reject", "{}", Map.of()));
            boolean accepted = json(accept.get(15, TimeUnit.SECONDS)).path("code").asInt() == 0;
            assertNotEquals(accepted, json(reject.get(15, TimeUnit.SECONDS)).path("code").asInt() == 0);
            assertEquals(accepted ? 2 : 1, queryInt("SELECT version FROM learning_record"));
            assertEquals(1, queryInt("SELECT count(*) FROM sys_audit_log WHERE event_type IN ('AGENT_DRAFT_CONFIRMED','AGENT_DRAFT_REJECTED')"));
        }
    }

    @Test
    void learningRecordsHideGeneratedAnalysisOnRevocation() throws Exception {
        seedUser("lr_admin", "Admin", "admin", "admin");
        seedUser("lr_teacher", "Teacher", "teacher", "teacher");
        long owner = seedUser("lr_student", "Student", "student", "student");
        String teacher = login(WEB_ORIGIN, "lr_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "lr_student", "/api/mobile/auth/login");
        String admin = login(WEB_ORIGIN, "lr_admin", "/api/web/auth/login");
        configureEmbeddingModel(admin, "lr-embed", "embed-a");
        configureChatModel(admin, "lr-chat", "chat-a");
        CHAT_MODE.set("MISTAKE");
        long course = createOpenCourse(teacher, "Mistakes", "Class", owner);
        String path = "/api/mobile/courses/" + course + "/learning-records";
        String mistake = """
                {"type":"MISTAKE","title":"需求","body":"需求分析步骤","wrongAnswer":"只写文档","analysis":"我的分析"}
                """;
        String item = path + "/" + okData(send(student, MOBILE_ORIGIN, "POST", path, mistake, Map.of())).path("id").asString();
        String consent = "{\"authorized\":true,\"version\":1}";
        assertEquals(400409, json(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of())).path("code").asInt());
        long material = Long.parseLong(uploadMaterial(teacher, course, "讲义", "public.txt", "需求分析包括需求获取、分析与规格说明。", "lr-public"));
        grantVisibility(teacher, course, material, "ALL_COURSE");
        indexNextJob();
        var draft = okData(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of()));
        assertTrue(draft.path("text").asString().contains("先获取需求"));
        assertTrue(draft.path("citations").toString().contains("讲义"));
        String confirm = path + "/drafts/" + draft.path("id").asString() + "/confirm";
        assertOk(send(student, MOBILE_ORIGIN, "POST", confirm, "{\"text\":\"受限分析\",\"version\":1}", Map.of()));
        assertTrue(okData(send(student, MOBILE_ORIGIN, "GET", item, null, Map.of())).toString().contains("受限分析"));
        var pending = okData(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent.replace("1", "2"), Map.of()));
        grantVisibility(teacher, course, material, "TEACHER_ONLY");
        String stale = path + "/drafts/" + pending.path("id").asString() + "/confirm";
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST", stale, "{\"text\":\"重试\",\"version\":2}", Map.of())).path("code").asInt());
        for (String url : List.of(path, item)) {
            String visible = okData(send(student, MOBILE_ORIGIN, "GET", url, null, Map.of())).toString();
            assertFalse(visible.contains("受限分析") || visible.contains("讲义"));
            assertEquals(url.equals(item), visible.contains("我的分析"));
            assertEquals(url.equals(item), visible.contains("只写文档"));
        }

        // V28: course switch disabled blocks MISTAKE_ANALYZE generation; manual record edit still works.
        exec("INSERT INTO course_ai_setting (course_id, agent_enabled) VALUES (" + course + ", FALSE) "
                + "ON CONFLICT (course_id) DO UPDATE SET agent_enabled=FALSE");
        CHAT_MODE.set("MISTAKE");
        assertEquals(400407, json(send(student, MOBILE_ORIGIN, "POST", item + "/generate",
                consent.replace("1", "2"), Map.of())).path("code").asInt());
        assertOk(send(student, MOBILE_ORIGIN, "PUT", item,
                "{\"type\":\"MISTAKE\",\"title\":\"手工修订\",\"body\":\"需求分析步骤\",\"wrongAnswer\":\"只写文档\",\"version\":2}",
                Map.of()));
        exec("UPDATE course_ai_setting SET agent_enabled=TRUE WHERE course_id=" + course);
    }

    @Test
    void learningRecordsSurviveLeaveRejoinAndKeepOwnershipAndRevocationProtection() throws Exception {
        seedUser("lr_admin2", "Admin", "admin", "admin");
        seedUser("lr_teacher2", "Teacher", "teacher", "teacher");
        long owner = seedUser("lr_owner2", "Owner", "student", "student");
        long peer = seedUser("lr_peer2", "Peer", "student", "student");
        String admin = login(WEB_ORIGIN, "lr_admin2", "/api/web/auth/login");
        String teacher = login(WEB_ORIGIN, "lr_teacher2", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "lr_owner2", "/api/mobile/auth/login");
        String other = login(MOBILE_ORIGIN, "lr_peer2", "/api/mobile/auth/login");
        configureEmbeddingModel(admin, "lr-embed-2", "embed-a2");
        configureChatModel(admin, "lr-chat-2", "chat-a2");
        CHAT_MODE.set("MISTAKE");

        long course = createOpenCourse(teacher, "记录隔离课程", "Class", owner);
        insertStudentMember(course, peer);
        long second = createOpenCourse(teacher, "另一门课程", "Class B", owner);
        long material = Long.parseLong(uploadMaterial(teacher, course, "错题依据讲义", "public.txt",
                "需求分析包括需求获取、分析与规格说明。", "lr2-public"));
        grantVisibility(teacher, course, material, "ALL_COURSE");
        indexNextJob();

        String path = "/api/mobile/courses/" + course + "/learning-records";
        String mistake = "{\"type\":\"MISTAKE\",\"title\":\"需求\",\"body\":\"需求分析步骤\","
                + "\"wrongAnswer\":\"只写文档\",\"analysis\":\"我的分析\"}";
        long recordId = okData(send(student, MOBILE_ORIGIN, "POST", path, mistake, Map.of())).path("id").asLong();
        String item = path + "/" + recordId;
        String consent = "{\"authorized\":true,\"version\":1}";
        var draft = okData(send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of()));
        long draftId = draft.path("id").asLong();
        assertTrue(draft.path("text").asString().contains("先获取需求"));
        assertTrue(draft.path("citations").toString().contains("错题依据讲义"));
        String decision = "{\"text\":\"采纳的 AI 分析\",\"version\":1}";
        String confirmPath = path + "/drafts/" + draftId + "/confirm";
        assertOk(send(student, MOBILE_ORIGIN, "POST", confirmPath, decision, Map.of()));
        // Duplicate confirmation with the same payload is idempotent: one version bump and one audit event.
        assertOk(send(student, MOBILE_ORIGIN, "POST", confirmPath, decision, Map.of()));
        assertEquals(2, queryInt("SELECT version FROM learning_record WHERE id = " + recordId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AGENT_DRAFT_CONFIRMED' "
                + "AND detail->>'draftId' = '" + draftId + "'"));

        // Other student and teacher cannot read the owner's record.
        for (String token : List.of(other, teacher)) {
            HttpResponse<byte[]> denied = send(token, MOBILE_ORIGIN, "GET", item, null, Map.of());
            assertNotEquals(0, json(denied).path("code").asInt());
            assertFalse(json(denied).toString().contains("只写文档")
                    || json(denied).toString().contains("采纳的 AI 分析"));
        }

        // H10: owner actively leaves; DB rows are retained but every learning-record path is denied.
        assertOk(send(student, MOBILE_ORIGIN, "POST", "/api/mobile/courses/" + course + "/leave", "{}", Map.of()));
        assertEquals(403, send(student, MOBILE_ORIGIN, "GET", path, null, Map.of()).statusCode());
        assertEquals(403, send(student, MOBILE_ORIGIN, "GET", item, null, Map.of()).statusCode());
        assertEquals(403, send(student, MOBILE_ORIGIN, "POST", item + "/generate", consent, Map.of()).statusCode());
        assertEquals(403, send(student, MOBILE_ORIGIN, "PUT", item,
                "{\"type\":\"MISTAKE\",\"title\":\"改\",\"body\":\"需求分析步骤\",\"wrongAnswer\":\"只写文档\",\"version\":2}",
                Map.of()).statusCode());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM learning_record WHERE id = " + recordId
                + " AND NOT deleted AND version = 2 AND accepted_draft_id = " + draftId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_draft WHERE id = " + draftId
                + " AND final_text = '采纳的 AI 分析'"));
        assertOk(send(student, MOBILE_ORIGIN, "GET",
                "/api/mobile/courses/" + second + "/learning-records", null, Map.of()));

        // Rejoining the same course via invitation restores the owner's record and generated analysis.
        HttpResponse<byte[]> openInv = send(teacher, WEB_ORIGIN, "POST",
                "/api/web/courses/" + course + "/invitation/open", "{}", Map.of());
        assertOk(openInv);
        String code = json(openInv).path("data").path("code").asText();
        assertOk(send(student, MOBILE_ORIGIN, "POST", "/api/mobile/course-invitations/join",
                "{\"code\":\"" + code + "\"}", Map.of()));
        JsonNode restored = okData(send(student, MOBILE_ORIGIN, "GET", item, null, Map.of()));
        assertEquals("采纳的 AI 分析", restored.path("generated").asString());
        assertEquals("只写文档", restored.path("wrongAnswer").asString());
        assertEquals("我的分析", restored.path("analysis").asString());
        assertTrue(restored.path("citations").toString().contains("错题依据讲义"));
        assertNotEquals(0, json(send(other, MOBILE_ORIGIN, "GET", item, null, Map.of())).path("code").asInt());
        assertEquals(403, send(student, MOBILE_ORIGIN, "GET",
                "/api/mobile/courses/" + second + "/learning-records/" + recordId, null, Map.of()).statusCode());

        // Revocation after rejoin hides generated analysis/citations while preserving manual fields.
        var pending = okData(send(student, MOBILE_ORIGIN, "POST", item + "/generate",
                consent.replace("1", "2"), Map.of()));
        grantVisibility(teacher, course, material, "TEACHER_ONLY");
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST",
                path + "/drafts/" + pending.path("id").asString() + "/confirm",
                "{\"text\":\"重试\",\"version\":2}", Map.of())).path("code").asInt());
        for (String url : List.of(path, item)) {
            String visible = okData(send(student, MOBILE_ORIGIN, "GET", url, null, Map.of())).toString();
            assertFalse(visible.contains("采纳的 AI 分析") || visible.contains("错题依据讲义"));
            assertEquals(url.equals(item), visible.contains("我的分析"));
            assertEquals(url.equals(item), visible.contains("只写文档"));
        }
        CHAT_MODE.set("NORMAL");
    }

    @Test
    void learningRecordsToolConsumesOnlyThisSelection() throws Exception {
        long teacherId = seedUser("lr_teacher", "Teacher", "teacher", "teacher");
        long owner = seedUser("lr_owner", "Owner", "student", "student");
        long peer = seedUser("lr_peer", "Peer", "student", "student");
        String teacher = login(WEB_ORIGIN, "lr_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "lr_owner", "/api/mobile/auth/login");
        String other = login(MOBILE_ORIGIN, "lr_peer", "/api/mobile/auth/login");
        long course = createOpenCourse(teacher, "Records", "Class", owner);
        insertStudentMember(course, peer);
        String path = "/api/mobile/courses/" + course + "/learning-records";
        String mistake = "{\"type\":\"MISTAKE\",\"title\":\"复习\",\"body\":\"私人题目\",\"wrongAnswer\":\"原答\"}";
        String note = "{\"type\":\"NOTE\",\"title\":\"笔记\",\"body\":\"原文\"}";
        long selected = okData(send(student, MOBILE_ORIGIN, "POST", path, mistake, Map.of())).path("id").asLong();
        long unselected = okData(send(student, MOBILE_ORIGIN, "POST", path, mistake, Map.of())).path("id").asLong();
        long foreign = okData(send(other, MOBILE_ORIGIN, "POST", path, mistake, Map.of())).path("id").asLong();
        long notebook = okData(send(student, MOBILE_ORIGIN, "POST", path, note, Map.of())).path("id").asLong();
        var actor = new LoginUser();
        actor.setUserId(owner);
        actor.setClientType("Mobile");
        actor.setUserType("student");
        actor.setSessionId(queryLong("SELECT id FROM sys_session WHERE user_id=" + owner));
        var request = new RecordRequest(actor, course, null, path);
        long second = createOpenCourse(teacher, "Other", "Class", owner);
        var otherCourse = new RecordRequest(actor, second, null, path);
        assertThrows(ServiceException.class, () -> mistakeTool.authorize(otherCourse, Map.of(selected, 1)));
        var instructor = new LoginUser();
        instructor.setUserId(teacherId);
        instructor.setClientType("Web");
        instructor.setUserType("teacher");
        instructor.setSessionId(queryLong("SELECT id FROM sys_session WHERE user_id=" + teacherId));
        var teacherRequest = new RecordRequest(instructor, course, null, path);
        assertThrows(ServiceException.class, () -> mistakeTool.authorize(teacherRequest, Map.of(selected, 1)));
        var grant = mistakeTool.authorize(request, Map.of(selected, 1));
        assertEquals("原答", grant.read(selected).wrongAnswer());
        assertThrows(ServiceException.class, () -> grant.read(unselected));
        assertThrows(ServiceException.class, () -> mistakeTool.authorize(request, Map.of(foreign, 1)));
        assertThrows(ServiceException.class, () -> mistakeTool.authorize(request, Map.of(notebook, 1)));
        assertThrows(ServiceException.class, () -> mistakeTool.authorize(request, Map.of()).read(selected));
        assertEquals(1, queryInt("SELECT count(*) FROM sys_audit_log WHERE event_type='AGENT_MISTAKE_READ' AND detail::text NOT LIKE '%原答%'"));
        exec("UPDATE course_member SET joined_at=joined_at+interval '1 second' WHERE course_id=" + course + " AND user_id=" + owner);
        assertThrows(ServiceException.class, () -> grant.read(selected));
    }

    @Test
    void directGenerationConfirmPublishAudienceFilterAndNoQaTurns() throws Exception {
        seedUser("ag_admin", "Admin", "admin", "admin");
        long teacherId = seedUser("ag_teacher", "Teacher", "teacher", "teacher");
        long studentId = seedUser("ag_student", "Student", "student", "student");
        String adminToken = login(WEB_ORIGIN, "ag_admin", "/api/web/auth/login");
        String teacherToken = login(WEB_ORIGIN, "ag_teacher", "/api/web/auth/login");
        String studentToken = login(MOBILE_ORIGIN, "ag_student", "/api/mobile/auth/login");
        configureEmbeddingModel(adminToken, "ag-embed", "embed-a");
        configureChatModel(adminToken, "ag-chat", "chat-a");

        long courseId = createOpenCourse(teacherToken, "Agent Course", "Class 1", studentId);
        long otherCourse = createOpenCourse(teacherToken, "Other Course", "Class 2", studentId);
        long pointId = createPoint(teacherToken, courseId, "需求分析");
        long publicMaterial = Long.parseLong(uploadMaterial(teacherToken, courseId, "公开讲义", "public.txt",
                "PUBLIC_EVIDENCE 需求分析包括需求获取、分析与规格说明。", "ag-up-public"));
        linkKnowledgePoint(teacherToken, courseId, publicMaterial, pointId);
        grantVisibility(teacherToken, courseId, publicMaterial, "ALL_COURSE");
        long teacherOnly = Long.parseLong(uploadMaterial(teacherToken, courseId, "教师专用", "secret.txt",
                "TEACHER_ONLY_SECRET 仅教师可见的答案。", "ag-up-secret"));
        linkKnowledgePoint(teacherToken, courseId, teacherOnly, pointId);
        long otherMaterial = Long.parseLong(uploadMaterial(teacherToken, otherCourse, "他课资料", "other.txt",
                "CROSS_COURSE_SECRET 另一门课程资料。", "ag-up-other"));
        grantVisibility(teacherToken, otherCourse, otherMaterial, "ALL_COURSE");
        indexNextJob();
        indexNextJob();
        indexNextJob();
        CHAT_HITS.set(0);
        CHAT_REQUESTS.clear();
        EMBED_HITS.set(0);

        HttpResponse<byte[]> generated = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_DIRECT 设计预习任务\"}", Map.of());
        assertOk(generated);
        JsonNode draft = json(generated).path("data");
        String draftId = draft.path("id").asText();
        assertEquals("PENDING", draft.path("status").asText());
        assertEquals("需求分析预习任务", draft.path("originalTitle").asText());
        assertTrue(draft.path("originalInstructions").asString().contains("需求分析"));
        assertTrue(draft.path("evidence").size() >= 1);
        assertEquals("STUDENT", draft.path("audience").asText());
        assertTrue(draft.path("impact").asString().contains("学生暂不可见"));
        for (JsonNode ev : draft.path("evidence")) {
            assertFalse(ev.path("materialName").asString().contains("教师专用"));
            assertFalse(ev.path("snippet").asString().contains("TEACHER_ONLY_SECRET"));
            assertFalse(ev.path("snippet").asString().contains("CROSS_COURSE_SECRET"));
            assertFalse(ev.path("displayLocation").asString().isBlank());
            assertNotNull(ev.path("location"));
            assertEquals(1, ev.path("versionNo").asInt());
        }
        assertEquals(1, CHAT_HITS.get());
        assertTrue(CHAT_REQUESTS.get(0).contains("PUBLIC_EVIDENCE"));
        assertFalse(CHAT_REQUESTS.get(0).contains("TEACHER_ONLY_SECRET"));
        assertFalse(CHAT_REQUESTS.get(0).contains("CROSS_COURSE_SECRET"));
        assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task"));
        assertEquals(0, queryLong("SELECT COUNT(*) FROM rag_qa_turn"));
        assertEquals(0, queryLong("SELECT COUNT(*) FROM rag_conversation"));
        assertEquals(0, queryLong("SELECT COUNT(*) FROM rag_qa_evidence"));
        assertEquals("SUCCEEDED", queryString("SELECT status FROM agent_run"));
        assertEquals(1, queryInt("SELECT model_calls FROM agent_run"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_draft_evidence WHERE draft_id = " + draftId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_draft_evidence WHERE draft_id = " + draftId
                + " AND cited = TRUE"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM ai_invocation_log WHERE purpose = 'AGENT_GENERATION'"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM ai_invocation_log WHERE purpose = 'AGENT_TOOL_RETRIEVAL'"));

        // Confirm edited content creates only a draft task with source AGENT_DRAFT.
        HttpResponse<byte[]> confirmed = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + draftId + "/confirm",
                "{\"title\":\"修订任务标题\",\"instructions\":\"修订后的任务说明\"}", Map.of());
        assertOk(confirmed);
        JsonNode decision = json(confirmed).path("data");
        assertEquals("ACCEPTED", decision.path("status").asText());
        assertTrue(decision.path("modified").asBoolean());
        String taskId = decision.path("taskId").asText();
        JsonNode task = decision.path("task");
        assertEquals("AGENT_DRAFT", task.path("source").asText());
        assertEquals("DRAFT", task.path("status").asText());
        assertEquals("修订任务标题", task.path("title").asText());
        assertEquals(1, queryLong("SELECT COUNT(*) FROM course_task"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AGENT_DRAFT_CONFIRMED' "
                + "AND detail->>'draftId' = '" + draftId + "' AND detail->>'modified' = 'true'"));
        assertEquals("ACCEPTED", queryString("SELECT status FROM agent_draft WHERE id = " + draftId));

        // Retry same confirm returns same task; conflicting content is rejected without extra writes.
        HttpResponse<byte[]> replay = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + draftId + "/confirm",
                "{\"title\":\"修订任务标题\",\"instructions\":\"修订后的任务说明\"}", Map.of());
        assertOk(replay);
        assertEquals(taskId, json(replay).path("data").path("taskId").asText());
        assertEquals(1, queryLong("SELECT COUNT(*) FROM course_task"));
        HttpResponse<byte[]> conflict = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + draftId + "/confirm",
                "{\"title\":\"另一个标题\",\"instructions\":\"修订后的任务说明\"}", Map.of());
        assertEquals(400405, json(conflict).path("code").asInt());
        assertEquals(1, queryLong("SELECT COUNT(*) FROM course_task"));

        // Student cannot see the draft; publishing via M2 makes it visible.
        JsonNode mobileBefore = okData(send(studentToken, MOBILE_ORIGIN, "GET",
                "/api/mobile/courses/" + courseId + "/tasks", null, Map.of()));
        assertEquals(0, mobileBefore.path("items").size());
        assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task_assignment"));
        HttpResponse<byte[]> updated = send(teacherToken, WEB_ORIGIN, "PATCH",
                "/api/web/courses/" + courseId + "/tasks/" + taskId,
                "{\"version\":1,\"taskType\":\"PREVIEW\",\"learningObjective\":\"掌握需求分析\","
                        + "\"estimatedMinutes\":20,\"pointIds\":[\"" + pointId + "\"]}", Map.of());
        assertOk(updated);
        assertOk(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                "{\"version\":2}", Map.of()));
        JsonNode mobileAfter = okData(send(studentToken, MOBILE_ORIGIN, "GET",
                "/api/mobile/courses/" + courseId + "/tasks", null, Map.of()));
        assertEquals(1, mobileAfter.path("items").size());
        assertEquals(taskId, mobileAfter.path("items").get(0).path("id").asText());
    }

    @Test
    void submissionFeedbackDraftConfirmPublishAndIsolation() throws Exception {
        seedUser("fb_admin", "Admin", "admin", "admin");
        long teacherId = seedUser("fb_teacher", "Teacher", "teacher", "teacher");
        long collabTeacherId = seedUser("fb_collab", "Collab", "teacher", "teacher");
        long studentA = seedUser("fb_student_a", "StudentA", "student", "student");
        long studentB = seedUser("fb_student_b", "StudentB", "student", "student");
        String adminToken = login(WEB_ORIGIN, "fb_admin", "/api/web/auth/login");
        String teacherToken = login(WEB_ORIGIN, "fb_teacher", "/api/web/auth/login");
        String studentAToken = login(MOBILE_ORIGIN, "fb_student_a", "/api/mobile/auth/login");
        String studentBToken = login(MOBILE_ORIGIN, "fb_student_b", "/api/mobile/auth/login");
        configureEmbeddingModel(adminToken, "fb-embed", "embed-fb");
        configureChatModel(adminToken, "fb-chat", "chat-fb");

        long courseId = createOpenCourse(teacherToken, "Feedback Course", "Class 1", studentA);
        insertStudentMember(courseId, studentB);
        insertTeacherMember(courseId, collabTeacherId);
        long otherCourse = createOpenCourse(teacherToken, "Other Feedback Course", "Class 2", studentA);
        long pointId = createPoint(teacherToken, courseId, "需求分析");
        long materialId = Long.parseLong(uploadMaterial(teacherToken, courseId, "公开讲义", "public.txt",
                "PUBLIC_FEEDBACK_EVIDENCE 需求分析需说明业务边界、功能需求与异常流程。", "fb-up-public"));
        linkKnowledgePoint(teacherToken, courseId, materialId, pointId);
        grantVisibility(teacherToken, courseId, materialId, "ALL_COURSE");
        long teacherOnly = Long.parseLong(uploadMaterial(teacherToken, courseId, "教师专用", "secret.txt",
                "FEEDBACK_TEACHER_SECRET 仅教师可见。", "fb-up-secret"));
        linkKnowledgePoint(teacherToken, courseId, teacherOnly, pointId);
        long otherMaterial = Long.parseLong(uploadMaterial(teacherToken, otherCourse, "他课资料", "other.txt",
                "FEEDBACK_OTHER_COURSE_SECRET 他课资料。", "fb-up-other"));
        grantVisibility(teacherToken, otherCourse, otherMaterial, "ALL_COURSE");
        indexNextJob();
        indexNextJob();
        indexNextJob();

        // Create and publish a submission-mode task.
        HttpResponse<byte[]> createdTask = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/tasks",
                "{\"title\":\"作业一\",\"taskType\":\"STUDY\",\"instructions\":\"说明需求分析边界\","
                        + "\"requirement\":\"REQUIRED\",\"priority\":\"NORMAL\",\"completionMode\":\"SUBMISSION\","
                        + "\"pointIds\":[\"" + pointId + "\"]}", Map.of());
        assertOk(createdTask);
        long taskId = json(createdTask).path("data").path("id").asLong();
        assertOk(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                "{\"version\":1}", Map.of()));

        HttpResponse<byte[]> submitA = send(studentAToken, MOBILE_ORIGIN, "POST",
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/submissions",
                "{\"content\":\"ANSWER_ALPHA 只属于学生甲的作答\"}", Map.of());
        assertOk(submitA);
        String submissionAId = json(submitA).path("data").path("submission").path("id").asText();
        HttpResponse<byte[]> submitB = send(studentBToken, MOBILE_ORIGIN, "POST",
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/submissions",
                "{\"content\":\"ANSWER_BETA 只属于学生乙的作答\"}", Map.of());
        assertOk(submitB);
        String submissionBId = json(submitB).path("data").path("submission").path("id").asText();

        // V12: AI feedback only sees target submission and student-visible course evidence; no cross answers.
        CHAT_MODE.set("FEEDBACK_REPAIR");
        CHAT_HITS.set(0);
        CHAT_REQUESTS.clear();
        HttpResponse<byte[]> generated = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionAId + "\"}", Map.of());
        assertOk(generated);
        JsonNode draft = json(generated).path("data");
        String draftId = draft.path("id").asText();
        assertEquals("SUBMISSION_FEEDBACK", draft.path("scene").asText());
        assertEquals("PENDING", draft.path("status").asText());
        assertEquals(submissionAId, draft.path("submissionId").asText());
        assertEquals("请补充需求边界与异常流程说明。", draft.path("originalFeedback").asText());
        assertTrue(draft.path("finalFeedback").isNull());
        assertTrue(draft.path("evidence").size() >= 1);
        assertEquals(2, CHAT_REQUESTS.size());
        String prompt = CHAT_REQUESTS.get(1);
        assertTrue(prompt.contains("上次反馈缺少 citations"));
        assertFalse(prompt.contains("未引用的初稿"));
        assertTrue(prompt.contains("ANSWER_ALPHA"));
        assertFalse(prompt.contains("ANSWER_BETA"));
        assertTrue(prompt.contains("PUBLIC_FEEDBACK_EVIDENCE"));
        assertFalse(prompt.contains("FEEDBACK_TEACHER_SECRET"));
        assertFalse(prompt.contains("FEEDBACK_OTHER_COURSE_SECRET"));
        assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));
        assertEquals("SUCCEEDED", queryString("SELECT status FROM agent_run WHERE scene = 'SUBMISSION_FEEDBACK' "
                + "ORDER BY id DESC LIMIT 1"));
        assertEquals("SUBMISSION_FEEDBACK", queryString("SELECT scene FROM agent_run WHERE id = "
                + queryLong("SELECT MAX(id) FROM agent_run")));

        // Reject draft: no evaluation, no visibility to student; rejected confirm refused.
        assertOk(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + draftId + "/reject", null, Map.of()));
        assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));
        HttpResponse<byte[]> confirmRejected = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + draftId + "/confirm",
                "{\"score\":88,\"feedback\":\"确认已拒绝草案\"}", Map.of());
        assertEquals(400405, json(confirmRejected).path("code").asInt());

        // Model score suggestion or score field is rejected without draft.
        CHAT_HITS.set(0);
        CHAT_MODE.set("FEEDBACK_SCORE");
        long draftCountBefore = queryLong("SELECT COUNT(*) FROM agent_draft WHERE scene = 'SUBMISSION_FEEDBACK'");
        HttpResponse<byte[]> scoreSuggestion = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionAId + "\"}", Map.of());
        assertEquals(400410, json(scoreSuggestion).path("code").asInt());
        assertEquals(draftCountBefore, queryLong("SELECT COUNT(*) FROM agent_draft WHERE scene = 'SUBMISSION_FEEDBACK'"));

        assertEquals(1, CHAT_HITS.get());
        CHAT_HITS.set(0);
        CHAT_MODE.set("FEEDBACK_MISSING");
        HttpResponse<byte[]> stillMissing = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionAId + "\"}", Map.of());
        assertEquals(400410, json(stillMissing).path("code").asInt());
        assertEquals(2, CHAT_HITS.get());
        assertEquals(draftCountBefore, queryLong("SELECT COUNT(*) FROM agent_draft WHERE scene = 'SUBMISSION_FEEDBACK'"));
        assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));

        // Insufficient evidence on feedback generation uses feedback-specific copy (D-M4-03).
        CHAT_MODE.set("INSUFFICIENT");
        HttpResponse<byte[]> feedbackRefused = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionAId + "\"}", Map.of());
        JsonNode feedbackRefusedJson = json(feedbackRefused);
        assertEquals(400409, feedbackRefusedJson.path("code").asInt());
        assertTrue(feedbackRefusedJson.path("msg").asText().contains("反馈草案"));
        assertFalse(feedbackRefusedJson.path("msg").asText().contains("任务草案"));
        assertEquals(draftCountBefore, queryLong("SELECT COUNT(*) FROM agent_draft WHERE scene = 'SUBMISSION_FEEDBACK'"));

        // Regenerate flow invalidates old draft and creates a fresh one for same target.
        CHAT_MODE.set("FEEDBACK_NORMAL");
        HttpResponse<byte[]> regenSeed = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionAId + "\"}", Map.of());
        assertOk(regenSeed);
        String seedDraftId = json(regenSeed).path("data").path("id").asText();
        HttpResponse<byte[]> regenerated = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + seedDraftId + "/regenerate",
                null, Map.of());
        assertOk(regenerated);
        String activeDraftId = json(regenerated).path("data").path("id").asText();
        assertFalse(activeDraftId.equals(seedDraftId));
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id = " + seedDraftId));
        assertEquals("REGENERATED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + seedDraftId));

        // Confirm requires manual score; bounds rejected; publish writes evaluation + audits atomically.
        HttpResponse<byte[]> badScore = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + activeDraftId + "/confirm",
                "{\"score\":101,\"feedback\":\"越界\"}", Map.of());
        assertEquals(400, json(badScore).path("code").asInt());
        HttpResponse<byte[]> decimalScore = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + activeDraftId + "/confirm",
                "{\"score\":87.5,\"feedback\":\"非整数\"}", Map.of());
        assertEquals(400, json(decimalScore).path("code").asInt());
        assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));
        HttpResponse<byte[]> confirmed = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + activeDraftId + "/confirm",
                "{\"score\":87,\"feedback\":\"查漏补缺：请补充需求边界与异常流程。\"}", Map.of());
        assertOk(confirmed);
        JsonNode decision = json(confirmed).path("data");
        assertEquals("ACCEPTED", decision.path("status").asText());
        assertTrue(decision.path("modified").asBoolean());
        assertEquals(87, decision.path("evaluation").path("score").asInt());
        assertEquals(1, decision.path("evaluation").path("version").asInt());
        String evaluationId = decision.path("evaluationId").asText();
        assertEquals(1, queryLong("SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));
        assertEquals("ACCEPTED", queryString("SELECT status FROM agent_draft WHERE id = " + activeDraftId));
        assertEquals(1, queryLong("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_TASK_EVALUATION_PUBLISHED' "
                + "AND detail->>'evaluationId' = '" + evaluationId + "'"));
        assertEquals(1, queryLong("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AGENT_DRAFT_CONFIRMED' "
                + "AND detail->>'draftId' = '" + activeDraftId + "' AND detail->>'modified' = 'true'"));

        // Same-content retry returns same evaluation; different content conflict.
        HttpResponse<byte[]> replay = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + activeDraftId + "/confirm",
                "{\"score\":87,\"feedback\":\"查漏补缺：请补充需求边界与异常流程。\"}", Map.of());
        assertOk(replay);
        assertEquals(evaluationId, json(replay).path("data").path("evaluationId").asText());
        HttpResponse<byte[]> conflict = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + activeDraftId + "/confirm",
                "{\"score\":88,\"feedback\":\"不同内容\"}", Map.of());
        assertEquals(400405, json(conflict).path("code").asInt());
        assertEquals(1, queryLong("SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));

        // V13: only owner student sees published evaluation; other student remains null.
        JsonNode detailA = okData(send(studentAToken, MOBILE_ORIGIN, "GET",
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId, null, Map.of()));
        assertEquals(87, detailA.path("evaluation").path("score").asInt());
        assertEquals("查漏补缺：请补充需求边界与异常流程。", detailA.path("evaluation").path("feedback").asText());
        JsonNode detailB = okData(send(studentBToken, MOBILE_ORIGIN, "GET",
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId, null, Map.of()));
        assertTrue(detailB.path("evaluation").isNull());

        // Revoked source before confirm invalidates draft and writes no evaluation.
        HttpResponse<byte[]> draftBResp = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionBId + "\"}", Map.of());
        assertOk(draftBResp);
        String draftBId = json(draftBResp).path("data").path("id").asText();
        grantVisibility(teacherToken, courseId, materialId, "TEACHER_ONLY");
        HttpResponse<byte[]> revokedConfirm = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + draftBId + "/confirm",
                "{\"score\":80,\"feedback\":\"来源已撤权\"}", Map.of());
        assertEquals(400402, json(revokedConfirm).path("code").asInt());
        assertEquals("SOURCE_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + draftBId));
        assertEquals(1, queryLong("SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));
        assertEquals(2, queryLong("SELECT COUNT(*) FROM course_task_submission WHERE task_id = " + taskId));

        // Confirm audit failure rolls back evaluation, draft decision and both audits atomically.
        grantVisibility(teacherToken, courseId, materialId, "ALL_COURSE");
        HttpResponse<byte[]> draftB2Resp = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionBId + "\"}", Map.of());
        assertOk(draftB2Resp);
        String draftB2Id = json(draftB2Resp).path("data").path("id").asText();
        try {
            exec("CREATE OR REPLACE FUNCTION test_fail_feedback_audit() RETURNS trigger AS $$ "
                    + "BEGIN IF NEW.event_type = 'AGENT_DRAFT_CONFIRMED' THEN "
                    + "RAISE EXCEPTION 'injected feedback audit failure'; END IF; RETURN NEW; END; $$ LANGUAGE plpgsql");
            exec("CREATE TRIGGER trg_test_fail_feedback_audit BEFORE INSERT ON sys_audit_log "
                    + "FOR EACH ROW EXECUTE FUNCTION test_fail_feedback_audit()");
            HttpResponse<byte[]> failedConfirm = send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + draftB2Id + "/confirm",
                    "{\"score\":78,\"feedback\":\"审计失败应回滚\"}", Map.of());
            assertEquals(503, failedConfirm.statusCode(),
                    new String(failedConfirm.body(), StandardCharsets.UTF_8));
            assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id = " + draftB2Id));
            assertEquals(1, queryLong("SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));
            assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId
                    + " AND student_id = (SELECT student_id FROM course_task_submission WHERE id = " + submissionBId + ")"));
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_test_fail_feedback_audit ON sys_audit_log");
            exec("DROP FUNCTION IF EXISTS test_fail_feedback_audit()");
        }

        // Cross-course / non-owner / missing permission are rejected.
        assertEquals(403, send(login(WEB_ORIGIN, "fb_collab", "/api/web/auth/login"), WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + activeDraftId + "/confirm",
                "{\"score\":87,\"feedback\":\"他人草案\"}", Map.of()).statusCode());
        assertEquals(403, send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + otherCourse + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionAId + "\"}", Map.of()).statusCode());
        try {
            exec("DELETE FROM sys_role_permission rp USING sys_role r, sys_permission p "
                    + "WHERE rp.role_id = r.id AND rp.permission_id = p.id "
                    + "AND r.role_code = 'teacher' AND p.permission_code = 'course:agent:feedback:generate'");
            assertEquals(403, send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/feedback-generations",
                    "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionBId + "\"}", Map.of()).statusCode());
        } finally {
            exec("INSERT INTO sys_role_permission (role_id, permission_id) "
                    + "SELECT r.id, p.id FROM sys_role r, sys_permission p "
                    + "WHERE r.role_code = 'teacher' AND p.permission_code = 'course:agent:feedback:generate' "
                    + "ON CONFLICT DO NOTHING");
        }
        // V28: course switch disabled blocks SUBMISSION_FEEDBACK generation and pending confirmation.
        grantVisibility(teacherToken, courseId, materialId, "ALL_COURSE");
        CHAT_MODE.set("FEEDBACK_NORMAL");
        HttpResponse<byte[]> pendingFeedbackResp = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionBId + "\"}", Map.of());
        assertOk(pendingFeedbackResp);
        String pendingFeedbackId = json(pendingFeedbackResp).path("data").path("id").asText();
        exec("INSERT INTO course_ai_setting (course_id, agent_enabled) VALUES (" + courseId + ", FALSE) "
                + "ON CONFLICT (course_id) DO UPDATE SET agent_enabled = FALSE");
        assertEquals(400407, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionBId + "\"}", Map.of())).path("code").asInt());
        assertEquals(400407, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + pendingFeedbackId + "/confirm",
                "{\"score\":70,\"feedback\":\"停用期间不可采纳\"}", Map.of())).path("code").asInt());
        assertEquals(400407, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + pendingFeedbackId + "/regenerate",
                null, Map.of())).path("code").asInt());
        assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id = " + pendingFeedbackId));
        exec("UPDATE course_ai_setting SET agent_enabled = TRUE WHERE course_id = " + courseId);
        assertOk(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/feedback-drafts/" + pendingFeedbackId + "/reject", null, Map.of()));

        // Manual grading path remains available even if AI source revoked.
        HttpResponse<byte[]> manualPublish = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/submissions/" + submissionBId + "/evaluations",
                "{\"score\":76,\"feedback\":\"教师手写反馈\"}", Map.of());
        assertOk(manualPublish);
        assertEquals(2, queryLong("SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));
        assertTrue(teacherId > 0);
    }

    @Test
    void confirmationInvalidationSecurityRetryAndRollback() throws Exception {
        seedUser("ag_admin2", "Admin", "admin", "admin");
        long teacherId = seedUser("ag_teacher2", "Teacher", "teacher", "teacher");
        long collabTeacherId = seedUser("ag_teacher2b", "Collab", "teacher", "teacher");
        long outsiderTeacherId = seedUser("ag_outsider_t", "Outsider", "teacher", "teacher");
        long studentId = seedUser("ag_student2", "Student", "student", "student");
        String adminToken = login(WEB_ORIGIN, "ag_admin2", "/api/web/auth/login");
        String teacherToken = login(WEB_ORIGIN, "ag_teacher2", "/api/web/auth/login");
        String collabTeacherToken = login(WEB_ORIGIN, "ag_teacher2b", "/api/web/auth/login");
        String outsiderTeacherToken = login(WEB_ORIGIN, "ag_outsider_t", "/api/web/auth/login");
        String studentToken = login(MOBILE_ORIGIN, "ag_student2", "/api/mobile/auth/login");
        configureEmbeddingModel(adminToken, "ag-embed2", "embed-b");
        configureChatModel(adminToken, "ag-chat2", "chat-b");

        long courseId = createOpenCourse(teacherToken, "Confirm Course", "Class 1", studentId);
        insertTeacherMember(courseId, collabTeacherId);
        long otherCourse = createOpenCourse(teacherToken, "Other Confirm", "Class 2", studentId);
        long pointId = createPoint(teacherToken, courseId, "知识点甲");
        long otherPointId = createPoint(teacherToken, otherCourse, "知识点乙");
        long materialId = Long.parseLong(uploadMaterial(teacherToken, courseId, "资料甲", "m.txt",
                "PUBLIC_EVIDENCE 数据流图与用例建模。", "ag2-up-1"));
        linkKnowledgePoint(teacherToken, courseId, materialId, pointId);
        grantVisibility(teacherToken, courseId, materialId, "ALL_COURSE");
        indexNextJob();

        // Input validation and access control (V03/V05).
        assertEquals(400, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"\",\"requirement\":\"x\"}", Map.of())).path("code").asInt());
        assertEquals(400, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"  \"}", Map.of())).path("code").asInt());
        assertEquals(400, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"x\",\"courseId\":\"10\"}", Map.of()))
                .path("code").asInt());
        HttpResponse<byte[]> crossPoint = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + otherPointId + "\",\"requirement\":\"x\"}", Map.of());
        assertEquals(403, crossPoint.statusCode());
        assertTrue(queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_ACCESS_DENIED' "
                + "AND actor_user_id = " + teacherId + " AND detail->>'courseId' = '" + courseId + "'") >= 1);
        assertEquals(403, send(outsiderTeacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"x\"}", Map.of()).statusCode());
        assertEquals(403, send(studentToken, MOBILE_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"x\"}", Map.of()).statusCode());
        assertEquals(403, send(adminToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"x\"}", Map.of()).statusCode());
        try {
            exec("DELETE FROM sys_role_permission rp USING sys_role r, sys_permission p "
                    + "WHERE rp.role_id = r.id AND rp.permission_id = p.id "
                    + "AND r.role_code = 'teacher' AND p.permission_code = 'course:agent:task:generate'");
            assertEquals(403, send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/task-generations",
                    "{\"pointId\":\"" + pointId + "\",\"requirement\":\"x\"}", Map.of()).statusCode());
        } finally {
            exec("INSERT INTO sys_role_permission (role_id, permission_id) "
                    + "SELECT r.id, p.id FROM sys_role r, sys_permission p "
                    + "WHERE r.role_code = 'teacher' AND p.permission_code = 'course:agent:task:generate' "
                    + "ON CONFLICT DO NOTHING");
        }

        // Reject then confirm cannot take effect; repeat reject is idempotent.
        String rejectDraftId = generateDraft(teacherToken, courseId, pointId, "拒绝测试");
        HttpResponse<byte[]> rejected = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + rejectDraftId + "/reject", null, Map.of());
        assertOk(rejected);
        assertEquals("REJECTED", json(rejected).path("data").path("status").asText());
        HttpResponse<byte[]> rejectReplay = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + rejectDraftId + "/reject", null, Map.of());
        assertOk(rejectReplay);
        assertEquals("REJECTED", json(rejectReplay).path("data").path("status").asText());
        HttpResponse<byte[]> confirmRejected = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + rejectDraftId + "/confirm",
                "{\"title\":\"需求分析预习任务\",\"instructions\":\"阅读本课资料并总结需求分析步骤\"}", Map.of());
        assertEquals(400405, json(confirmRejected).path("code").asInt());
        assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task"));

        // Regenerate invalidates old draft; expired draft is invalidated on confirm.
        String oldDraftId = generateDraft(teacherToken, courseId, pointId, "重新生成测试");
        HttpResponse<byte[]> regenerated = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + oldDraftId + "/regenerate", null, Map.of());
        assertOk(regenerated);
        String newDraftId = json(regenerated).path("data").path("id").asText();
        assertTrue(!newDraftId.equals(oldDraftId));
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id = " + oldDraftId));
        assertEquals("REGENERATED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + oldDraftId));
        assertEquals(400402, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + oldDraftId + "/confirm",
                "{\"title\":\"t\",\"instructions\":\"i\"}", Map.of())).path("code").asInt());
        exec("UPDATE agent_draft SET create_time = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '2 days', "
                + "expires_at = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '1 day' WHERE id = " + newDraftId);
        HttpResponse<byte[]> expired = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + newDraftId + "/confirm",
                "{\"title\":\"t\",\"instructions\":\"i\"}", Map.of());
        assertEquals(400404, json(expired).path("code").asInt());
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id = " + newDraftId));
        assertEquals("EXPIRED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + newDraftId));

        // Material revoke (even if restored) invalidates old draft; version change also blocks.
        String revokeDraftId = generateDraft(teacherToken, courseId, pointId, "资料撤权测试");
        grantVisibility(teacherToken, courseId, materialId, "TEACHER_ONLY");
        HttpResponse<byte[]> revoked = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + revokeDraftId + "/confirm",
                "{\"title\":\"t\",\"instructions\":\"i\"}", Map.of());
        assertEquals(400402, json(revoked).path("code").asInt());
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id = " + revokeDraftId));
        assertEquals("SOURCE_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + revokeDraftId));
        grantVisibility(teacherToken, courseId, materialId, "ALL_COURSE");
        assertEquals(400402, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + revokeDraftId + "/confirm",
                "{\"title\":\"t\",\"instructions\":\"i\"}", Map.of())).path("code").asInt());

        // Member leave blocks confirm; rejoin with new joined_at invalidates old draft.
        String leaveDraftId = generateDraft(teacherToken, courseId, pointId, "退课测试");
        exec("UPDATE course_member SET member_status = 'LEFT', ended_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC' "
                + "WHERE course_id = " + courseId + " AND user_id = " + teacherId);
        assertEquals(403, send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + leaveDraftId + "/confirm",
                "{\"title\":\"t\",\"instructions\":\"i\"}", Map.of()).statusCode());
        exec("UPDATE course_member SET member_status = 'ACTIVE', ended_at = NULL, "
                + "joined_at = joined_at + INTERVAL '1 second' "
                + "WHERE course_id = " + courseId + " AND user_id = " + teacherId);
        HttpResponse<byte[]> rejoined = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + leaveDraftId + "/confirm",
                "{\"title\":\"t\",\"instructions\":\"i\"}", Map.of());
        assertEquals(400402, json(rejoined).path("code").asInt());
        assertEquals("MEMBER_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + leaveDraftId));

        // Concurrent same-content confirms create exactly one task; retry is idempotent.
        String concurrentDraftId = generateDraft(teacherToken, courseId, pointId, "并发确认测试");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        String confirmBody = "{\"title\":\"并发标题\",\"instructions\":\"并发说明\"}";
        List<Future<HttpResponse<byte[]>>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return send(teacherToken, WEB_ORIGIN, "POST",
                        "/api/web/courses/" + courseId + "/agent/drafts/" + concurrentDraftId + "/confirm",
                        confirmBody, Map.of());
            }));
        }
        start.countDown();
        String firstTaskId = null;
        for (Future<HttpResponse<byte[]>> future : futures) {
            HttpResponse<byte[]> resp = future.get(15, TimeUnit.SECONDS);
            assertOk(resp);
            String tid = json(resp).path("data").path("taskId").asText();
            if (firstTaskId == null) {
                firstTaskId = tid;
            } else {
                assertEquals(firstTaskId, tid);
            }
        }
        pool.shutdownNow();
        assertEquals(1, queryLong("SELECT COUNT(*) FROM course_task WHERE create_idempotency_key = 'agent-draft-"
                + concurrentDraftId + "'"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_draft WHERE id = " + concurrentDraftId
                + " AND status = 'ACCEPTED'"));

        // Concurrent confirm vs reject yields one terminal state and at most one task.
        String raceDraftId = generateDraft(teacherToken, courseId, pointId, "并发拒绝测试");
        ExecutorService racePool = Executors.newFixedThreadPool(2);
        CountDownLatch raceStart = new CountDownLatch(1);
        Future<HttpResponse<byte[]>> confirmRace = racePool.submit(() -> {
            raceStart.await();
            return send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/drafts/" + raceDraftId + "/confirm",
                    "{\"title\":\"竞态标题\",\"instructions\":\"竞态说明\"}", Map.of());
        });
        Future<HttpResponse<byte[]>> rejectRace = racePool.submit(() -> {
            raceStart.await();
            return send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/drafts/" + raceDraftId + "/reject", null, Map.of());
        });
        raceStart.countDown();
        HttpResponse<byte[]> confirmResp = confirmRace.get(15, TimeUnit.SECONDS);
        HttpResponse<byte[]> rejectResp = rejectRace.get(15, TimeUnit.SECONDS);
        racePool.shutdownNow();
        JsonNode confirmJson = json(confirmResp);
        JsonNode rejectJson = json(rejectResp);
        boolean confirmOk = confirmJson.path("code").asInt() == 0;
        boolean rejectOk = rejectJson.path("code").asInt() == 0;
        assertTrue(confirmOk ^ rejectOk);
        String raceStatus = queryString("SELECT status FROM agent_draft WHERE id = " + raceDraftId);
        assertTrue("ACCEPTED".equals(raceStatus) || "REJECTED".equals(raceStatus));
        long tasksForRace = queryLong("SELECT COUNT(*) FROM course_task WHERE create_idempotency_key = 'agent-draft-"
                + raceDraftId + "'");
        assertEquals("ACCEPTED".equals(raceStatus) ? 1L : 0L, tasksForRace);

        // Transaction failure rolls back draft decision and task creation.
        String rollbackDraftId = generateDraft(teacherToken, courseId, pointId, "回滚测试");
        try {
            exec("CREATE OR REPLACE FUNCTION test_fail_agent_audit() RETURNS trigger AS $$ "
                    + "BEGIN IF NEW.event_type = 'AGENT_DRAFT_CONFIRMED' THEN "
                    + "RAISE EXCEPTION 'injected audit failure'; END IF; RETURN NEW; END; $$ LANGUAGE plpgsql");
            exec("CREATE TRIGGER trg_test_fail_agent_audit BEFORE INSERT ON sys_audit_log "
                    + "FOR EACH ROW EXECUTE FUNCTION test_fail_agent_audit()");
            HttpResponse<byte[]> failedConfirm = send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/drafts/" + rollbackDraftId + "/confirm",
                    "{\"title\":\"回滚标题\",\"instructions\":\"回滚说明\"}", Map.of());
            assertEquals(503, failedConfirm.statusCode());
            assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id = " + rollbackDraftId));
            assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task WHERE create_idempotency_key = 'agent-draft-"
                    + rollbackDraftId + "'"));
            assertEquals(0, queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AGENT_DRAFT_CONFIRMED' "
                    + "AND detail->>'draftId' = '" + rollbackDraftId + "'"));
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_test_fail_agent_audit ON sys_audit_log");
            exec("DROP FUNCTION IF EXISTS test_fail_agent_audit()");
        }
        assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task WHERE create_idempotency_key = 'agent-draft-"
                + rollbackDraftId + "'"));

        // updateAccepted=0 defense path rolls back the already-inserted task.
        String suppressDraftId = generateDraft(teacherToken, courseId, pointId, "更新失败回滚测试");
        try {
            exec("CREATE OR REPLACE FUNCTION test_suppress_agent_accept() RETURNS trigger AS $$ "
                    + "BEGIN IF NEW.status = 'ACCEPTED' THEN RETURN NULL; END IF; RETURN NEW; END; $$ LANGUAGE plpgsql");
            exec("CREATE TRIGGER trg_test_suppress_agent_accept BEFORE UPDATE ON agent_draft "
                    + "FOR EACH ROW EXECUTE FUNCTION test_suppress_agent_accept()");
            HttpResponse<byte[]> suppressed = send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/drafts/" + suppressDraftId + "/confirm",
                    "{\"title\":\"更新失败标题\",\"instructions\":\"更新失败说明\"}", Map.of());
            assertEquals(400403, json(suppressed).path("code").asInt());
            assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id = " + suppressDraftId));
            assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task WHERE create_idempotency_key = 'agent-draft-"
                    + suppressDraftId + "'"));
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_test_suppress_agent_accept ON agent_draft");
            exec("DROP FUNCTION IF EXISTS test_suppress_agent_accept()");
        }

        // Owner mismatch, forged cross-course draft path, missing task:create permission and session revocation.
        String ownerDraftId = generateDraft(teacherToken, courseId, pointId, "归属校验测试");
        assertEquals(403, send(collabTeacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + ownerDraftId + "/confirm",
                "{\"title\":\"越权\",\"instructions\":\"越权\"}", Map.of()).statusCode());
        assertEquals(403, send(collabTeacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + ownerDraftId + "/reject", null,
                Map.of()).statusCode());
        assertEquals(403, send(collabTeacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + ownerDraftId + "/regenerate", null,
                Map.of()).statusCode());
        assertTrue(queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_ACCESS_DENIED' "
                + "AND actor_user_id = " + collabTeacherId + " AND reason_code = 'AGENT_DRAFT_OWNER_MISMATCH'") >= 3);
        assertEquals(403, send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + otherCourse + "/agent/drafts/" + ownerDraftId + "/confirm",
                "{\"title\":\"伪造课程\",\"instructions\":\"伪造课程\"}", Map.of()).statusCode());

        String permDraftId = generateDraft(teacherToken, courseId, pointId, "确认权限测试");
        try {
            exec("DELETE FROM sys_role_permission rp USING sys_role r, sys_permission p "
                    + "WHERE rp.role_id = r.id AND rp.permission_id = p.id "
                    + "AND r.role_code = 'teacher' AND p.permission_code = 'course:task:create'");
            assertEquals(403, send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/drafts/" + permDraftId + "/confirm",
                    "{\"title\":\"缺任务权限\",\"instructions\":\"缺任务权限\"}", Map.of()).statusCode());
        } finally {
            exec("INSERT INTO sys_role_permission (role_id, permission_id) "
                    + "SELECT r.id, p.id FROM sys_role r, sys_permission p "
                    + "WHERE r.role_code = 'teacher' AND p.permission_code = 'course:task:create' "
                    + "ON CONFLICT DO NOTHING");
        }
        assertOk(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + permDraftId + "/confirm",
                "{\"title\":\"恢复权限后确认\",\"instructions\":\"恢复权限后说明\"}", Map.of()));

        // New generation invalidates older pending candidates for the same user/course/scene.
        String oldPendingId = generateDraft(teacherToken, courseId, pointId, "旧候选");
        String newPendingId = generateDraft(teacherToken, courseId, pointId, "新候选");
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id = " + oldPendingId));
        assertEquals("REGENERATED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + oldPendingId));
        assertEquals(400402, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + oldPendingId + "/confirm",
                "{\"title\":\"旧候选\",\"instructions\":\"旧候选\"}", Map.of())).path("code").asInt());
        assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id = " + newPendingId));

        // Expired pending drafts become INVALIDATED on reject/regenerate with accurate reason.
        String expiredRejectId = generateDraft(teacherToken, courseId, pointId, "过期拒绝测试");
        exec("UPDATE agent_draft SET create_time = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '2 days', "
                + "expires_at = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '1 day' WHERE id = " + expiredRejectId);
        HttpResponse<byte[]> expiredReject = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + expiredRejectId + "/reject", null, Map.of());
        assertEquals(400404, json(expiredReject).path("code").asInt());
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id = " + expiredRejectId));
        assertEquals("EXPIRED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + expiredRejectId));
        String expiredRegenerateId = generateDraft(teacherToken, courseId, pointId, "过期重新生成测试");
        exec("UPDATE agent_draft SET create_time = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '2 days', "
                + "expires_at = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '1 day' WHERE id = " + expiredRegenerateId);
        assertOk(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + expiredRegenerateId + "/regenerate", null, Map.of()));
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id = " + expiredRegenerateId));
        assertEquals("EXPIRED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + expiredRegenerateId));

        // Point version change and material unlink invalidate old drafts.
        String pointChangedId = generateDraft(teacherToken, courseId, pointId, "知识点版本变化测试");
        exec("UPDATE knowledge_point SET version = version + 1 WHERE id = " + pointId);
        assertEquals(400402, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + pointChangedId + "/confirm",
                "{\"title\":\"点变化\",\"instructions\":\"点变化\"}", Map.of())).path("code").asInt());
        assertEquals("POINT_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + pointChangedId));

        String unlinkDraftId = generateDraft(teacherToken, courseId, pointId, "资料解绑测试");
        exec("DELETE FROM course_material_knowledge_point WHERE course_id = " + courseId
                + " AND material_id = " + materialId + " AND knowledge_point_id = " + pointId);
        assertEquals(400402, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + unlinkDraftId + "/confirm",
                "{\"title\":\"解绑\",\"instructions\":\"解绑\"}", Map.of())).path("code").asInt());
        assertEquals("SOURCE_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + unlinkDraftId));
        exec("INSERT INTO course_material_knowledge_point (course_id, material_id, knowledge_point_id) "
                + "VALUES (" + courseId + ", " + materialId + ", " + pointId + ") ON CONFLICT DO NOTHING");

        // Revoked session cannot confirm.
        String revokedToken = login(WEB_ORIGIN, "ag_teacher2", "/api/web/auth/login");
        String sessionDraftId = generateDraft(revokedToken, courseId, pointId, "会话撤销测试");
        exec("UPDATE sys_session SET revoked_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC', revoke_reason = 'TEST' "
                + "WHERE id = (SELECT MAX(id) FROM sys_session WHERE user_id = " + teacherId + ")");
        assertEquals(401, send(revokedToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + sessionDraftId + "/confirm",
                "{\"title\":\"撤销\",\"instructions\":\"撤销\"}", Map.of()).statusCode());

        // Material current-version switch invalidates old draft (run last because index is no longer ready).
        String versionDraftId = generateDraft(teacherToken, courseId, pointId, "资料换版测试");
        long oldVersionId = queryLong("SELECT current_version_id FROM course_material WHERE id = " + materialId);
        exec("UPDATE course_material_version SET state = 'HISTORY' WHERE id = " + oldVersionId);
        exec("INSERT INTO course_material_version (course_id, material_id, file_id, version_no, original_file_name, "
                + "state, index_status, hidden_content_status) SELECT course_id, material_id, file_id, "
                + "(SELECT MAX(version_no) + 1 FROM course_material_version WHERE material_id = " + materialId
                + "), original_file_name, 'CURRENT', 'READY', 'CLEAR' FROM course_material_version WHERE id = " + oldVersionId);
        long newVersionId = queryLong("SELECT id FROM course_material_version WHERE material_id = " + materialId
                + " AND state = 'CURRENT'");
        exec("UPDATE course_material SET current_version_id = " + newVersionId
                + ", version = version + 1 WHERE id = " + materialId);
        assertEquals(400402, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + versionDraftId + "/confirm",
                "{\"title\":\"换版\",\"instructions\":\"换版\"}", Map.of())).path("code").asInt());
        assertEquals("SOURCE_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id = " + versionDraftId));
        assertNotNull(outsiderTeacherId);
    }

    @Test
    void toolSecurityOutputValidationRuntimeProtectionAndManualPath() throws Exception {
        seedUser("ag_admin3", "Admin", "admin", "admin");
        long teacherId = seedUser("ag_teacher3", "Teacher", "teacher", "teacher");
        long studentId = seedUser("ag_student3", "Student", "student", "student");
        String adminToken = login(WEB_ORIGIN, "ag_admin3", "/api/web/auth/login");
        String teacherToken = login(WEB_ORIGIN, "ag_teacher3", "/api/web/auth/login");
        configureEmbeddingModel(adminToken, "ag-embed3", "embed-c");
        configureChatModel(adminToken, "ag-chat3", "chat-c");
        long courseId = createOpenCourse(teacherToken, "Runtime Course", "Class 1", studentId);
        long pointId = createPoint(teacherToken, courseId, "知识点丙");
        long materialId = Long.parseLong(uploadMaterial(teacherToken, courseId, "公开资料", "pub.txt",
                "PUBLIC_EVIDENCE 运行时保护测试内容。", "ag3-up-1"));
        linkKnowledgePoint(teacherToken, courseId, materialId, pointId);
        grantVisibility(teacherToken, courseId, materialId, "ALL_COURSE");
        indexNextJob();

        // V02: only teacher-only material available -> refuse without draft or QA turns.
        long onlyTeacherCourse = createOpenCourse(teacherToken, "Teacher Only Course", "Class 2", studentId);
        long onlyTeacherPoint = createPoint(teacherToken, onlyTeacherCourse, "仅教师点");
        long onlyTeacherMaterial = Long.parseLong(uploadMaterial(teacherToken, onlyTeacherCourse, "仅教师资料",
                "t.txt", "TEACHER_ONLY_SECRET 不可给学生。", "ag3-up-t"));
        linkKnowledgePoint(teacherToken, onlyTeacherCourse, onlyTeacherMaterial, onlyTeacherPoint);
        indexNextJob();
        CHAT_HITS.set(0);
        HttpResponse<byte[]> refusedNoMaterial = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + onlyTeacherCourse + "/agent/task-generations",
                "{\"pointId\":\"" + onlyTeacherPoint + "\",\"requirement\":\"REQ_NO_MATERIAL\"}", Map.of());
        assertEquals(400409, json(refusedNoMaterial).path("code").asInt());
        assertEquals(0, CHAT_HITS.get());
        assertEquals(0, queryLong("SELECT COUNT(*) FROM agent_draft WHERE course_id = " + onlyTeacherCourse));
        assertEquals("REFUSED", queryString("SELECT status FROM agent_run WHERE course_id = " + onlyTeacherCourse));
        assertEquals("INSUFFICIENT_EVIDENCE",
                queryString("SELECT failure_code FROM agent_run WHERE course_id = " + onlyTeacherCourse));
        assertEquals(0, queryLong("SELECT COUNT(*) FROM rag_qa_turn"));

        // V05: invalid model output and invalid citation do not write drafts/tasks.
        CHAT_MODE.set("INVALID");
        HttpResponse<byte[]> invalidOut = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_INVALID\"}", Map.of());
        assertEquals(400410, json(invalidOut).path("code").asInt());
        CHAT_MODE.set("BAD_CITATION");
        HttpResponse<byte[]> badCitation = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_BAD_CITATION\"}", Map.of());
        assertEquals(400410, json(badCitation).path("code").asInt());
        CHAT_MODE.set("INSUFFICIENT");
        HttpResponse<byte[]> modelRefuse = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_REFUSE\"}", Map.of());
        assertEquals(400409, json(modelRefuse).path("code").asInt());
        assertEquals(0, queryLong("SELECT COUNT(*) FROM agent_draft WHERE course_id = " + courseId));
        assertEquals(0, queryLong("SELECT COUNT(*) FROM course_task"));

        // V04/V05: multi-step readonly tool call succeeds and is recorded.
        CHAT_MODE.set("TOOL_ONCE");
        CHAT_HITS.set(0);
        HttpResponse<byte[]> multiStep = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_TOOL_ONCE\"}", Map.of());
        assertOk(multiStep);
        assertEquals("PENDING", json(multiStep).path("data").path("status").asText());
        String multiRunId = queryString("SELECT CAST(id AS VARCHAR) FROM agent_run WHERE course_id = " + courseId
                + " AND status = 'SUCCEEDED' ORDER BY id DESC LIMIT 1");
        assertEquals(2, queryInt("SELECT model_calls FROM agent_run WHERE id = " + multiRunId));
        assertEquals(1, queryInt("SELECT tool_calls FROM agent_run WHERE id = " + multiRunId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_tool_call WHERE run_id = " + multiRunId
                + " AND tool_name = 'COURSE_EVIDENCE_SEARCH' AND status = 'OK'"));

        // Malicious/unknown tool and extra arguments are denied and recorded, no draft.
        CHAT_MODE.set("MALICIOUS_TOOL");
        HttpResponse<byte[]> maliciousTool = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_MALICIOUS_TOOL\"}", Map.of());
        assertEquals(400411, json(maliciousTool).path("code").asInt());
        CHAT_MODE.set("MALICIOUS_ARG");
        HttpResponse<byte[]> maliciousArg = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_MALICIOUS_ARG\"}", Map.of());
        assertEquals(400411, json(maliciousArg).path("code").asInt());
        CHAT_MODE.set("TOOL_LIMIT");
        CHAT_HITS.set(0);
        HttpResponse<byte[]> toolLimit = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_TOOL_LIMIT\"}", Map.of());
        assertEquals(400412, json(toolLimit).path("code").asInt());
        assertEquals(4, CHAT_HITS.get());
        assertEquals(4, queryInt("SELECT COUNT(*) FROM agent_tool_call WHERE tool_name = 'COURSE_EVIDENCE_SEARCH' "
                + "AND status = 'OK' AND failure_code IS NULL"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_tool_call WHERE status = 'DENIED' "
                + "AND failure_code = 'TOOL_LIMIT'"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_tool_call WHERE status = 'DENIED' "
                + "AND failure_code = 'TOOL_NOT_ALLOWED' AND tool_name = 'UNKNOWN'"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_tool_call WHERE status = 'DENIED' "
                + "AND failure_code = 'TOOL_ARGUMENTS_INVALID'"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM agent_draft WHERE course_id = " + courseId
                + " AND original_title = 't'"));

        // V08: course switch disabled blocks generation and confirmation; manual task path still works.
        exec("INSERT INTO course_ai_setting (course_id, agent_enabled) VALUES (" + courseId + ", FALSE) "
                + "ON CONFLICT (course_id) DO UPDATE SET agent_enabled = FALSE");
        CHAT_MODE.set("NORMAL");
        HttpResponse<byte[]> switchDisabled = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_SWITCH_OFF\"}", Map.of());
        assertEquals(400407, json(switchDisabled).path("code").asInt());
        assertEquals("COURSE_DISABLED", queryString("SELECT failure_code FROM agent_run "
                + "WHERE course_id = " + courseId + " ORDER BY id DESC LIMIT 1"));
        assertOk(send(teacherToken, WEB_ORIGIN, "POST", "/api/web/courses/" + courseId + "/tasks",
                "{\"title\":\"手动草稿仍可用\",\"pointIds\":[\"" + pointId + "\"]}", Map.of()));
        exec("UPDATE course_ai_setting SET agent_enabled = TRUE WHERE course_id = " + courseId);

        // Draft generated while enabled; disabling blocks confirm without invalidating, re-enabling allows confirm.
        String switchDraftId = generateDraft(teacherToken, courseId, pointId, "开关确认测试");
        exec("UPDATE course_ai_setting SET agent_enabled = FALSE WHERE course_id = " + courseId);
        HttpResponse<byte[]> confirmDisabled = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + switchDraftId + "/confirm",
                "{\"title\":\"开关标题\",\"instructions\":\"开关说明\"}", Map.of());
        assertEquals(400407, json(confirmDisabled).path("code").asInt());
        assertEquals(400407, json(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + switchDraftId + "/regenerate",
                null, Map.of())).path("code").asInt());
        assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id = " + switchDraftId));
        exec("UPDATE course_ai_setting SET agent_enabled = TRUE WHERE course_id = " + courseId);
        assertOk(send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/drafts/" + switchDraftId + "/confirm",
                "{\"title\":\"开关标题\",\"instructions\":\"开关说明\"}", Map.of()));

        // Model globally disabled -> explicit error, masked run log.
        exec("UPDATE ai_runtime_control SET global_disabled = TRUE, "
                + "disabled_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC', disabled_by = " + teacherId
                + ", version = version + 1 WHERE id = 1");
        try {
            HttpResponse<byte[]> modelOff = send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/task-generations",
                    "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_MODEL_OFF\"}", Map.of());
            assertEquals(400408, json(modelOff).path("code").asInt());
            assertEquals("MODEL_UNAVAILABLE", queryString("SELECT failure_code FROM agent_run "
                    + "WHERE course_id = " + courseId + " ORDER BY id DESC LIMIT 1"));
        } finally {
            exec("UPDATE ai_runtime_control SET global_disabled = FALSE, disabled_at = NULL, "
                    + "disabled_by = NULL, version = version + 1 WHERE id = 1");
        }

        // Mid-run course switch disable blocks late result before draft persistence.
        ExecutorService switchPool = Executors.newSingleThreadExecutor();
        try {
            CountDownLatch switchArrived = new CountDownLatch(1);
            CountDownLatch switchRelease = new CountDownLatch(1);
            CHAT_MODE.set("SLOW");
            CHAT_ARRIVED.set(switchArrived);
            CHAT_RELEASE.set(switchRelease);
            long draftsBefore = queryLong("SELECT COUNT(*) FROM agent_draft WHERE course_id = " + courseId);
            Future<HttpResponse<byte[]>> inFlight = switchPool.submit(() -> send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/task-generations",
                    "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_MID_SWITCH\"}", Map.of()));
            assertTrue(switchArrived.await(10, TimeUnit.SECONDS));
            exec("INSERT INTO course_ai_setting (course_id, agent_enabled) VALUES (" + courseId + ", FALSE) "
                    + "ON CONFLICT (course_id) DO UPDATE SET agent_enabled = FALSE");
            switchRelease.countDown();
            HttpResponse<byte[]> midSwitch = inFlight.get(15, TimeUnit.SECONDS);
            assertEquals(400407, json(midSwitch).path("code").asInt());
            assertEquals("COURSE_DISABLED", queryString("SELECT failure_code FROM agent_run "
                    + "WHERE course_id = " + courseId + " ORDER BY id DESC LIMIT 1"));
            assertEquals(draftsBefore, queryLong("SELECT COUNT(*) FROM agent_draft WHERE course_id = " + courseId));
            exec("UPDATE course_ai_setting SET agent_enabled = TRUE WHERE course_id = " + courseId);
        } finally {
            switchPool.shutdownNow();
            CHAT_RELEASE.set(null);
            CHAT_MODE.set("NORMAL");
            exec("UPDATE course_ai_setting SET agent_enabled = TRUE WHERE course_id = " + courseId);
        }

        // Rate limit: third request within one minute returns HTTP 429 and records RATE_LIMITED.
        clearAgentRedisKeys();
        agentProperties.setPerUserPerMinute(2);
        try {
            assertOk(send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/task-generations",
                    "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_RL_1\"}", Map.of()));
            assertOk(send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/task-generations",
                    "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_RL_2\"}", Map.of()));
            HttpResponse<byte[]> limited = send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/task-generations",
                    "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_RL_3\"}", Map.of());
            assertEquals(429, limited.statusCode());
            assertEquals(429, json(limited).path("code").asInt());
            assertEquals("RATE_LIMITED", queryString("SELECT failure_code FROM agent_run "
                    + "WHERE course_id = " + courseId + " ORDER BY id DESC LIMIT 1"));
        } finally {
            agentProperties.setPerUserPerMinute(1000);
        }

        // Concurrency: second simultaneous request rejected 429; timeout cancels and records TIMEOUT.
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            CountDownLatch arrived = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            CHAT_MODE.set("SLOW");
            CHAT_ARRIVED.set(arrived);
            CHAT_RELEASE.set(release);
            CHAT_HITS.set(0);
            Future<HttpResponse<byte[]>> slow = pool.submit(() -> send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/task-generations",
                    "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_SLOW\"}", Map.of()));
            assertTrue(arrived.await(10, TimeUnit.SECONDS));
            HttpResponse<byte[]> concurrent = send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/task-generations",
                    "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_CONCURRENT\"}", Map.of());
            assertEquals(429, concurrent.statusCode());
            assertEquals(429, json(concurrent).path("code").asInt());
            assertEquals("CONCURRENT", queryString("SELECT failure_code FROM agent_run "
                    + "WHERE course_id = " + courseId + " ORDER BY id DESC LIMIT 1"));
            release.countDown();
            assertOk(slow.get(15, TimeUnit.SECONDS));
            CHAT_RELEASE.set(null);

            // Timeout
            agentProperties.setRunTimeout(Duration.ofMillis(400));
            arrived = new CountDownLatch(1);
            release = new CountDownLatch(1);
            CHAT_ARRIVED.set(arrived);
            CHAT_RELEASE.set(release);
            CHAT_MODE.set("SLOW");
            CHAT_HITS.set(0);
            Future<HttpResponse<byte[]>> timeoutFuture = pool.submit(() -> send(teacherToken, WEB_ORIGIN, "POST",
                    "/api/web/courses/" + courseId + "/agent/task-generations",
                    "{\"pointId\":\"" + pointId + "\",\"requirement\":\"REQ_TIMEOUT\"}", Map.of()));
            assertTrue(arrived.await(10, TimeUnit.SECONDS));
            HttpResponse<byte[]> timeoutResp = timeoutFuture.get(15, TimeUnit.SECONDS);
            assertEquals(400413, json(timeoutResp).path("code").asInt());
            assertEquals("TIMEOUT", queryString("SELECT failure_code FROM agent_run "
                    + "WHERE course_id = " + courseId + " ORDER BY id DESC LIMIT 1"));
            release.countDown();
            CHAT_RELEASE.set(null);
            agentProperties.setRunTimeout(Duration.ofSeconds(60));
            CHAT_MODE.set("NORMAL");
        } finally {
            pool.shutdownNow();
            CHAT_MODE.set("NORMAL");
            CHAT_RELEASE.set(null);
            agentProperties.setRunTimeout(Duration.ofSeconds(60));
        }

        // Masked run/tool logs contain no prompt, requirement text, snippets or secrets.
        assertEquals(0, queryInt("SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_name IN ('agent_run', 'agent_tool_call') "
                + "AND column_name IN ('prompt', 'requirement', 'snippet', 'query', 'content')"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM agent_run WHERE failure_code LIKE '%SECRET%'"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM agent_tool_call WHERE failure_code LIKE '%PUBLIC_EVIDENCE%'"));
        assertTrue(queryInt("SELECT COUNT(*) FROM agent_run WHERE course_id = " + courseId) >= 5);
        assertNotNull(teacherId);
    }

    // =====================================================================================
    // Helpers
    // =====================================================================================

    private void clearAgentRedisKeys() {
        RedissonClient redisson = TestRedisClientFactory.create();
        try {
            redisson.getKeys().deleteByPattern(REDIS_PREFIX + "agent:*");
        } finally {
            redisson.shutdown();
        }
    }

    private String generateDraft(String teacherToken, long courseId, long pointId, String requirement)
            throws Exception {
        CHAT_MODE.set("NORMAL");
        HttpResponse<byte[]> resp = send(teacherToken, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/agent/task-generations",
                "{\"pointId\":\"" + pointId + "\",\"requirement\":\"" + requirement + "\"}", Map.of());
        assertOk(resp);
        String id = json(resp).path("data").path("id").asText();
        assertFalse(id.isBlank());
        return id;
    }

    private long createCourse(String token, String name, String className) throws Exception {
        HttpResponse<byte[]> resp = send(token, WEB_ORIGIN, "POST", "/api/web/courses", """
                {"name":"%s","className":"%s","academicYear":2026,"term":"FIRST"}
                """.formatted(name, className), Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE));
        assertOk(resp);
        return json(resp).path("data").path("id").asLong();
    }

    private long createOpenCourse(String teacherToken, String name, String className, long studentId)
            throws Exception {
        long courseId = createCourse(teacherToken, name, className);
        insertStudentMember(courseId, studentId);
        assertOk(send(teacherToken, WEB_ORIGIN, "POST", "/api/web/courses/" + courseId + "/open",
                "{\"version\":1}", Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE)));
        return courseId;
    }

    private void insertStudentMember(long courseId, long userId) throws Exception {
        try (Connection conn = jdbc();
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                     VALUES (?, ?, 'STUDENT', 'ACTIVE', 'STUDENT_SINGLE_ADD')
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.executeUpdate();
        }
    }

    private void insertTeacherMember(long courseId, long userId) throws Exception {
        try (Connection conn = jdbc();
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                     VALUES (?, ?, 'TEACHER', 'ACTIVE', 'TEACHER_ADD')
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.executeUpdate();
        }
    }

    private long createPoint(String token, long courseId, String name) throws Exception {
        HttpResponse<byte[]> resp = send(token, WEB_ORIGIN, "POST",
                "/api/web/courses/" + courseId + "/knowledge-points", """
                        {"nodeType":"POINT","name":"%s","description":"desc","learningObjective":"obj",
                         "difficulty":"BASIC","estimatedMinutes":20,"isKeyPoint":true}
                        """.formatted(name), Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE,
                        "Idempotency-Key", "kp-" + UUID.randomUUID()));
        assertOk(resp);
        return json(resp).path("data").path("id").asLong();
    }

    private void linkKnowledgePoint(String token, long courseId, long materialId, long pointId) throws Exception {
        int expectedVersion = queryInt("SELECT version FROM course_material WHERE id = " + materialId);
        HttpResponse<byte[]> resp = send(token, WEB_ORIGIN, "PATCH",
                "/api/web/courses/" + courseId + "/materials/" + materialId,
                "{\"expectedVersion\":" + expectedVersion + ",\"knowledgePointIds\":[\"" + pointId + "\"]}",
                Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE));
        assertOk(resp);
    }

    private String uploadMaterial(String token, long courseId, String name, String fileName, String content,
                                  String idempotencyKey) throws Exception {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", name);
        fields.put("category", "COURSEWARE");
        HttpResponse<byte[]> upload = multipart(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials", fields,
                new FilePart(fileName, "text/plain", content.getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", idempotencyKey));
        assertOk(upload);
        return json(upload).path("data").path("materialId").asText();
    }

    private void grantVisibility(String token, long courseId, long materialId, String visibility) throws Exception {
        int expectedVersion = queryInt("SELECT version FROM course_material WHERE id = " + materialId);
        HttpResponse<byte[]> resp = send(token, WEB_ORIGIN, "PATCH",
                "/api/web/courses/" + courseId + "/materials/" + materialId,
                "{\"expectedVersion\":" + expectedVersion + ",\"visibility\":\"" + visibility + "\"}",
                Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE));
        assertOk(resp);
    }

    private void indexNextJob() {
        List<IndexJobClaimService.ClaimedJob> claimed = indexClaimService.claimAvailable("agent-test-worker", 1);
        assertEquals(1, claimed.size(), "expected one index job");
        assertEquals("SUCCEEDED", indexJobRunner.run(claimed.get(0).job(), claimed.get(0).leaseToken()));
    }

    private long configureEmbeddingModel(String adminToken, String name, String modelName) throws Exception {
        String body = """
                {"modelType":"EMBEDDING","name":"%s","provider":"OPENAI_COMPATIBLE","baseUrl":"%s",
                 "modelName":"%s","credentialAction":"REPLACE","apiKey":"%s","timeoutMs":5000,"maxRetries":0,
                 "dimensions":%d,"maxInputLength":512,"maxBatchSize":16,"outputDimensionsEnabled":false,
                 "inputProcessingVersion":"v1"}
                """.formatted(name, aiBaseUrl, modelName, SECRET, DIMENSIONS);
        JsonNode created = okData(send(adminToken, WEB_ORIGIN, "POST", "/api/web/system/ai-models",
                body, Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE)));
        long configId = created.path("id").asLong();
        okData(send(adminToken, WEB_ORIGIN, "POST",
                "/api/web/system/ai-models/" + configId + "/versions/1/test",
                "{}", Map.of("Idempotency-Key", name + "-test")));
        okData(send(adminToken, WEB_ORIGIN, "POST",
                "/api/web/system/ai-models/" + configId + "/versions/1/activate",
                "{\"expectedConfigVersion\":1,\"confirmed\":true}", Map.of()));
        return configId;
    }

    private long configureChatModel(String adminToken, String name, String modelName) throws Exception {
        String body = """
                {"modelType":"CHAT","name":"%s","provider":"OPENAI_COMPATIBLE","baseUrl":"%s",
                 "modelName":"%s","credentialAction":"REPLACE","apiKey":"%s","timeoutMs":5000,"maxRetries":0,
                 "temperature":0.2,"maxOutputTokens":256,"contextWindow":8192,"streamEnabled":false,
                 "reasoningCompat":"NONE"}
                """.formatted(name, aiBaseUrl, modelName, SECRET);
        JsonNode created = okData(send(adminToken, WEB_ORIGIN, "POST", "/api/web/system/ai-models",
                body, Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE)));
        long configId = created.path("id").asLong();
        okData(send(adminToken, WEB_ORIGIN, "POST",
                "/api/web/system/ai-models/" + configId + "/versions/1/test",
                "{}", Map.of("Idempotency-Key", name + "-test")));
        okData(send(adminToken, WEB_ORIGIN, "POST",
                "/api/web/system/ai-models/" + configId + "/versions/1/activate",
                "{\"expectedConfigVersion\":1,\"confirmed\":true}", Map.of()));
        return configId;
    }

    private long seedUser(String username, String realName, String userType, String roleCode) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = jdbc()) {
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
                ps.setString(2, roleCode);
                ps.executeUpdate();
            }
            return uid;
        }
    }

    private String login(String origin, String username, String path) throws Exception {
        String body = JSON.writeValueAsString(Map.of("username", username, "password", PASS));
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<byte[]> resp = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        assertOk(resp);
        String token = json(resp).path("data").path("accessToken").asText();
        assertFalse(token.isBlank());
        return token;
    }

    private HttpResponse<byte[]> send(String token, String origin, String method, String path, String body,
                                      Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        headers.forEach(builder::header);
        if ("GET".equals(method) || "DELETE".equals(method)) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            boolean hasContentType = headers.keySet().stream().anyMatch(k -> "Content-Type".equalsIgnoreCase(k));
            if (!hasContentType) {
                builder.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            }
            builder.method(method, HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> multipart(String token, String origin, String path, Map<String, String> fields,
                                           FilePart file, Map<String, String> headers) throws Exception {
        String boundary = "----learnloop" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (Map.Entry<String, String> field : fields.entrySet()) {
            writeUtf8(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\""
                    + field.getKey() + "\"\r\n\r\n" + field.getValue() + "\r\n");
        }
        writeUtf8(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + file.fileName() + "\"\r\nContent-Type: " + file.contentType() + "\r\n\r\n");
        body.write(file.bytes());
        writeUtf8(body, "\r\n--" + boundary + "--\r\n");
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", origin)
                .header("Authorization", "Bearer " + token)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        headers.forEach(builder::header);
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static void writeUtf8(ByteArrayOutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    private JsonNode okData(HttpResponse<byte[]> response) {
        assertOk(response);
        return json(response).path("data");
    }

    private JsonNode json(HttpResponse<byte[]> response) {
        return JSON.readTree(response.body());
    }

    private void assertOk(HttpResponse<byte[]> response) {
        if (response.statusCode() == 403 || response.statusCode() == 429 || response.statusCode() == 503) {
            throw new AssertionError("expected ok but HTTP " + response.statusCode() + ": "
                    + new String(response.body(), StandardCharsets.UTF_8));
        }
        JsonNode root = json(response);
        assertEquals(0, root.path("code").asInt(), new String(response.body(), StandardCharsets.UTF_8));
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(dbUrl, dbUser, dbPassword);
    }

    private int queryInt(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private long queryLong(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private String queryString(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private int exec(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            return stmt.executeUpdate(sql);
        }
    }

    private static Path createStorageDir() {
        try {
            return Files.createTempDirectory("learnloop-agent-test-");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String replaceDatabase(String jdbcUrl, String dbName) {
        int lastSlash = jdbcUrl.lastIndexOf('/');
        if (lastSlash < 0) {
            return "jdbc:postgresql://127.0.0.1:5434/" + dbName;
        }
        int queryIdx = jdbcUrl.indexOf('?', lastSlash);
        String suffix = queryIdx >= 0 ? jdbcUrl.substring(queryIdx) : "";
        return jdbcUrl.substring(0, lastSlash + 1) + dbName + suffix;
    }

    private record FilePart(String fileName, String contentType, byte[] bytes) {
    }
}
