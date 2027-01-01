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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M4 MVP-02 作业提交、人工评价与 AI 反馈人工确认（V09–V13）真实 PostgreSQL 集成测试。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TaskSubmissionEvaluationPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m4_mvp02_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m4mvp02:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "Assignment-2026!";

    private static volatile Instant FIXED_NOW = Instant.parse("2026-12-28T02:00:00Z");
    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        Clock testClock() {
            return new MutableUtcClock();
        }
    }

    static final class MutableUtcClock extends Clock {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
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
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.auth.bootstrap.enabled", () -> "false");
        registry.add("learnloop.demo.enabled", () -> "false");
        registry.add("learnloop.agent.enabled", () -> "false");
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
        FIXED_NOW = Instant.parse("2026-12-28T02:00:00Z");
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    TRUNCATE TABLE
                        course_task_evaluation, course_task_submission,
                        course_task_progress_event, course_task_progress,
                        course_task_assignment, course_task_event,
                        course_task_knowledge_point, course_task,
                        knowledge_point_prerequisite, knowledge_point,
                        course_invitation, course_member_event, course_member, course,
                        course_ai_setting, agent_draft_evidence, agent_draft, agent_tool_call, agent_run,
                        sys_audit_outbox, sys_audit_log, sys_session_token, sys_session,
                        sys_student_profile, sys_teacher_profile, sys_user_role, sys_user
                    RESTART IDENTITY CASCADE
                    """);
        }
    }

    @Test
    void selfMarkUnchangedAndSubmissionModeRejectsManualCompletion() throws Exception {
        insertUser("T90001", "任务教师", "teacher", "ENABLED");
        long studentId = insertUser("20260001", "作业学生", "student", "ENABLED");
        String teacherToken = loginWeb("T90001");
        String studentToken = loginMobile("20260001");

        long courseId = createOpenCourse(teacherToken, "作业课", "1班");
        addStudent(teacherToken, courseId, studentId, "20260001");
        long pointId = createPoint(teacherToken, courseId, "知识点");

        // Existing self-mark task keeps working.
        JsonNode selfDraft = createDraft(teacherToken, courseId, pointId, "自主任务", null, null);
        assertEquals("SELF_MARK", selfDraft.path("data").path("completionMode").asText());
        long selfTaskId = selfDraft.path("data").path("id").asLong();
        publish(teacherToken, courseId, selfTaskId, 1);
        JsonNode selfDetail = ok(get(studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + selfTaskId));
        assertEquals("SELF_MARK", selfDetail.path("completionMode").asText());
        assertTrue(selfDetail.path("canComplete").asBoolean());
        assertFalse(selfDetail.path("canSubmit").asBoolean());

        JsonNode completed = json(put(studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + selfTaskId + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        assertEquals(0, completed.path("code").asInt(), completed.toString());
        assertTrue(completed.path("data").path("completed").asBoolean());
        JsonNode revoked = json(put(studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + selfTaskId + "/completion",
                "{\"completed\":false,\"progressVersion\":2}"));
        assertEquals(0, revoked.path("code").asInt(), revoked.toString());
        assertFalse(revoked.path("data").path("completed").asBoolean());

        // Submission task configured on draft; published frozen.
        JsonNode subDraft = createDraft(teacherToken, courseId, pointId, "作业任务", "SUBMISSION", null);
        assertEquals("SUBMISSION", subDraft.path("data").path("completionMode").asText());
        long subTaskId = subDraft.path("data").path("id").asLong();
        publish(teacherToken, courseId, subTaskId, 1);
        JsonNode frozen = patchJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + subTaskId,
                "{\"version\":2,\"completionMode\":\"SELF_MARK\"}");
        assertEquals(200403, frozen.path("code").asInt(), frozen.toString());

        JsonNode subDetail = ok(get(studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + subTaskId));
        assertEquals("SUBMISSION", subDetail.path("completionMode").asText());
        assertFalse(subDetail.path("canComplete").asBoolean());
        assertTrue(subDetail.path("canSubmit").asBoolean());
        assertTrue(subDetail.path("submission").isNull());
        assertTrue(subDetail.path("evaluation").isNull());

        // Manual complete and revoke are rejected before any state change; no idempotent success.
        for (boolean target : new boolean[]{true, false}) {
            JsonNode rejected = json(put(studentToken, MOBILE_ORIGIN,
                    "/api/mobile/courses/" + courseId + "/tasks/" + subTaskId + "/completion",
                    "{\"completed\":" + target + ",\"progressVersion\":1}"));
            assertEquals(201002, rejected.path("code").asInt(), rejected.toString());
        }
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id = " + subTaskId));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id = " + subTaskId));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_submission WHERE task_id = " + subTaskId));
        }

        // Draft can switch completion mode before publish; publishing freezes the selected mode.
        JsonNode editable = createDraft(teacherToken, courseId, pointId, "可切换完成方式", null, null);
        long editableId = editable.path("data").path("id").asLong();
        assertEquals("SELF_MARK", editable.path("data").path("completionMode").asText());
        JsonNode switched = patchJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + editableId,
                "{\"version\":1,\"completionMode\":\"SUBMISSION\"}");
        assertEquals(0, switched.path("code").asInt(), switched.toString());
        assertEquals("SUBMISSION", switched.path("data").path("completionMode").asText());
        publish(teacherToken, courseId, editableId, 2);
        JsonNode switchedDetail = ok(get(studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + editableId));
        assertEquals("SUBMISSION", switchedDetail.path("completionMode").asText());
        assertFalse(switchedDetail.path("canComplete").asBoolean());
        assertTrue(switchedDetail.path("canSubmit").asBoolean());
    }

    @Test
    void oneTimeSubmissionAtomicConcurrentAndBoundaries() throws Exception {
        insertUser("T90002", "任务教师二", "teacher", "ENABLED");
        long studentA = insertUser("20260011", "学生甲", "student", "ENABLED");
        long studentB = insertUser("20260012", "学生乙", "student", "ENABLED");
        long studentC = insertUser("20260013", "学生丙", "student", "ENABLED");
        String teacherToken = loginWeb("T90002");
        String tokenA = loginMobile("20260011");
        String tokenB = loginMobile("20260012");
        String tokenC = loginMobile("20260013");

        long courseId = createOpenCourse(teacherToken, "提交课", "1班");
        addStudent(teacherToken, courseId, studentA, "20260011");
        addStudent(teacherToken, courseId, studentB, "20260012");
        addStudent(teacherToken, courseId, studentC, "20260013");
        long pointId = createPoint(teacherToken, courseId, "提交知识点");

        long taskId = createAndPublishSubmission(teacherToken, courseId, pointId, "作业一", null);
        String submitPathA = "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/submissions";

        // V10: strict validation.
        assertEquals(400, json(post(tokenA, MOBILE_ORIGIN, submitPathA, "{\"content\":\"  \"}")).path("code").asInt());
        assertEquals(400, json(post(tokenA, MOBILE_ORIGIN, submitPathA,
                "{\"content\":\"答案\",\"studentId\":\"" + studentA + "\"}")).path("code").asInt());
        // 教师角色缺少学生 course:task:submit 权限，不能冒用学生提交入口
        assertEquals(403, post(teacherToken, MOBILE_ORIGIN, submitPathA, "{\"content\":\"x\"}").statusCode());

        FIXED_NOW = Instant.parse("2026-12-28T02:03:04.567891Z");
        HttpResponse<String> submitted = post(tokenA, MOBILE_ORIGIN, submitPathA, "{\"content\":\"  第一次作答  \"}");
        JsonNode submitData = ok(submitted);
        assertEquals("第一次作答", submitData.path("submission").path("content").asText());
        assertEquals("2026-12-28T02:03:04Z", submitData.path("submission").path("submittedAt").asText());
        assertEquals("2026-12-28T02:03:04Z", submitData.path("completedAt").asText());
        assertTrue(submitData.path("completed").asBoolean());
        assertFalse(submitData.path("canComplete").asBoolean());
        assertFalse(submitData.path("canSubmit").asBoolean());
        assertEquals(2, submitData.path("progressVersion").asInt());
        assertEquals("COMPLETED", submitData.path("progressState").asText());

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_submission WHERE task_id = " + taskId
                    + " AND student_id = " + studentA));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id = " + taskId
                    + " AND student_id = " + studentA + " AND completed = TRUE"));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id = " + taskId
                    + " AND student_id = " + studentA + " AND event_type = 'COMPLETED' AND progress_version = 2"));
            assertEquals(queryString(stmt, "SELECT to_char(submitted_at, 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') "
                    + "FROM course_task_submission WHERE task_id = " + taskId + " AND student_id = " + studentA),
                    queryString(stmt, "SELECT to_char(completed_at, 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') "
                            + "FROM course_task_progress WHERE task_id = " + taskId + " AND student_id = " + studentA));
        }
        JsonNode duplicate = postJson(tokenA, MOBILE_ORIGIN, submitPathA, "{\"content\":\"再次提交\"}");
        assertEquals(201001, duplicate.path("code").asInt(), duplicate.toString());

        // V10 concurrent submission for student B succeeds exactly once.
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                start.await();
                return post(tokenB, MOBILE_ORIGIN, submitPathA, "{\"content\":\"并发作答" + idx + "\"}");
            }));
        }
        start.countDown();
        int success = 0;
        int conflict = 0;
        for (Future<HttpResponse<String>> future : futures) {
            JsonNode body = json(future.get(15, TimeUnit.SECONDS));
            if (body.path("code").asInt() == 0) {
                success++;
            } else if (body.path("code").asInt() == 201001) {
                conflict++;
            }
        }
        pool.shutdownNow();
        assertEquals(1, success);
        assertEquals(1, conflict);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_submission WHERE task_id = " + taskId
                    + " AND student_id = " + studentB));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id = " + taskId
                    + " AND student_id = " + studentB));
        }

        // V10 failure after submission insert rolls back all rows atomically.
        long rollbackTask = createAndPublishSubmission(teacherToken, courseId, pointId, "回滚作业", null);
        try {
            exec("CREATE OR REPLACE FUNCTION test_fail_submission_event() RETURNS trigger AS $$ "
                    + "BEGIN IF NEW.task_id = " + rollbackTask + " THEN RAISE EXCEPTION 'injected event failure'; "
                    + "END IF; RETURN NEW; END; $$ LANGUAGE plpgsql");
            exec("CREATE TRIGGER trg_test_fail_submission_event BEFORE INSERT ON course_task_progress_event "
                    + "FOR EACH ROW EXECUTE FUNCTION test_fail_submission_event()");
            HttpResponse<String> failed = post(tokenA, MOBILE_ORIGIN,
                    "/api/mobile/courses/" + courseId + "/tasks/" + rollbackTask + "/submissions",
                    "{\"content\":\"应回滚\"}");
            assertEquals(503, failed.statusCode(), failed.body());
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_submission WHERE task_id = " + rollbackTask));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id = " + rollbackTask));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id = " + rollbackTask));
            }
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_test_fail_submission_event ON course_task_progress_event");
            exec("DROP FUNCTION IF EXISTS test_fail_submission_event()");
        }

        // V11: unassigned (assignment removed), unassigned-by-role, and cross-course are denied without writes.
        long unassignedTask = createAndPublishSubmission(teacherToken, courseId, pointId, "未分配任务", null);
        exec("DELETE FROM course_task_assignment WHERE course_id = " + courseId + " AND task_id = " + unassignedTask
                + " AND student_id = " + studentC);
        assertEquals(403, post(tokenC, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + unassignedTask + "/submissions",
                "{\"content\":\"无分配\"}").statusCode());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_submission WHERE task_id = " + unassignedTask));
            assertTrue(queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_ACCESS_DENIED' "
                    + "AND actor_user_id = " + studentC) >= 1);
        }
        long otherCourse = createOpenCourse(teacherToken, "另一门课", "2班");
        long otherPoint = createPoint(teacherToken, otherCourse, "他课知识点");
        long otherTask = createAndPublishSubmission(teacherToken, otherCourse, otherPoint, "他课作业", null);
        assertEquals(403, post(tokenA, MOBILE_ORIGIN,
                "/api/mobile/courses/" + otherCourse + "/tasks/" + otherTask + "/submissions",
                "{\"content\":\"跨课\"}").statusCode());
        assertEquals(403, post(teacherToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/submissions",
                "{\"content\":\"教师冒用\"}").statusCode());

        // V11: deadline boundary, withdrawn and no-deadline tasks.
        long dueTask = createAndPublishSubmission(teacherToken, courseId, pointId, "限时作业",
                "2026-12-28T15:59:00Z");
        FIXED_NOW = Instant.parse("2026-12-28T15:59:59.999999Z");
        JsonNode dueDetail = ok(get(tokenC, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + dueTask));
        assertTrue(dueDetail.path("canSubmit").asBoolean());
        // 截止分钟最后一秒内（UTC 15:59:59.999999）仍可实际提交成功
        JsonNode boundarySubmit = postJson(tokenA, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + dueTask + "/submissions",
                "{\"content\":\"截止分钟边界内提交\"}");
        assertEquals(0, boundarySubmit.path("code").asInt(), boundarySubmit.toString());
        FIXED_NOW = Instant.parse("2026-12-28T16:00:00Z");
        JsonNode expired = postJson(tokenC, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + dueTask + "/submissions",
                "{\"content\":\"截止后\"}");
        assertEquals(201003, expired.path("code").asInt(), expired.toString());
        JsonNode expiredDetail = ok(get(tokenC, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + dueTask));
        assertFalse(expiredDetail.path("canSubmit").asBoolean());

        long withdrawnTask = createAndPublishSubmission(teacherToken, courseId, pointId, "撤回作业", null);
        JsonNode taskDetail = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + withdrawnTask));
        JsonNode withdrawn = postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + withdrawnTask + "/withdraw",
                "{\"version\":" + taskDetail.path("version").asInt() + ",\"reason\":\"测试撤回\"}");
        assertEquals(0, withdrawn.path("code").asInt(), withdrawn.toString());
        assertEquals(200402, postJson(tokenC, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + withdrawnTask + "/submissions",
                "{\"content\":\"撤回后\"}").path("code").asInt());

        long noDueTask = createAndPublishSubmission(teacherToken, courseId, pointId, "无截止作业", null);
        JsonNode noDueOk = postJson(tokenC, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + noDueTask + "/submissions",
                "{\"content\":\"无截止正常提交\"}");
        assertEquals(0, noDueOk.path("code").asInt(), noDueOk.toString());
    }

    @Test
    void teacherGradingAuditAndStudentVisibility() throws Exception {
        long teacherId = insertUser("T90003", "批改教师", "teacher", "ENABLED");
        long otherTeacher = insertUser("T90004", "他课教师", "teacher", "ENABLED");
        long studentA = insertUser("20260021", "学生甲", "student", "ENABLED");
        long studentB = insertUser("20260022", "学生乙", "student", "ENABLED");
        String teacherToken = loginWeb("T90003");
        String otherTeacherToken = loginWeb("T90004");
        String tokenA = loginMobile("20260021");
        String tokenB = loginMobile("20260022");

        long courseId = createOpenCourse(teacherToken, "批改课", "1班");
        addStudent(teacherToken, courseId, studentA, "20260021");
        addStudent(teacherToken, courseId, studentB, "20260022");
        long otherCourse = createOpenCourse(otherTeacherToken, "他课", "2班");
        long otherPoint = createPoint(otherTeacherToken, otherCourse, "他课知识点");
        long otherTask = createAndPublishSubmission(otherTeacherToken, otherCourse, otherPoint, "他课作业", null);

        long pointId = createPoint(teacherToken, courseId, "批改知识点");
        long taskId = createAndPublishSubmission(teacherToken, courseId, pointId, "批改作业", null);

        JsonNode submitA = postJson(tokenA, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/submissions",
                "{\"content\":\"ANSWER_A 独特作答\"}");
        assertEquals(0, submitA.path("code").asInt(), submitA.toString());
        JsonNode submitB = postJson(tokenB, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/submissions",
                "{\"content\":\"ANSWER_B 另一份作答\"}");
        assertEquals(0, submitB.path("code").asInt(), submitB.toString());

        // Teacher list distinguishes submitted and hides answer bodies.
        String listPath = "/api/web/courses/" + courseId + "/tasks/" + taskId + "/submissions";
        JsonNode all = ok(get(teacherToken, WEB_ORIGIN, listPath + "?status=SUBMITTED&pageNo=1&pageSize=10"));
        assertEquals(2, all.path("assignedCount").asInt());
        assertEquals(2, all.path("submittedCount").asInt());
        assertEquals(0, all.path("evaluatedCount").asInt());
        assertEquals(0, all.path("unsubmittedCount").asInt());
        assertEquals(2, all.path("items").size());
        assertEquals("SUBMITTED", all.path("items").get(0).path("status").asText());
        assertFalse(all.toString().contains("ANSWER_A"));
        assertFalse(all.toString().contains("ANSWER_B"));
        JsonNode emptyFilter = ok(get(teacherToken, WEB_ORIGIN, listPath + "?status=EVALUATED"));
        assertEquals(0, emptyFilter.path("items").size());
        assertEquals(2, emptyFilter.path("submittedCount").asInt());

        JsonNode detailA = ok(get(teacherToken, WEB_ORIGIN, listPath + "/"
                + submitA.path("data").path("submission").path("id").asText()));
        assertTrue(detailA.path("content").asText().contains("ANSWER_A"));
        assertFalse(detailA.path("content").asText().contains("ANSWER_B"));
        assertTrue(detailA.path("evaluation").isNull());
        long submissionA = detailA.path("submissionId").asLong();

        // Student before publish sees own submission but no evaluation; other student sees only own.
        JsonNode studentDetailA = ok(get(tokenA, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId));
        assertEquals("ANSWER_A 独特作答", studentDetailA.path("submission").path("content").asText());
        assertTrue(studentDetailA.path("evaluation").isNull());
        JsonNode studentDetailB = ok(get(tokenB, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId));
        assertEquals("ANSWER_B 另一份作答", studentDetailB.path("submission").path("content").asText());
        assertTrue(studentDetailB.path("evaluation").isNull());

        // Cross-course/role/detail ownership protections.
        assertEquals(403, get(otherTeacherToken, WEB_ORIGIN, listPath).statusCode());
        assertEquals(403, get(otherTeacherToken, WEB_ORIGIN, listPath + "/" + submissionA).statusCode());
        assertEquals(403, get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + otherTask + "/submissions").statusCode());
        assertEquals(403, get(tokenA, MOBILE_ORIGIN, listPath).statusCode());
        assertEquals(403, genTeacher(otherTeacherToken, courseId, otherTask, submissionA).statusCode());

        // V12 manual score bounds and publish lifecycle.
        String evaluationPath = listPath + "/" + submissionA + "/evaluations";
        assertEquals(400, postJson(teacherToken, WEB_ORIGIN, evaluationPath,
                "{\"score\":-1,\"feedback\":\"越界\"}").path("code").asInt());
        assertEquals(400, postJson(teacherToken, WEB_ORIGIN, evaluationPath,
                "{\"score\":101,\"feedback\":\"越界\"}").path("code").asInt());
        assertEquals(400, postJson(teacherToken, WEB_ORIGIN, evaluationPath,
                "{\"score\":88.5,\"feedback\":\"非整数\"}").path("code").asInt());
        assertEquals(400, postJson(teacherToken, WEB_ORIGIN, evaluationPath,
                "{\"score\":88,\"feedback\":\"   \"}").path("code").asInt());
        assertEquals(400, postJson(teacherToken, WEB_ORIGIN, evaluationPath,
                "{\"score\":88,\"feedback\":\"ok\",\"studentId\":\"" + studentA + "\"}").path("code").asInt());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));
        }

        JsonNode published = postJson(teacherToken, WEB_ORIGIN, evaluationPath,
                "{\"score\":88,\"feedback\":\"结构清晰，建议补充示例\"}");
        assertEquals(0, published.path("code").asInt(), published.toString());
        long evaluationId = published.path("data").path("id").asLong();
        assertEquals(88, published.path("data").path("score").asInt());
        assertEquals(1, published.path("data").path("version").asInt());
        assertEquals(201004, postJson(teacherToken, WEB_ORIGIN, evaluationPath,
                "{\"score\":90,\"feedback\":\"重复发布\"}").path("code").asInt());

        // V13: published visible only to owner student; other student stays empty.
        JsonNode afterPublishA = ok(get(tokenA, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId));
        assertEquals(88, afterPublishA.path("evaluation").path("score").asInt());
        assertEquals("结构清晰，建议补充示例", afterPublishA.path("evaluation").path("feedback").asText());
        JsonNode afterPublishB = ok(get(tokenB, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId));
        assertTrue(afterPublishB.path("evaluation").isNull());

        // V13 correction: optimistic lock and audit, submission/progress unchanged.
        String submitAuditBefore;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_TASK_EVALUATION_PUBLISHED' "
                    + "AND detail->>'evaluationId' = '" + evaluationId + "' AND detail->>'score' = '88'"));
            String auditDetail = queryString(stmt, "SELECT detail::text FROM sys_audit_log "
                    + "WHERE event_type = 'COURSE_TASK_EVALUATION_PUBLISHED' AND detail->>'evaluationId' = '" + evaluationId + "'");
            assertFalse(auditDetail.contains("结构清晰"));
            assertFalse(auditDetail.contains("ANSWER_A"));
            submitAuditBefore = queryString(stmt, "SELECT to_char(s.submitted_at, 'YYYY-MM-DD HH24:MI:SS.US') "
                    + "FROM course_task_submission s WHERE s.id = " + submissionA)
                    + "|" + queryString(stmt, "SELECT to_char(p.completed_at, 'YYYY-MM-DD HH24:MI:SS.US') || ':' || p.version "
                    + "FROM course_task_progress p WHERE p.course_id = " + courseId + " AND p.task_id = " + taskId
                    + " AND p.student_id = " + studentA);
        }
        String correctionPath = evaluationPath + "/" + evaluationId;
        assertEquals(200901, patchJson(teacherToken, WEB_ORIGIN, correctionPath,
                "{\"version\":9,\"score\":95,\"feedback\":\"修正\"}").path("code").asInt());
        assertEquals(400, patchJson(teacherToken, WEB_ORIGIN, correctionPath,
                "{\"version\":1,\"score\":95.5,\"feedback\":\"非整数修正\"}").path("code").asInt());
        assertEquals(400, patchJson(teacherToken, WEB_ORIGIN, correctionPath,
                "{\"version\":1.5,\"score\":95,\"feedback\":\"非整数版本\"}").path("code").asInt());
        FIXED_NOW = Instant.parse("2026-12-28T03:00:00Z");
        JsonNode corrected = patchJson(teacherToken, WEB_ORIGIN, correctionPath,
                "{\"version\":1,\"score\":95,\"feedback\":\"修正后的反馈\"}");
        assertEquals(0, corrected.path("code").asInt(), corrected.toString());
        assertEquals(2, corrected.path("data").path("version").asInt());
        assertEquals(95, corrected.path("data").path("score").asInt());
        assertEquals("修正后的反馈", corrected.path("data").path("feedback").asText());
        assertNotEquals(published.path("data").path("updatedAt").asText(),
                corrected.path("data").path("updatedAt").asText());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_TASK_EVALUATION_CORRECTED' "
                    + "AND detail->>'evaluationId' = '" + evaluationId + "' AND detail->>'previousScore' = '88' "
                    + "AND detail->>'score' = '95' AND detail->>'feedbackChanged' = 'true'"));
            String auditDetail = queryString(stmt, "SELECT detail::text FROM sys_audit_log "
                    + "WHERE event_type = 'COURSE_TASK_EVALUATION_CORRECTED' AND detail->>'evaluationId' = '" + evaluationId + "'");
            assertFalse(auditDetail.contains("修正后的反馈"));
            String submitAuditAfter = queryString(stmt, "SELECT to_char(s.submitted_at, 'YYYY-MM-DD HH24:MI:SS.US') "
                    + "FROM course_task_submission s WHERE s.id = " + submissionA)
                    + "|" + queryString(stmt, "SELECT to_char(p.completed_at, 'YYYY-MM-DD HH24:MI:SS.US') || ':' || p.version "
                    + "FROM course_task_progress p WHERE p.course_id = " + courseId + " AND p.task_id = " + taskId
                    + " AND p.student_id = " + studentA);
            assertEquals(submitAuditBefore, submitAuditAfter);
        }
        JsonNode correctedDetailA = ok(get(tokenA, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId));
        assertEquals(95, correctedDetailA.path("evaluation").path("score").asInt());
        assertEquals("修正后的反馈", correctedDetailA.path("evaluation").path("feedback").asText());

        // Permission revocation and archived course write protection.
        try {
            exec("DELETE FROM sys_role_permission rp USING sys_role r, sys_permission p "
                    + "WHERE rp.role_id = r.id AND rp.permission_id = p.id "
                    + "AND r.role_code = 'teacher' AND p.permission_code = 'course:task:grade'");
            assertEquals(403, get(teacherToken, WEB_ORIGIN, listPath).statusCode());
            assertEquals(403, patchResponse(teacherToken, WEB_ORIGIN, correctionPath,
                    "{\"version\":2,\"score\":96,\"feedback\":\"无权限\"}").statusCode());
        } finally {
            exec("INSERT INTO sys_role_permission (role_id, permission_id) "
                    + "SELECT r.id, p.id FROM sys_role r, sys_permission p "
                    + "WHERE r.role_code = 'teacher' AND p.permission_code = 'course:task:grade' "
                    + "ON CONFLICT DO NOTHING");
        }
        JsonNode course = ok(get(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId));
        JsonNode archived = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/archive",
                "{\"version\":" + course.path("version").asInt() + "}");
        assertEquals(0, archived.path("code").asInt(), archived.toString());
        JsonNode archivedRead = ok(get(teacherToken, WEB_ORIGIN, listPath));
        assertTrue(archivedRead.path("readOnly").asBoolean());
        assertEquals(200002, patchJson(teacherToken, WEB_ORIGIN, correctionPath,
                "{\"version\":2,\"score\":96,\"feedback\":\"归档后修正\"}").path("code").asInt());
        assertTrue(teacherId > 0);
    }

    /**
     * M5.5 5C：学生首页近期反馈按评价更新时间倒序、修正更新同一条、归档课程可见并带 courseStatus，草稿/他人/撤回/退课不可见且不泄露作答。
     */
    @Test
    void recentFeedbackIsOwnUpdatedAndContentFree() throws Exception {
        insertUser("T90101", "反馈教师", "teacher", "ENABLED");
        long studentA = insertUser("20260101", "反馈甲", "student", "ENABLED");
        long studentB = insertUser("20260102", "反馈乙", "student", "ENABLED");
        long studentC = insertUser("20260103", "反馈丙", "student", "ENABLED");
        String teacherToken = loginWeb("T90101");
        String tokenA = loginMobile("20260101");
        String tokenB = loginMobile("20260102");
        String tokenC = loginMobile("20260103");

        long c1 = createOpenCourse(teacherToken, "反馈课程一", "1班");
        addStudent(teacherToken, c1, studentA, "20260101");
        addStudent(teacherToken, c1, studentB, "20260102");
        addStudent(teacherToken, c1, studentC, "20260103");
        long p1 = createPoint(teacherToken, c1, "反馈点一");
        long t1 = createAndPublishSubmission(teacherToken, c1, p1, "同名作业", null);
        long t5 = createAndPublishSubmission(teacherToken, c1, p1, "丙的作业", null);

        long c2 = createOpenCourse(teacherToken, "反馈课程二", "2班");
        addStudent(teacherToken, c2, studentA, "20260101");
        long p2 = createPoint(teacherToken, c2, "反馈点二");
        long t2 = createAndPublishSubmission(teacherToken, c2, p2, "同名作业", null);
        long t4 = createAndPublishSubmission(teacherToken, c2, p2, "将撤回作业", null);

        long c3 = createOpenCourse(teacherToken, "归档反馈课程", "3班");
        addStudent(teacherToken, c3, studentA, "20260101");
        long p3 = createPoint(teacherToken, c3, "归档反馈点");
        long t3 = createAndPublishSubmission(teacherToken, c3, p3, "归档同名作业", null);

        long subA1 = postJson(tokenA, MOBILE_ORIGIN,
                "/api/mobile/courses/" + c1 + "/tasks/" + t1 + "/submissions",
                "{\"content\":\"ANSWER_SECRET_A1\"}").path("data").path("submission").path("id").asLong();
        long subB1 = postJson(tokenB, MOBILE_ORIGIN,
                "/api/mobile/courses/" + c1 + "/tasks/" + t1 + "/submissions",
                "{\"content\":\"ANSWER_SECRET_B1\"}").path("data").path("submission").path("id").asLong();
        long subC5 = postJson(tokenC, MOBILE_ORIGIN,
                "/api/mobile/courses/" + c1 + "/tasks/" + t5 + "/submissions",
                "{\"content\":\"ANSWER_SECRET_C5\"}").path("data").path("submission").path("id").asLong();
        long subA2 = postJson(tokenA, MOBILE_ORIGIN,
                "/api/mobile/courses/" + c2 + "/tasks/" + t2 + "/submissions",
                "{\"content\":\"ANSWER_SECRET_A2\"}").path("data").path("submission").path("id").asLong();
        long subA4 = postJson(tokenA, MOBILE_ORIGIN,
                "/api/mobile/courses/" + c2 + "/tasks/" + t4 + "/submissions",
                "{\"content\":\"ANSWER_SECRET_A4\"}").path("data").path("submission").path("id").asLong();
        long subA3 = postJson(tokenA, MOBILE_ORIGIN,
                "/api/mobile/courses/" + c3 + "/tasks/" + t3 + "/submissions",
                "{\"content\":\"ANSWER_SECRET_A3\"}").path("data").path("submission").path("id").asLong();

        FIXED_NOW = Instant.parse("2026-12-28T02:00:00Z");
        long evalA1 = publishEvaluation(teacherToken, c1, t1, subA1, 80, "首次反馈A1");
        FIXED_NOW = Instant.parse("2026-12-28T02:05:00Z");
        publishEvaluation(teacherToken, c1, t5, subC5, 60, "反馈C5");
        FIXED_NOW = Instant.parse("2026-12-28T02:10:00Z");
        publishEvaluation(teacherToken, c1, t1, subB1, 70, "他人反馈B1");
        FIXED_NOW = Instant.parse("2026-12-28T02:20:00Z");
        publishEvaluation(teacherToken, c3, t3, subA3, 75, "归档反馈A3");
        FIXED_NOW = Instant.parse("2026-12-28T02:30:00Z");
        publishEvaluation(teacherToken, c2, t2, subA2, 85, "同名反馈A2");
        FIXED_NOW = Instant.parse("2026-12-28T02:40:00Z");
        publishEvaluation(teacherToken, c2, t4, subA4, 65, "撤回前反馈A4");

        // 已评价任务撤回后不应再出现在近期反馈
        JsonNode withdrawn = postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + c2 + "/tasks/" + t4 + "/withdraw",
                "{\"version\":2,\"reason\":\"近期反馈排除\"}");
        assertEquals(0, withdrawn.path("code").asInt(), withdrawn.toString());
        // 归档课程仍保留近期反馈并带 courseStatus=ARCHIVED
        JsonNode course3 = ok(get(teacherToken, WEB_ORIGIN, "/api/web/courses/" + c3));
        JsonNode archived = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + c3 + "/archive",
                "{\"version\":" + course3.path("version").asInt() + "}");
        assertEquals(0, archived.path("code").asInt(), archived.toString());
        // 修正更新原评价：不新增条目，更新 updatedAt 与排序
        FIXED_NOW = Instant.parse("2026-12-28T03:00:00Z");
        JsonNode corrected = patchJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + c1 + "/tasks/" + t1 + "/submissions/" + subA1
                        + "/evaluations/" + evalA1,
                "{\"version\":1,\"score\":95,\"feedback\":\"修正反馈A1\"}");
        assertEquals(0, corrected.path("code").asInt(), corrected.toString());

        HttpResponse<String> respA = get(tokenA, MOBILE_ORIGIN,
                "/api/mobile/feedback/recent?studentId=" + studentB);
        assertEquals(200, respA.statusCode(), respA.body());
        assertTrue(respA.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        JsonNode itemsA = ok(respA).path("items");
        assertEquals(3, itemsA.size(), itemsA.toString());
        JsonNode first = itemsA.get(0);
        assertEquals(String.valueOf(evalA1), first.path("evaluationId").asText());
        assertEquals(String.valueOf(c1), first.path("courseId").asText());
        assertEquals("反馈课程一", first.path("courseName").asText());
        assertEquals("1班", first.path("className").asText());
        assertEquals("ONGOING", first.path("courseStatus").asText());
        assertEquals(String.valueOf(t1), first.path("taskId").asText());
        assertEquals("同名作业", first.path("taskTitle").asText());
        assertEquals(95, first.path("score").asInt());
        assertEquals("修正反馈A1", first.path("feedback").asText());
        assertEquals(2, first.path("version").asInt());
        assertEquals("2026-12-28T02:00:00Z", first.path("publishedAt").asText());
        assertEquals("2026-12-28T03:00:00Z", first.path("updatedAt").asText());
        assertFalse(first.has("content"));
        assertFalse(first.has("submission"));
        assertFalse(first.has("agentDraft"));
        assertFalse(first.has("agent_draft"));

        JsonNode second = itemsA.get(1);
        assertEquals(String.valueOf(t2), second.path("taskId").asText());
        assertEquals("反馈课程二", second.path("courseName").asText());
        assertEquals("同名作业", second.path("taskTitle").asText());
        assertEquals("ONGOING", second.path("courseStatus").asText());
        assertEquals(85, second.path("score").asInt());
        JsonNode third = itemsA.get(2);
        assertEquals(String.valueOf(t3), third.path("taskId").asText());
        assertEquals("归档反馈课程", third.path("courseName").asText());
        assertEquals("ARCHIVED", third.path("courseStatus").asText());
        assertEquals(75, third.path("score").asInt());

        // 不返回作答内容、评价草稿或他人反馈；被撤回任务评价不出现
        assertFalse(respA.body().contains("ANSWER_SECRET"));
        assertFalse(respA.body().contains("他人反馈B1"));
        assertFalse(respA.body().contains("撤回前反馈A4"));
        assertFalse(respA.body().contains("反馈C5"));
        for (JsonNode item : itemsA) {
            assertFalse(item.has("content"));
            assertFalse(item.has("answer"));
            assertFalse(item.has("agentDraft"));
        }

        // 与任务详情一致（含归档课程只读详情）
        JsonNode detail = ok(get(tokenA, MOBILE_ORIGIN, "/api/mobile/courses/" + c1 + "/tasks/" + t1));
        assertEquals(first.path("evaluationId").asText(), detail.path("evaluation").path("id").asText());
        assertEquals(first.path("score").asInt(), detail.path("evaluation").path("score").asInt());
        assertEquals(first.path("feedback").asText(), detail.path("evaluation").path("feedback").asText());
        assertEquals(first.path("updatedAt").asText(), detail.path("evaluation").path("updatedAt").asText());
        JsonNode archivedDetail = ok(get(tokenA, MOBILE_ORIGIN, "/api/mobile/courses/" + c3 + "/tasks/" + t3));
        assertEquals(third.path("score").asInt(), archivedDetail.path("evaluation").path("score").asInt());

        // 他人反馈互不可见
        JsonNode itemsB = ok(get(tokenB, MOBILE_ORIGIN, "/api/mobile/feedback/recent")).path("items");
        assertEquals(1, itemsB.size(), itemsB.toString());
        assertEquals("他人反馈B1", itemsB.get(0).path("feedback").asText());

        // 退课后已发布评价立即不可见
        JsonNode itemsCBefore = ok(get(tokenC, MOBILE_ORIGIN, "/api/mobile/feedback/recent")).path("items");
        assertEquals(1, itemsCBefore.size());
        assertEquals("反馈C5", itemsCBefore.get(0).path("feedback").asText());
        HttpResponse<String> removed = send("DELETE", teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + c1 + "/members/" + studentC, null);
        assertEquals(200, removed.statusCode(), removed.body());
        JsonNode itemsCAfter = ok(get(tokenC, MOBILE_ORIGIN, "/api/mobile/feedback/recent")).path("items");
        assertEquals(0, itemsCAfter.size(), itemsCAfter.toString());
        assertEquals(403, get(tokenC, MOBILE_ORIGIN,
                "/api/mobile/courses/" + c1 + "/tasks/" + t5).statusCode());

        // 无评价学生为空；教师会话/WEB 通道与无权限角色被拒绝
        insertUser("20260104", "无反馈学生", "student", "ENABLED");
        String tokenD = loginMobile("20260104");
        JsonNode empty = ok(get(tokenD, MOBILE_ORIGIN, "/api/mobile/feedback/recent"));
        assertTrue(empty.path("items").isArray());
        assertEquals(0, empty.path("items").size());
        assertEquals(403, get(teacherToken, WEB_ORIGIN, "/api/mobile/feedback/recent").statusCode());
        try {
            exec("DELETE FROM sys_role_permission rp USING sys_role r, sys_permission p "
                    + "WHERE rp.role_id = r.id AND rp.permission_id = p.id "
                    + "AND r.role_code = 'student' AND p.permission_code = 'course:task:query'");
            // 新会话从数据库读取最新权限：撤销 course:task:query 后拒绝访问
            String freshTokenA = loginMobile("20260101");
            assertEquals(403, get(freshTokenA, MOBILE_ORIGIN, "/api/mobile/feedback/recent").statusCode());
        } finally {
            exec("INSERT INTO sys_role_permission (role_id, permission_id) "
                    + "SELECT r.id, p.id FROM sys_role r, sys_permission p "
                    + "WHERE r.role_code = 'student' AND p.permission_code = 'course:task:query' "
                    + "ON CONFLICT DO NOTHING");
        }
    }

    private long publishEvaluation(String teacherToken, long courseId, long taskId, long submissionId,
                                   int score, String feedback) throws Exception {
        JsonNode res = postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/submissions/" + submissionId + "/evaluations",
                "{\"score\":" + score + ",\"feedback\":\"" + feedback + "\"}");
        assertEquals(0, res.path("code").asInt(), res.toString());
        return res.path("data").path("id").asLong();
    }

    @Test
    void evaluationPublishAndCorrectionAuditFailureRollBack() throws Exception {
        insertUser("T90005", "回滚教师", "teacher", "ENABLED");
        long studentId = insertUser("20260031", "回滚学生", "student", "ENABLED");
        String teacherToken = loginWeb("T90005");
        String studentToken = loginMobile("20260031");
        long courseId = createOpenCourse(teacherToken, "评价回滚课", "1班");
        addStudent(teacherToken, courseId, studentId, "20260031");
        long pointId = createPoint(teacherToken, courseId, "回滚知识点");
        long taskId = createAndPublishSubmission(teacherToken, courseId, pointId, "回滚作业", null);
        JsonNode submitted = postJson(studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/submissions",
                "{\"content\":\"用于评价回滚的作答\"}");
        assertEquals(0, submitted.path("code").asInt(), submitted.toString());
        long submissionId = submitted.path("data").path("submission").path("id").asLong();
        String evaluationPath = "/api/web/courses/" + courseId + "/tasks/" + taskId
                + "/submissions/" + submissionId + "/evaluations";

        try {
            exec("CREATE OR REPLACE FUNCTION test_fail_eval_audit() RETURNS trigger AS $$ "
                    + "BEGIN IF NEW.event_type = 'COURSE_TASK_EVALUATION_PUBLISHED' THEN "
                    + "RAISE EXCEPTION 'injected publish audit failure'; END IF; RETURN NEW; END; $$ LANGUAGE plpgsql");
            exec("CREATE TRIGGER trg_test_fail_eval_audit BEFORE INSERT ON sys_audit_log "
                    + "FOR EACH ROW EXECUTE FUNCTION test_fail_eval_audit()");
            HttpResponse<String> failedPublish = post(teacherToken, WEB_ORIGIN, evaluationPath,
                    "{\"score\":80,\"feedback\":\"应回滚\"}");
            assertEquals(503, failedPublish.statusCode(), failedPublish.body());
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_evaluation WHERE task_id = " + taskId));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_TASK_EVALUATION_PUBLISHED'"));
            }
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_test_fail_eval_audit ON sys_audit_log");
            exec("DROP FUNCTION IF EXISTS test_fail_eval_audit()");
        }

        JsonNode published = postJson(teacherToken, WEB_ORIGIN, evaluationPath,
                "{\"score\":80,\"feedback\":\"首次发布\"}");
        assertEquals(0, published.path("code").asInt(), published.toString());
        long evaluationId = published.path("data").path("id").asLong();
        try {
            exec("CREATE OR REPLACE FUNCTION test_fail_eval_audit() RETURNS trigger AS $$ "
                    + "BEGIN IF NEW.event_type = 'COURSE_TASK_EVALUATION_CORRECTED' THEN "
                    + "RAISE EXCEPTION 'injected correction audit failure'; END IF; RETURN NEW; END; $$ LANGUAGE plpgsql");
            exec("CREATE TRIGGER trg_test_fail_eval_audit BEFORE INSERT ON sys_audit_log "
                    + "FOR EACH ROW EXECUTE FUNCTION test_fail_eval_audit()");
            HttpResponse<String> failedCorrect = send("PATCH", teacherToken, WEB_ORIGIN,
                    evaluationPath + "/" + evaluationId, "{\"version\":1,\"score\":99,\"feedback\":\"应回滚修正\"}");
            assertEquals(503, failedCorrect.statusCode(), failedCorrect.body());
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                assertEquals(80, queryInt(stmt, "SELECT score FROM course_task_evaluation WHERE id = " + evaluationId));
                assertEquals(1, queryInt(stmt, "SELECT version FROM course_task_evaluation WHERE id = " + evaluationId));
                assertEquals("首次发布", queryString(stmt, "SELECT feedback FROM course_task_evaluation WHERE id = " + evaluationId));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_TASK_EVALUATION_CORRECTED'"));
            }
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_test_fail_eval_audit ON sys_audit_log");
            exec("DROP FUNCTION IF EXISTS test_fail_eval_audit()");
        }
    }

    private HttpResponse<String> genTeacher(String token, long courseId, long taskId, long submissionId) throws Exception {
        return post(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/agent/feedback-generations",
                "{\"taskId\":\"" + taskId + "\",\"submissionId\":\"" + submissionId + "\"}");
    }

    private JsonNode createDraft(String teacherToken, long courseId, long pointId, String title,
                                 String completionMode, String dueAtIso) throws Exception {
        String mode = completionMode == null ? "" : ",\"completionMode\":\"" + completionMode + "\"";
        String due = dueAtIso == null ? "" : ",\"dueAt\":\"" + dueAtIso + "\"";
        return postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"%s","taskType":"STUDY","instructions":"任务说明","requirement":"REQUIRED","priority":"NORMAL","pointIds":["%d"]%s%s}
                """.formatted(title, pointId, mode, due));
    }

    private long createAndPublishSubmission(String teacherToken, long courseId, long pointId,
                                            String title, String dueAtIso) throws Exception {
        JsonNode created = createDraft(teacherToken, courseId, pointId, title, "SUBMISSION", dueAtIso);
        assertEquals(0, created.path("code").asInt(), created.toString());
        long taskId = created.path("data").path("id").asLong();
        publish(teacherToken, courseId, taskId, 1);
        return taskId;
    }

    private void publish(String teacherToken, long courseId, long taskId, int version) throws Exception {
        JsonNode published = postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                "{\"version\":" + version + "}");
        assertEquals(0, published.path("code").asInt(), published.toString());
    }

    private long createOpenCourse(String teacherToken, String name, String className) throws Exception {
        JsonNode created = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses",
                "{\"name\":\"" + name + "\",\"className\":\"" + className + "\",\"academicYear\":2026,\"term\":\"FIRST\"}");
        assertEquals(0, created.path("code").asInt(), created.toString());
        long courseId = created.path("data").path("id").asLong();
        JsonNode opened = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/open", "{\"version\":1}");
        assertEquals(0, opened.path("code").asInt(), opened.toString());
        return courseId;
    }

    private void addStudent(String teacherToken, long courseId, long studentId, String username) throws Exception {
        JsonNode res = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + studentId + "\",\"username\":\"" + username + "\",\"memberRole\":\"STUDENT\"}");
        assertEquals(0, res.path("code").asInt(), res.toString());
    }

    private long createPoint(String teacherToken, long courseId, String name) throws Exception {
        JsonNode res = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"" + name + "\"}");
        assertEquals(0, res.path("code").asInt(), res.toString());
        return res.path("data").path("id").asLong();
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

    private String loginWeb(String username) throws Exception {
        return login("web", WEB_ORIGIN, username);
    }

    private String loginMobile(String username) throws Exception {
        return login("mobile", MOBILE_ORIGIN, username);
    }

    private String login(String channel, String origin, String username) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/" + channel + "/auth/login"))
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), resp.body());
        return root.path("data").path("accessToken").asText();
    }

    private HttpResponse<String> get(String token, String origin, String path) throws Exception {
        return send("GET", token, origin, path, null);
    }

    private HttpResponse<String> post(String token, String origin, String path, String body) throws Exception {
        return send("POST", token, origin, path, body);
    }

    private HttpResponse<String> put(String token, String origin, String path, String body) throws Exception {
        return send("PUT", token, origin, path, body);
    }

    private HttpResponse<String> patchResponse(String token, String origin, String path, String body) throws Exception {
        return send("PATCH", token, origin, path, body);
    }

    private HttpResponse<String> send(String method, String token, String origin, String path, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1");
        if (body != null) {
            builder.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            builder.method(method, HttpRequest.BodyPublishers.ofString(body));
        } else if ("GET".equals(method)) {
            builder.GET();
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode json(HttpResponse<String> resp) throws Exception {
        return objectMapper.readTree(resp.body());
    }

    private JsonNode ok(HttpResponse<String> resp) throws Exception {
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), resp.body());
        return root.path("data");
    }

    private JsonNode postJson(String token, String origin, String path, String body) throws Exception {
        return json(post(token, origin, path, body));
    }

    private JsonNode patchJson(String token, String origin, String path, String body) throws Exception {
        return json(patchResponse(token, origin, path, body));
    }

    private static void exec(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(sql);
        }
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
