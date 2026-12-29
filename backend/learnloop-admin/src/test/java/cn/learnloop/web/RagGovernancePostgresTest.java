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
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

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
        // Excluded turns: technical failure, cancelled, non-effective business result
        long failedTurn = insertTurn(courseId, stuConvs[0], students[0], "失败问题", "FAILED", null, now.minusHours(1));
        insertTurn(courseId, stuConvs[0], students[0], "取消问题", "CANCELLED", null, now.minusHours(1));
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

        // 5th student submits feedback => visible, zero PII/free text
        String stu4Token = login("gov_stu_4_" + TEST_ID, "MOBILE");
        assertEquals(0, sendJson(stu4Token, MOBILE_ORIGIN, "PUT",
                "/api/mobile/courses/" + courseId + "/conversations/" + stuConvs[4] + "/turns/" + stuTurns[4] + "/feedback",
                "{\"rating\":\"UNHELPFUL\",\"reasonCode\":\"INACCURATE\",\"comment\":\"绝对不能泄露\"}", Map.of())
                .path("code").asInt());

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
        HttpResponse<byte[]> overviewResp = send(adminToken, WEB_ORIGIN, "GET",
                "/api/web/system/ai-monitoring/overview", null, Map.of());
        String overviewRaw = new String(overviewResp.body(), StandardCharsets.UTF_8);
        assertFalse(overviewRaw.contains("学生敏感问题"));
        assertFalse(overviewRaw.contains("隐私自由文本说明"));
        JsonNode overviewData = JSON.readTree(overviewRaw).path("data");
        assertEquals(5, overviewData.path("todayTotalCalls").asInt());
        assertEquals(3, overviewData.path("todayTotalRetries").asInt());
        assertTrue(overviewData.path("tokenUsage").path("usageProvided").asBoolean());
        assertEquals(180, overviewData.path("tokenUsage").path("totalTokens").asInt());
        assertEquals(5, overviewData.path("purposeStats").size());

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
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AI_MAINTENANCE_REBUILD_REQUESTED'"));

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
