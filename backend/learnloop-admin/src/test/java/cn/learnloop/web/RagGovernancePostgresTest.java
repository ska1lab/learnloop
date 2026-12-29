package cn.learnloop.web;

import cn.learnloop.system.ai.monitoring.maintenance.AiGovernanceMaintenanceResult;
import cn.learnloop.system.ai.monitoring.maintenance.AiGovernanceMaintenanceService;
import cn.learnloop.system.ai.qa.maintenance.QaMaintenanceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M3-E09 反馈、课程质量汇总、平台运行概览、维护性重建与留存治理真实 PostgreSQL 集成测试（Issue #103）。
 * 覆盖 G01–G03、D02、H09、H19、H26、H28–H29。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RagGovernancePostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m3_gov_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m3gov:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "GovTest-2026!";
    private static final String MASTER_KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AiGovernanceMaintenanceService governanceMaintenanceService;

    @Autowired
    private QaMaintenanceService qaMaintenanceService;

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
                // best effort cleanup
            }
        }));
        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "6");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.demo.enabled", () -> "false");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
        registry.add("learnloop.indexing.enabled", () -> "false");
        registry.add("learnloop.qa.enabled", () -> "false");
        registry.add("learnloop.qa.maintenance.enabled", () -> "false");
        registry.add("learnloop.material.maintenance.enabled", () -> "false");
        registry.add("learnloop.ai.retention.enabled", () -> "false");
        registry.add("learnloop.ai.security.master-keys", () -> "v1:" + MASTER_KEY);
        registry.add("learnloop.ai.security.active-key-version", () -> "v1");
    }

    @Test
    void feedbackQualityPrivacyMonitoringRebuildAndRetentionWorkEndToEnd() throws Exception {
        long teacherId = insertUser("gov_teacher_" + TEST_ID, "教师甲", "teacher", "teacher");
        long dualId = insertUser("gov_dual_" + TEST_ID, "兼管乙", "teacher", "teacher", "admin");
        long adminId = insertUser("gov_admin_" + TEST_ID, "独立管理员", "admin", "admin");
        long[] modelRefs = insertDummyModelConfig();
        long modelConfigId = modelRefs[0];
        long modelVersionId = modelRefs[1];
        long[] students = new long[5];
        for (int i = 0; i < 5; i++) {
            students[i] = insertUser("gov_stu_" + i + "_" + TEST_ID, "学生" + i, "student", "student");
        }

        long courseId = insertCourse(teacherId, "GOV-C1-" + TEST_ID, "ONGOING");
        for (long sid : students) {
            addMember(courseId, sid, "STUDENT");
        }

        String teacherToken = login("gov_teacher_" + TEST_ID, "WEB");
        String dualToken = login("gov_dual_" + TEST_ID, "WEB");
        String adminToken = login("gov_admin_" + TEST_ID, "WEB");
        String stu0Token = login("gov_stu_0_" + TEST_ID, "MOBILE");
        String stu1Token = login("gov_stu_1_" + TEST_ID, "MOBILE");

        // Empty denominator (G01)
        JsonNode emptyQuality = getJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/qa-quality?preset=LAST_7_DAYS").path("data");
        assertEquals(0, emptyQuality.path("effectiveTurnCount").asInt());
        assertFalse(emptyQuality.path("qaBreakdownVisible").asBoolean());
        assertFalse(emptyQuality.path("qaPrivacySuppressed").asBoolean());
        assertTrue(emptyQuality.path("answeredRate").isNull());
        assertTrue(emptyQuality.path("helpfulRate").isNull());

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
        long teacherConv = insertConversation(courseId, teacherId, "教师试问");
        insertTurn(courseId, teacherConv, teacherId, "教师问题", "COMPLETED", "ANSWERED", now.minusHours(1));

        long[] stuConvs = new long[5];
        long[] stuTurns = new long[5];
        String[] results = {"ANSWERED", "ANSWERED", "PARTIALLY_ANSWERED", "INSUFFICIENT_EVIDENCE", "ANSWERED"};
        for (int i = 0; i < 5; i++) {
            stuConvs[i] = insertConversation(courseId, students[i], "学生会话" + i);
            stuTurns[i] = insertTurn(courseId, stuConvs[i], students[i], "学生敏感问题-" + i,
                    "COMPLETED", results[i], now.minusHours(2));
        }
        // Excluded turns: technical failure, cancelled, timed out, non-effective business result
        long failedTurn = insertTurn(courseId, stuConvs[0], students[0], "失败问题", "FAILED", null, now.minusHours(1));
        insertTurn(courseId, stuConvs[0], students[0], "取消问题", "CANCELLED", null, now.minusHours(1));
        insertTurn(courseId, stuConvs[0], students[0], "超时问题", "TIMED_OUT", null, now.minusHours(1));
        insertTurn(courseId, stuConvs[0], students[0], "无资料", "COMPLETED", "NO_AVAILABLE_MATERIAL", now.minusHours(1));

        // 4 students in range initially? Check 5 vs 4 by moving 5th student outside LAST_7_DAYS
        exec("UPDATE rag_qa_turn SET accepted_at = ? WHERE id = ?", Timestamp.valueOf(now.minusDays(10)), stuTurns[4]);
        JsonNode fourStuQuality = getJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/qa-quality?preset=LAST_7_DAYS").path("data");
        assertEquals(4, fourStuQuality.path("participatingStudentCount").asInt());
        assertEquals(4, fourStuQuality.path("effectiveTurnCount").asInt());
        assertFalse(fourStuQuality.path("qaBreakdownVisible").asBoolean());
        assertTrue(fourStuQuality.path("qaPrivacySuppressed").asBoolean());
        assertTrue(fourStuQuality.path("answeredCount").isNull());
        assertTrue(fourStuQuality.path("answeredRate").isNull());

        // Move 5th student back into window => 5 QA students visible, feedback still 0
        exec("UPDATE rag_qa_turn SET accepted_at = ? WHERE id = ?", Timestamp.valueOf(now.minusHours(2)), stuTurns[4]);
        JsonNode fiveStuQuality = getJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/qa-quality?preset=LAST_7_DAYS").path("data");
        assertEquals(5, fiveStuQuality.path("participatingStudentCount").asInt());
        assertEquals(5, fiveStuQuality.path("effectiveTurnCount").asInt());
        assertTrue(fiveStuQuality.path("qaBreakdownVisible").asBoolean());
        assertEquals(3, fiveStuQuality.path("answeredCount").asInt());
        assertEquals(1, fiveStuQuality.path("partiallyAnsweredCount").asInt());
        assertEquals(1, fiveStuQuality.path("refusalCount").asInt());
        assertEquals(0.6, fiveStuQuality.path("answeredRate").asDouble(), 1e-6);

        // H19: student 1 cannot submit or withdraw feedback on student 0's turn
        JsonNode crossUserFb = sendJson(stu1Token, MOBILE_ORIGIN, "PUT",
                "/api/mobile/courses/" + courseId + "/conversations/" + stuConvs[0] + "/turns/" + stuTurns[0] + "/feedback",
                "{\"rating\":\"HELPFUL\"}", Map.of());
        assertEquals(300401, crossUserFb.path("code").asInt());
        JsonNode crossUserWithdraw = sendJson(stu1Token, MOBILE_ORIGIN, "DELETE",
                "/api/mobile/courses/" + courseId + "/conversations/" + stuConvs[0] + "/turns/" + stuTurns[0] + "/feedback",
                null, Map.of());
        assertEquals(300401, crossUserWithdraw.path("code").asInt());

        // Failed turn cannot receive feedback
        JsonNode failedFb = sendJson(stu0Token, MOBILE_ORIGIN, "PUT",
                "/api/mobile/courses/" + courseId + "/conversations/" + stuConvs[0] + "/turns/" + failedTurn + "/feedback",
                "{\"rating\":\"HELPFUL\"}", Map.of());
        assertEquals(300501, failedFb.path("code").asInt());

        // 4 students submit feedback => feedback breakdown suppressed (H28)
        for (int i = 0; i < 4; i++) {
            String token = login("gov_stu_" + i + "_" + TEST_ID, "MOBILE");
            String body = i == 3
                    ? "{\"rating\":\"UNHELPFUL\",\"reasonCode\":\"FALSE_REFUSAL\",\"comment\":\"隐私自由文本说明\"}"
                    : "{\"rating\":\"HELPFUL\"}";
            JsonNode res = sendJson(token, MOBILE_ORIGIN, "PUT",
                    "/api/mobile/courses/" + courseId + "/conversations/" + stuConvs[i] + "/turns/" + stuTurns[i] + "/feedback",
                    body, Map.of());
            assertEquals(0, res.path("code").asInt());
        }
        JsonNode fourFbQuality = getJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/qa-quality?preset=LAST_7_DAYS").path("data");
        assertTrue(fourFbQuality.path("qaBreakdownVisible").asBoolean());
        assertEquals(4, fourFbQuality.path("feedbackStudentCount").asInt());
        assertFalse(fourFbQuality.path("feedbackBreakdownVisible").asBoolean());
        assertTrue(fourFbQuality.path("feedbackPrivacySuppressed").asBoolean());
        assertTrue(fourFbQuality.path("helpfulRate").isNull());
        assertTrue(fourFbQuality.path("unhelpfulReasons").isNull());

        // Repeat PUT on student 4's turn verifies edit (HELPFUL -> UNHELPFUL increments version)
        String stu4Token = login("gov_stu_4_" + TEST_ID, "MOBILE");
        JsonNode initialEdit = sendJson(stu4Token, MOBILE_ORIGIN, "PUT",
                "/api/mobile/courses/" + courseId + "/conversations/" + stuConvs[4] + "/turns/" + stuTurns[4] + "/feedback",
                "{\"rating\":\"HELPFUL\"}", Map.of());
        assertEquals(0, initialEdit.path("code").asInt());
        assertEquals(1, initialEdit.path("data").path("version").asInt());
        JsonNode updatedEdit = sendJson(stu4Token, MOBILE_ORIGIN, "PUT",
                "/api/mobile/courses/" + courseId + "/conversations/" + stuConvs[4] + "/turns/" + stuTurns[4] + "/feedback",
                "{\"rating\":\"UNHELPFUL\",\"reasonCode\":\"INACCURATE\",\"comment\":\"绝对不能泄露\"}", Map.of());
        assertEquals(0, updatedEdit.path("code").asInt());
        assertEquals(2, updatedEdit.path("data").path("version").asInt());
        assertEquals("UNHELPFUL", updatedEdit.path("data").path("rating").asString());
        assertEquals("INACCURATE", updatedEdit.path("data").path("reasonCode").asString());

        HttpResponse<byte[]> fiveFbResp = send(teacherToken, WEB_ORIGIN, "GET",
                "/api/web/courses/" + courseId + "/qa-quality?preset=LAST_7_DAYS", null, Map.of());
        String fiveFbRaw = new String(fiveFbResp.body(), StandardCharsets.UTF_8);
        assertFalse(fiveFbRaw.contains("隐私自由文本说明"));
        assertFalse(fiveFbRaw.contains("绝对不能泄露"));
        assertFalse(fiveFbRaw.contains("学生敏感问题"));
        assertFalse(fiveFbRaw.contains("gov_stu_"));
        JsonNode fiveFbData = JSON.readTree(fiveFbRaw).path("data");
        assertTrue(fiveFbData.path("feedbackBreakdownVisible").asBoolean());
        assertEquals(3, fiveFbData.path("helpfulCount").asInt());
        assertEquals(2, fiveFbData.path("unhelpfulCount").asInt());
        assertEquals(0.6, fiveFbData.path("helpfulRate").asDouble(), 1e-6);
        assertEquals(1.0, fiveFbData.path("feedbackParticipationRate").asDouble(), 1e-6);

        // Withdraw 1 feedback => drops back to 4 students, suppressed again
        assertEquals(0, sendJson(stu4Token, MOBILE_ORIGIN, "DELETE",
                "/api/mobile/courses/" + courseId + "/conversations/" + stuConvs[4] + "/turns/" + stuTurns[4] + "/feedback",
                null, Map.of()).path("code").asInt());
        JsonNode afterWithdraw = getJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/qa-quality?preset=LAST_7_DAYS").path("data");
        assertEquals(4, afterWithdraw.path("feedbackStudentCount").asInt());
        assertTrue(afterWithdraw.path("feedbackPrivacySuppressed").asBoolean());
        assertTrue(afterWithdraw.path("helpfulRate").isNull());

        // H09: dual-role teacher blocked from monitoring & rebuild with MANAGEMENT_SCOPE_DENIED
        assertEquals(403, send(dualToken, WEB_ORIGIN, "GET",
                "/api/web/system/ai-monitoring/overview", null, Map.of()).statusCode());
        assertEquals(403, send(dualToken, WEB_ORIGIN, "POST",
                "/api/web/system/ai-monitoring/courses/" + courseId + "/rebuild", null,
                Map.of("Idempotency-Key", "dual-attempt-1")).statusCode());
        assertTrue(queryLong("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'MANAGEMENT_SCOPE_DENIED' AND actor_user_id = " + dualId) >= 1);

        // G02: invocation logs with missing tokens -> usageProvided=false, then add reported tokens
        insertInvocation(modelConfigId, modelVersionId, "EMBEDDING", "EMBEDDING", now, 100, true, null, 0, null, null, null);
        insertInvocation(modelConfigId, modelVersionId, "ANSWER_GENERATION", "CHAT", now, 300, false, "TIMEOUT", 2, 504, null, null);
        JsonNode overviewNoTokens = getJson(adminToken, WEB_ORIGIN,
                "/api/web/system/ai-monitoring/overview").path("data");
        assertEquals(2, overviewNoTokens.path("todayTotalCalls").asInt());
        assertEquals(1, overviewNoTokens.path("todaySuccessCalls").asInt());
        assertEquals(1, overviewNoTokens.path("todayFailureCalls").asInt());
        assertEquals(2, overviewNoTokens.path("todayTotalRetries").asInt());
        assertFalse(overviewNoTokens.path("tokenUsage").path("usageProvided").asBoolean());

        insertInvocation(modelConfigId, modelVersionId, "CITATION_REPAIR", "CHAT", now, 200, true, null, 1, 200, 120, 40);
        insertInvocation(modelConfigId, modelVersionId, "RETRIEVAL_DIAGNOSTIC", "EMBEDDING", now, 80, true, null, 0, 200, 10, 0);
        insertInvocation(modelConfigId, modelVersionId, "ADMIN_CONNECTIVITY_TEST", "CHAT", now, 90, true, null, 0, 200, 5, 5);
        // Seed an active encrypted CHAT model to verify H26 masking (no ciphertext/nonce/plaintext leak)
        long[] activeChatRefs = insertActiveEncryptedChatModel("encrypted-cipher-sentinel", "nonce-sentinel", "****9999");
        assertTrue(activeChatRefs[0] > 0 && activeChatRefs[1] > 0);
        try {
            HttpResponse<byte[]> overviewResp = send(adminToken, WEB_ORIGIN, "GET",
                    "/api/web/system/ai-monitoring/overview", null, Map.of());
            String overviewRaw = new String(overviewResp.body(), StandardCharsets.UTF_8);
            assertFalse(overviewRaw.contains("学生敏感问题"));
            assertFalse(overviewRaw.contains("隐私自由文本说明"));
            assertFalse(overviewRaw.contains("encrypted-cipher-sentinel"));
            assertFalse(overviewRaw.contains("nonce-sentinel"));
            assertFalse(overviewRaw.contains("credentialCiphertext"));
            JsonNode overviewData = JSON.readTree(overviewRaw).path("data");
            assertTrue(overviewData.path("activeChatModel").path("credentialPresent").asBoolean());
            assertEquals("****9999", overviewData.path("activeChatModel").path("credentialMask").asString());
            assertEquals(5, overviewData.path("todayTotalCalls").asInt());
            assertEquals(3, overviewData.path("todayTotalRetries").asInt());
            assertEquals(154.0, overviewData.path("todayAvgDurationMs").asDouble(), 1e-6);
            assertEquals(280.0, overviewData.path("todayP95DurationMs").asDouble(), 1e-6);
            assertTrue(overviewData.path("tokenUsage").path("usageProvided").asBoolean());
            assertEquals(180, overviewData.path("tokenUsage").path("totalTokens").asInt());
            assertEquals(1, overviewData.path("failureCounts").size());
            assertEquals("TIMEOUT", overviewData.path("failureCounts").get(0).path("failureCategory").asString());
            assertEquals(1, overviewData.path("failureCounts").get(0).path("count").asInt());

            Map<String, JsonNode> byPurpose = new HashMap<>();
            for (JsonNode p : overviewData.path("purposeStats")) {
                byPurpose.put(p.path("purpose").asString(), p);
            }
            assertEquals(7, byPurpose.size());
            assertEquals(1, byPurpose.get("EMBEDDING").path("totalCalls").asInt());
            assertEquals(0, byPurpose.get("EMBEDDING").path("totalRetries").asInt());
            assertEquals(1, byPurpose.get("ANSWER_GENERATION").path("totalCalls").asInt());
            assertEquals(2, byPurpose.get("ANSWER_GENERATION").path("totalRetries").asInt());
            assertEquals(1, byPurpose.get("CITATION_REPAIR").path("totalCalls").asInt());
            assertEquals(1, byPurpose.get("CITATION_REPAIR").path("totalRetries").asInt());
            assertEquals(1, byPurpose.get("RETRIEVAL_DIAGNOSTIC").path("totalCalls").asInt());
            assertEquals(0, byPurpose.get("RETRIEVAL_DIAGNOSTIC").path("totalRetries").asInt());
            assertEquals(1, byPurpose.get("ADMIN_CONNECTIVITY_TEST").path("totalCalls").asInt());
            assertEquals(0, byPurpose.get("ADMIN_CONNECTIVITY_TEST").path("totalRetries").asInt());
            assertEquals(0, byPurpose.get("AGENT_GENERATION").path("totalCalls").asInt());
            assertEquals(0, byPurpose.get("AGENT_TOOL_RETRIEVAL").path("totalCalls").asInt());
        } finally {
            exec("UPDATE ai_model_config SET active_version_id = NULL WHERE id = ?", activeChatRefs[0]);
            exec("DELETE FROM ai_model_config_version WHERE config_id = ?", activeChatRefs[0]);
            exec("DELETE FROM ai_model_config WHERE id = ?", activeChatRefs[0]);
        }

        // D02 + H29: admin maintenance rebuild on archived course + idempotency + audit failure rollback
        long archivedCourse = insertCourse(teacherId, "GOV-ARCH-" + TEST_ID, "ARCHIVED");
        long matId = insertMaterial(archivedCourse, "机密讲义名称绝不可泄露");
        long verId = insertMaterialVersion(archivedCourse, matId, 1, "CURRENT", "READY");
        exec("UPDATE course_material SET current_version_id = ? WHERE id = ?", verId, matId);
        // Ensure admin overview does not leak material name
        long spaceId = insertEmbeddingSpace(modelVersionId);
        exec("INSERT INTO rag_course_index_state (course_id, state, required_space_id, required_at, required_by) VALUES (?, 'REBUILD_REQUIRED', ?, ?, ?)",
                archivedCourse, spaceId, Timestamp.valueOf(now), adminId);
        exec("INSERT INTO rag_course_rebuild_target (course_id, space_id, material_id, version_id, state) VALUES (?, ?, ?, ?, 'PENDING')",
                archivedCourse, spaceId, matId, verId);

        String ovWithCourse = new String(send(adminToken, WEB_ORIGIN, "GET",
                "/api/web/system/ai-monitoring/overview", null, Map.of()).body(), StandardCharsets.UTF_8);
        assertFalse(ovWithCourse.contains("机密讲义名称绝不可泄露"));
        assertTrue(ovWithCourse.contains("GOV-ARCH-" + TEST_ID));

        // H29: inject audit failure trigger -> rebuild rolls back and returns 503
        exec("CREATE OR REPLACE FUNCTION fail_gov_audit() RETURNS trigger AS $$ BEGIN RAISE EXCEPTION 'injected'; END; $$ LANGUAGE plpgsql");
        exec("CREATE TRIGGER trg_fail_gov_audit BEFORE INSERT ON sys_audit_log FOR EACH ROW EXECUTE FUNCTION fail_gov_audit()");
        try {
            HttpResponse<byte[]> failedRebuild = send(adminToken, WEB_ORIGIN, "POST",
                    "/api/web/system/ai-monitoring/courses/" + archivedCourse + "/rebuild",
                    null, Map.of("Idempotency-Key", "admin-rebuild-fail"));
            assertEquals(503, failedRebuild.statusCode());
            assertEquals(0L, queryLong("SELECT COUNT(*) FROM rag_index_job WHERE course_id = " + archivedCourse));
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_fail_gov_audit ON sys_audit_log");
            exec("DROP FUNCTION IF EXISTS fail_gov_audit()");
        }

        // Normal rebuild + idempotent replay
        JsonNode rebuildOk = sendJson(adminToken, WEB_ORIGIN, "POST",
                "/api/web/system/ai-monitoring/courses/" + archivedCourse + "/rebuild",
                null, Map.of("Idempotency-Key", "admin-rebuild-ok"));
        assertEquals(0, rebuildOk.path("code").asInt());
        assertEquals(1, rebuildOk.path("data").path("enqueuedCount").asInt());
        JsonNode rebuildReplay = sendJson(adminToken, WEB_ORIGIN, "POST",
                "/api/web/system/ai-monitoring/courses/" + archivedCourse + "/rebuild",
                null, Map.of("Idempotency-Key", "admin-rebuild-ok"));
        assertEquals(0, rebuildReplay.path("code").asInt());
        assertEquals(1, rebuildReplay.path("data").path("enqueuedCount").asInt());
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM rag_index_job WHERE course_id = " + archivedCourse));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AI_MAINTENANCE_REBUILD_REQUESTED' AND detail->>'courseId' = '" + archivedCourse + "'"));

        // G03: retention cleanup is reentrant and preserves active jobs & outbox
        LocalDateTime expired = now.minusDays(95);
        long oldLogId = insertInvocationAt(modelConfigId, modelVersionId, "EMBEDDING", "EMBEDDING", expired, expired);
        exec("INSERT INTO rag_index_job (course_id, material_id, version_id, job_kind, status, finished_at, create_time, update_time) "
                + "VALUES (?, ?, ?, 'REBUILD', 'SUCCEEDED', ?, ?, ?)",
                archivedCourse, matId, verId, Timestamp.valueOf(expired), Timestamp.valueOf(expired), Timestamp.valueOf(expired));
        exec("INSERT INTO ai_idempotency_record (actor_user_id, operation, scope_key, idem_key, request_hash, state, response_code, response_json, created_at, updated_at, expires_at) "
                + "VALUES (?, 'AI_ADMIN_COURSE_REBUILD', '1', 'expired-k', ?, 'COMPLETED', 0, '{}'::jsonb, ?, ?, ?)",
                adminId, "0".repeat(64), Timestamp.valueOf(expired), Timestamp.valueOf(expired), Timestamp.valueOf(now.minusHours(1)));
        exec("INSERT INTO sys_audit_outbox (event_id, event_type, payload, retry_count, next_retry_at, created_at) "
                + "VALUES ('outbox-gov-1', 'AI_MODEL_DISABLED', '{}'::jsonb, 0, ?, ?)",
                Timestamp.valueOf(now), Timestamp.valueOf(expired));

        // Deleted conversation older than 30 days (with terminal turn) vs active turn guard
        long delConv = insertConversation(courseId, students[0], "待清理会话");
        insertTurn(courseId, delConv, students[0], "待清理问题", "COMPLETED", "ANSWERED", now.minusDays(35));
        exec("UPDATE rag_conversation SET deleted = TRUE, deleted_at = ? WHERE id = ?", Timestamp.valueOf(now.minusDays(31)), delConv);

        long delActiveConv = insertConversation(courseId, students[1], "含活动轮次已删会话");
        insertTurn(courseId, delActiveConv, students[1], "活动问题", "PENDING", null, now.minusDays(35));
        exec("UPDATE rag_conversation SET deleted = TRUE, deleted_at = ? WHERE id = ?", Timestamp.valueOf(now.minusDays(31)), delActiveConv);

        // Old FAILED job linked to an unresolved FAILED rebuild target must be retained
        long keptMat = insertMaterial(archivedCourse, "未解决失败目标资料");
        long keptVer = insertMaterialVersion(archivedCourse, keptMat, 1, "CURRENT", "FAILED");
        exec("UPDATE course_material SET current_version_id = ? WHERE id = ?", keptVer, keptMat);
        exec("INSERT INTO rag_course_rebuild_target (course_id, space_id, material_id, version_id, state) VALUES (?, ?, ?, ?, 'FAILED')",
                archivedCourse, spaceId, keptMat, keptVer);
        exec("INSERT INTO rag_index_job (course_id, material_id, version_id, job_kind, status, finished_at, create_time, update_time) "
                + "VALUES (?, ?, ?, 'REBUILD', 'FAILED', ?, ?, ?)",
                archivedCourse, keptMat, keptVer, Timestamp.valueOf(expired), Timestamp.valueOf(expired), Timestamp.valueOf(expired));

        AiGovernanceMaintenanceResult firstRun = governanceMaintenanceService.runOnce();
        assertTrue(firstRun.invocationLogsDeleted() >= 1);
        assertTrue(firstRun.terminalIndexJobsDeleted() >= 1);
        assertTrue(firstRun.expiredIdempotencyDeleted() >= 1);
        assertEquals(0L, queryLong("SELECT COUNT(*) FROM ai_invocation_log WHERE id = " + oldLogId));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM rag_index_job WHERE course_id = " + archivedCourse + " AND status = 'PENDING'"));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM rag_index_job WHERE course_id = " + archivedCourse + " AND version_id = " + keptVer + " AND status = 'FAILED'"));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM sys_audit_outbox WHERE event_id = 'outbox-gov-1'"));

        AiGovernanceMaintenanceResult secondRun = governanceMaintenanceService.runOnce();
        assertEquals(0, secondRun.invocationLogsDeleted());
        assertEquals(0, secondRun.terminalIndexJobsDeleted());
        assertEquals(0, secondRun.expiredIdempotencyDeleted());

        assertEquals(1, qaMaintenanceService.runOnce());
        assertEquals(0, qaMaintenanceService.runOnce());
        assertEquals(0L, queryLong("SELECT COUNT(*) FROM rag_qa_turn WHERE conversation_id = " + delConv));
        assertNotNull(queryString("SELECT purged_at::text FROM rag_conversation WHERE id = " + delConv));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM rag_qa_turn WHERE conversation_id = " + delActiveConv));
    }

    @Test
    void withdrawFeedbackRejectsProtectedTurnsAndKeepsFeedbackIntact() throws Exception {
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long teacherId = insertUser("p101_t_" + id, "教师", "teacher", "teacher");
        long studentId = insertUser("p101_s_" + id, "学生", "student", "student");
        long courseId = insertCourse(teacherId, "P101-" + id, "ONGOING");
        addMember(courseId, studentId, "STUDENT");
        long[] modelRefs = insertDummyModelConfig();
        long spaceId = insertEmbeddingSpace(modelRefs[1]);

        long matDirect = insertMaterial(courseId, "直接引用资料");
        long verDirect = insertMaterialVersion(courseId, matDirect, 1, "CURRENT", "READY");
        exec("UPDATE course_material SET current_version_id = ? WHERE id = ?", verDirect, matDirect);

        long matIndirect = insertMaterial(courseId, "间接依赖资料");
        long verIndirect = insertMaterialVersion(courseId, matIndirect, 1, "CURRENT", "READY");
        exec("UPDATE course_material SET current_version_id = ? WHERE id = ?", verIndirect, matIndirect);

        long convId = insertConversation(courseId, studentId, "保护撤回会话");
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
        String[] results = {"ANSWERED", "PARTIALLY_ANSWERED", "INSUFFICIENT_EVIDENCE"};
        long[] directTurns = new long[3];
        for (int i = 0; i < 3; i++) {
            directTurns[i] = insertTurn(courseId, convId, studentId, "问题-" + i, "COMPLETED", results[i], now.minusMinutes(10 - i));
            insertEvidence(directTurns[i], courseId, convId, matDirect, verDirect, spaceId, i + 1);
        }
        long indirectTurn = insertTurn(courseId, convId, studentId, "追问", "COMPLETED", "ANSWERED", now.minusMinutes(2));
        exec("INSERT INTO rag_qa_turn_history (course_id, conversation_id, turn_id, history_turn_id, position) VALUES (?, ?, ?, ?, 1)",
                courseId, convId, indirectTurn, directTurns[0]);
        insertEvidence(indirectTurn, courseId, convId, matIndirect, verIndirect, spaceId, 1);

        String stuToken = login("p101_s_" + id, "MOBILE");
        for (long turnId : new long[]{directTurns[0], directTurns[1], directTurns[2], indirectTurn}) {
            assertEquals(0, sendJson(stuToken, MOBILE_ORIGIN, "PUT",
                    "/api/mobile/courses/" + courseId + "/conversations/" + convId + "/turns/" + turnId + "/feedback",
                    "{\"rating\":\"HELPFUL\"}", Map.of()).path("code").asInt());
        }

        // Restrict direct material => all 3 direct turns + indirect dependent turn must return 300501 on DELETE
        exec("UPDATE course_material SET visibility = 'TEACHER_ONLY' WHERE id = ?", matDirect);
        for (long turnId : new long[]{directTurns[0], directTurns[1], directTurns[2], indirectTurn}) {
            JsonNode delRes = sendJson(stuToken, MOBILE_ORIGIN, "DELETE",
                    "/api/mobile/courses/" + courseId + "/conversations/" + convId + "/turns/" + turnId + "/feedback",
                    null, Map.of());
            assertEquals(300501, delRes.path("code").asInt(), "Expected 300501 for turnId=" + turnId);
            assertEquals("false", queryString("SELECT withdrawn::text FROM rag_qa_feedback WHERE turn_id = " + turnId));
        }

        // Permanently purge material => still returns 300501 and feedback unchanged
        exec("UPDATE course_material SET deleted = TRUE, deleted_at = ?, purged_at = ? WHERE id = ?",
                Timestamp.valueOf(now), Timestamp.valueOf(now), matDirect);
        JsonNode purgedRes = sendJson(stuToken, MOBILE_ORIGIN, "DELETE",
                "/api/mobile/courses/" + courseId + "/conversations/" + convId + "/turns/" + directTurns[0] + "/feedback",
                null, Map.of());
        assertEquals(300501, purgedRes.path("code").asInt());
        assertEquals("false", queryString("SELECT withdrawn::text FROM rag_qa_feedback WHERE turn_id = " + directTurns[0]));
    }

    @Test
    void qualitySummaryUsesSingleSnapshotAndReturnsExactReasonCounts() throws Exception {
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long teacherId = insertUser("p102_t_" + id, "教师", "teacher", "teacher");
        long courseId = insertCourse(teacherId, "P102-" + id, "ONGOING");
        long[] students = new long[5];
        long[] turns = new long[5];
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
        for (int i = 0; i < 5; i++) {
            students[i] = insertUser("p102_s" + i + "_" + id, "生" + i, "student", "student");
            addMember(courseId, students[i], "STUDENT");
            long conv = insertConversation(courseId, students[i], "s" + i);
            turns[i] = insertTurn(courseId, conv, students[i], "q" + i, "COMPLETED", "ANSWERED", now.minusMinutes(10));
            String rating = i < 3 ? "HELPFUL" : "UNHELPFUL";
            String reason = i == 3 ? "INACCURATE" : (i == 4 ? "FALSE_REFUSAL" : null);
            exec("INSERT INTO rag_qa_feedback (course_id, conversation_id, turn_id, user_id, rating, reason_code) VALUES (?, ?, ?, ?, ?, ?)",
                    courseId, conv, turns[i], students[i], rating, reason);
        }

        String teacherToken = login("p102_t_" + id, "WEB");
        JsonNode initial = getJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/qa-quality?preset=LAST_7_DAYS").path("data");
        assertEquals(5, initial.path("feedbackStudentCount").asInt());
        assertTrue(initial.path("feedbackBreakdownVisible").asBoolean());
        assertEquals(3, initial.path("helpfulCount").asInt());
        assertEquals(2, initial.path("unhelpfulCount").asInt());
        Map<String, Integer> reasonMap = new HashMap<>();
        for (JsonNode r : initial.path("unhelpfulReasons")) {
            reasonMap.put(r.path("reasonCode").asString(), r.path("count").asInt());
        }
        assertEquals(1, reasonMap.get("INACCURATE"));
        assertEquals(1, reasonMap.get("FALSE_REFUSAL"));
        assertEquals(0, reasonMap.get("OTHER"));

        // Concurrent withdraw on a second DB connection while querying quality summary:
        // every observed response must come from one consistent snapshot (5 visible OR 4 suppressed)
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Void> withdrawFuture = pool.submit(() -> {
                start.await();
                try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                     PreparedStatement ps = conn.prepareStatement(
                             "UPDATE rag_qa_feedback SET withdrawn = TRUE, withdrawn_at = ? WHERE turn_id = ?")) {
                    ps.setTimestamp(1, Timestamp.valueOf(now));
                    ps.setLong(2, turns[4]);
                    ps.executeUpdate();
                }
                return null;
            });
            Future<JsonNode> queryFuture = pool.submit(() -> {
                start.await();
                return getJson(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + courseId + "/qa-quality?preset=LAST_7_DAYS").path("data");
            });
            start.countDown();
            withdrawFuture.get();
            JsonNode snapshot = queryFuture.get();
            int fbStudents = snapshot.path("feedbackStudentCount").asInt();
            if (fbStudents == 5) {
                assertTrue(snapshot.path("feedbackBreakdownVisible").asBoolean());
                int sumReasons = 0;
                for (JsonNode r : snapshot.path("unhelpfulReasons")) {
                    sumReasons += r.path("count").asInt();
                }
                assertEquals(snapshot.path("unhelpfulCount").asInt(), sumReasons);
            } else {
                assertEquals(4, fbStudents);
                assertFalse(snapshot.path("feedbackBreakdownVisible").asBoolean());
                assertTrue(snapshot.path("unhelpfulReasons").isNull());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void expiredCompletedIdempotencyKeyIsReclaimedCleanlyAndSafelyUnderConcurrency() throws Exception {
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long teacherId = insertUser("p103_t_" + id, "教师", "teacher", "teacher");
        long adminId = insertUser("p103_a_" + id, "管理员", "admin", "admin");
        long courseId = insertCourse(teacherId, "P103-" + id, "ARCHIVED");
        long matId = insertMaterial(courseId, "重建资料");
        long verId = insertMaterialVersion(courseId, matId, 1, "CURRENT", "READY");
        exec("UPDATE course_material SET current_version_id = ? WHERE id = ?", verId, matId);
        long[] modelRefs = insertDummyModelConfig();
        long spaceId = insertEmbeddingSpace(modelRefs[1]);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
        exec("INSERT INTO rag_course_index_state (course_id, state, required_space_id, required_at, required_by) VALUES (?, 'REBUILD_REQUIRED', ?, ?, ?)",
                courseId, spaceId, Timestamp.valueOf(now), adminId);
        exec("INSERT INTO rag_course_rebuild_target (course_id, space_id, material_id, version_id, state) VALUES (?, ?, ?, ?, 'PENDING')",
                courseId, spaceId, matId, verId);

        String adminToken = login("p103_a_" + id, "WEB");
        String key = "expired-reuse-" + id;
        JsonNode first = sendJson(adminToken, WEB_ORIGIN, "POST",
                "/api/web/system/ai-monitoring/courses/" + courseId + "/rebuild",
                null, Map.of("Idempotency-Key", key));
        assertEquals(0, first.path("code").asInt());
        assertEquals(1, first.path("data").path("enqueuedCount").asInt());

        // Complete original job and expire the COMPLETED idempotency record
        exec("UPDATE rag_index_job SET status = 'SUCCEEDED', finished_at = ? WHERE course_id = ?",
                Timestamp.valueOf(now), courseId);
        exec("UPDATE ai_idempotency_record SET created_at = ?, updated_at = ?, expires_at = ? WHERE idem_key = ?",
                Timestamp.valueOf(now.minusHours(25)), Timestamp.valueOf(now.minusHours(25)), Timestamp.valueOf(now.minusHours(1)), key);

        // Concurrent reuse of expired COMPLETED key must NOT violate CHECK constraint and must create at most 1 new job/audit
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<JsonNode> r1 = pool.submit(() -> {
                start.await();
                return sendJson(adminToken, WEB_ORIGIN, "POST",
                        "/api/web/system/ai-monitoring/courses/" + courseId + "/rebuild",
                        null, Map.of("Idempotency-Key", key));
            });
            Future<JsonNode> r2 = pool.submit(() -> {
                start.await();
                return sendJson(adminToken, WEB_ORIGIN, "POST",
                        "/api/web/system/ai-monitoring/courses/" + courseId + "/rebuild",
                        null, Map.of("Idempotency-Key", key));
            });
            start.countDown();
            JsonNode j1 = r1.get();
            JsonNode j2 = r2.get();
            int okCount = (j1.path("code").asInt() == 0 ? 1 : 0) + (j2.path("code").asInt() == 0 ? 1 : 0);
            assertTrue(okCount >= 1, "At least one expired reclaim must succeed: " + j1 + " / " + j2);
            assertEquals(2L, queryLong("SELECT COUNT(*) FROM rag_index_job WHERE course_id = " + courseId));
            assertEquals(2L, queryLong("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AI_MAINTENANCE_REBUILD_REQUESTED' AND detail->>'courseId' = '" + courseId + "'"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void retentionProtectsCandidateRetryJobsAndDropsRetiredSpaceFailedTargets() throws Exception {
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long teacherId = insertUser("p104_t_" + id, "教师", "teacher", "teacher");
        long adminId = insertUser("p104_a_" + id, "管理员", "admin", "admin");
        long courseId = insertCourse(teacherId, "P104-" + id, "ONGOING");
        long[] modelRefs = insertDummyModelConfig();
        long space1 = insertEmbeddingSpace(modelRefs[1]);
        long space2 = insertEmbeddingSpace(modelRefs[1]);
        LocalDateTime expired = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS).minusDays(95);

        // Candidate 1: superseded FAILED job (should purge) + latest FAILED job (must keep)
        long mat1 = insertMaterial(courseId, "候选失败资料");
        long cur1 = insertMaterialVersion(courseId, mat1, 1, "CURRENT", "READY");
        long cand1 = insertMaterialVersion(courseId, mat1, 2, "CANDIDATE", "FAILED");
        exec("UPDATE course_material SET current_version_id = ? WHERE id = ?", cur1, mat1);
        long oldCandJob = insertIndexJob(courseId, mat1, cand1, "FAILED", null, space1, expired);
        long latestCandJob = insertIndexJob(courseId, mat1, cand1, "FAILED", null, space1, expired);

        // Candidate 2: latest VECTOR_SPACE_SWITCHED CANCELLED job (must keep)
        long mat2 = insertMaterial(courseId, "切换取消候选资料");
        long cur2 = insertMaterialVersion(courseId, mat2, 1, "CURRENT", "READY");
        long cand2 = insertMaterialVersion(courseId, mat2, 2, "CANDIDATE", "PENDING");
        exec("UPDATE course_material SET current_version_id = ? WHERE id = ?", cur2, mat2);
        long switchCancelledJob = insertIndexJob(courseId, mat2, cand2, "CANCELLED", "VECTOR_SPACE_SWITCHED", space1, expired);

        // Retired space S1 FAILED target vs active required space S2 FAILED target
        long mat3 = insertMaterial(courseId, "空间切换资料");
        long ver3 = insertMaterialVersion(courseId, mat3, 1, "CURRENT", "FAILED");
        exec("UPDATE course_material SET current_version_id = ? WHERE id = ?", ver3, mat3);
        exec("INSERT INTO rag_course_index_state (course_id, state, required_space_id, required_at, required_by) VALUES (?, 'REBUILD_REQUIRED', ?, ?, ?)",
                courseId, space2, Timestamp.valueOf(expired), adminId);
        exec("INSERT INTO rag_course_rebuild_target (course_id, space_id, material_id, version_id, state) VALUES (?, ?, ?, ?, 'FAILED')",
                courseId, space1, mat3, ver3);
        exec("INSERT INTO rag_course_rebuild_target (course_id, space_id, material_id, version_id, state) VALUES (?, ?, ?, ?, 'FAILED')",
                courseId, space2, mat3, ver3);
        long retiredSpaceJob = insertIndexJob(courseId, mat3, ver3, "FAILED", null, space1, expired);
        long activeSpaceJob = insertIndexJob(courseId, mat3, ver3, "FAILED", null, space2, expired);

        governanceMaintenanceService.runOnce();
        governanceMaintenanceService.runOnce();

        assertEquals(0L, queryLong("SELECT COUNT(*) FROM rag_index_job WHERE id = " + oldCandJob));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM rag_index_job WHERE id = " + latestCandJob));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM rag_index_job WHERE id = " + switchCancelledJob));
        assertEquals(0L, queryLong("SELECT COUNT(*) FROM rag_index_job WHERE id = " + retiredSpaceJob));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM rag_index_job WHERE id = " + activeSpaceJob));
    }

    @Test
    void overviewCountsAllRebuildCoursesControlsMissingRuntimeAndIsTimezoneInvariant() throws Exception {
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long teacherId = insertUser("p205_t_" + id, "教师", "teacher", "teacher");
        long adminId = insertUser("p205_a_" + id, "管理员", "admin", "admin");
        long[] modelRefs = insertDummyModelConfig();
        long spaceId = insertEmbeddingSpace(modelRefs[1]);
        LocalDateTime fixedTime = LocalDateTime.of(2026, 6, 15, 1, 2, 3);
        insertInvocation(modelRefs[0], modelRefs[1], "ANSWER_GENERATION", "CHAT", fixedTime, 120, false, "CONNECTION", 0, 502, null, null);

        // P2-06: UTC and Asia/Shanghai session time zones must produce identical ISO Z strings
        String utcFormatted = queryStringWithTimeZone("UTC",
                "SELECT to_char(started_at, 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') FROM ai_invocation_log WHERE started_at = TIMESTAMP '2026-06-15 01:02:03' LIMIT 1");
        String shanghaiFormatted = queryStringWithTimeZone("Asia/Shanghai",
                "SELECT to_char(started_at, 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') FROM ai_invocation_log WHERE started_at = TIMESTAMP '2026-06-15 01:02:03' LIMIT 1");
        assertEquals("2026-06-15T01:02:03Z", utcFormatted);
        assertEquals(utcFormatted, shanghaiFormatted);

        // P2-05: 51 REBUILD_REQUIRED courses report total=51, truncated=true, list=50
        List<Long> createdCourseIds = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            long cid = insertCourse(teacherId, "P205-" + id + "-" + i, "ONGOING");
            createdCourseIds.add(cid);
            exec("INSERT INTO rag_course_index_state (course_id, state, required_space_id, required_at, required_by) VALUES (?, 'REBUILD_REQUIRED', ?, ?, ?)",
                    cid, spaceId, Timestamp.valueOf(fixedTime.plusSeconds(i)), adminId);
        }
        String adminToken = login("p205_a_" + id, "WEB");
        try {
            JsonNode overview = getJson(adminToken, WEB_ORIGIN,
                    "/api/web/system/ai-monitoring/overview").path("data");
            assertEquals(50, overview.path("rebuildCourses").size());
            assertTrue(overview.path("rebuildCourseTotalCount").asLong() >= 51L);
            assertTrue(overview.path("rebuildCoursesTruncated").asBoolean());
            String alertMsg = "";
            for (JsonNode alert : overview.path("alerts")) {
                if ("COURSES_REBUILD_REQUIRED".equals(alert.path("code").asString())) {
                    alertMsg = alert.path("message").asString();
                }
            }
            assertTrue(alertMsg.contains(overview.path("rebuildCourseTotalCount").asLong() + " 门课程待重建索引"),
                    "Unexpected alert message: " + alertMsg);

            // P2-07: missing ai_runtime_control row must fail closed with HTTP 503
            exec("DELETE FROM ai_runtime_control WHERE id = 1");
            try {
                HttpResponse<byte[]> missingResp = send(adminToken, WEB_ORIGIN, "GET",
                        "/api/web/system/ai-monitoring/overview", null, Map.of());
                assertEquals(503, missingResp.statusCode());
            } finally {
                exec("INSERT INTO ai_runtime_control (id, global_disabled, version) VALUES (1, FALSE, 1)");
            }
            JsonNode restored = getJson(adminToken, WEB_ORIGIN,
                    "/api/web/system/ai-monitoring/overview").path("data");
            assertFalse(restored.path("globalDisabled").asBoolean());
        } finally {
            for (Long cid : createdCourseIds) {
                exec("DELETE FROM rag_course_index_state WHERE course_id = ?", cid);
            }
        }
    }

    private long[] insertActiveEncryptedChatModel(String ciphertext, String nonce, String mask) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long configId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO ai_model_config (model_type, name, remark)
                    VALUES ('CHAT', '测试活动对话模型', 'test') RETURNING id
                    """); ResultSet rs = ps.executeQuery()) {
                rs.next();
                configId = rs.getLong(1);
            }
            long versionId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO ai_model_config_version (
                        config_id, model_type, version_no, status, provider, base_url, model_name,
                        credential_present, credential_ciphertext, credential_nonce, credential_key_version, credential_mask,
                        timeout_ms, max_retries, temperature, max_output_tokens, context_window,
                        stream_enabled, reasoning_compat, test_status, tested_at, test_duration_ms, observed_model
                    ) VALUES (?, 'CHAT', 1, 'ACTIVE', 'OPENAI_COMPATIBLE', 'https://example.com/v1', 'gpt-test',
                        TRUE, ?, ?, 'v1', ?,
                        30000, 1, 0.2, 1024, 8192, TRUE, 'NONE', 'PASSED', ?, 50, 'gpt-test') RETURNING id
                    """)) {
                ps.setLong(1, configId);
                ps.setString(2, ciphertext);
                ps.setString(3, nonce);
                ps.setString(4, mask);
                ps.setTimestamp(5, Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC)));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    versionId = rs.getLong(1);
                }
            }
            exec("UPDATE ai_model_config SET active_version_id = ? WHERE id = ?", versionId, configId);
            return new long[]{configId, versionId};
        }
    }

    private void insertEvidence(long turnId, long courseId, long convId, long materialId,
                                long versionId, long spaceId, int rank) throws Exception {
        exec("""
                INSERT INTO rag_qa_evidence (
                    turn_id, course_id, conversation_id, material_id, version_id,
                    chunk_set_id, chunk_id, space_id, material_name, version_no,
                    chunk_index, unit_index, display_location, location, snippet, similarity, evidence_rank
                ) VALUES (?, ?, ?, ?, ?, 1, ?, ?, '测试资料', 1, 0, 0, '第 1 页', '{}'::jsonb, '摘录', 0.9, ?)
                """, turnId, courseId, convId, materialId, versionId, rank, spaceId, rank);
    }

    private long insertIndexJob(long courseId, long materialId, long versionId, String status,
                                String lastFailureCode, Long spaceId, LocalDateTime finishedAt) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO rag_index_job (
                         course_id, material_id, version_id, job_kind, status,
                         last_failure_code, vector_space_id, finished_at, create_time, update_time
                     ) VALUES (?, ?, ?, 'REPLACE_INDEX', ?, ?, ?, ?, ?, ?) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, materialId);
            ps.setLong(3, versionId);
            ps.setString(4, status);
            if (lastFailureCode == null) ps.setNull(5, java.sql.Types.VARCHAR); else ps.setString(5, lastFailureCode);
            if (spaceId == null) ps.setNull(6, java.sql.Types.BIGINT); else ps.setLong(6, spaceId);
            ps.setTimestamp(7, Timestamp.valueOf(finishedAt));
            ps.setTimestamp(8, Timestamp.valueOf(finishedAt));
            ps.setTimestamp(9, Timestamp.valueOf(finishedAt));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private String queryStringWithTimeZone(String timeZone, String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.execute("SET TIME ZONE '" + timeZone + "'");
            try (ResultSet rs = stmt.executeQuery(sql)) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private long insertUser(String username, String realName, String userType, String... roles) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long uid;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                    VALUES (?, ?, ?, ?, 'ENABLED', FALSE) RETURNING id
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
            for (String role : roles) {
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO sys_user_role (user_id, role_id)
                        SELECT ?, id FROM sys_role WHERE role_code = ?
                        """)) {
                    ps.setLong(1, uid);
                    ps.setString(2, role);
                    ps.executeUpdate();
                }
            }
            return uid;
        }
    }

    private long insertCourse(long ownerId, String courseNo, String status) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            conn.setAutoCommit(false);
            try (Statement s = conn.createStatement()) {
                s.execute("SET CONSTRAINTS fk_course_owner_member DEFERRED");
            }
            long courseId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO course (course_no, name, class_name, academic_year, term, start_date, end_date, owner_user_id, status, lifecycle_history)
                    VALUES (?, ?, '一班', 2026, 'FIRST', ?, ?, ?, ?, '[]'::jsonb) RETURNING id
                    """)) {
                ps.setString(1, courseNo);
                ps.setString(2, "测试课程-" + courseNo);
                ps.setObject(3, LocalDate.now().minusMonths(2));
                ps.setObject(4, LocalDate.now().plusMonths(2));
                ps.setLong(5, ownerId);
                ps.setString(6, status);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    courseId = rs.getLong(1);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                    VALUES (?, ?, 'TEACHER', 'ACTIVE', 'COURSE_CREATE')
                    """)) {
                ps.setLong(1, courseId);
                ps.setLong(2, ownerId);
                ps.executeUpdate();
            }
            conn.commit();
            return courseId;
        }
    }

    private void addMember(long courseId, long userId, String role) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                     VALUES (?, ?, ?, 'ACTIVE', ?)
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.setString(3, role);
            ps.setString(4, "OWNER".equals(role) ? "CREATOR" : "STUDENT_SINGLE_ADD");
            ps.executeUpdate();
        }
    }

    private long insertConversation(long courseId, long userId, String title) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO rag_conversation (course_id, user_id, title, scope_type)
                     VALUES (?, ?, ?, 'ALL_COURSE') RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.setString(3, title);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long insertTurn(long courseId, long convId, long userId, String question,
                            String execStatus, String bizResult, LocalDateTime acceptedAt) throws Exception {
        String key = "rk-" + UUID.randomUUID();
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO rag_qa_turn (
                         course_id, conversation_id, user_id, request_key, request_hash, question,
                         execution_status, business_result, accepted_at, deadline_at, auth_session_id
                     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, convId);
            ps.setLong(3, userId);
            ps.setString(4, key);
            ps.setString(5, "a".repeat(64));
            ps.setString(6, question);
            ps.setString(7, execStatus);
            ps.setString(8, bizResult);
            ps.setTimestamp(9, Timestamp.valueOf(acceptedAt));
            ps.setTimestamp(10, Timestamp.valueOf(acceptedAt.plusMinutes(3)));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long[] insertDummyModelConfig() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long configId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO ai_model_config (model_type, name, remark)
                    VALUES ('EMBEDDING', '测试向量模型', 'test') RETURNING id
                    """)) {
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    configId = rs.getLong(1);
                }
            }
            long versionId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO ai_model_config_version (
                        config_id, model_type, version_no, status, provider, base_url, model_name,
                        credential_present, timeout_ms, max_retries,
                        dimensions, max_input_length, max_batch_size, output_dimensions_enabled,
                        input_processing_version, test_status
                    ) VALUES (?, 'EMBEDDING', 1, 'DRAFT', 'OPENAI_COMPATIBLE', 'https://example.com/v1', 'embed-gov',
                        FALSE, 30000, 1, 128, 2000, 16, FALSE, 'v1', 'NOT_TESTED') RETURNING id
                    """)) {
                ps.setLong(1, configId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    versionId = rs.getLong(1);
                }
            }
            return new long[]{configId, versionId};
        }
    }

    private long insertInvocation(long configId, long configVersionId, String purpose, String modelType,
                                  LocalDateTime startedAt, int durationMs,
                                  boolean success, String failureCategory, int retryCount, Integer httpStatus,
                                  Integer inputTokens, Integer outputTokens) throws Exception {
        Integer totalTokens = (inputTokens == null || outputTokens == null) ? null : inputTokens + outputTokens;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO ai_invocation_log (
                         purpose, model_type, config_id, config_version_id, trace_id, started_at, duration_ms, success,
                         failure_category, retry_count, http_status, input_tokens, output_tokens, total_tokens, created_at
                     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                     """)) {
            ps.setString(1, purpose);
            ps.setString(2, modelType);
            ps.setLong(3, configId);
            ps.setLong(4, configVersionId);
            ps.setString(5, "tr-" + UUID.randomUUID().toString().substring(0, 8));
            ps.setTimestamp(6, Timestamp.valueOf(startedAt));
            ps.setInt(7, durationMs);
            ps.setBoolean(8, success);
            ps.setString(9, failureCategory);
            ps.setInt(10, retryCount);
            if (httpStatus == null) ps.setNull(11, java.sql.Types.INTEGER); else ps.setInt(11, httpStatus);
            if (inputTokens == null) ps.setNull(12, java.sql.Types.INTEGER); else ps.setInt(12, inputTokens);
            if (outputTokens == null) ps.setNull(13, java.sql.Types.INTEGER); else ps.setInt(13, outputTokens);
            if (totalTokens == null) ps.setNull(14, java.sql.Types.INTEGER); else ps.setInt(14, totalTokens);
            ps.setTimestamp(15, Timestamp.valueOf(startedAt));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long insertInvocationAt(long configId, long configVersionId, String purpose, String modelType,
                                    LocalDateTime startedAt, LocalDateTime createdAt) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO ai_invocation_log (
                         purpose, model_type, config_id, config_version_id, trace_id, started_at, duration_ms, success, retry_count, created_at
                     ) VALUES (?, ?, ?, ?, ?, ?, 10, TRUE, 0, ?) RETURNING id
                     """)) {
            ps.setString(1, purpose);
            ps.setString(2, modelType);
            ps.setLong(3, configId);
            ps.setLong(4, configVersionId);
            ps.setString(5, "tr-" + UUID.randomUUID().toString().substring(0, 8));
            ps.setTimestamp(6, Timestamp.valueOf(startedAt));
            ps.setTimestamp(7, Timestamp.valueOf(createdAt));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long insertEmbeddingSpace(long sourceVersionId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO ai_embedding_space (
                         space_key, provider, model_name, observed_model_revision, dimensions,
                         input_processing_version, created_from_version_id
                     ) VALUES (?, 'OPENAI_COMPATIBLE', 'embed-gov', 'r1', 128, 'v1', ?) RETURNING id
                     """)) {
            ps.setString(1, UUID.randomUUID().toString().replace("-", "") + "0".repeat(32));
            ps.setLong(2, sourceVersionId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long insertMaterial(long courseId, String name) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_material (course_id, name, category, visibility)
                     VALUES (?, ?, 'HANDOUT', 'ALL_COURSE') RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long insertMaterialVersion(long courseId, long materialId, int versionNo,
                                       String state, String indexStatus) throws Exception {
        long fileId;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_material_file (
                         course_id, storage_key, sha256, file_format, size_bytes
                     ) VALUES (?, ?, ?, 'TXT', 10) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setString(2, "gov/" + UUID.randomUUID() + ".txt");
            ps.setString(3, UUID.randomUUID().toString().replace("-", "") + "a".repeat(32));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                fileId = rs.getLong(1);
            }
        }
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_material_version (
                         course_id, material_id, version_no, file_id, original_file_name,
                         state, index_status, hidden_content_status
                     ) VALUES (?, ?, ?, ?, 'gov.txt', ?, ?, 'CLEAR') RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, materialId);
            ps.setInt(3, versionNo);
            ps.setLong(4, fileId);
            ps.setString(5, state);
            ps.setString(6, indexStatus);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private String login(String username, String clientType) throws Exception {
        String path = "MOBILE".equals(clientType) ? "/api/mobile/auth/login" : "/api/web/auth/login";
        String origin = "MOBILE".equals(clientType) ? MOBILE_ORIGIN : WEB_ORIGIN;
        HttpResponse<byte[]> resp = send(null, origin, "POST", path,
                "{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}", Map.of());
        assertEquals(200, resp.statusCode());
        JsonNode root = JSON.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), new String(resp.body(), StandardCharsets.UTF_8));
        return root.path("data").path("accessToken").asString();
    }

    private JsonNode getJson(String token, String origin, String path) throws Exception {
        HttpResponse<byte[]> resp = send(token, origin, "GET", path, null, Map.of());
        assertEquals(200, resp.statusCode());
        return JSON.readTree(resp.body());
    }

    private JsonNode sendJson(String token, String origin, String method, String path,
                              String body, Map<String, String> headers) throws Exception {
        HttpResponse<byte[]> resp = send(token, origin, method, path, body, headers);
        assertEquals(200, resp.statusCode());
        return JSON.readTree(resp.body());
    }

    private HttpResponse<byte[]> send(String token, String origin, String method, String path,
                                      String body, Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (headers != null) {
            headers.forEach(builder::header);
        }
        if (body != null) {
            builder.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private void exec(String sql, Object... args) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            ps.executeUpdate();
        }
    }

    private long queryLong(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private String queryString(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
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
