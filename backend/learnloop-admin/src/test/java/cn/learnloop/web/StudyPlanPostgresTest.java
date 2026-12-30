package cn.learnloop.web;

import cn.learnloop.system.agent.config.AgentProperties;
import cn.learnloop.web.support.TestRedisClientFactory;
import com.sun.net.httpserver.HttpExchange;
import org.apache.commons.compress.archivers.zip.ZipFile;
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

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M4 MVP-04 学生七天学习计划端到端集成测试（真实 PostgreSQL 17 + pgvector + Redis，
 * 本地受控 Chat HTTP 替身，不调用真实供应商）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudyPlanPostgresTest {
    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m4_plan_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m4plan:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "StudyPlan-2026!";
    private static final String SECRET = "{{SECRET_planchat1}}";
    private static final String MASTER_KEY = Base64.getEncoder()
            .encodeToString("abcdef0123456789abcdef0123456789".getBytes(StandardCharsets.UTF_8));
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final LocalDate TODAY = LocalDate.now(BEIJING);

    private static final Queue<String> CHAT_QUEUE = new ConcurrentLinkedQueue<>();
    private static final java.util.concurrent.atomic.AtomicReference<String> CHAT_DEFAULT =
            new java.util.concurrent.atomic.AtomicReference<>("not-json");
    private static final java.util.concurrent.atomic.AtomicInteger CHAT_HITS =
            new java.util.concurrent.atomic.AtomicInteger();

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
    private AgentProperties agentProperties;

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
        aiServer.createContext("/v1/chat/completions", StudyPlanPostgresTest::handleChat);
        aiServer.start();
        aiBaseUrl = "http://127.0.0.1:" + aiServer.getAddress().getPort() + "/v1";
    }

    private static void handleChat(HttpExchange exchange) throws IOException {
        try {
            CHAT_HITS.incrementAndGet();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String content = CHAT_QUEUE.poll();
            if (content == null) {
                content = CHAT_DEFAULT.get();
            }
            if ("ERROR".equals(content)) {
                respond(exchange, 500, "{\"error\":{\"message\":\"boom\",\"type\":\"server_error\"}}");
                return;
            }
            String model = "test-model";
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("id", "chatcmpl-plan");
            response.put("object", "chat.completion");
            response.put("created", 123);
            response.put("model", model);
            response.put("choices", List.of(Map.of(
                    "index", 0,
                    "message", Map.of("role", "assistant", "content", content),
                    "finish_reason", "stop")));
            response.put("usage", Map.of("prompt_tokens", 10, "completion_tokens", 5, "total_tokens", 15));
            respond(exchange, 200, JSON.writeValueAsString(response));
        } catch (IOException ignored) {
            // client disconnected
        }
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
        if (aiServer != null) {
            aiServer.stop(0);
        }
    }

    @BeforeEach
    void cleanTablesAndProperties() throws Exception {
        CHAT_QUEUE.clear();
        CHAT_DEFAULT.set("not-json");
        CHAT_HITS.set(0);
        agentProperties.setEnabled(true);
        agentProperties.setPerUserPerMinute(1000);
        agentProperties.setPerUserConcurrency(1);
        agentProperties.setGlobalConcurrency(4);
        agentProperties.setRunTimeout(Duration.ofSeconds(60));
        agentProperties.setMaxToolRounds(3);
        agentProperties.setMaxToolCalls(4);
        agentProperties.setDraftTtl(Duration.ofHours(24));
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    TRUNCATE TABLE
                        study_plan_share, study_plan_item, study_plan, learning_record,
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
                        course_task_submission, course_task_evaluation,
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
    void manualCreationValidationAndSevenDayWindow() throws Exception {
        long teacherId = seedUser("pl_teacher", "Teacher", "teacher", "teacher");
        long owner = seedUser("pl_owner", "Owner", "student", "student");
        seedUser("pl_peer", "Peer", "student", "student");
        String teacher = login(WEB_ORIGIN, "pl_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "pl_owner", "/api/mobile/auth/login");
        long course = createOpenCourse(teacher, "计划课程", "1班", owner);
        long second = createOpenCourse(teacher, "其他课程", "2班", owner);
        long point = seedPoint(course, "知识点一");
        long crossPoint = seedPoint(second, "他课知识点");
        long task1 = seedTask(course, teacherId, owner, "任务一", TODAY.plusDays(1).atTime(15, 59), 45, true, "SELF_MARK");
        long task2 = seedTask(course, teacherId, owner, "任务二", TODAY.plusDays(2).atTime(15, 59), 60, true, "SELF_MARK");
        long crossTask = seedTask(second, teacherId, owner, "他课任务", TODAY.plusDays(2).atTime(15, 59), 30, true, "SELF_MARK");
        String base = "/api/mobile/courses/" + course + "/study-plan";
        var before = okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()));
        assertFalse(before.path("readOnly").asBoolean(true));
        assertTrue(before.path("plan").isNull());
        assertTrue(before.path("pendingDraft").isNull());

        String itemPoint = "{\"date\":\"" + TODAY + "\",\"content\":\" 复习知识点 \",\"estimatedMinutes\":30,"
                + "\"type\":\"POINT\",\"pointId\":" + point + "}";
        String itemTask = "{\"date\":\"" + TODAY + "\",\"content\":\"完成任务一\",\"estimatedMinutes\":30,"
                + "\"type\":\"TASK\",\"taskId\":" + task1 + "}";
        String create = "{\"goal\":\"  通过考试 \",\"dailyBudgetMinutes\":60,\"items\":[" + itemPoint + "," + itemTask + "]}";
        var created = okData(send(student, MOBILE_ORIGIN, "POST", base, create, Map.of()));
        assertEquals("通过考试", created.path("goal").asText());
        assertEquals(TODAY.toString(), created.path("startDate").asText());
        assertEquals(TODAY.plusDays(6).toString(), created.path("endDate").asText());
        assertEquals("ACTIVE", created.path("status").asText());
        assertEquals("MANUAL", created.path("source").asText());
        assertEquals(1, created.path("version").asInt());
        assertEquals(2, created.path("items").size());
        assertEquals(0, created.path("completedCount").asInt());
        assertEquals(2, created.path("totalCount").asInt());
        assertEquals(0, created.path("completionPercent").asInt());
        assertEquals(7, created.path("gaps").path("days").size());
        assertTrue(created.path("gaps").path("unassignedRequiredTaskIds").toString().contains(String.valueOf(task2)));
        assertTrue(created.path("gaps").path("capacityShortfallMinutes").asInt() >= 0);
        String planId = created.path("id").asText();
        long planCount = queryLong("SELECT COUNT(*) FROM study_plan");

        List<String> invalid = List.of(
                "{\"goal\":\"跨课知识点\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                        + "\",\"content\":\"x\",\"estimatedMinutes\":10,\"type\":\"POINT\",\"pointId\":" + crossPoint + "}]}",
                "{\"goal\":\"跨课任务\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                        + "\",\"content\":\"x\",\"estimatedMinutes\":10,\"type\":\"TASK\",\"taskId\":" + crossTask + "}]}",
                "{\"goal\":\"双关联\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                        + "\",\"content\":\"x\",\"estimatedMinutes\":10,\"type\":\"TASK\",\"taskId\":" + task1 + ",\"pointId\":" + point + "}]}",
                "{\"goal\":\"超预算\",\"dailyBudgetMinutes\":50,\"items\":[{\"date\":\"" + TODAY
                        + "\",\"content\":\"a\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + point
                        + "},{\"date\":\"" + TODAY + "\",\"content\":\"b\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + point + "}]}",
                "{\"goal\":\"截止后\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY.plusDays(2)
                        + "\",\"content\":\"x\",\"estimatedMinutes\":10,\"type\":\"TASK\",\"taskId\":" + task1 + "}]}",
                "{\"goal\":\"窗外\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY.plusDays(7)
                        + "\",\"content\":\"x\",\"estimatedMinutes\":10,\"type\":\"POINT\",\"pointId\":" + point + "}]}",
                "{\"goal\":\"窗外前\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY.minusDays(1)
                        + "\",\"content\":\"x\",\"estimatedMinutes\":10,\"type\":\"POINT\",\"pointId\":" + point + "}]}",
                "{\"goal\":\"未知字段\",\"dailyBudgetMinutes\":60,\"items\":[],\"extra\":1}",
                "{\"goal\":\" \",\"dailyBudgetMinutes\":60,\"items\":[]}",
                "{\"goal\":\"预算非法\",\"dailyBudgetMinutes\":0,\"items\":[]}");
        for (String body : invalid) {
            var response = send(student, MOBILE_ORIGIN, "POST", base, body, Map.of());
            assertNotEquals(0, json(response).path("code").asInt(), body);
        }
        assertEquals(planCount, queryLong("SELECT COUNT(*) FROM study_plan"));

        String replaced = "{\"goal\":\"新目标\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                + "\",\"content\":\"新安排\",\"estimatedMinutes\":20,\"type\":\"POINT\",\"pointId\":" + point + "}]}";
        var next = okData(send(student, MOBILE_ORIGIN, "POST", base, replaced, Map.of()));
        assertNotEquals(planId, next.path("id").asText());
        assertEquals("REPLACED", queryString("SELECT status FROM study_plan WHERE id=" + planId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM study_plan WHERE status='ACTIVE'"));
        assertEquals(2, queryInt("SELECT COUNT(*) FROM study_plan_item WHERE plan_id=" + planId));
        var current = okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()));
        assertEquals(next.path("id").asText(), current.path("plan").path("id").asText());
        assertEquals("新目标", current.path("plan").path("goal").asText());
    }

    @Test
    void manualProgressCompletionAndSubmissionIsolation() throws Exception {
        long teacherId = seedUser("mp_teacher", "Teacher", "teacher", "teacher");
        long owner = seedUser("mp_owner", "Owner", "student", "student");
        String teacher = login(WEB_ORIGIN, "mp_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "mp_owner", "/api/mobile/auth/login");
        long course = createOpenCourse(teacher, "进度课程", "1班", owner);
        long pointA = seedPoint(course, "知识点甲");
        long pointB = seedPoint(course, "知识点乙");
        long task1 = seedTask(course, teacherId, owner, "任务甲", TODAY.plusDays(1).atTime(15, 59), 30, true, "SELF_MARK");
        String base = "/api/mobile/courses/" + course + "/study-plan";
        String create = "{\"goal\":\"完成计划\",\"dailyBudgetMinutes\":60,\"items\":["
                + "{\"date\":\"" + TODAY + "\",\"content\":\"复习甲\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + pointA + "},"
                + "{\"date\":\"" + TODAY + "\",\"content\":\"做任务\",\"estimatedMinutes\":20,\"type\":\"TASK\",\"taskId\":" + task1 + "}]}";
        var plan = okData(send(student, MOBILE_ORIGIN, "POST", base, create, Map.of()));
        JsonNode items = plan.path("items");
        String firstId = items.get(0).path("id").asText();
        String secondId = items.get(1).path("id").asText();

        var completed = okData(send(student, MOBILE_ORIGIN, "PUT",
                base + "/items/" + firstId + "/completion", "{\"completed\":true,\"version\":1}", Map.of()));
        assertTrue(completed.path("completed").asBoolean());
        assertTrue(completed.path("completedAt").asText().endsWith("Z"));
        assertEquals(2, completed.path("version").asInt());
        var after = okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()));
        assertEquals(1, after.path("plan").path("completedCount").asInt());
        assertEquals(2, after.path("plan").path("totalCount").asInt());
        assertEquals(50, after.path("plan").path("completionPercent").asInt());
        int planVersion = after.path("plan").path("version").asInt();
        assertEquals(2, planVersion);

        String editCompleted = "{\"date\":\"" + TODAY + "\",\"content\":\"改已完成\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + pointA + "}";
        assertEquals(201102, json(send(student, MOBILE_ORIGIN, "PATCH",
                base + "/items/" + firstId + "?version=2", editCompleted, Map.of())).path("code").asInt());
        assertEquals(201102, json(send(student, MOBILE_ORIGIN, "DELETE",
                base + "/items/" + firstId + "?version=2", null, Map.of())).path("code").asInt());
        assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "PUT",
                base + "/items/" + firstId + "/completion", "{\"completed\":true,\"version\":1}", Map.of())).path("code").asInt());
        var idempotent = okData(send(student, MOBILE_ORIGIN, "PUT",
                base + "/items/" + firstId + "/completion", "{\"completed\":true,\"version\":2}", Map.of()));
        assertTrue(idempotent.path("completed").asBoolean());
        assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "PUT",
                base + "/items/" + secondId + "/completion", "{\"completed\":false,\"version\":1}", Map.of())).path("code").asInt());

        String editUncompleted = "{\"date\":\"" + TODAY + "\",\"content\":\"改后任务\",\"estimatedMinutes\":25,\"type\":\"TASK\",\"taskId\":" + task1 + "}";
        var edited = okData(send(student, MOBILE_ORIGIN, "PATCH",
                base + "/items/" + secondId + "?version=1", editUncompleted, Map.of()));
        assertEquals("改后任务", edited.path("content").asText());
        assertEquals(2, edited.path("version").asInt());
        // 30 + 25 = 55, remaining 5 minutes exactly fills today's budget.
        var added = okData(send(student, MOBILE_ORIGIN, "POST", base + "/items",
                "{\"date\":\"" + TODAY + "\",\"content\":\"补充分钟\",\"estimatedMinutes\":5,\"type\":\"POINT\",\"pointId\":" + pointB + "}", Map.of()));
        String thirdId = added.path("id").asText();
        assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "POST", base + "/items",
                "{\"date\":\"" + TODAY + "\",\"content\":\"超预算\",\"estimatedMinutes\":1,\"type\":\"POINT\",\"pointId\":" + pointB + "}", Map.of())).path("code").asInt());
        assertOk(send(student, MOBILE_ORIGIN, "DELETE", base + "/items/" + thirdId + "?version=1", null, Map.of()));
        int currentVersion = okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of())).path("plan").path("version").asInt();
        assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "PATCH", base,
                "{\"version\":" + (currentVersion - 1) + ",\"goal\":\"过期版本\"}", Map.of())).path("code").asInt());
        var patched = okData(send(student, MOBILE_ORIGIN, "PATCH", base,
                "{\"version\":" + currentVersion + ",\"dailyBudgetMinutes\":80}", Map.of()));
        assertEquals(80, patched.path("dailyBudgetMinutes").asInt());
        int patchedVersion = patched.path("version").asInt();
        assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "PATCH", base,
                "{\"version\":" + patchedVersion + ",\"dailyBudgetMinutes\":20}", Map.of())).path("code").asInt());
        assertEquals(80, okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of())).path("plan").path("dailyBudgetMinutes").asInt());
        assertEquals(0, queryInt("SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + task1));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM course_task_submission WHERE task_id=" + task1));

        // Completed items stay maintainable even after their source point becomes unavailable.
        exec("UPDATE knowledge_point SET status='ARCHIVED' WHERE id=" + pointA);
        int maintenanceVersion = okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()))
                .path("plan").path("version").asInt();
        var maintained = okData(send(student, MOBILE_ORIGIN, "PATCH", base,
                "{\"version\":" + maintenanceVersion + ",\"goal\":\"归档后仍可维护\"}", Map.of()));
        assertEquals("归档后仍可维护", maintained.path("goal").asText());
        assertEquals(1, maintained.path("completedCount").asInt());
        assertFalse(maintained.path("items").get(0).path("sourceAvailable").asBoolean());
    }

    @Test
    void aiGenerationToolsDraftConfirmAndFallback() throws Exception {
        seedUser("ag_admin", "Admin", "admin", "admin");
        long teacherId = seedUser("ag_teacher", "Teacher", "teacher", "teacher");
        long studentId = seedUser("ag_student", "Student", "student", "student");
        String admin = login(WEB_ORIGIN, "ag_admin", "/api/web/auth/login");
        String teacher = login(WEB_ORIGIN, "ag_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "ag_student", "/api/mobile/auth/login");
        configureChatModel(admin, "ag-chat", "chat-a");
        long course = createOpenCourse(teacher, "生成课程", "1班", studentId);
        long point = seedPoint(course, "知识点生成");
        long task = seedTask(course, teacherId, studentId, "任务生成", TODAY.plusDays(1).atTime(15, 59), 30, true, "SELF_MARK");
        String base = "/api/mobile/courses/" + course + "/study-plan";
        String planJson = validPlanJson(task, point);
        String confirmBody = confirmBody(planJson);

        // Multi-step read-only tool call then plan draft.
        CHAT_QUEUE.add("{\"action\":\"tool\",\"tool\":\"course_task_query\",\"arguments\":{\"query\":\"*\"}}");
        CHAT_QUEUE.add(planJson);
        CHAT_HITS.set(0);
        var draftResponse = send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"一周冲刺\",\"dailyBudgetMinutes\":60}", Map.of());
        assertOk(draftResponse);
        var draft = json(draftResponse).path("data");
        String draftId = draft.path("id").asText();
        assertEquals("PENDING", draft.path("status").asText());
        assertEquals("PLAN_GENERATION", draft.path("scene").asText());
        assertEquals(TODAY.toString(), draft.path("startDate").asText());
        assertEquals(TODAY.plusDays(6).toString(), draft.path("endDate").asText());
        assertEquals(2, draft.path("items").size());
        assertFalse(draft.path("reason").asText().isBlank());
        assertNotNull(draft.path("basis"));
        assertNotNull(draft.path("diff"));
        assertTrue(draft.path("expiresAt").asText().endsWith("Z"));
        assertEquals(2, CHAT_HITS.get());
        assertEquals(0, queryInt("SELECT COUNT(*) FROM study_plan"));
        assertEquals("SUCCEEDED", queryString("SELECT status FROM agent_run WHERE scene='PLAN_GENERATION' ORDER BY id DESC LIMIT 1"));
        assertEquals(2, queryInt("SELECT model_calls FROM agent_run WHERE scene='PLAN_GENERATION' ORDER BY id DESC LIMIT 1"));
        assertEquals(1, queryInt("SELECT tool_calls FROM agent_run WHERE scene='PLAN_GENERATION' ORDER BY id DESC LIMIT 1"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_tool_call WHERE tool_name='COURSE_TASK_QUERY' AND status='OK'"));

        String editedConfirm = confirmBody.replace("复习知识点", "修订后的复习");
        var accepted = okData(send(student, MOBILE_ORIGIN, "POST", base + "/drafts/" + draftId + "/confirm",
                editedConfirm, Map.of()));
        assertEquals("ACCEPTED", accepted.path("status").asText());
        assertTrue(accepted.path("modified").asBoolean());
        String planId = accepted.path("planId").asText();
        assertEquals(1, accepted.path("planVersion").asInt());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM study_plan WHERE status='ACTIVE' AND source='AI'"));
        assertEquals(2, queryInt("SELECT COUNT(*) FROM study_plan_item WHERE plan_id=" + planId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='AGENT_DRAFT_CONFIRMED' "
                + "AND detail->>'draftId'='" + draftId + "' AND detail->>'modified'='true'"));
        assertEquals("ACCEPTED", queryString("SELECT status FROM agent_draft WHERE id=" + draftId));
        assertEquals(Long.parseLong(planId), queryLong("SELECT applied_plan_id FROM agent_draft WHERE id=" + draftId));
        var replay = okData(send(student, MOBILE_ORIGIN, "POST", base + "/drafts/" + draftId + "/confirm",
                editedConfirm, Map.of()));
        assertEquals(planId, replay.path("planId").asText());
        assertEquals(1, replay.path("planVersion").asInt());
        assertEquals(400405, json(send(student, MOBILE_ORIGIN, "POST", base + "/drafts/" + draftId + "/confirm",
                editedConfirm.replace("修订后的复习", "再次修改"), Map.of())).path("code").asInt());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM study_plan WHERE status='ACTIVE'"));

        // Failed generation does not destroy an existing pending draft.
        CHAT_DEFAULT.set(planJson);
        var preserved = okData(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"保留候选\",\"dailyBudgetMinutes\":60}", Map.of()));
        String preservedId = preserved.path("id").asText();
        CHAT_DEFAULT.set("ERROR");
        assertEquals(400416, json(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"失败不覆盖\",\"dailyBudgetMinutes\":60}", Map.of())).path("code").asInt());
        assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id=" + preservedId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_draft WHERE status='PENDING' AND plan_payload IS NOT NULL"));
        assertOk(send(student, MOBILE_ORIGIN, "POST", base + "/drafts/" + preservedId + "/reject", null, Map.of()));

        // Unauthorized tool for generation is denied and recorded.
        CHAT_DEFAULT.set("{\"action\":\"tool\",\"tool\":\"my_evaluation_query\",\"arguments\":{\"query\":\"*\"}}");
        assertEquals(400411, json(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"越权工具\",\"dailyBudgetMinutes\":60}", Map.of())).path("code").asInt());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_tool_call WHERE tool_name='MY_EVALUATION_QUERY' "
                + "AND status='DENIED' AND failure_code='TOOL_NOT_ALLOWED'"));

        // Invalid reference / invalid output / model failure keep manual path available.
        CHAT_DEFAULT.set(validPlanJson(999999L, point));
        assertEquals(400410, json(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"无效任务\",\"dailyBudgetMinutes\":60}", Map.of())).path("code").asInt());
        CHAT_DEFAULT.set("not-json");
        assertEquals(400410, json(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"无效输出\",\"dailyBudgetMinutes\":60}", Map.of())).path("code").asInt());
        CHAT_DEFAULT.set("ERROR");
        assertEquals(400416, json(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"模型故障\",\"dailyBudgetMinutes\":60}", Map.of())).path("code").asInt());
        long draftsAfterFailure = queryLong("SELECT COUNT(*) FROM agent_draft WHERE plan_payload IS NOT NULL");
        var manual = okData(send(student, MOBILE_ORIGIN, "POST", base,
                "{\"goal\":\"手动仍可用\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                        + "\",\"content\":\"手动复习\",\"estimatedMinutes\":20,\"type\":\"POINT\",\"pointId\":" + point + "}]}", Map.of()));
        assertNotEquals(planId, manual.path("id").asText());
        assertEquals("REPLACED", queryString("SELECT status FROM study_plan WHERE id=" + planId));

        // Regenerate invalidates old candidate. A new generation uses the latest active plan as base.
        String manualId = manual.path("id").asText();
        CHAT_DEFAULT.set(planJson);
        var pending = okData(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"重新生成测试\",\"dailyBudgetMinutes\":60}", Map.of()));
        String oldPendingId = pending.path("id").asText();
        CHAT_DEFAULT.set(validPlanJson(task, point).replace("复习知识点", "重新生成后的内容"));
        var regenerated = okData(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + oldPendingId + "/regenerate", null, Map.of()));
        assertNotEquals(oldPendingId, regenerated.path("id").asText());
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id=" + oldPendingId));
        assertEquals("REGENERATED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id=" + oldPendingId));
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + oldPendingId + "/confirm", confirmBody, Map.of())).path("code").asInt());
        String newDraftId = regenerated.path("id").asText();

        // Manual plan mutation invalidates pending generation draft; confirm cannot replace it.
        assertOk(send(student, MOBILE_ORIGIN, "PATCH", base,
                "{\"version\":1,\"goal\":\"手动修改后目标\"}", Map.of()));
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id=" + newDraftId));
        assertEquals("PLAN_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id=" + newDraftId));
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + newDraftId + "/confirm", confirmBody, Map.of())).path("code").asInt());
        assertEquals("手动修改后目标", queryString("SELECT goal FROM study_plan WHERE id=" + manualId));
        assertTrue(draftsAfterFailure >= 0);
    }

    @Test
    void aiAdjustmentToolsReasonDiffAndNoAdjustment() throws Exception {
        seedUser("ad_admin", "Admin", "admin", "admin");
        long teacherId = seedUser("ad_teacher", "Teacher", "teacher", "teacher");
        long studentId = seedUser("ad_student", "Student", "student", "student");
        String admin = login(WEB_ORIGIN, "ad_admin", "/api/web/auth/login");
        String teacher = login(WEB_ORIGIN, "ad_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "ad_student", "/api/mobile/auth/login");
        configureChatModel(admin, "ad-chat", "chat-b");
        long course = createOpenCourse(teacher, "调整课程", "1班", studentId);
        long pointA = seedPoint(course, "知识点甲");
        long pointB = seedPoint(course, "知识点乙");
        long task = seedTask(course, teacherId, studentId, "待安排任务", TODAY.plusDays(1).atTime(15, 59), 25, true, "SELF_MARK");
        long evalTask = seedEvaluation(course, teacherId, studentId, "作业评价任务");
        String base = "/api/mobile/courses/" + course + "/study-plan";
        var plan = okData(send(student, MOBILE_ORIGIN, "POST", base, "{\"goal\":\"初始目标\",\"dailyBudgetMinutes\":60,\"items\":["
                + "{\"date\":\"" + TODAY + "\",\"content\":\"复习甲\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + pointA + "},"
                + "{\"date\":\"" + TODAY + "\",\"content\":\"复习乙\",\"estimatedMinutes\":20,\"type\":\"POINT\",\"pointId\":" + pointB + "}]}", Map.of()));
        String completedId = plan.path("items").get(0).path("id").asText();
        String uncompletedId = plan.path("items").get(1).path("id").asText();
        okData(send(student, MOBILE_ORIGIN, "PUT", base + "/items/" + completedId + "/completion",
                "{\"completed\":true,\"version\":1}", Map.of()));
        String recordPath = "/api/mobile/courses/" + course + "/learning-records";
        String mistakeTitle = "计划错题";
        String mistakeBody = "私人错题原文";
        long mistakeId = okData(send(student, MOBILE_ORIGIN, "POST", recordPath,
                "{\"type\":\"MISTAKE\",\"title\":\"" + mistakeTitle + "\",\"body\":\"" + mistakeBody
                        + "\",\"wrongAnswer\":\"私人错误作答\"}", Map.of())).path("id").asLong();

        var current = okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of())).path("plan");
        int planVersion = current.path("version").asInt();
        String adjustment = "{\"authorized\":true,\"planVersion\":" + planVersion
                + ",\"mistakes\":[{\"id\":" + mistakeId + ",\"version\":1}]}";

        CHAT_DEFAULT.set("{\"action\":\"plan\",\"reason\":\"当前安排合理，无需调整\",\"noAdjustment\":true}");
        var noChange = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments", adjustment, Map.of()));
        assertTrue(noChange.path("noAdjustment").asBoolean());
        assertTrue(noChange.path("id").isNull());
        assertTrue(noChange.path("reason").asText().contains("无需调整"));
        assertEquals(2, noChange.path("items").size());
        assertEquals(0, queryInt("SELECT COUNT(*) FROM agent_draft WHERE plan_payload IS NOT NULL"));
        assertEquals(planVersion, queryInt("SELECT version FROM study_plan WHERE status='ACTIVE'"));
        assertEquals("SUCCEEDED", queryString("SELECT status FROM agent_run WHERE scene='PLAN_ADJUSTMENT' ORDER BY id DESC LIMIT 1"));

        // Tool assisted adjustment returns reason, diff and preserves completed items in draft.
        String finalPlan = "{\"action\":\"plan\",\"reason\":\"结合错题与评价调整未完成项\",\"noAdjustment\":false,\"items\":["
                + "{\"id\":" + completedId + ",\"date\":\"" + TODAY + "\",\"content\":\"复习甲\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + pointA + "},"
                + "{\"date\":\"" + TODAY + "\",\"content\":\"完成任务\",\"estimatedMinutes\":25,\"type\":\"TASK\",\"taskId\":" + task + "}]}";
        CHAT_QUEUE.add("{\"action\":\"tool\",\"tool\":\"authorized_mistake_read\",\"arguments\":{\"query\":\"" + mistakeId + "\"}}");
        CHAT_QUEUE.add("{\"action\":\"tool\",\"tool\":\"my_evaluation_query\",\"arguments\":{\"query\":\"*\"}}");
        CHAT_QUEUE.add(finalPlan);
        var adjusted = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments", adjustment, Map.of()));
        String draftId = adjusted.path("id").asText();
        assertEquals("PENDING", adjusted.path("status").asText());
        assertEquals("PLAN_ADJUSTMENT", adjusted.path("scene").asText());
        assertTrue(adjusted.path("reason").asText().contains("错题"));
        assertEquals(1, adjusted.path("diff").path("added").size());
        assertEquals(1, adjusted.path("diff").path("removed").size());
        assertEquals(1, adjusted.path("diff").path("completedPreserved").asInt());
        assertTrue(adjusted.path("basis").path("selectedMistakes").toString().contains(String.valueOf(mistakeId)));
        assertTrue(adjusted.path("basis").path("snapshot").toString().contains("tasks"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_draft WHERE plan_payload IS NOT NULL"));
        assertEquals(3, queryInt("SELECT model_calls FROM agent_run WHERE scene='PLAN_ADJUSTMENT' ORDER BY id DESC LIMIT 1"));
        assertEquals(2, queryInt("SELECT tool_calls FROM agent_run WHERE scene='PLAN_ADJUSTMENT' ORDER BY id DESC LIMIT 1"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_tool_call WHERE tool_name='AUTHORIZED_MISTAKE_READ' AND status='OK'"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM agent_tool_call WHERE tool_name='MY_EVALUATION_QUERY' AND status='OK'"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='AGENT_MISTAKE_READ' "
                + "AND detail::text NOT LIKE '%" + mistakeBody + "%' AND detail::text NOT LIKE '%" + mistakeTitle + "%'"));
        assertEquals(planVersion, queryInt("SELECT version FROM study_plan WHERE status='ACTIVE'"));

        // Reject keeps current plan unchanged and is idempotent.
        var rejected = okData(send(student, MOBILE_ORIGIN, "POST", base + "/drafts/" + draftId + "/reject", null, Map.of()));
        assertEquals("REJECTED", rejected.path("status").asText());
        assertOk(send(student, MOBILE_ORIGIN, "POST", base + "/drafts/" + draftId + "/reject", null, Map.of()));
        assertEquals("REJECTED", queryString("SELECT status FROM agent_draft WHERE id=" + draftId));
        assertEquals(400405, json(send(student, MOBILE_ORIGIN, "POST", base + "/drafts/" + draftId + "/confirm",
                confirmAdjustment(finalPlan, "初始目标", 60), Map.of())).path("code").asInt());
        assertEquals(planVersion, queryInt("SELECT version FROM study_plan WHERE status='ACTIVE'"));

        // Confirm edited full plan keeps completed item and applies changes atomically.
        CHAT_DEFAULT.set(finalPlan);
        var second = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments", adjustment, Map.of()));
        String secondDraft = second.path("id").asText();
        String edited = "{\"goal\":\"调整后目标\",\"dailyBudgetMinutes\":70,\"items\":["
                + "{\"id\":" + completedId + ",\"date\":\"" + TODAY + "\",\"content\":\"复习甲\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + pointA + "},"
                + "{\"id\":" + uncompletedId + ",\"date\":\"" + TODAY + "\",\"content\":\"编辑后的复习\",\"estimatedMinutes\":20,\"type\":\"POINT\",\"pointId\":" + pointB + "},"
                + "{\"date\":\"" + TODAY.plusDays(1) + "\",\"content\":\"完成任务\",\"estimatedMinutes\":25,\"type\":\"TASK\",\"taskId\":" + task + "}]}";
        var confirmed = okData(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + secondDraft + "/confirm", edited, Map.of()));
        assertEquals("ACCEPTED", confirmed.path("status").asText());
        assertTrue(confirmed.path("modified").asBoolean());
        assertEquals(current.path("id").asText(), confirmed.path("planId").asText());
        int newVersion = confirmed.path("planVersion").asInt();
        assertEquals(planVersion + 1, newVersion);
        var afterAdjust = okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of())).path("plan");
        assertEquals("调整后目标", afterAdjust.path("goal").asText());
        assertEquals(70, afterAdjust.path("dailyBudgetMinutes").asInt());
        assertEquals(newVersion, afterAdjust.path("version").asInt());
        assertEquals(3, afterAdjust.path("items").size());
        assertEquals(1, afterAdjust.path("completedCount").asInt());
        JsonNode kept = afterAdjust.path("items").get(0);
        assertEquals(completedId, kept.path("id").asText());
        assertTrue(kept.path("completed").asBoolean());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='AGENT_DRAFT_CONFIRMED' "
                + "AND detail->>'draftId'='" + secondDraft + "' AND detail->>'planId'='" + current.path("id").asText() + "'"));
        var replay = okData(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + secondDraft + "/confirm", edited, Map.of()));
        assertEquals(confirmed.path("planId").asText(), replay.path("planId").asText());
        assertEquals(newVersion, replay.path("planVersion").asInt());
        assertEquals(400405, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + secondDraft + "/confirm", edited.replace("编辑后的复习", "冲突"), Map.of())).path("code").asInt());
        assertEquals(newVersion, queryInt("SELECT version FROM study_plan WHERE status='ACTIVE'"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + task));
        assertEquals(1, queryInt("SELECT jsonb_array_length(plan_diff->'added') FROM agent_draft WHERE id=" + secondDraft));
        assertEquals(1, queryInt("SELECT jsonb_array_length(plan_diff->'changed') FROM agent_draft WHERE id=" + secondDraft));
        assertEquals(0, queryInt("SELECT jsonb_array_length(plan_diff->'removed') FROM agent_draft WHERE id=" + secondDraft));
        assertEquals(1, queryInt("SELECT (plan_diff->>'completedPreserved')::int FROM agent_draft WHERE id=" + secondDraft));

        // Wrong type/version selections are rejected without creating drafts.
        long noteId = okData(send(student, MOBILE_ORIGIN, "POST", recordPath,
                "{\"type\":\"NOTE\",\"title\":\"笔记\",\"body\":\"不参与调整\"}", Map.of())).path("id").asLong();
        String latestAdjustBase = "{\"authorized\":true,\"planVersion\":" + newVersion + ",\"mistakes\":";
        assertEquals(403, json(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                latestAdjustBase + "[{\"id\":" + noteId + ",\"version\":1}]}", Map.of())).path("code").asInt());
        assertEquals(403, json(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                latestAdjustBase + "[{\"id\":" + mistakeId + ",\"version\":2}]}", Map.of())).path("code").asInt());

        // Empty selection adjustments no longer depend on learning-record permissions;
        // selecting a mistake still requires those permissions.
        try {
            exec("DELETE FROM sys_role_permission rp USING sys_role r, sys_permission p "
                    + "WHERE rp.role_id=r.id AND rp.permission_id=p.id AND r.role_code='student' "
                    + "AND p.permission_code='course:agent:record:generate'");
            CHAT_DEFAULT.set("{\"action\":\"plan\",\"reason\":\"无需调整\",\"noAdjustment\":true}");
            var withoutRecords = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                    latestAdjustBase + "[]}", Map.of()));
            assertTrue(withoutRecords.path("noAdjustment").asBoolean());
            assertEquals(403, json(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                    latestAdjustBase + "[{\"id\":" + mistakeId + ",\"version\":1}]}", Map.of())).path("code").asInt());
        } finally {
            exec("INSERT INTO sys_role_permission (role_id, permission_id) SELECT r.id,p.id FROM sys_role r, "
                    + "sys_permission p WHERE r.role_code='student' AND p.permission_code='course:agent:record:generate' "
                    + "ON CONFLICT DO NOTHING");
        }
        assertNotNull(evalTask);
    }

    @Test
    void staleDraftCannotOverwriteProgressAndSources() throws Exception {
        seedUser("st_admin", "Admin", "admin", "admin");
        long teacherId = seedUser("st_teacher", "Teacher", "teacher", "teacher");
        long studentId = seedUser("st_student", "Student", "student", "student");
        String admin = login(WEB_ORIGIN, "st_admin", "/api/web/auth/login");
        String teacher = login(WEB_ORIGIN, "st_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "st_student", "/api/mobile/auth/login");
        configureChatModel(admin, "st-chat", "chat-c");
        long course = createOpenCourse(teacher, "失效课程", "1班", studentId);
        long point = seedPoint(course, "失效知识点");
        long task = seedTask(course, teacherId, studentId, "失效任务", TODAY.plusDays(2).atTime(15, 59), 20, true, "SELF_MARK");
        seedEvaluation(course, teacherId, studentId, "失效作业");
        String base = "/api/mobile/courses/" + course + "/study-plan";
        var plan = okData(send(student, MOBILE_ORIGIN, "POST", base,
                "{\"goal\":\"初始目标\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                        + "\",\"content\":\"复习知识点\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + point + "}]}", Map.of()));
        String itemId = plan.path("items").get(0).path("id").asText();
        String completedPlanJson = "{\"action\":\"plan\",\"reason\":\"复核\",\"noAdjustment\":false,\"items\":["
                + "{\"id\":" + itemId + ",\"date\":\"" + TODAY + "\",\"content\":\"复习知识点\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + point + "}]}";
        String adjustBodyBase = "{\"authorized\":true,\"planVersion\":";
        CHAT_DEFAULT.set(completedPlanJson);

        // PLAN_CHANGED after completing an item.
        var pending = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "1,\"mistakes\":[]}", Map.of()));
        String draftId = pending.path("id").asText();
        okData(send(student, MOBILE_ORIGIN, "PUT", base + "/items/" + itemId + "/completion",
                "{\"completed\":true,\"version\":1}", Map.of()));
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + draftId + "/confirm", confirmAdjustment(completedPlanJson, "初始目标", 60), Map.of())).path("code").asInt());
        assertEquals("PLAN_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id=" + draftId));
        assertEquals(2, queryInt("SELECT version FROM study_plan WHERE status='ACTIVE'"));

        // TASK_CHANGED after task withdraw.
        var taskDraft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "2,\"mistakes\":[]}", Map.of()));
        exec("UPDATE course_task SET status='WITHDRAWN', withdrawn_at=CURRENT_TIMESTAMP AT TIME ZONE 'UTC', "
                + "version=version+1 WHERE id=" + task);
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + taskDraft.path("id").asText() + "/confirm",
                confirmAdjustment(completedPlanJson, "初始目标", 60), Map.of())).path("code").asInt());
        assertEquals("TASK_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id="
                + taskDraft.path("id").asText()));

        // TASK_CHANGED after task due-date extension.
        long extendedTask = seedTask(course, teacherId, studentId, "延期任务",
                TODAY.plusDays(2).atTime(15, 59), 15, true, "SELF_MARK");
        var extensionDraft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "2,\"mistakes\":[]}", Map.of()));
        exec("UPDATE course_task SET due_at=due_at+INTERVAL '1 hour', version=version+1 WHERE id=" + extendedTask);
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + extensionDraft.path("id").asText() + "/confirm",
                confirmAdjustment(completedPlanJson, "初始目标", 60), Map.of())).path("code").asInt());
        assertEquals("TASK_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id="
                + extensionDraft.path("id").asText()));

        // EVALUATION_CHANGED after evaluation correction.
        var evalDraft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "2,\"mistakes\":[]}", Map.of()));
        exec("UPDATE course_task_evaluation SET score=90, version=version+1, "
                + "updated_at=CURRENT_TIMESTAMP AT TIME ZONE 'UTC' WHERE student_id=" + studentId);
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + evalDraft.path("id").asText() + "/confirm",
                confirmAdjustment(completedPlanJson, "初始目标", 60), Map.of())).path("code").asInt());
        assertEquals("EVALUATION_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id="
                + evalDraft.path("id").asText()));

        // RECORD_CHANGED after selected mistake version changes.
        String recordPath = "/api/mobile/courses/" + course + "/learning-records";
        long mistake = okData(send(student, MOBILE_ORIGIN, "POST", recordPath,
                "{\"type\":\"MISTAKE\",\"title\":\"错题\",\"body\":\"题目\",\"wrongAnswer\":\"错误\"}", Map.of()))
                .path("id").asLong();
        var mistakeDraft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "2,\"mistakes\":[{\"id\":" + mistake + ",\"version\":1}]}", Map.of()));
        exec("UPDATE learning_record SET version=version+1 WHERE id=" + mistake);
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + mistakeDraft.path("id").asText() + "/confirm",
                confirmAdjustment(completedPlanJson, "初始目标", 60), Map.of())).path("code").asInt());
        assertEquals("RECORD_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id="
                + mistakeDraft.path("id").asText()));

        // POINT_CHANGED after point version changes.
        var pointDraft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "2,\"mistakes\":[]}", Map.of()));
        exec("UPDATE knowledge_point SET version=version+1 WHERE id=" + point);
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + pointDraft.path("id").asText() + "/confirm",
                confirmAdjustment(completedPlanJson, "初始目标", 60), Map.of())).path("code").asInt());
        assertEquals("POINT_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id="
                + pointDraft.path("id").asText()));

        // EXPIRED and MEMBER_CHANGED.
        var expiredDraft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "2,\"mistakes\":[]}", Map.of()));
        exec("UPDATE agent_draft SET create_time=(CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '2 days', "
                + "expires_at=(CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '1 day' WHERE id="
                + expiredDraft.path("id").asText());
        assertEquals(400404, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + expiredDraft.path("id").asText() + "/confirm",
                confirmAdjustment(completedPlanJson, "初始目标", 60), Map.of())).path("code").asInt());
        assertEquals("EXPIRED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id="
                + expiredDraft.path("id").asText()));

        var memberDraft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "2,\"mistakes\":[]}", Map.of()));
        exec("UPDATE course_member SET joined_at=joined_at+INTERVAL '1 second' WHERE course_id=" + course
                + " AND user_id=" + studentId);
        assertEquals(400402, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + memberDraft.path("id").asText() + "/confirm",
                confirmAdjustment(completedPlanJson, "初始目标", 60), Map.of())).path("code").asInt());
        assertEquals("MEMBER_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id="
                + memberDraft.path("id").asText()));
        exec("UPDATE course_member SET joined_at=joined_at-INTERVAL '1 second' WHERE course_id=" + course
                + " AND user_id=" + studentId);

        // Switch disabled blocks confirm but keeps draft pending.
        var switchDraft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "2,\"mistakes\":[]}", Map.of()));
        exec("INSERT INTO course_ai_setting (course_id, agent_enabled) VALUES (" + course + ", FALSE) "
                + "ON CONFLICT (course_id) DO UPDATE SET agent_enabled=FALSE");
        assertEquals(400407, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + switchDraft.path("id").asText() + "/confirm",
                confirmAdjustment(completedPlanJson, "初始目标", 60), Map.of())).path("code").asInt());
        assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id=" + switchDraft.path("id").asText()));
        exec("UPDATE course_ai_setting SET agent_enabled=TRUE WHERE course_id=" + course);
        var switchConfirmed = okData(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + switchDraft.path("id").asText() + "/confirm",
                confirmAdjustment(completedPlanJson, "初始目标", 60), Map.of()));
        assertEquals("ACCEPTED", switchConfirmed.path("status").asText());
        assertEquals(3, switchConfirmed.path("planVersion").asInt());

        // Manual mutation invalidates pending adjustment draft.
        var manualDraft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "3,\"mistakes\":[]}", Map.of()));
        assertOk(send(student, MOBILE_ORIGIN, "PATCH", base, "{\"version\":3,\"goal\":\"手动修改\"}", Map.of()));
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id=" + manualDraft.path("id").asText()));
        assertEquals("PLAN_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id="
                + manualDraft.path("id").asText()));

        // Regenerate replaces pending draft with a fresh candidate.
        var regenSource = okData(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                adjustBodyBase + "4,\"mistakes\":[]}", Map.of()));
        var regen = okData(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + regenSource.path("id").asText() + "/regenerate", null, Map.of()));
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id=" + regenSource.path("id").asText()));
        assertEquals("REGENERATED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id="
                + regenSource.path("id").asText()));
        assertEquals("PENDING", regen.path("status").asText());

        // Regenerating an expired pending draft invalidates it with EXPIRED and fails.
        exec("UPDATE agent_draft SET create_time=(CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '2 days', "
                + "expires_at=(CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '1 day' WHERE id="
                + regen.path("id").asText());
        assertEquals(400404, json(send(student, MOBILE_ORIGIN, "POST",
                base + "/drafts/" + regen.path("id").asText() + "/regenerate", null, Map.of())).path("code").asInt());
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id=" + regen.path("id").asText()));
        assertEquals("EXPIRED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id=" + regen.path("id").asText()));
    }

    @Test
    void isolationRevocationAndFailureAtomicity() throws Exception {
        long teacherId = seedUser("is_teacher", "Teacher", "teacher", "teacher");
        seedUser("is_other_teacher", "Other", "teacher", "teacher");
        long owner = seedUser("is_owner", "Owner", "student", "student");
        long peer = seedUser("is_peer", "Peer", "student", "student");
        String teacher = login(WEB_ORIGIN, "is_teacher", "/api/web/auth/login");
        String otherTeacher = login(WEB_ORIGIN, "is_other_teacher", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "is_owner", "/api/mobile/auth/login");
        String other = login(MOBILE_ORIGIN, "is_peer", "/api/mobile/auth/login");
        long course = createOpenCourse(teacher, "隔离课程", "1班", owner);
        insertStudentMember(course, peer);
        long secondCourse = createOpenCourse(teacher, "他课", "2班", owner);
        long point = seedPoint(course, "隔离知识点");
        long secondPoint = seedPoint(secondCourse, "他课知识点");
        seedTask(course, teacherId, owner, "隔离任务", TODAY.plusDays(1).atTime(15, 59), 20, true, "SELF_MARK");
        String base = "/api/mobile/courses/" + course + "/study-plan";
        String secondBase = "/api/mobile/courses/" + secondCourse + "/study-plan";
        var plan = okData(send(student, MOBILE_ORIGIN, "POST", base,
                "{\"goal\":\"隔离计划\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                        + "\",\"content\":\"复习\",\"estimatedMinutes\":20,\"type\":\"POINT\",\"pointId\":" + point + "}]}", Map.of()));
        assertEquals("ACTIVE", plan.path("status").asText());

        // Peer sees only their own (empty) plan; teacher/mobile cross-role denied.
        var peerView = okData(send(other, MOBILE_ORIGIN, "GET", base, null, Map.of()));
        assertTrue(peerView.path("plan").isNull());
        assertEquals(403, send(teacher, MOBILE_ORIGIN, "GET", base, null, Map.of()).statusCode());
        assertEquals(403, send(otherTeacher, MOBILE_ORIGIN, "GET", base, null, Map.of()).statusCode());
        assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "POST", secondBase,
                "{\"goal\":\"跨课\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                        + "\",\"content\":\"x\",\"estimatedMinutes\":10,\"type\":\"POINT\",\"pointId\":" + point + "}]}", Map.of())).path("code").asInt());
        assertEquals(201101, json(send(student, MOBILE_ORIGIN, "POST", secondBase + "/adjustments",
                "{\"authorized\":true,\"planVersion\":1,\"mistakes\":[]}", Map.of())).path("code").asInt());

        // Archived course is read-only.
        exec("UPDATE course SET status='ARCHIVED' WHERE id=" + course);
        var archived = okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()));
        assertTrue(archived.path("readOnly").asBoolean());
        assertEquals(plan.path("id").asText(), archived.path("plan").path("id").asText());
        assertEquals(200002, json(send(student, MOBILE_ORIGIN, "POST", base + "/items",
                "{\"date\":\"" + TODAY + "\",\"content\":\"x\",\"estimatedMinutes\":10,\"type\":\"POINT\",\"pointId\":" + point + "}", Map.of())).path("code").asInt());
        assertEquals(200002, json(send(student, MOBILE_ORIGIN, "POST", base,
                "{\"goal\":\"x\",\"dailyBudgetMinutes\":60,\"items\":[]}", Map.of())).path("code").asInt());
        exec("UPDATE course SET status='ONGOING' WHERE id=" + course);

        // Revoke RBAC plan permission / AI permission / session.
        try {
            exec("DELETE FROM sys_role_permission rp USING sys_role r, sys_permission p "
                    + "WHERE rp.role_id=r.id AND rp.permission_id=p.id AND r.role_code='student' "
                    + "AND p.permission_code='course:plan:manage'");
            assertEquals(403, send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()).statusCode());
        } finally {
            exec("INSERT INTO sys_role_permission (role_id, permission_id) SELECT r.id,p.id FROM sys_role r, "
                    + "sys_permission p WHERE r.role_code='student' AND p.permission_code='course:plan:manage' "
                    + "ON CONFLICT DO NOTHING");
        }
        try {
            exec("DELETE FROM sys_role_permission rp USING sys_role r, sys_permission p "
                    + "WHERE rp.role_id=r.id AND rp.permission_id=p.id AND r.role_code='student' "
                    + "AND p.permission_code='course:agent:plan:generate'");
            assertEquals(403, json(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                    "{\"authorized\":true,\"goal\":\"x\",\"dailyBudgetMinutes\":60}", Map.of())).path("code").asInt());
        } finally {
            exec("INSERT INTO sys_role_permission (role_id, permission_id) SELECT r.id,p.id FROM sys_role r, "
                    + "sys_permission p WHERE r.role_code='student' AND p.permission_code='course:agent:plan:generate' "
                    + "ON CONFLICT DO NOTHING");
        }

        // Configure chat for draft creation.
        seedUser("is_admin", "Admin", "admin", "admin");
        String admin = login(WEB_ORIGIN, "is_admin", "/api/web/auth/login");
        configureChatModel(admin, "is-chat", "chat-d");
        long task2 = seedTask(course, teacherId, owner, "隔离任务二", TODAY.plusDays(1).atTime(15, 59), 20, true, "SELF_MARK");
        String validPlan = validPlanJson(task2, point);
        CHAT_DEFAULT.set(validPlan);

        // Other student cannot confirm/reject/regenerate owner's draft.
        var draft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"归属检查\",\"dailyBudgetMinutes\":60}", Map.of()));
        String draftId = draft.path("id").asText();
        String confirmBody = confirmBody(validPlan);
        assertEquals(403, send(other, MOBILE_ORIGIN, "POST", base + "/drafts/" + draftId + "/confirm",
                confirmBody, Map.of()).statusCode());
        assertEquals(403, send(other, MOBILE_ORIGIN, "POST", base + "/drafts/" + draftId + "/reject", null, Map.of()).statusCode());
        assertEquals(403, send(other, MOBILE_ORIGIN, "POST", base + "/drafts/" + draftId + "/regenerate", null, Map.of()).statusCode());
        assertEquals(403, send(student, MOBILE_ORIGIN, "POST", secondBase + "/drafts/" + draftId + "/confirm",
                confirmBody, Map.of()).statusCode());

        // Audit failure rolls back confirmation, plan write and draft decision.
        long plansBefore = queryLong("SELECT COUNT(*) FROM study_plan");
        try {
            exec("CREATE OR REPLACE FUNCTION test_fail_plan_audit() RETURNS trigger AS $$ BEGIN "
                    + "IF NEW.event_type='AGENT_DRAFT_CONFIRMED' THEN RAISE EXCEPTION 'injected failure'; END IF; "
                    + "RETURN NEW; END; $$ LANGUAGE plpgsql");
            exec("CREATE TRIGGER trg_test_fail_plan_audit BEFORE INSERT ON sys_audit_log FOR EACH ROW "
                    + "EXECUTE FUNCTION test_fail_plan_audit()");
            var conflict = send(student, MOBILE_ORIGIN, "POST", base + "/drafts/" + draftId + "/confirm",
                    confirmBody, Map.of());
            assertEquals(503, conflict.statusCode());
            assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id=" + draftId));
            assertEquals(plansBefore, queryLong("SELECT COUNT(*) FROM study_plan"));
            assertEquals(0, queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='AGENT_DRAFT_CONFIRMED'"));
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_test_fail_plan_audit ON sys_audit_log");
            exec("DROP FUNCTION IF EXISTS test_fail_plan_audit()");
        }

        // Concurrent confirm/reject yields exactly one terminal decision.
        try (var pool = Executors.newFixedThreadPool(2)) {
            var confirmFuture = pool.submit(() -> send(student, MOBILE_ORIGIN, "POST",
                    base + "/drafts/" + draftId + "/confirm", confirmBody, Map.of()));
            var rejectFuture = pool.submit(() -> send(student, MOBILE_ORIGIN, "POST",
                    base + "/drafts/" + draftId + "/reject", null, Map.of()));
            boolean confirmOk = json(confirmFuture.get(20, TimeUnit.SECONDS)).path("code").asInt() == 0;
            boolean rejectOk = json(rejectFuture.get(20, TimeUnit.SECONDS)).path("code").asInt() == 0;
            assertTrue(confirmOk ^ rejectOk);
            String status = queryString("SELECT status FROM agent_draft WHERE id=" + draftId);
            assertTrue("ACCEPTED".equals(status) || "REJECTED".equals(status));
            assertEquals("ACCEPTED".equals(status) ? 1 : 0,
                    queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='AGENT_DRAFT_CONFIRMED' "
                            + "AND detail->>'draftId'='" + draftId + "'"));
            assertEquals("REJECTED".equals(status) ? 1 : 0,
                    queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='AGENT_DRAFT_REJECTED' "
                            + "AND detail->>'draftId'='" + draftId + "'"));
        }

        // Concurrent identical confirmations write one plan only and return the same identity.
        var sameDraft = okData(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"并发确认\",\"dailyBudgetMinutes\":60}", Map.of()));
        String sameDraftId = sameDraft.path("id").asText();
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            Future<HttpResponse<byte[]>> first = pool.submit(() -> {
                start.await();
                return send(student, MOBILE_ORIGIN, "POST", base + "/drafts/" + sameDraftId + "/confirm",
                        confirmBody, Map.of());
            });
            Future<HttpResponse<byte[]>> second = pool.submit(() -> {
                start.await();
                return send(student, MOBILE_ORIGIN, "POST", base + "/drafts/" + sameDraftId + "/confirm",
                        confirmBody, Map.of());
            });
            start.countDown();
            JsonNode r1 = json(first.get(20, TimeUnit.SECONDS));
            JsonNode r2 = json(second.get(20, TimeUnit.SECONDS));
            assertEquals(0, r1.path("code").asInt());
            assertEquals(0, r2.path("code").asInt());
            assertEquals(r1.path("data").path("planId").asText(), r2.path("data").path("planId").asText());
        }
        assertEquals(1, queryInt("SELECT COUNT(*) FROM study_plan WHERE status='ACTIVE'"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + task2));

        // Concurrent manual replacements keep at most one active plan per course/student.
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            Future<HttpResponse<byte[]>> first = pool.submit(() -> {
                start.await();
                return send(student, MOBILE_ORIGIN, "POST", base,
                        "{\"goal\":\"并发手动一\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                                + "\",\"content\":\"甲\",\"estimatedMinutes\":10,\"type\":\"POINT\",\"pointId\":" + point + "}]}", Map.of());
            });
            Future<HttpResponse<byte[]>> second = pool.submit(() -> {
                start.await();
                return send(student, MOBILE_ORIGIN, "POST", base,
                        "{\"goal\":\"并发手动二\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                                + "\",\"content\":\"乙\",\"estimatedMinutes\":10,\"type\":\"POINT\",\"pointId\":" + point + "}]}", Map.of());
            });
            start.countDown();
            first.get(20, TimeUnit.SECONDS);
            second.get(20, TimeUnit.SECONDS);
        }
        assertEquals(1, queryInt("SELECT COUNT(*) FROM study_plan WHERE course_id=" + course
                + " AND student_id=" + owner + " AND status='ACTIVE'"));

        // Session revoke returns 401.
        exec("UPDATE sys_session SET revoked_at=CURRENT_TIMESTAMP AT TIME ZONE 'UTC', revoke_reason='TEST' "
                + "WHERE user_id=" + owner + " AND client_type='Mobile'");
        assertEquals(401, send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()).statusCode());
        assertNotEquals(0, owner);
    }

    // =====================================================================================
    // Helpers
    // =====================================================================================

    private String validPlanJson(long taskId, long pointId) {
        return "{\"action\":\"plan\",\"reason\":\"依据本课任务与知识点安排\",\"noAdjustment\":false,\"items\":["
                + "{\"date\":\"" + TODAY + "\",\"content\":\"复习知识点\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + pointId + "},"
                + "{\"date\":\"" + TODAY + "\",\"content\":\"完成任务\",\"estimatedMinutes\":30,\"type\":\"TASK\",\"taskId\":" + taskId + "}]}";
    }

    private String confirmBody(String planJson) {
        JsonNode node = JSON.readTree(planJson);
        StringBuilder sb = new StringBuilder("{\"goal\":\"一周冲刺\",\"dailyBudgetMinutes\":60,\"items\":[");
        boolean first = true;
        for (JsonNode item : node.path("items")) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('{');
            if (item.has("id") && !item.path("id").isNull()) {
                sb.append("\"id\":").append(item.path("id").asLong()).append(',');
            }
            sb.append("\"date\":\"").append(item.path("date").asText()).append("\",")
                    .append("\"content\":\"").append(item.path("content").asText()).append("\",")
                    .append("\"estimatedMinutes\":").append(item.path("estimatedMinutes").asInt()).append(',')
                    .append("\"type\":\"").append(item.path("type").asText()).append('"');
            if (item.has("taskId") && !item.path("taskId").isNull()) {
                sb.append(",\"taskId\":").append(item.path("taskId").asLong());
            }
            if (item.has("pointId") && !item.path("pointId").isNull()) {
                sb.append(",\"pointId\":").append(item.path("pointId").asLong());
            }
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    private String confirmAdjustment(String planJson, String goal, int budget) {
        JsonNode node = JSON.readTree(planJson);
        StringBuilder sb = new StringBuilder("{\"goal\":\"").append(goal)
                .append("\",\"dailyBudgetMinutes\":").append(budget).append(",\"items\":[");
        boolean first = true;
        for (JsonNode item : node.path("items")) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('{');
            if (item.has("id") && !item.path("id").isNull()) {
                sb.append("\"id\":").append(item.path("id").asLong()).append(',');
            }
            sb.append("\"date\":\"").append(item.path("date").asText()).append("\",")
                    .append("\"content\":\"").append(item.path("content").asText()).append("\",")
                    .append("\"estimatedMinutes\":").append(item.path("estimatedMinutes").asInt()).append(',')
                    .append("\"type\":\"").append(item.path("type").asText()).append('"');
            if (item.has("taskId") && !item.path("taskId").isNull()) {
                sb.append(",\"taskId\":").append(item.path("taskId").asLong());
            }
            if (item.has("pointId") && !item.path("pointId").isNull()) {
                sb.append(",\"pointId\":").append(item.path("pointId").asLong());
            }
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    private long seedPoint(long courseId, String name) throws Exception {
        try (Connection conn = jdbc();
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO knowledge_point (course_id, node_type, name, description, learning_objective,
                                                 difficulty, estimated_minutes, is_key_point, sort_order)
                     VALUES (?, 'POINT', ?, 'desc', 'obj', 'BASIC', 20, TRUE, 0) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long seedTask(long courseId, long teacherId, long studentId, String title, LocalDateTime dueUtc,
                          int estimatedMinutes, boolean required, String completionMode) throws Exception {
        long taskId;
        try (Connection conn = jdbc();
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_task (course_id, title, task_type, instructions, estimated_minutes,
                                              priority, requirement, completion_mode, due_at, status, source,
                                              created_by, updated_by, published_by, published_at, version, creator, updater)
                     VALUES (?, ?, 'STUDY', 'instructions', ?, 'NORMAL', ?, ?, ?, 'PUBLISHED', 'MANUAL',
                             ?, ?, ?, CURRENT_TIMESTAMP AT TIME ZONE 'UTC', 1, 'test', 'test')
                     RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setString(2, title);
            ps.setInt(3, estimatedMinutes);
            ps.setString(4, required ? "REQUIRED" : "OPTIONAL");
            ps.setString(5, completionMode);
            ps.setTimestamp(6, dueUtc == null ? null : Timestamp.valueOf(dueUtc));
            ps.setLong(7, teacherId);
            ps.setLong(8, teacherId);
            ps.setLong(9, teacherId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                taskId = rs.getLong(1);
            }
        }
        try (Connection conn = jdbc();
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_task_assignment (course_id, task_id, student_id, source,
                                                         required_for_student, due_at_assignment)
                     VALUES (?, ?, ?, 'PUBLISH', ?, ?)
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, taskId);
            ps.setLong(3, studentId);
            ps.setBoolean(4, required);
            ps.setTimestamp(5, dueUtc == null ? null : Timestamp.valueOf(dueUtc));
            ps.executeUpdate();
        }
        return taskId;
    }

    private long seedEvaluation(long courseId, long teacherId, long studentId, String title) throws Exception {
        long task = seedTask(courseId, teacherId, studentId, title, TODAY.plusDays(2).atTime(15, 59), 20, true, "SUBMISSION");
        try (Connection conn = jdbc()) {
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO course_task_submission (course_id, task_id, student_id, content, submitted_at)
                    VALUES (?, ?, ?, 'submission', CURRENT_TIMESTAMP AT TIME ZONE 'UTC')
                    """)) {
                ps.setLong(1, courseId);
                ps.setLong(2, task);
                ps.setLong(3, studentId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO course_task_evaluation (course_id, task_id, student_id, score, feedback, version,
                                                        published_by, published_at, updated_by, updated_at)
                    VALUES (?, ?, ?, 80, 'good', 1, ?, CURRENT_TIMESTAMP AT TIME ZONE 'UTC',
                            ?, CURRENT_TIMESTAMP AT TIME ZONE 'UTC')
                    """)) {
                ps.setLong(1, courseId);
                ps.setLong(2, task);
                ps.setLong(3, studentId);
                ps.setLong(4, teacherId);
                ps.setLong(5, teacherId);
                ps.executeUpdate();
            }
        }
        return task;
    }

    private long createCourse(String token, String name, String className) throws Exception {
        HttpResponse<byte[]> resp = send(token, WEB_ORIGIN, "POST", "/api/web/courses", """
                {"name":"%s","className":"%s","academicYear":2026,"term":"FIRST"}
                """.formatted(name, className), Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE));
        assertOk(resp);
        return json(resp).path("data").path("id").asLong();
    }

    private long createOpenCourse(String teacherToken, String name, String className, long studentId) throws Exception {
        long courseId = createCourse(teacherToken, name, className);
        insertStudentMember(courseId, studentId);
        assertOk(send(teacherToken, WEB_ORIGIN, "POST", "/api/web/courses/" + courseId + "/open",
                "{\"version\":1}", Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE)));
        return courseId;
    }

    private void insertStudentMember(long courseId, long userId) throws Exception {
        try (Connection conn = jdbc(); PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                VALUES (?, ?, 'STUDENT', 'ACTIVE', 'STUDENT_SINGLE_ADD')
                """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.executeUpdate();
        }
    }

    private void insertTeacherMember(long courseId, long userId) throws Exception {
        try (Connection conn = jdbc(); PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                VALUES (?, ?, 'TEACHER', 'ACTIVE', 'TEACHER_ADD')
                """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.executeUpdate();
        }
    }

    @Test
    void planShareLifecycleAndTeacherVisibility() throws Exception {
        long teacherId = seedUser("sh_teacher", "Teacher", "teacher", "teacher");
        long collabId = seedUser("sh_collab", "Collab", "teacher", "teacher");
        seedUser("sh_other", "Other", "teacher", "teacher");
        long studentId = seedUser("sh_student", "Student", "student", "student");
        seedUser("sh_admin", "Admin", "admin", "admin");
        String teacher = login(WEB_ORIGIN, "sh_teacher", "/api/web/auth/login");
        String collab = login(WEB_ORIGIN, "sh_collab", "/api/web/auth/login");
        String otherTeacher = login(WEB_ORIGIN, "sh_other", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "sh_student", "/api/mobile/auth/login");
        String admin = login(WEB_ORIGIN, "sh_admin", "/api/web/auth/login");
        long course = createOpenCourse(teacher, "共享课程", "1班", studentId);
        insertTeacherMember(course, collabId);
        long point = seedPoint(course, "共享知识点");
        seedTask(course, teacherId, studentId, "共享任务", TODAY.plusDays(1).atTime(15, 59), 30, true, "SELF_MARK");
        String base = "/api/mobile/courses/" + course + "/study-plan";
        String analytics = "/api/web/courses/" + course + "/analytics/students?pageNo=1&pageSize=20";
        String createBody = "{\"goal\":\"共享计划\",\"dailyBudgetMinutes\":60,\"items\":["
                + "{\"date\":\"" + TODAY + "\",\"content\":\"复习一\",\"estimatedMinutes\":30,\"type\":\"POINT\",\"pointId\":" + point + "},"
                + "{\"date\":\"" + TODAY + "\",\"content\":\"复习二\",\"estimatedMinutes\":20,\"type\":\"POINT\",\"pointId\":" + point + "}]}";
        var created = okData(send(student, MOBILE_ORIGIN, "POST", base, createBody, Map.of()));
        String planId = created.path("id").asText();
        String firstItem = created.path("items").get(0).path("id").asText();
        okData(send(student, MOBILE_ORIGIN, "PUT", base + "/items/" + firstItem + "/completion",
                "{\"completed\":true,\"version\":1}", Map.of()));

        // Default not shared; teacher list returns null while student cannot access teacher analytics.
        var state = okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()));
        assertEquals(planId, state.path("share").path("planId").asText());
        assertFalse(state.path("share").path("shared").asBoolean());
        var before = okData(send(teacher, WEB_ORIGIN, "GET", analytics, null, Map.of()));
        assertTrue(before.path("items").get(0).path("planProgress").isNull());
        assertEquals(403, send(student, WEB_ORIGIN, "GET", analytics, null, Map.of()).statusCode());
        assertEquals(403, send(admin, WEB_ORIGIN, "GET", analytics, null, Map.of()).statusCode());
        assertEquals(403, send(otherTeacher, WEB_ORIGIN, "GET", analytics, null, Map.of()).statusCode());

        // Enable: owner and collaborative teacher see only counts/percent; no plan details.
        var enabled = okData(send(student, MOBILE_ORIGIN, "PUT", base + "/share",
                "{\"planId\":\"" + planId + "\",\"enabled\":true}", Map.of()));
        assertTrue(enabled.path("shared").asBoolean());
        for (String token : List.of(teacher, collab)) {
            var progress = okData(send(token, WEB_ORIGIN, "GET", analytics, null, Map.of()))
                    .path("items").get(0).path("planProgress");
            assertTrue(progress.isObject());
            assertEquals(1, progress.path("completedCount").asInt());
            assertEquals(2, progress.path("totalCount").asInt());
            assertEquals(50, progress.path("percent").asInt());
            assertFalse(progress.toString().contains("复习一"));
            assertFalse(progress.toString().contains("共享计划"));
        }

        // Revoke removes progress immediately; re-enable is allowed on the same active plan.
        okData(send(student, MOBILE_ORIGIN, "PUT", base + "/share",
                "{\"planId\":\"" + planId + "\",\"enabled\":false}", Map.of()));
        assertTrue(okData(send(teacher, WEB_ORIGIN, "GET", analytics, null, Map.of()))
                .path("items").get(0).path("planProgress").isNull());
        assertEquals(0, queryInt("SELECT COUNT(*) FROM study_plan_share WHERE shared=TRUE"));
        okData(send(student, MOBILE_ORIGIN, "PUT", base + "/share",
                "{\"planId\":\"" + planId + "\",\"enabled\":true}", Map.of()));

        // Replacing the current plan cuts sharing and new plan defaults to off.
        String replacedBody = "{\"goal\":\"新周期\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                + "\",\"content\":\"新安排\",\"estimatedMinutes\":20,\"type\":\"POINT\",\"pointId\":" + point + "}]}";
        var replaced = okData(send(student, MOBILE_ORIGIN, "POST", base, replacedBody, Map.of()));
        String newPlanId = replaced.path("id").asText();
        assertNotEquals(planId, newPlanId);
        assertFalse(okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()))
                .path("share").path("shared").asBoolean());
        assertTrue(okData(send(teacher, WEB_ORIGIN, "GET", analytics, null, Map.of()))
                .path("items").get(0).path("planProgress").isNull());
        assertEquals(0, queryInt("SELECT COUNT(*) FROM study_plan_share WHERE plan_id=" + planId + " AND shared=TRUE"));

        // Shared zero progress differs from not shared.
        okData(send(student, MOBILE_ORIGIN, "PUT", base + "/share",
                "{\"planId\":\"" + newPlanId + "\",\"enabled\":true}", Map.of()));
        var zero = okData(send(teacher, WEB_ORIGIN, "GET", analytics, null, Map.of()))
                .path("items").get(0).path("planProgress");
        assertEquals(0, zero.path("completedCount").asInt());
        assertEquals(1, zero.path("totalCount").asInt());
        assertEquals(0, zero.path("percent").asInt());

        // Manual sharing choice stays available when course AI is disabled; AI generation/adjustment are blocked.
        exec("INSERT INTO course_ai_setting (course_id, agent_enabled) VALUES (" + course + ", FALSE) "
                + "ON CONFLICT (course_id) DO UPDATE SET agent_enabled=FALSE");
        assertEquals(400407, json(send(student, MOBILE_ORIGIN, "POST", base + "/generations",
                "{\"authorized\":true,\"goal\":\"停用\",\"dailyBudgetMinutes\":60}", Map.of())).path("code").asInt());
        assertEquals(400407, json(send(student, MOBILE_ORIGIN, "POST", base + "/adjustments",
                "{\"authorized\":true,\"planVersion\":1,\"mistakes\":[]}", Map.of())).path("code").asInt());
        okData(send(student, MOBILE_ORIGIN, "PUT", base + "/share",
                "{\"planId\":\"" + newPlanId + "\",\"enabled\":false}", Map.of()));
        okData(send(student, MOBILE_ORIGIN, "PUT", base + "/share",
                "{\"planId\":\"" + newPlanId + "\",\"enabled\":true}", Map.of()));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM study_plan_share WHERE plan_id=" + newPlanId + " AND shared=TRUE"));
        exec("UPDATE course_ai_setting SET agent_enabled=TRUE WHERE course_id=" + course);

        // Plan window ended cuts sharing even if the row is still marked shared.
        exec("UPDATE study_plan SET start_date=start_date-10, end_date=end_date-10 WHERE id=" + newPlanId);
        assertTrue(okData(send(teacher, WEB_ORIGIN, "GET", analytics, null, Map.of()))
                .path("items").get(0).path("planProgress").isNull());
        assertFalse(okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()))
                .path("share").path("shared").asBoolean());
        assertNotEquals(0, json(send(student, MOBILE_ORIGIN, "PUT", base + "/share",
                "{\"planId\":\"" + newPlanId + "\",\"enabled\":true}", Map.of())).path("code").asInt());
        exec("UPDATE study_plan SET start_date=start_date+10, end_date=end_date+10 WHERE id=" + newPlanId);
        assertTrue(okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()))
                .path("share").path("shared").asBoolean());

        // Leaving cuts sharing immediately and rejoining with a new joined_at never restores it.
        exec("UPDATE course_member SET member_status='LEFT', ended_at=CURRENT_TIMESTAMP AT TIME ZONE 'UTC' "
                + "WHERE course_id=" + course + " AND user_id=" + studentId);
        var afterLeave = okData(send(teacher, WEB_ORIGIN, "GET", analytics, null, Map.of()));
        assertTrue(afterLeave.path("items").isEmpty());
        exec("UPDATE course_member SET member_status='ACTIVE', ended_at=NULL, "
                + "joined_at=joined_at+INTERVAL '1 second' WHERE course_id=" + course + " AND user_id=" + studentId);
        assertTrue(okData(send(teacher, WEB_ORIGIN, "GET", analytics, null, Map.of()))
                .path("items").get(0).path("planProgress").isNull());
        assertFalse(okData(send(student, MOBILE_ORIGIN, "GET", base, null, Map.of()))
                .path("share").path("shared").asBoolean());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM study_plan_share WHERE plan_id=" + newPlanId));
        assertTrue(queryLong("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='STUDY_PLAN_SHARE_CHANGED'") >= 4);

        // Re-enable sharing on the joined member, then verify export and archive snapshot never contain plan progress.
        okData(send(student, MOBILE_ORIGIN, "PUT", base + "/share",
                "{\"planId\":\"" + newPlanId + "\",\"enabled\":true}", Map.of()));
        var exported = send(teacher, WEB_ORIGIN, "POST", "/api/web/courses/" + course + "/analytics/export",
                "{\"snapshotId\":null,\"confirmed\":true}", Map.of());
        assertEquals(200, exported.statusCode());
        String workbook = workbookText(exported.body());
        assertFalse(workbook.contains("计划进度"));
        assertFalse(workbook.contains("未共享"));
        assertFalse(workbook.contains("新安排"));
        int courseVersion = queryInt("SELECT version FROM course WHERE id=" + course);
        assertOk(send(teacher, WEB_ORIGIN, "POST", "/api/web/courses/" + course + "/archive",
                "{\"version\":" + courseVersion + "}", Map.of()));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM course_analytics_snapshot_detail WHERE course_id=" + course
                + " AND (payload::text ILIKE '%planProgress%' OR payload::text ILIKE '%planShare%' "
                + "OR payload::text ILIKE '%新安排%')"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id=" + course
                + " AND (summary::text ILIKE '%planProgress%' OR summary::text ILIKE '%planShare%')"));
        var archivedStudents = okData(send(teacher, WEB_ORIGIN, "GET", analytics, null, Map.of()));
        assertEquals("ARCHIVE", archivedStudents.path("meta").path("source").asText());
        assertTrue(archivedStudents.path("items").get(0).path("planProgress").isNull());
        assertNotNull(point);
    }

    private String workbookText(byte[] bytes) throws Exception {
        StringBuilder text = new StringBuilder();
        try (ZipFile zip = ZipFile.builder().setByteArray(bytes).get()) {
            var entries = zip.getEntries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (!entry.isDirectory()) {
                    text.append(new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        return text.toString();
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
}
