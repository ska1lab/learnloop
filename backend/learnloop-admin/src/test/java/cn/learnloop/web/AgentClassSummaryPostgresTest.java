package cn.learnloop.web;

import cn.learnloop.system.agent.config.AgentProperties;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M4 MVP-05 班级摘要、共享进度、课程总开关端到端集成测试（真实 PostgreSQL 17 + pgvector + Redis，
 * 受控 Chat HTTP 替身，不调用真实供应商模型）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AgentClassSummaryPostgresTest {
    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m4_summary_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m4summary:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "ClassSummary-2026!";
    private static final String SECRET = "summary-chat-secret";
    private static final String MASTER_KEY = java.util.Base64.getEncoder()
            .encodeToString("abcdef0123456789abcdef0123456789".getBytes(StandardCharsets.UTF_8));
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final LocalDate TODAY = LocalDate.now(BEIJING);

    private static final ConcurrentLinkedQueue<String> CHAT_QUEUE = new ConcurrentLinkedQueue<>();
    private static final AtomicReference<String> CHAT_DEFAULT = new AtomicReference<>("not-json");
    private static final AtomicInteger CHAT_HITS = new AtomicInteger();
    private static final AtomicInteger CHAT_DELAY_MS = new AtomicInteger(0);
    private static final AtomicReference<String> LAST_CHAT_BODY = new AtomicReference<>("");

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
        aiServer.createContext("/v1/chat/completions", AgentClassSummaryPostgresTest::handleChat);
        aiServer.start();
        aiBaseUrl = "http://127.0.0.1:" + aiServer.getAddress().getPort() + "/v1";
    }

    private static void handleChat(HttpExchange exchange) throws IOException {
        try {
            CHAT_HITS.incrementAndGet();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            LAST_CHAT_BODY.set(body);
            String content = CHAT_QUEUE.poll();
            if (content == null) {
                content = CHAT_DEFAULT.get();
            }
            if ("ERROR".equals(content)) {
                respond(exchange, 500, "{\"error\":{\"message\":\"boom\",\"type\":\"server_error\"}}");
                return;
            }
            int delay = CHAT_DELAY_MS.get();
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("id", "chatcmpl-summary");
            response.put("object", "chat.completion");
            response.put("created", 123);
            response.put("model", "test-model");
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
    void clean() throws Exception {
        CHAT_QUEUE.clear();
        CHAT_DEFAULT.set("not-json");
        CHAT_HITS.set(0);
        CHAT_DELAY_MS.set(0);
        LAST_CHAT_BODY.set("");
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
    void classSummaryUsesOnlyM2AggregatesConfirmsLatestAndStaysTeacherOnly() throws Exception {
        seedUser("sum_admin", "Admin", "admin", "admin");
        long teacherId = seedUser("sum_teacher", "Owner", "teacher", "teacher");
        long collabId = seedUser("sum_collab", "Collab", "teacher", "teacher");
        seedUser("sum_other", "Other", "teacher", "teacher");
        long studentId = seedUser("sum_student", "SecretStudentName", "student", "student");
        String admin = login(WEB_ORIGIN, "sum_admin", "/api/web/auth/login");
        String teacher = login(WEB_ORIGIN, "sum_teacher", "/api/web/auth/login");
        String collab = login(WEB_ORIGIN, "sum_collab", "/api/web/auth/login");
        String other = login(WEB_ORIGIN, "sum_other", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "sum_student", "/api/mobile/auth/login");
        configureChatModel(admin, "sum-chat", "chat-summary");
        long course = createOpenCourse(teacher, "摘要课程", "1班", studentId);
        insertTeacherMember(course, collabId);
        seedCompletedTask(course, teacherId, studentId, "必做任务一");
        // Private student data must never enter the summary prompt or draft basis.
        exec("INSERT INTO learning_record(course_id, owner_id, type, title, body, wrong_answer, creator, updater) "
                + "VALUES (" + course + ", " + studentId + ", 'MISTAKE', 'PRIVATE_SECRET_TITLE', 'PRIVATE_SECRET_BODY', "
                + "'PRIVATE_SECRET_ANSWER', 'test', 'test')");
        String base = "/api/web/courses/" + course + "/agent";
        String summary = "统计口径 M2.4-v1；本课 1 名在课学生，必做任务完成 1/1。建议继续保持练习。";
        CHAT_DEFAULT.set("{\"action\":\"final\",\"summary\":\"" + summary + "\"}");

        var before = okData(send(teacher, WEB_ORIGIN, "GET", base + "/class-summary", null, Map.of()));
        assertTrue(before.path("latest").isNull());
        assertTrue(before.path("pendingDraft").isNull());

        var draft = okData(send(teacher, WEB_ORIGIN, "POST", base + "/class-summary-generations", null, Map.of()));
        String draftId = draft.path("id").asText();
        assertEquals("CLASS_SUMMARY", draft.path("scene").asText());
        assertEquals("PENDING", draft.path("status").asText());
        assertEquals(summary, draft.path("originalSummary").asText());
        assertEquals("TEACHER", draft.path("audience").asText());
        assertFalse(draft.path("asOf").asString().isBlank());
        assertEquals("M2.4-v1", draft.path("metricVersion").asText());
        assertEquals("LIVE", draft.path("source").asText());
        assertEquals(1, draft.path("basis").path("facts").path("activeStudentCount").asInt());
        assertEquals(1, draft.path("basis").path("facts").path("requiredCompletion").path("numerator").asInt());
        assertFalse(draft.path("basis").toString().contains("sum_student"));
        assertFalse(draft.path("basis").toString().contains("SecretStudentName"));
        assertFalse(draft.path("basis").toString().contains("PRIVATE_SECRET"));
        String prompt = LAST_CHAT_BODY.get();
        assertTrue(prompt.contains("activeStudentCount"));
        assertFalse(prompt.contains("sum_student"));
        assertFalse(prompt.contains("SecretStudentName"));
        assertFalse(prompt.contains("PRIVATE_SECRET"));
        assertEquals("SUCCEEDED", queryString("SELECT status FROM agent_run WHERE scene='CLASS_SUMMARY' ORDER BY id DESC LIMIT 1"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM agent_draft WHERE status='ACCEPTED' AND summary_basis IS NOT NULL"));

        // Confirmation can edit summary; latest becomes visible only to authorized teachers of the course.
        String edited = "编辑后的摘要：统计口径 M2.4-v1，截至统计时点 1 名在课学生，建议补充练习。";
        var accepted = okData(send(teacher, WEB_ORIGIN, "POST", base + "/class-summary-drafts/" + draftId + "/confirm",
                "{\"summary\":\"" + edited + "\"}", Map.of()));
        assertEquals("ACCEPTED", accepted.path("status").asText());
        assertTrue(accepted.path("modified").asBoolean());
        assertEquals(edited, accepted.path("summary").asText());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='AGENT_DRAFT_CONFIRMED' "
                + "AND detail->>'draftId'='" + draftId + "' AND detail::text NOT LIKE '%编辑后的摘要%'"));
        var replay = okData(send(teacher, WEB_ORIGIN, "POST", base + "/class-summary-drafts/" + draftId + "/confirm",
                "{\"summary\":\"" + edited + "\"}", Map.of()));
        assertEquals("ACCEPTED", replay.path("status").asText());
        assertEquals(400405, json(send(teacher, WEB_ORIGIN, "POST", base + "/class-summary-drafts/" + draftId + "/confirm",
                "{\"summary\":\"再次修改\"}", Map.of())).path("code").asInt());

        for (String token : List.of(teacher, collab)) {
            var state = okData(send(token, WEB_ORIGIN, "GET", base + "/class-summary", null, Map.of()));
            assertEquals(edited, state.path("latest").path("summary").asText());
            assertEquals("M2.4-v1", state.path("latest").path("metricVersion").asText());
            assertTrue(state.path("latest").path("decidedAt").asString().endsWith("Z"));
            assertTrue(state.path("pendingDraft").isNull());
        }
        for (String token : List.of(other, admin)) {
            assertEquals(403, send(token, WEB_ORIGIN, "GET", base + "/class-summary", null, Map.of()).statusCode());
            assertEquals(403, send(token, WEB_ORIGIN, "POST", base + "/class-summary-generations", null, Map.of()).statusCode());
        }
        assertEquals(403, send(student, WEB_ORIGIN, "GET", base + "/class-summary", null, Map.of()).statusCode());
        // Student mobile endpoints never expose class summaries.
        assertEquals(404, json(send(student, MOBILE_ORIGIN, "GET",
                "/api/mobile/courses/" + course + "/agent/class-summary", null, Map.of())).path("code").asInt());

        // Reject and regenerate; source changes invalidate an old pending draft without overwriting latest.
        CHAT_DEFAULT.set("{\"action\":\"final\",\"summary\":\"第二次摘要\"}");
        var second = okData(send(teacher, WEB_ORIGIN, "POST", base + "/class-summary-generations", null, Map.of()));
        String secondId = second.path("id").asText();
        var rejected = okData(send(teacher, WEB_ORIGIN, "POST",
                base + "/class-summary-drafts/" + secondId + "/reject", null, Map.of()));
        assertEquals("REJECTED", rejected.path("status").asText());
        assertOk(send(teacher, WEB_ORIGIN, "POST", base + "/class-summary-drafts/" + secondId + "/reject", null, Map.of()));
        assertEquals(400405, json(send(teacher, WEB_ORIGIN, "POST",
                base + "/class-summary-drafts/" + secondId + "/confirm", "{\"summary\":\"x\"}", Map.of())).path("code").asInt());

        CHAT_DEFAULT.set("{\"action\":\"final\",\"summary\":\"用于重新生成\"}");
        var third = okData(send(teacher, WEB_ORIGIN, "POST", base + "/class-summary-generations", null, Map.of()));
        String thirdId = third.path("id").asText();
        CHAT_DEFAULT.set("{\"action\":\"final\",\"summary\":\"重新生成后的摘要\"}");
        var regenerated = okData(send(teacher, WEB_ORIGIN, "POST",
                base + "/class-summary-drafts/" + thirdId + "/regenerate", null, Map.of()));
        assertEquals("PENDING", regenerated.path("status").asText());
        assertEquals("INVALIDATED", queryString("SELECT status FROM agent_draft WHERE id=" + thirdId));
        assertEquals("REGENERATED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id=" + thirdId));

        // Source statistics changed after generation -> confirm fails and keeps previous accepted latest.
        String regenId = regenerated.path("id").asText();
        exec("UPDATE course_task_progress SET completed=FALSE, completed_at=NULL "
                + "WHERE course_id=" + course + " AND student_id=" + studentId);
        assertEquals(400402, json(send(teacher, WEB_ORIGIN, "POST",
                base + "/class-summary-drafts/" + regenId + "/confirm", "{\"summary\":\"不应覆盖\"}", Map.of())).path("code").asInt());
        assertEquals("SOURCE_CHANGED", queryString("SELECT invalidated_reason FROM agent_draft WHERE id=" + regenId));
        var afterStale = okData(send(teacher, WEB_ORIGIN, "GET", base + "/class-summary", null, Map.of()));
        assertEquals(edited, afterStale.path("latest").path("summary").asText());
        assertTrue(afterStale.path("pendingDraft").isNull());

        // Invalid/oversized model output and failed provider keep latest intact and manual page usable.
        CHAT_DEFAULT.set("{\"action\":\"final\",\"summary\":\"访问未授权字段\",\"studentId\":1}");
        assertEquals(400410, json(send(teacher, WEB_ORIGIN, "POST",
                base + "/class-summary-generations", null, Map.of())).path("code").asInt());
        CHAT_DEFAULT.set("ERROR");
        assertEquals(400416, json(send(teacher, WEB_ORIGIN, "POST",
                base + "/class-summary-generations", null, Map.of())).path("code").asInt());
        assertEquals(edited, okData(send(teacher, WEB_ORIGIN, "GET", base + "/class-summary", null, Map.of()))
                .path("latest").path("summary").asText());
        assertOk(send(teacher, WEB_ORIGIN, "GET", "/api/web/courses/" + course + "/analytics", null, Map.of()));
    }

    @Test
    void courseSwitchIsOwnerOnlyAndBlocksSummaryWhileManualPathsStayAvailable() throws Exception {
        seedUser("sw_admin", "Admin", "admin", "admin");
        long teacherId = seedUser("sw_teacher", "Owner", "teacher", "teacher");
        long collabId = seedUser("sw_collab", "Collab", "teacher", "teacher");
        long studentId = seedUser("sw_student", "Student", "student", "student");
        String admin = login(WEB_ORIGIN, "sw_admin", "/api/web/auth/login");
        String teacher = login(WEB_ORIGIN, "sw_teacher", "/api/web/auth/login");
        String collab = login(WEB_ORIGIN, "sw_collab", "/api/web/auth/login");
        String student = login(MOBILE_ORIGIN, "sw_student", "/api/mobile/auth/login");
        configureChatModel(admin, "sw-chat", "chat-switch");
        long course = createOpenCourse(teacher, "开关课程", "1班", studentId);
        insertTeacherMember(course, collabId);
        long preparing = createCourse(teacher, "筹备课程", "2班");
        long point = seedPoint(course, "开关知识点");
        String settings = "/api/web/courses/" + course + "/agent/settings";
        String summaryBase = "/api/web/courses/" + course + "/agent";

        var ownerView = okData(send(teacher, WEB_ORIGIN, "GET", settings, null, Map.of()));
        assertTrue(ownerView.path("enabled").asBoolean());
        assertTrue(ownerView.path("platformAllowed").asBoolean());
        assertTrue(ownerView.path("canManage").asBoolean());
        assertEquals(0, ownerView.path("version").asInt());
        var collabView = okData(send(collab, WEB_ORIGIN, "GET", settings, null, Map.of()));
        assertTrue(collabView.path("enabled").asBoolean());
        assertFalse(collabView.path("canManage").asBoolean());
        assertEquals(403, send(admin, WEB_ORIGIN, "GET", settings, null, Map.of()).statusCode());
        assertEquals(403, send(student, WEB_ORIGIN, "GET", settings, null, Map.of()).statusCode());

        // Pending draft created before disabling: create while enabled, then disable, then confirm is blocked.
        CHAT_DEFAULT.set("{\"action\":\"final\",\"summary\":\"禁用前草案\"}");
        var pending = okData(send(teacher, WEB_ORIGIN, "POST", summaryBase + "/class-summary-generations", null, Map.of()));
        String pendingId = pending.path("id").asText();

        // Only the course owner can update; collaborator/admin and stale version are rejected.
        assertEquals(403, send(collab, WEB_ORIGIN, "PUT", settings,
                "{\"enabled\":false,\"version\":0}", Map.of()).statusCode());
        assertEquals(403, send(admin, WEB_ORIGIN, "PUT", settings,
                "{\"enabled\":false,\"version\":0}", Map.of()).statusCode());
        var disabled = okData(send(teacher, WEB_ORIGIN, "PUT", settings,
                "{\"enabled\":false,\"version\":0}", Map.of()));
        assertFalse(disabled.path("enabled").asBoolean());
        assertEquals(1, disabled.path("version").asInt());
        assertEquals(200901, json(send(teacher, WEB_ORIGIN, "PUT", settings,
                "{\"enabled\":true,\"version\":0}", Map.of())).path("code").asInt());
        assertFalse(okData(send(collab, WEB_ORIGIN, "GET", settings, null, Map.of())).path("enabled").asBoolean());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type='COURSE_AI_SETTING_UPDATED' "
                + "AND detail->>'courseId'='" + course + "' AND detail->>'newStatus'='DISABLED'"));

        // Disabled blocks summary generation and pending confirmation, while manual analytics/plan remain usable.
        assertEquals(400407, json(send(teacher, WEB_ORIGIN, "POST",
                summaryBase + "/class-summary-drafts/" + pendingId + "/confirm",
                "{\"summary\":\"停用期间不可采纳\"}", Map.of())).path("code").asInt());
        assertEquals("PENDING", queryString("SELECT status FROM agent_draft WHERE id=" + pendingId));
        assertEquals(400407, json(send(teacher, WEB_ORIGIN, "POST",
                summaryBase + "/class-summary-generations", null, Map.of())).path("code").asInt());
        assertEquals(200002, json(send(teacher, WEB_ORIGIN, "POST",
                "/api/web/courses/" + preparing + "/agent/class-summary-generations", null, Map.of())).path("code").asInt());
        assertEquals(0, queryInt("SELECT COUNT(*) FROM agent_run WHERE course_id=" + preparing));
        assertOk(send(teacher, WEB_ORIGIN, "GET", "/api/web/courses/" + course + "/analytics", null, Map.of()));
        assertOk(send(teacher, WEB_ORIGIN, "GET", "/api/web/courses/" + course + "/conversations", null, Map.of()));
        var manualPlan = okData(send(student, MOBILE_ORIGIN, "POST",
                "/api/mobile/courses/" + course + "/study-plan",
                "{\"goal\":\"停用仍可手动制定\",\"dailyBudgetMinutes\":60,\"items\":[{\"date\":\"" + TODAY
                        + "\",\"content\":\"手动复习\",\"estimatedMinutes\":20,\"type\":\"POINT\",\"pointId\":" + point + "}]}",
                Map.of()));
        assertEquals("ACTIVE", manualPlan.path("status").asText());

        // Re-enable: pending draft still valid and can be accepted; version advances.
        var enabled = okData(send(teacher, WEB_ORIGIN, "PUT", settings,
                "{\"enabled\":true,\"version\":1}", Map.of()));
        assertTrue(enabled.path("enabled").asBoolean());
        assertEquals(2, enabled.path("version").asInt());
        var accepted = okData(send(teacher, WEB_ORIGIN, "POST",
                summaryBase + "/class-summary-drafts/" + pendingId + "/confirm",
                "{\"summary\":\"恢复后采纳\"}", Map.of()));
        assertEquals("ACCEPTED", accepted.path("status").asText());

        // Platform switch disables effective course switch and blocks generation without changing manual switch choice.
        agentProperties.setEnabled(false);
        var platformOff = okData(send(teacher, WEB_ORIGIN, "GET", settings, null, Map.of()));
        assertFalse(platformOff.path("platformAllowed").asBoolean());
        assertFalse(platformOff.path("enabled").asBoolean());
        assertEquals(400407, json(send(teacher, WEB_ORIGIN, "POST",
                summaryBase + "/class-summary-generations", null, Map.of())).path("code").asInt());
        agentProperties.setEnabled(true);
        assertTrue(okData(send(teacher, WEB_ORIGIN, "GET", settings, null, Map.of())).path("enabled").asBoolean());
        assertNotNull(teacherId);
        assertNotNull(collabId);
    }

    @Test
    void disablingDuringSummaryGenerationBlocksLateResult() throws Exception {
        seedUser("late_admin", "Admin", "admin", "admin");
        seedUser("late_teacher", "Owner", "teacher", "teacher");
        long studentId = seedUser("late_student", "Student", "student", "student");
        String admin = login(WEB_ORIGIN, "late_admin", "/api/web/auth/login");
        String teacher = login(WEB_ORIGIN, "late_teacher", "/api/web/auth/login");
        configureChatModel(admin, "late-chat", "chat-late");
        long course = createOpenCourse(teacher, "迟到课程", "1班", studentId);
        String base = "/api/web/courses/" + course + "/agent";
        CHAT_DEFAULT.set("{\"action\":\"final\",\"summary\":\"迟到摘要\"}");
        CHAT_DELAY_MS.set(1200);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<HttpResponse<byte[]>> inFlight = pool.submit(() -> send(teacher, WEB_ORIGIN, "POST",
                    base + "/class-summary-generations", null, Map.of()));
            long deadline = System.currentTimeMillis() + 5000;
            while (CHAT_HITS.get() == 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertTrue(CHAT_HITS.get() >= 1);
            okData(send(teacher, WEB_ORIGIN, "PUT", base + "/settings",
                    "{\"enabled\":false,\"version\":0}", Map.of()));
            HttpResponse<byte[]> response = inFlight.get(10, TimeUnit.SECONDS);
            assertEquals(400407, json(response).path("code").asInt());
            assertEquals(0, queryInt("SELECT COUNT(*) FROM agent_draft WHERE summary_basis IS NOT NULL"));
            assertEquals("COURSE_DISABLED", queryString("SELECT failure_code FROM agent_run "
                    + "WHERE scene='CLASS_SUMMARY' ORDER BY id DESC LIMIT 1"));
        } finally {
            pool.shutdownNow();
            CHAT_DELAY_MS.set(0);
        }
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

    private long seedCompletedTask(long courseId, long teacherId, long studentId, String title) throws Exception {
        long taskId;
        LocalDateTime due = TODAY.plusDays(1).atTime(15, 59);
        try (Connection conn = jdbc();
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_task (course_id, title, task_type, instructions, estimated_minutes,
                                              priority, requirement, completion_mode, due_at, status, source,
                                              created_by, updated_by, published_by, published_at, version, creator, updater)
                     VALUES (?, ?, 'STUDY', 'instructions', 30, 'NORMAL', 'REQUIRED', 'SELF_MARK', ?, 'PUBLISHED', 'MANUAL',
                             ?, ?, ?, CURRENT_TIMESTAMP AT TIME ZONE 'UTC', 1, 'test', 'test')
                     RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setString(2, title);
            ps.setTimestamp(3, Timestamp.valueOf(due));
            ps.setLong(4, teacherId);
            ps.setLong(5, teacherId);
            ps.setLong(6, teacherId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                taskId = rs.getLong(1);
            }
        }
        try (Connection conn = jdbc()) {
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO course_task_assignment (course_id, task_id, student_id, source, required_for_student)
                    VALUES (?, ?, ?, 'PUBLISH', TRUE)
                    """)) {
                ps.setLong(1, courseId);
                ps.setLong(2, taskId);
                ps.setLong(3, studentId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO course_task_progress (course_id, task_id, student_id, first_viewed_at, last_viewed_at,
                                                      completed, completed_at, version)
                    VALUES (?, ?, ?, CURRENT_TIMESTAMP AT TIME ZONE 'UTC', CURRENT_TIMESTAMP AT TIME ZONE 'UTC',
                            TRUE, CURRENT_TIMESTAMP AT TIME ZONE 'UTC', 1)
                    """)) {
                ps.setLong(1, courseId);
                ps.setLong(2, taskId);
                ps.setLong(3, studentId);
                ps.executeUpdate();
            }
        }
        return taskId;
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
        exec("INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source) "
                + "VALUES (" + courseId + ", " + userId + ", 'STUDENT', 'ACTIVE', 'STUDENT_SINGLE_ADD')");
    }

    private void insertTeacherMember(long courseId, long userId) throws Exception {
        exec("INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source) "
                + "VALUES (" + courseId + ", " + userId + ", 'TEACHER', 'ACTIVE', 'TEACHER_ADD')");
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
        String token = json(resp).path("data").path("accessToken").asString();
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

    private void exec(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(sql);
        }
    }

    private int queryInt(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private String queryString(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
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
