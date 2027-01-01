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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.3 T09：已发布任务受限修改/延期、撤回、复制新草稿、教师任务进度与工作台真实数据集成测试
 * （D04、D05、E06、F05 预备、G02、G09、A04 归档一致性）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseTaskTrackingPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m23_t09_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m23t09:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "TaskTrack-2026!";

    private static volatile Instant FIXED_NOW = Instant.parse("2026-12-28T02:00:00Z");

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @TestConfiguration
    static class TrackingTestConfig {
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
        FIXED_NOW = Instant.parse("2026-12-28T02:00:00Z");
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
    void postPublishRestrictedUpdateExtensionRecalculatesStateAndRejectsFrozenFields() throws Exception {
        long ownerId = insertUser("T79101", "任务教师", "teacher", "ENABLED");
        long collabId = insertUser("T79102", "协作教师", "teacher", "ENABLED");
        long stuId = insertUser("2023079101", "执行学生", "student", "ENABLED");
        String ownerToken = loginWeb("T79101");
        String collabToken = loginWeb("T79102");
        String stuToken = loginMobile("2023079101");

        long courseId = createOpenCourse(ownerToken, "任务跟踪课", "跟踪1班");
        addTeacher(ownerToken, courseId, collabId, "T79102");
        addStudent(ownerToken, courseId, stuId, "2023079101");
        long kpId = createPoint(ownerToken, courseId, "跟踪知识点");
        long taskId = createAndPublish(ownerToken, courseId, kpId, "初版任务", "原始说明",
                "REQUIRED", "NORMAL", 30, "2026-12-28T15:59:00Z");

        // 学生逾期完成（原截止 2026-12-28T15:59:00Z 之后完成 -> OVERDUE_COMPLETED）
        FIXED_NOW = Instant.parse("2026-12-28T16:00:00Z");
        JsonNode complete = rawJson("PUT", stuToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/completion",
                "{\"completed\":true,\"progressVersion\":1}", 0);
        assertEquals("OVERDUE_COMPLETED", complete.path("data").path("progressState").asText());
        assertEquals("2026-12-28T16:00:00Z", complete.path("data").path("completedAt").asText());

        FIXED_NOW = Instant.parse("2026-12-28T16:05:00Z");
        JsonNode beforeDetail = ok(get(stuToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + taskId));
        assertFalse(beforeDetail.path("updatedAfterPublish").asBoolean());
        assertEquals(2, beforeDetail.path("taskVersion").asInt());
        assertEquals("2026-12-28T15:59:00Z", beforeDetail.path("dueAt").asText());
        assertEquals("OVERDUE_COMPLETED", beforeDetail.path("progressState").asText());

        // 已发布受限修改：纠错 + 补充 + 调整时长/优先级 + 延期；未冻结字段外不得改类型/要求/知识点
        JsonNode updated = patch(collabToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks/" + taskId, """
                {"version":2,"title":"新标题","instructions":"新说明","learningObjective":null,
                 "estimatedMinutes":45,"priority":"URGENT","dueAt":"2026-12-29T15:59:00Z"}
                """);
        assertEquals(3, updated.path("version").asInt());
        assertEquals("新标题", updated.path("title").asText());
        assertEquals("新说明", updated.path("instructions").asText());
        assertTrue(updated.path("learningObjective").isNull());
        assertEquals(45, updated.path("estimatedMinutes").asInt());
        assertEquals("URGENT", updated.path("priority").asText());
        assertEquals("2026-12-29T15:59:00Z", updated.path("dueAt").asText());
        assertEquals(String.valueOf(ownerId), updated.path("createdBy").path("userId").asText());
        assertEquals(String.valueOf(collabId), updated.path("updatedBy").path("userId").asText());
        assertEquals("DUE_EXTENDED", updated.path("events").get(0).path("eventType").asText());
        assertEquals(3, updated.path("events").get(0).path("taskVersion").asInt());
        assertEquals(String.valueOf(collabId), updated.path("events").get(0).path("actor").path("userId").asText());
        assertEquals("初版任务", updated.path("events").get(0).path("beforeData").path("title").asText());
        assertEquals("新标题", updated.path("events").get(0).path("afterData").path("title").asText());
        assertEquals("2026-12-28T15:59:00Z", updated.path("events").get(0).path("beforeData").path("dueAt").asText());
        assertEquals("2026-12-29T15:59:00Z", updated.path("events").get(0).path("afterData").path("dueAt").asText());
        assertFalse(updated.path("events").get(0).path("beforeData").has("taskType"));
        assertEquals("PUBLISHED", updated.path("events").get(1).path("eventType").asText());

        // 分配快照、进度、完成时间与历史事件均不被延期/修改改写
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + taskId
                    + " AND required_for_student=TRUE AND due_at_assignment='2026-12-28 15:59:00'"));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + taskId
                    + " AND completed=TRUE AND version=2 AND completed_at='2026-12-28 16:00:00'"));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id=" + taskId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + taskId
                    + " AND event_type='DUE_EXTENDED'"));
        }

        // E06：延期后学生端动态重算为按时完成，历史完成记录不变，并提示“任务已更新”
        JsonNode afterDetail = ok(get(stuToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + taskId));
        assertTrue(afterDetail.path("updatedAfterPublish").asBoolean());
        assertTrue(afterDetail.path("latestUpdateAt").asText().startsWith("2026-12-28T16:05:00"));
        assertEquals(3, afterDetail.path("taskVersion").asInt());
        assertEquals("2026-12-29T15:59:00Z", afterDetail.path("dueAt").asText());
        assertEquals("2026-12-28T16:00:00Z", afterDetail.path("completedAt").asText());
        assertEquals("COMPLETED", afterDetail.path("progressState").asText());
        assertFalse(afterDetail.path("overdue").asBoolean());
        JsonNode list = ok(get(stuToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        JsonNode item = list.path("items").get(0);
        assertTrue(item.path("updatedAfterPublish").asBoolean());
        assertEquals("COMPLETED", item.path("progressState").asText());

        // 冻结字段即使传相同值也拒绝（200403）且零写入
        expectCode(patchRaw(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId, "{\"version\":3,\"taskType\":\"STUDY\"}"), 200403);
        expectCode(patchRaw(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId, "{\"version\":3,\"requirement\":\"REQUIRED\"}"), 200403);
        expectCode(patchRaw(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId, "{\"version\":3,\"pointIds\":[\"" + kpId + "\"]}"), 200403);
        // 缩短/清空截止时间拒绝
        expectCode(patchRaw(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId,
                "{\"version\":3,\"dueAt\":\"2026-12-28T15:58:00Z\"}"), 200403);
        expectCode(patchRaw(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId,
                "{\"version\":3,\"dueAt\":null}"), 200403);
        // 未知字段（courseId/status）-> 400；版本冲突 200901
        expectCode(patchRaw(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId,
                "{\"version\":3,\"courseId\":\"" + courseId + "\"}"), 400);
        expectCode(patchRaw(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId,
                "{\"version\":2,\"title\":\"过期\"}"), 200901);

        // 无实际变化不递增版本、不追加事件
        JsonNode noop = patch(collabToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks/" + taskId,
                "{\"version\":3,\"title\":\"新标题\"}");
        assertEquals(3, noop.path("version").asInt());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(2, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + taskId));
            assertEquals(3, queryInt(stmt, "SELECT version FROM course_task WHERE id=" + taskId));
        }
        assertNotNull(updated.path("allowedActions"));
    }

    @Test
    void withdrawHidesFromStudentAllowsTeacherProgressAndCopyCreatesCleanIndependentDraft() throws Exception {
        long teacherId = insertUser("T79201", "撤回教师", "teacher", "ENABLED");
        long stuId = insertUser("2023079201", "撤回学生", "student", "ENABLED");
        String teacherToken = loginWeb("T79201");
        String stuToken = loginMobile("2023079201");

        long courseId = createOpenCourse(teacherToken, "撤回课程", "撤回1班");
        addStudent(teacherToken, courseId, stuId, "2023079201");
        long kpId = createPoint(teacherToken, courseId, "撤回知识点");
        long taskId = createAndPublish(teacherToken, courseId, kpId, "待撤回任务", "待撤回说明",
                "REQUIRED", "NORMAL", 20, "2026-12-29T15:59:00Z");

        FIXED_NOW = Instant.parse("2026-12-28T03:00:00Z");
        JsonNode complete = rawJson("PUT", stuToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/completion",
                "{\"completed\":true,\"progressVersion\":1}", 0);
        assertEquals("COMPLETED", complete.path("data").path("progressState").asText());
        long progressEventsBefore = countTaskProgressEvents(taskId);

        // 撤回前教师进度：完成人数与实际进度；只读无修改入口字段
        JsonNode progressBefore = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/progress"));
        assertEquals(1, progressBefore.path("assignedCount").asInt());
        assertEquals(1, progressBefore.path("completedCount").asInt());
        assertEquals(0, progressBefore.path("incompleteCount").asInt());
        assertFalse(progressBefore.path("readOnly").asBoolean());
        assertEquals("COMPLETED", progressBefore.path("items").get(0).path("progressState").asText());
        assertEquals("2026-12-29T15:59:00Z", progressBefore.path("items").get(0).path("dueAtAssignment").asText());
        assertFalse(progressBefore.path("items").get(0).has("instructions"));

        // 撤回前置校验：缺原因 -> 400；缺版本冲突 -> 200901；草稿任务 -> 200403
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/withdraw", "{\"version\":2}"), 400);
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/withdraw",
                "{\"version\":9,\"reason\":\"原因\"}"), 200901);
        JsonNode draft = ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"草稿","taskType":"STUDY","instructions":"草稿说明","requirement":"REQUIRED",
                 "priority":"NORMAL","pointIds":["%d"]}
                """.formatted(kpId)));
        long draftId = draft.path("id").asLong();
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + draftId + "/withdraw",
                "{\"version\":1,\"reason\":\"草稿不能撤回\"}"), 200403);
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/withdraw",
                "{\"version\":2,\"reason\":\"原因\",\"unknown\":1}"), 400);
        // 去空白后超过 500 字符拒绝 400，不写事件/审计
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/withdraw",
                "{\"version\":2,\"reason\":\"" + "撤".repeat(501) + "\"}"), 400);

        FIXED_NOW = Instant.parse("2026-12-28T03:10:00Z");
        // 原始长度超过 500 但去空白后恰为 500：Bean Validation 不按原始长度误拒，服务规范化后接受
        String reason500 = "撤".repeat(500);
        JsonNode withdrawn = ok(postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/withdraw",
                "{\"version\":2,\"reason\":\"   " + reason500 + "   \"}"));
        assertEquals("WITHDRAWN", withdrawn.path("status").asText());
        assertEquals(3, withdrawn.path("version").asInt());
        assertEquals("2026-12-28T03:10:00Z", withdrawn.path("withdrawnAt").asText());
        assertEquals("WITHDRAWN", withdrawn.path("events").get(0).path("eventType").asText());
        assertEquals(reason500, withdrawn.path("events").get(0).path("reason").asText());
        JsonNode withdrawBefore = withdrawn.path("events").get(0).path("beforeData");
        JsonNode withdrawAfter = withdrawn.path("events").get(0).path("afterData");
        assertEquals("PUBLISHED", withdrawBefore.path("status").asText());
        assertTrue(withdrawBefore.has("withdrawnAt"));
        assertTrue(withdrawBefore.path("withdrawnAt").isNull());
        assertEquals(1, withdrawBefore.path("completedCount").asInt());
        assertEquals(1, withdrawBefore.path("assignedCount").asInt());
        assertEquals("WITHDRAWN", withdrawAfter.path("status").asText());
        assertEquals("2026-12-28T03:10:00Z", withdrawAfter.path("withdrawnAt").asText());
        assertEquals(1, withdrawAfter.path("completedCount").asInt());
        assertEquals(1, withdrawAfter.path("assignedCount").asInt());
        assertFalse(withdrawn.path("allowedActions").path("edit").asBoolean());
        assertFalse(withdrawn.path("allowedActions").path("publish").asBoolean());
        assertFalse(withdrawn.path("allowedActions").path("withdraw").asBoolean());
        assertTrue(withdrawn.path("allowedActions").path("copy").asBoolean());
        assertTrue(withdrawn.path("allowedActions").path("progress").asBoolean());

        // 事件与审计均不泄露给安全审计任务正文/原因正文；撤回审计含计数与标识
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type='COURSE_TASK_WITHDRAWN'"));
            String auditDetail = queryString(stmt, "SELECT detail::text FROM sys_audit_log WHERE event_type='COURSE_TASK_WITHDRAWN'");
            assertTrue(auditDetail.contains("\"completedCount\""));
            assertTrue(auditDetail.contains("\"taskId\""));
            assertFalse(auditDetail.contains("待撤回任务"));
            assertFalse(auditDetail.contains(reason500.substring(0, 20)));
        }

        // 撤回后学生立即不可见、不可查看/完成/撤销/写进度
        JsonNode studentList = ok(get(stuToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        assertTrue(findItemOrNull(studentList.path("items"), taskId) == null);
        expectCode(getRaw(stuToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + taskId), 200402);
        expectCode(postRaw(stuToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/views", ""), 200402);
        expectCode(sendRaw("PUT", stuToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/completion",
                "{\"completed\":false,\"progressVersion\":2}"), 200402);
        expectCode(getRaw(stuToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/progress-events"), 200402);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + taskId
                    + " AND completed=TRUE"));
            assertEquals(progressEventsBefore, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id=" + taskId));
        }

        // 撤回后教师仍可追溯详情与进度，但为只读；不能编辑、直接重发或再次撤回
        JsonNode progressAfter = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/progress"));
        assertTrue(progressAfter.path("readOnly").asBoolean());
        assertEquals("WITHDRAWN", progressAfter.path("status").asText());
        assertEquals("2026-12-28T03:10:00Z", progressAfter.path("withdrawnAt").asText());
        assertEquals(1, progressAfter.path("completedCount").asInt());
        assertTrue(progressAfter.path("items").get(0).path("progressState").isNull());
        assertFalse(progressAfter.path("items").get(0).path("overdue").asBoolean());
        expectCode(patchRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId,
                "{\"version\":3,\"title\":\"不能改\"}"), 200403);
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                "{\"version\":3}"), 200402);
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/withdraw",
                "{\"version\":3,\"reason\":\"再次撤回\"}"), 200402);

        // 复制为新草稿：不继承分配/进度/事件，保留内容与知识点；任务列表/详情可用
        JsonNode copied = ok(postJsonWithHeader(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/copy", null, null));
        long copiedId = copied.path("id").asLong();
        assertNotEquals(taskId, copiedId);
        assertEquals("DRAFT", copied.path("status").asText());
        assertEquals(1, copied.path("version").asInt());
        assertEquals("待撤回任务", copied.path("title").asText());
        assertEquals("待撤回说明", copied.path("instructions").asText());
        assertEquals(1, copied.path("knowledgePoints").size());
        assertEquals(0, copied.path("assignedCount").asInt());
        assertTrue(copied.path("publishedAt").isNull());
        assertTrue(copied.path("withdrawnAt").isNull());
        assertTrue(copied.path("events").isEmpty());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + copiedId));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + copiedId));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id=" + copiedId));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + copiedId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_knowledge_point WHERE task_id=" + copiedId));
        }
        // 新草稿对学生不可见
        JsonNode studentListAfterCopy = ok(get(stuToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        assertTrue(findItemOrNull(studentListAfterCopy.path("items"), copiedId) == null);

        // 复制幂等键：同键同源重放原草稿；同键异源冲突 200902
        JsonNode copyReplay1 = ok(postJsonWithHeader(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/copy", "copy-key-1", null));
        JsonNode copyReplay2 = ok(postJsonWithHeader(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/copy", "copy-key-1", null));
        assertEquals(copyReplay1.path("id").asText(), copyReplay2.path("id").asText());
        expectCode(postRawWithHeader(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + draftId + "/copy", null, "copy-key-1"), 200902);
        // 复制自草稿也可创建新草稿且未复制任何学生数据
        JsonNode copiedFromDraft = ok(postJsonWithHeader(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + draftId + "/copy", null, null));
        assertEquals("DRAFT", copiedFromDraft.path("status").asText());
        assertNotEquals(draftId, copiedFromDraft.path("id").asLong());
        assertEquals(String.valueOf(teacherId), copiedFromDraft.path("createdBy").path("userId").asText());
    }

    @Test
    void copyPublishedTaskInheritsArchivedPointBlocksPublishUntilRemoved() throws Exception {
        long teacherId = insertUser("T79251", "复制点教师", "teacher", "ENABLED");
        long studentId = insertUser("2023079251", "复制点学生", "student", "ENABLED");
        String teacherToken = loginWeb("T79251");
        long courseId = createOpenCourse(teacherToken, "复制点课程", "复制点1班");
        addStudent(teacherToken, courseId, studentId, "2023079251");
        long activePoint = createPoint(teacherToken, courseId, "保留知识点");
        long archivedPoint = createPoint(teacherToken, courseId, "将停用知识点");
        JsonNode created = ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"含停用点源任务","taskType":"STUDY","instructions":"源任务说明","requirement":"REQUIRED",
                 "priority":"NORMAL","estimatedMinutes":15,"dueAt":"2026-12-29T15:59:00Z",
                 "pointIds":["%d","%d"]}
                """.formatted(activePoint, archivedPoint)));
        long sourceTask = created.path("id").asLong();
        ok(postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + sourceTask + "/publish",
                "{\"version\":" + created.path("version").asInt() + "}"));
        // 发布后停用知识点：既有关联保留，源任务仍 PUBLISHED
        ok(rawJson("PUT", teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/knowledge-points/" + archivedPoint + "/status",
                "{\"version\":1,\"status\":\"ARCHIVED\"}", 0));

        // 从已发布源复制：新草稿继承内容与两个知识点关联，不继承分配/事件
        JsonNode copied = ok(postJsonWithHeader(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + sourceTask + "/copy", null, null));
        long copiedId = copied.path("id").asLong();
        assertNotEquals(sourceTask, copiedId);
        assertEquals("DRAFT", copied.path("status").asText());
        assertEquals(1, copied.path("version").asInt());
        assertEquals(2, copied.path("knowledgePoints").size());
        assertEquals(0, copied.path("assignedCount").asInt());
        assertTrue(copied.path("events").isEmpty());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(2, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_knowledge_point WHERE task_id=" + copiedId));
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + copiedId));
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + copiedId));
        }

        // 含停用点的副本发布被 200401 阻止且零写入
        JsonNode blockedPreview = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + copiedId + "/publish-preview"));
        assertFalse(blockedPreview.path("canPublish").asBoolean());
        assertEquals(1, blockedPreview.path("archivedKnowledgePoints").size());
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + copiedId + "/publish", "{\"version\":1}"), 200401);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("DRAFT", queryString(stmt, "SELECT status FROM course_task WHERE id=" + copiedId));
            assertEquals(1, queryInt(stmt, "SELECT version FROM course_task WHERE id=" + copiedId));
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + copiedId));
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + copiedId));
        }

        // 草稿阶段可移除已停用知识点，再发布成功并生成学生分配
        JsonNode fixedCopy = patch(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + copiedId,
                "{\"version\":1,\"pointIds\":[\"" + activePoint + "\"]}");
        assertEquals(2, fixedCopy.path("version").asInt());
        assertEquals(1, fixedCopy.path("knowledgePoints").size());
        JsonNode readyPreview = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + copiedId + "/publish-preview"));
        assertTrue(readyPreview.path("canPublish").asBoolean());
        JsonNode publishedCopy = ok(postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + copiedId + "/publish", "{\"version\":2}"));
        assertEquals("PUBLISHED", publishedCopy.path("status").asText());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + copiedId));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_knowledge_point WHERE task_id=" + copiedId));
        }
        assertNotNull(teacherId);
    }

    @Test
    void concurrentCopyWithSameIdempotencyKeyReplaysSingleDraft() throws Exception {
        insertUser("T79261", "并发复制教师", "teacher", "ENABLED");
        String teacherToken = loginWeb("T79261");
        long courseId = createOpenCourse(teacherToken, "并发幂等复制课程", "复制幂等1班");
        long kpId = createPoint(teacherToken, courseId, "幂等复制点");
        long taskId = createAndPublish(teacherToken, courseId, kpId, "幂等复制任务", "说明",
                "REQUIRED", "NORMAL", 10, "2026-12-29T15:59:00Z");

        // 同课程同幂等键并发复制：课程行锁串行化，后到请求应重放已提交草稿而非 DuplicateKey 200902
        List<JsonNode> results = raceWithCourseLock(courseId,
                () -> postRawWithHeader(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + courseId + "/tasks/" + taskId + "/copy",
                        null, "copy-concurrent-key-1"),
                () -> postRawWithHeader(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + courseId + "/tasks/" + taskId + "/copy",
                        null, "copy-concurrent-key-1"));
        assertEquals(0, results.get(0).path("code").asInt(), results.get(0).toString());
        assertEquals(0, results.get(1).path("code").asInt(), results.get(1).toString());
        String copyId = results.get(0).path("data").path("id").asText();
        assertEquals(copyId, results.get(1).path("data").path("id").asText());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task WHERE course_id=" + courseId
                            + " AND status='DRAFT' AND created_by=(SELECT id FROM sys_user WHERE username='T79261')"));
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + copyId));
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + copyId));
        }
    }

    @Test
    void progressPagingFiltersCrossCourseIsolationArchiveAndTeachingOverview() throws Exception {
        long teacherId = insertUser("T79301", "总览教师", "teacher", "ENABLED");
        long otherTeacherId = insertUser("T79302", "其他教师", "teacher", "ENABLED");
        long adminId = insertUser("A79303", "独立管理", "admin", "ENABLED");
        long stuA = insertUser("2023079301", "学生甲", "student", "ENABLED");
        long stuB = insertUser("2023079302", "学生乙", "student", "ENABLED");
        String teacherToken = loginWeb("T79301");
        String otherToken = loginWeb("T79302");
        String adminToken = loginWeb("A79303");
        String stuAToken = loginMobile("2023079301");
        String stuBToken = loginMobile("2023079302");

        long courseId = createOpenCourseWithDates(teacherToken, "进度课程", "进度1班", "2026-12-01", "2026-12-31");
        addStudent(teacherToken, courseId, stuA, "2023079301");
        addStudent(teacherToken, courseId, stuB, "2023079302");
        long kpId = createPoint(teacherToken, courseId, "进度知识点");
        long requiredTask = createAndPublish(teacherToken, courseId, kpId, "必做任务", "说明", "REQUIRED", "NORMAL", 10, "2026-12-29T15:59:00Z");
        long optionalTask = createAndPublish(teacherToken, courseId, kpId, "选做任务", "说明", "OPTIONAL", "NORMAL", 10, null);

        FIXED_NOW = Instant.parse("2026-12-28T02:30:00Z");
        rawJson("PUT", stuAToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + requiredTask + "/completion",
                "{\"completed\":true,\"progressVersion\":1}", 0);
        rawJson("POST", stuBToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + requiredTask + "/views", "", 0);

        // 分页与筛选（总数先过滤再计算）；无私人学习内容字段
        JsonNode all = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress?pageNo=1&pageSize=10"));
        assertEquals(2, all.path("total").asInt());
        assertEquals(2, all.path("assignedCount").asInt());
        assertEquals(1, all.path("completedCount").asInt());
        assertEquals(1, all.path("incompleteCount").asInt());
        JsonNode page1 = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress?pageNo=1&pageSize=1"));
        assertEquals(2, page1.path("total").asInt());
        assertEquals(1, page1.path("items").size());
        assertEquals(String.valueOf(stuA), page1.path("items").get(0).path("studentId").asText());
        assertEquals("REQUIRED", page1.path("items").get(0).path("assignmentScope").asText());
        assertEquals("COMPLETED", page1.path("items").get(0).path("progressState").asText());
        JsonNode page2 = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress?pageNo=2&pageSize=1"));
        assertEquals(1, page2.path("items").size());
        assertEquals(String.valueOf(stuB), page2.path("items").get(0).path("studentId").asText());
        assertEquals("PENDING", page2.path("items").get(0).path("progressState").asText());
        JsonNode completedOnly = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress?completion=COMPLETED"));
        assertEquals(1, completedOnly.path("total").asInt());
        assertEquals(String.valueOf(stuA), completedOnly.path("items").get(0).path("studentId").asText());
        JsonNode incompleteOnly = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress?completion=INCOMPLETE"));
        assertEquals(1, incompleteOnly.path("total").asInt());
        assertEquals(String.valueOf(stuB), incompleteOnly.path("items").get(0).path("studentId").asText());
        JsonNode optionalRows = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + optionalTask + "/progress?scope=OPTIONAL"));
        assertEquals(2, optionalRows.path("total").asInt());
        JsonNode mismatchScope = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress?scope=OPTIONAL"));
        assertEquals(0, mismatchScope.path("total").asInt());
        expectCode(getRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress?completion=BAD"), 400);
        expectCode(getRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress?scope=BAD"), 400);
        // 草稿无进度查询权限/状态 -> 200403
        long draftId = ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"未发布草稿","taskType":"STUDY","instructions":"草稿说明","requirement":"REQUIRED",
                 "priority":"NORMAL","pointIds":["%d"]}
                """.formatted(kpId))).path("id").asLong();
        expectCode(getRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + draftId + "/progress"), 200403);

        // G02：独立管理员/其他课程教师/跨课任务 ID 均 403，不泄露数据且写拒绝审计
        expectHttpStatus(get(adminToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress"), 403);
        long otherCourseId = createOpenCourse(otherToken, "另一门课", "进度2班");
        long otherPoint = createPoint(otherToken, otherCourseId, "另一知识点");
        long otherTask = createAndPublish(otherToken, otherCourseId, otherPoint, "另一任务", "说明",
                "REQUIRED", "NORMAL", 10, null);
        expectCode(getRaw(otherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress"), 403);
        expectCode(getRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + otherTask + "/progress"), 403);
        expectCode(getRaw(otherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + otherTask + "/progress"), 403);
        // 写操作与复制同样拒绝跨课任务 ID（不为他人课程写入/复制）
        expectCode(postRaw(otherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/withdraw",
                "{\"version\":2,\"reason\":\"跨课撤回\"}"), 403);
        expectCode(postRawWithHeader(otherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/copy", null, null), 403);
        expectCode(patchRaw(otherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask,
                "{\"version\":2,\"title\":\"跨课修改\"}"), 403);
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + otherTask + "/withdraw",
                "{\"version\":2,\"reason\":\"跨课任务ID\"}"), 403);
        expectCode(postRawWithHeader(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + otherTask + "/copy", null, null), 403);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertTrue(queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type='COURSE_ACCESS_DENIED'") >= 8);
        }

        // A04：归档后任务写入拒绝 200002 零写入；进度查询只读可追溯；恢复后不可复活已撤回/归档前状态
        expectCode(postRaw(otherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/withdraw",
                "{\"version\":2,\"reason\":\"越权\"}"), 403);
        long courseVersion = ok(get(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId)).path("version").asInt();
        ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/archive",
                "{\"version\":" + courseVersion + "}"));
        expectCode(patchRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask,
                "{\"version\":2,\"title\":\"归档后不能改\"}"), 200002);
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/withdraw",
                "{\"version\":2,\"reason\":\"归档后不能撤回\"}"), 200002);
        expectCode(postRaw(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/copy", ""), 200002);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("PUBLISHED", queryString(stmt, "SELECT status FROM course_task WHERE id=" + requiredTask));
            assertEquals(2, queryInt(stmt, "SELECT version FROM course_task WHERE id=" + requiredTask));
        }
        JsonNode archivedProgress = ok(get(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + requiredTask + "/progress"));
        assertTrue(archivedProgress.path("readOnly").asBoolean());
        assertEquals("ARCHIVED", archivedProgress.path("courseStatus").asText());
        assertEquals(1, archivedProgress.path("completedCount").asInt());

        // 教师工作台真实数据：草稿数、近期截止、近期安排排序与窗口（含归档课程排除）
        long preparingId = createPreparingCourse(teacherToken, "筹备课程", "筹备1班", "2026-12-30", "2027-01-20");
        long overviewCourse = createOpenCourseWithDates(teacherToken, "总览课程", "总览1班", "2026-12-01", "2026-12-31");
        long overviewPoint = createPoint(teacherToken, overviewCourse, "总览知识点");
        createAndPublish(teacherToken, overviewCourse, overviewPoint, "总览近期任务", "说明",
                "REQUIRED", "URGENT", 10, "2026-12-29T15:59:00Z");
        ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + overviewCourse + "/tasks", """
                {"title":"总览草稿","taskType":"STUDY","instructions":"草稿说明","requirement":"REQUIRED",
                 "priority":"NORMAL","pointIds":["%d"]}
                """.formatted(overviewPoint)));

        // 其他教师视角：窗口内任务数只含未撤回且未逾期的 2 个任务，含精确 7 天边界
        // 先回拨时钟以允许发布这些截止时间接近判定时刻的任务，再恢复判定时刻
        FIXED_NOW = Instant.parse("2026-12-27T00:00:00Z");
        long windowCourse = createOpenCourseWithDates(otherToken, "窗口课程", "窗口1班", "2026-12-01", "2027-02-01");
        long winPoint = createPoint(otherToken, windowCourse, "窗口知识点");
        createAndPublish(otherToken, windowCourse, winPoint, "窗口内当分钟", "说明",
                "REQUIRED", "NORMAL", 10, "2026-12-28T02:30:00Z");
        createAndPublish(otherToken, windowCourse, winPoint, "已逾期", "说明",
                "REQUIRED", "NORMAL", 10, "2026-12-28T01:58:00Z");
        createAndPublish(otherToken, windowCourse, winPoint, "超窗口", "说明",
                "REQUIRED", "NORMAL", 10, "2027-01-04T02:31:00Z");
        createAndPublish(otherToken, windowCourse, winPoint, "窗口内边界", "说明",
                "REQUIRED", "NORMAL", 10, "2027-01-04T02:30:00Z");
        long excludedDue = createAndPublish(otherToken, windowCourse, winPoint, "窗口内撤回", "说明",
                "REQUIRED", "NORMAL", 10, "2026-12-29T02:00:00Z");
        FIXED_NOW = Instant.parse("2026-12-28T02:30:00Z");
        ok(postJson(otherToken, WEB_ORIGIN,
                "/api/web/courses/" + windowCourse + "/tasks/" + excludedDue + "/withdraw",
                "{\"version\":2,\"reason\":\"排除\"}"));

        JsonNode overview = ok(get(teacherToken, WEB_ORIGIN, "/api/web/teaching-overview"));
        // 原归档课程中的草稿不计入；仅进行中总览课程 1 个草稿
        assertEquals(1, overview.path("pendingDraftTaskCount").asInt());
        assertEquals(1, overview.path("upcomingDueTaskCount").asInt());
        JsonNode arrangements = overview.path("upcomingArrangements");
        assertEquals(3, arrangements.size());
        assertEquals("TASK_DUE", arrangements.get(0).path("type").asText());
        assertEquals("总览近期任务", arrangements.get(0).path("title").asText());
        assertEquals("2026-12-29T15:59:00Z", arrangements.get(0).path("dueAt").asText());
        assertEquals("COURSE_START", arrangements.get(1).path("type").asText());
        assertEquals(String.valueOf(preparingId), arrangements.get(1).path("courseId").asText());
        assertEquals("2026-12-30", arrangements.get(1).path("date").asText());
        assertEquals("COURSE_END", arrangements.get(2).path("type").asText());
        assertEquals(String.valueOf(overviewCourse), arrangements.get(2).path("courseId").asText());
        assertEquals("2026-12-31", arrangements.get(2).path("date").asText());
        assertTrue(overview.path("capabilities").path("tasksReady").asBoolean());
        assertTrue(overview.path("capabilities").path("analyticsReady").asBoolean());

        JsonNode otherOverview = ok(get(otherToken, WEB_ORIGIN, "/api/web/teaching-overview"));
        assertEquals(0, otherOverview.path("pendingDraftTaskCount").asInt());
        assertEquals(2, otherOverview.path("upcomingDueTaskCount").asInt());
        List<String> taskDueTitles = new ArrayList<>();
        for (JsonNode arr : otherOverview.path("upcomingArrangements")) {
            if ("TASK_DUE".equals(arr.path("type").asText())) {
                taskDueTitles.add(arr.path("title").asText());
            }
        }
        assertEquals(List.of("窗口内当分钟", "窗口内边界"), taskDueTitles);
        assertNotNull(teacherId);
        assertNotNull(otherTeacherId);
        assertNotNull(adminId);
    }

    /**
     * M5.5 5B：教师工作台待批改作业计数与批改列表 submittedCount 同口径，覆盖协作教师、移除教师、归档/草稿/撤回任务与无权限形状。
     */
    @Test
    void pendingGradingOverviewMatchesGradingCountsAndScopes() throws Exception {
        long ownerId = insertUser("T79501", "批改总览教师", "teacher", "ENABLED");
        long collabId = insertUser("T79502", "协作批改教师", "teacher", "ENABLED");
        long outsiderId = insertUser("T79503", "无关批改教师", "teacher", "ENABLED");
        long s1 = insertUser("2023079501", "批改学生一", "student", "ENABLED");
        long s2 = insertUser("2023079502", "批改学生二", "student", "ENABLED");
        long s3 = insertUser("2023079503", "批改学生三", "student", "ENABLED");
        String ownerToken = loginWeb("T79501");
        String collabToken = loginWeb("T79502");
        String outsiderToken = loginWeb("T79503");
        String s1Token = loginMobile("2023079501");
        String s2Token = loginMobile("2023079502");
        String s3Token = loginMobile("2023079503");

        long courseId = createOpenCourse(ownerToken, "批改总览课程", "总览1班");
        addTeacher(ownerToken, courseId, collabId, "T79502");
        addStudent(ownerToken, courseId, s1, "2023079501");
        addStudent(ownerToken, courseId, s2, "2023079502");
        addStudent(ownerToken, courseId, s3, "2023079503");
        long pointId = createPoint(ownerToken, courseId, "批改知识点");
        long taskA1 = createAndPublishSubmissionTask(ownerToken, courseId, pointId,
                "待批改作业一", "NORMAL", "2026-12-29T15:59:00Z");
        long taskA2 = createAndPublishSubmissionTask(ownerToken, courseId, pointId,
                "待批改作业二", "URGENT", "2026-12-28T15:59:00Z");
        long withdrawnTask = createAndPublishSubmissionTask(ownerToken, courseId, pointId,
                "待撤回作业", "NORMAL", "2026-12-30T15:59:00Z");
        JsonNode draft = ok(postJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"草稿作业","taskType":"STUDY","instructions":"草稿说明","requirement":"REQUIRED",
                 "priority":"NORMAL","completionMode":"SUBMISSION","pointIds":["%d"]}
                """.formatted(pointId)));
        long draftTask = draft.path("id").asLong();

        // A1：s1/s2 已提交待批改，s3 已提交且已评价并修正；A2：仅 s1 已提交；撤回任务提交后撤回
        JsonNode subS1A1 = rawJson("POST", s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskA1 + "/submissions",
                "{\"content\":\"S1_A1\"}", 0);
        assertEquals("S1_A1", subS1A1.path("data").path("submission").path("content").asText());
        rawJson("POST", s2Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskA1 + "/submissions",
                "{\"content\":\"S2_A1\"}", 0);
        JsonNode subS3A1 = rawJson("POST", s3Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskA1 + "/submissions",
                "{\"content\":\"S3_A1\"}", 0);
        long subS3A1Id = subS3A1.path("data").path("submission").path("id").asLong();
        rawJson("POST", s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskA2 + "/submissions",
                "{\"content\":\"S1_A2\"}", 0);
        rawJson("POST", s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + withdrawnTask + "/submissions",
                "{\"content\":\"S1_WITHDRAWN\"}", 0);
        ok(postJson(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + withdrawnTask + "/withdraw",
                "{\"version\":2,\"reason\":\"待批改排除\"}"));

        // 归档课程仍存在待批改提交：不计入工作台，但原批改读路径仍可访问
        long archivedCourse = createOpenCourse(ownerToken, "归档批改课程", "归档1班");
        addStudent(ownerToken, archivedCourse, s1, "2023079501");
        long archivedPoint = createPoint(ownerToken, archivedCourse, "归档知识点");
        long archivedTask = createAndPublishSubmissionTask(ownerToken, archivedCourse, archivedPoint,
                "归档作业", "NORMAL", "2026-12-29T15:59:00Z");
        rawJson("POST", s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + archivedCourse + "/tasks/" + archivedTask + "/submissions",
                "{\"content\":\"S1_ARCHIVED\"}", 0);
        JsonNode archivedCourseDetail = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + archivedCourse));
        ok(postJson(ownerToken, WEB_ORIGIN, "/api/web/courses/" + archivedCourse + "/archive",
                "{\"version\":" + archivedCourseDetail.path("version").asInt() + "}"));

        JsonNode published = postJson(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskA1 + "/submissions/" + subS3A1Id + "/evaluations",
                "{\"score\":80,\"feedback\":\"首次评价\"}");
        assertEquals(0, published.path("code").asInt(), published.toString());
        long evalS3 = published.path("data").path("id").asLong();
        FIXED_NOW = Instant.parse("2026-12-28T02:10:00Z");
        JsonNode corrected = rawJson("PATCH", ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskA1 + "/submissions/" + subS3A1Id
                        + "/evaluations/" + evalS3,
                "{\"version\":1,\"score\":85,\"feedback\":\"修正评价\"}", 0);
        assertEquals(2, corrected.path("data").path("version").asInt());

        JsonNode overview = ok(get(ownerToken, WEB_ORIGIN, "/api/web/teaching-overview"));
        assertTrue(overview.path("capabilities").path("gradingReady").asBoolean());
        assertEquals(3, overview.path("pendingGradingCount").asInt());
        JsonNode pending = overview.path("pendingGradingTasks");
        assertEquals(2, pending.size(), pending.toString());
        JsonNode first = pending.get(0);
        assertEquals(String.valueOf(taskA2), first.path("taskId").asText());
        assertEquals(String.valueOf(courseId), first.path("courseId").asText());
        assertEquals("批改总览课程", first.path("courseName").asText());
        assertEquals("总览1班", first.path("className").asText());
        assertEquals("待批改作业二", first.path("title").asText());
        assertEquals("STUDY", first.path("taskType").asText());
        assertEquals("URGENT", first.path("priority").asText());
        assertEquals("2026-12-28T15:59:00Z", first.path("dueAt").asText());
        assertEquals(1, first.path("pendingCount").asInt());
        JsonNode second = pending.get(1);
        assertEquals(String.valueOf(taskA1), second.path("taskId").asText());
        assertEquals(2, second.path("pendingCount").asInt());
        assertEquals("2026-12-29T15:59:00Z", second.path("dueAt").asText());

        // 与批改 Sheet 的 submittedCount 完全一致
        JsonNode listA1 = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskA1 + "/submissions?pageNo=1&pageSize=10"));
        assertEquals(2, listA1.path("submittedCount").asInt());
        assertEquals(second.path("pendingCount").asInt(), listA1.path("submittedCount").asInt());
        JsonNode submittedA1 = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskA1 + "/submissions?status=SUBMITTED&pageNo=1&pageSize=10"));
        assertEquals(2, submittedA1.path("items").size());
        JsonNode listA2 = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskA2 + "/submissions?pageNo=1&pageSize=10"));
        assertEquals(1, listA2.path("submittedCount").asInt());
        assertEquals(first.path("pendingCount").asInt(), listA2.path("submittedCount").asInt());

        // 协作教师课程范围一致
        JsonNode collabOverview = ok(get(collabToken, WEB_ORIGIN, "/api/web/teaching-overview"));
        assertEquals(3, collabOverview.path("pendingGradingCount").asInt());
        assertEquals(2, collabOverview.path("pendingGradingTasks").size());
        JsonNode collabListA1 = ok(get(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskA1 + "/submissions?pageNo=1&pageSize=10"));
        assertEquals(2, collabListA1.path("submittedCount").asInt());

        // 归档课程与草稿/撤回任务排除在待批改计数外，但原读路径仍可访问
        JsonNode archivedGrading = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + archivedCourse + "/tasks/" + archivedTask + "/submissions?pageNo=1&pageSize=10"));
        assertTrue(archivedGrading.path("readOnly").asBoolean());
        assertEquals(1, archivedGrading.path("submittedCount").asInt());
        ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks/" + draftTask));
        ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks/" + withdrawnTask));
        ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + archivedCourse + "/tasks/" + archivedTask));

        // 学生离课后，既有提交记录仍按同一口径计为待批改（不按当前成员状态额外过滤）
        rawJson("DELETE", ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/members/" + s2, null, 0);
        JsonNode afterStudentRemoved = ok(get(ownerToken, WEB_ORIGIN, "/api/web/teaching-overview"));
        assertEquals(3, afterStudentRemoved.path("pendingGradingCount").asInt());
        assertEquals(2, afterStudentRemoved.path("pendingGradingTasks").get(1).path("pendingCount").asInt());

        // 移除协作教师后不可见；无关教师与学生不可见
        rawJson("DELETE", ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/members/" + collabId, null, 0);
        JsonNode collabAfterRemoval = ok(get(collabToken, WEB_ORIGIN, "/api/web/teaching-overview"));
        assertEquals(0, collabAfterRemoval.path("pendingGradingCount").asInt());
        assertTrue(collabAfterRemoval.path("pendingGradingTasks").isArray());
        assertEquals(0, collabAfterRemoval.path("pendingGradingTasks").size());
        assertEquals(403, get(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskA1 + "/submissions").statusCode());

        JsonNode outsiderOverview = ok(get(outsiderToken, WEB_ORIGIN, "/api/web/teaching-overview"));
        assertEquals(0, outsiderOverview.path("pendingGradingCount").asInt());
        assertEquals(0, outsiderOverview.path("pendingGradingTasks").size());
        assertEquals(403, get(outsiderToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskA1 + "/submissions").statusCode());
        assertEquals(403, get(s1Token, WEB_ORIGIN, "/api/web/teaching-overview").statusCode());

        // 无 course:task:grade：明确返回无权限形状而非 0
        try {
            execSql("DELETE FROM sys_role_permission rp USING sys_role r, sys_permission p "
                    + "WHERE rp.role_id = r.id AND rp.permission_id = p.id "
                    + "AND r.role_code = 'teacher' AND p.permission_code = 'course:task:grade'");
            JsonNode noPermission = ok(get(ownerToken, WEB_ORIGIN, "/api/web/teaching-overview"));
            assertFalse(noPermission.path("capabilities").path("gradingReady").asBoolean());
            assertTrue(noPermission.path("pendingGradingCount").isNull(), noPermission.toString());
            assertTrue(noPermission.path("pendingGradingTasks").isArray());
            assertEquals(0, noPermission.path("pendingGradingTasks").size());
            assertEquals(403, get(ownerToken, WEB_ORIGIN,
                    "/api/web/courses/" + courseId + "/tasks/" + taskA1 + "/submissions").statusCode());
        } finally {
            execSql("INSERT INTO sys_role_permission (role_id, permission_id) "
                    + "SELECT r.id, p.id FROM sys_role r, sys_permission p "
                    + "WHERE r.role_code = 'teacher' AND p.permission_code = 'course:task:grade' "
                    + "ON CONFLICT DO NOTHING");
        }
        JsonNode restored = ok(get(ownerToken, WEB_ORIGIN, "/api/web/teaching-overview"));
        assertTrue(restored.path("capabilities").path("gradingReady").asBoolean());
        assertEquals(3, restored.path("pendingGradingCount").asInt());

        // 工作台待批改聚合查询失败时明确 503，不伪造 0
        try {
            execSql("ALTER TABLE course_task_submission RENAME TO course_task_submission_bak_163");
            HttpResponse<String> failed = get(ownerToken, WEB_ORIGIN, "/api/web/teaching-overview");
            assertEquals(503, failed.statusCode(), failed.body());
            assertNotEquals(0, objectMapper.readTree(failed.body()).path("code").asInt());
        } finally {
            execSql("ALTER TABLE course_task_submission_bak_163 RENAME TO course_task_submission");
        }
        JsonNode afterFailure = ok(get(ownerToken, WEB_ORIGIN, "/api/web/teaching-overview"));
        assertEquals(3, afterFailure.path("pendingGradingCount").asInt());
        assertNotNull(ownerId);
        assertNotNull(outsiderId);
    }

    /**
     * G05/A04：撤回、延期、复制与学生完成/撤销分别同课程归档/撤回以课程行锁串行，任一提交顺序结果自洽、无部分写入与审计残留。
     */
    @Test
    void concurrentWithdrawExtensionCopyArchiveAndProgressRemainConsistent() throws Exception {
        insertUser("T79401", "并发任务教师", "teacher", "ENABLED");
        long studentId = insertUser("2023079401", "并发任务学生", "student", "ENABLED");
        String teacherToken = loginWeb("T79401");
        String studentToken = loginMobile("2023079401");

        // 1) 撤回 × 归档：撤回先提交则归档保留已撤回任务与审计；归档先提交则撤回 200002 零写入
        long course1 = createOpenCourse(teacherToken, "并发撤回归档", "并发1班");
        addStudent(teacherToken, course1, studentId, "2023079401");
        long kp1 = createPoint(teacherToken, course1, "并发撤回点");
        long task1 = createAndPublish(teacherToken, course1, kp1, "并发撤回任务", "说明",
                "REQUIRED", "NORMAL", 10, "2026-12-29T15:59:00Z");
        int course1Version = ok(get(teacherToken, WEB_ORIGIN, "/api/web/courses/" + course1)).path("version").asInt();
        List<JsonNode> race1 = raceWithCourseLock(course1,
                () -> postRaw(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + course1 + "/tasks/" + task1 + "/withdraw",
                        "{\"version\":2,\"reason\":\"并发撤回\"}"),
                () -> postRaw(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + course1 + "/archive",
                        "{\"version\":" + course1Version + "}"));
        assertEquals(0, race1.get(1).path("code").asInt(), race1.get(1).toString());
        int withdrawCode = race1.get(0).path("code").asInt();
        assertTrue(withdrawCode == 0 || withdrawCode == 200002, race1.get(0).toString());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("ARCHIVED", queryString(stmt, "SELECT status FROM course WHERE id=" + course1));
            assertEquals(withdrawCode == 0 ? 2 : 1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + task1));
            if (withdrawCode == 0) {
                assertEquals("WITHDRAWN", queryString(stmt, "SELECT status FROM course_task WHERE id=" + task1));
                assertEquals(3, queryInt(stmt, "SELECT version FROM course_task WHERE id=" + task1));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + task1 + " AND event_type='WITHDRAWN'"));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type='COURSE_TASK_WITHDRAWN' AND detail->>'taskId'='" + task1 + "'"));
            } else {
                assertEquals("PUBLISHED", queryString(stmt, "SELECT status FROM course_task WHERE id=" + task1));
                assertEquals(2, queryInt(stmt, "SELECT version FROM course_task WHERE id=" + task1));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + task1 + " AND event_type='WITHDRAWN'"));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type='COURSE_TASK_WITHDRAWN' AND detail->>'taskId'='" + task1 + "'"));
            }
        }

        // 2) 延期 × 归档：延期先提交保留新版本与事件；归档先提交则延期 200002 零写入
        long course2 = createOpenCourse(teacherToken, "并发延期归档", "并发2班");
        long kp2 = createPoint(teacherToken, course2, "并发延期点");
        long task2 = createAndPublish(teacherToken, course2, kp2, "并发延期任务", "说明",
                "REQUIRED", "NORMAL", 10, "2026-12-29T15:59:00Z");
        int course2Version = ok(get(teacherToken, WEB_ORIGIN, "/api/web/courses/" + course2)).path("version").asInt();
        List<JsonNode> race2 = raceWithCourseLock(course2,
                () -> patchRaw(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + course2 + "/tasks/" + task2,
                        "{\"version\":2,\"dueAt\":\"2026-12-30T15:59:00Z\"}"),
                () -> postRaw(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + course2 + "/archive",
                        "{\"version\":" + course2Version + "}"));
        assertEquals(0, race2.get(1).path("code").asInt(), race2.get(1).toString());
        int extendCode = race2.get(0).path("code").asInt();
        assertTrue(extendCode == 0 || extendCode == 200002, race2.get(0).toString());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("ARCHIVED", queryString(stmt, "SELECT status FROM course WHERE id=" + course2));
            if (extendCode == 0) {
                assertEquals(3, queryInt(stmt, "SELECT version FROM course_task WHERE id=" + task2));
                assertEquals("2026-12-30 15:59:00", queryString(stmt, "SELECT to_char(due_at, 'YYYY-MM-DD HH24:MI:SS') FROM course_task WHERE id=" + task2));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + task2 + " AND event_type='DUE_EXTENDED'"));
            } else {
                assertEquals(2, queryInt(stmt, "SELECT version FROM course_task WHERE id=" + task2));
                assertEquals("2026-12-29 15:59:00", queryString(stmt, "SELECT to_char(due_at, 'YYYY-MM-DD HH24:MI:SS') FROM course_task WHERE id=" + task2));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + task2 + " AND event_type='DUE_EXTENDED'"));
            }
        }

        // 3) 复制 × 归档：复制先提交留下独立草稿；归档先提交则复制 200002 且无新草稿
        long course3 = createOpenCourse(teacherToken, "并发复制归档", "并发3班");
        long kp3 = createPoint(teacherToken, course3, "并发复制点");
        long task3 = createAndPublish(teacherToken, course3, kp3, "并发复制任务", "说明",
                "REQUIRED", "NORMAL", 10, "2026-12-29T15:59:00Z");
        int course3Version = ok(get(teacherToken, WEB_ORIGIN, "/api/web/courses/" + course3)).path("version").asInt();
        List<JsonNode> race3 = raceWithCourseLock(course3,
                () -> postRaw(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + course3 + "/tasks/" + task3 + "/copy", null),
                () -> postRaw(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + course3 + "/archive",
                        "{\"version\":" + course3Version + "}"));
        assertEquals(0, race3.get(1).path("code").asInt(), race3.get(1).toString());
        int copyCode = race3.get(0).path("code").asInt();
        assertTrue(copyCode == 0 || copyCode == 200002, race3.get(0).toString());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("ARCHIVED", queryString(stmt, "SELECT status FROM course WHERE id=" + course3));
            assertEquals(copyCode == 0 ? 1 : 0, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task WHERE course_id=" + course3 + " AND status='DRAFT' AND deleted=FALSE"));
            if (copyCode == 0) {
                long copiedId = race3.get(0).path("data").path("id").asLong();
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + copiedId));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id=" + copiedId));
            }
        }

        // 4) 撤回 × 学生完成：完成先提交则撤回保留了解进度；撤回先提交则完成 200402 零写入
        long course4 = createOpenCourse(teacherToken, "并发撤回完成", "并发4班");
        addStudent(teacherToken, course4, studentId, "2023079401");
        long kp4 = createPoint(teacherToken, course4, "并发完成点");
        long task4 = createAndPublish(teacherToken, course4, kp4, "并发完成撤回任务", "说明",
                "REQUIRED", "NORMAL", 10, "2026-12-29T15:59:00Z");
        List<JsonNode> race4 = raceWithCourseLock(course4,
                () -> postRaw(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + course4 + "/tasks/" + task4 + "/withdraw",
                        "{\"version\":2,\"reason\":\"并发撤回完成\"}"),
                () -> raceRawJson("PUT", studentToken, MOBILE_ORIGIN,
                        "/api/mobile/courses/" + course4 + "/tasks/" + task4 + "/completion",
                        "{\"completed\":true,\"progressVersion\":1}"));
        assertEquals(0, race4.get(0).path("code").asInt(), race4.get(0).toString());
        int completionCode = race4.get(1).path("code").asInt();
        assertTrue(completionCode == 0 || completionCode == 200402, race4.get(1).toString());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("WITHDRAWN", queryString(stmt, "SELECT status FROM course_task WHERE id=" + task4));
            assertEquals(completionCode == 0 ? 1 : 0, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_progress WHERE course_id=" + course4 + " AND task_id=" + task4));
            assertEquals(completionCode == 0 ? 1 : 0, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + course4 + " AND task_id=" + task4));
        }

        // 5) 撤回 × 学生撤销：撤销先提交保留了解撤销后状态；撤回先提交则撤销 200402 且保持已完成
        long course5 = createOpenCourse(teacherToken, "并发撤回撤销", "并发5班");
        addStudent(teacherToken, course5, studentId, "2023079401");
        long kp5 = createPoint(teacherToken, course5, "并发撤销点");
        long task5 = createAndPublish(teacherToken, course5, kp5, "并发撤销撤回任务", "说明",
                "REQUIRED", "NORMAL", 10, "2026-12-29T15:59:00Z");
        ok(raceRawJson("PUT", studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + course5 + "/tasks/" + task5 + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        List<JsonNode> race5 = raceWithCourseLock(course5,
                () -> postRaw(teacherToken, WEB_ORIGIN,
                        "/api/web/courses/" + course5 + "/tasks/" + task5 + "/withdraw",
                        "{\"version\":2,\"reason\":\"并发撤回撤销\"}"),
                () -> raceRawJson("PUT", studentToken, MOBILE_ORIGIN,
                        "/api/mobile/courses/" + course5 + "/tasks/" + task5 + "/completion",
                        "{\"completed\":false,\"progressVersion\":2}"));
        assertEquals(0, race5.get(0).path("code").asInt(), race5.get(0).toString());
        int revokeCode = race5.get(1).path("code").asInt();
        assertTrue(revokeCode == 0 || revokeCode == 200402, race5.get(1).toString());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("WITHDRAWN", queryString(stmt, "SELECT status FROM course_task WHERE id=" + task5));
            assertEquals(revokeCode == 0 ? "false" : "true", queryString(stmt,
                    "SELECT completed::text FROM course_task_progress WHERE course_id=" + course5 + " AND task_id=" + task5));
            assertEquals(revokeCode == 0 ? 2 : 1, queryInt(stmt,
                    "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + course5 + " AND task_id=" + task5));
        }
    }

    private List<JsonNode> raceWithCourseLock(long courseId, Callable<JsonNode> first, Callable<JsonNode> second) throws Exception {
        try (Connection lockConn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            lockConn.setAutoCommit(false);
            try (PreparedStatement ps = lockConn.prepareStatement("SELECT id FROM course WHERE id = ? FOR UPDATE")) {
                ps.setLong(1, courseId);
                ps.executeQuery().close();
            }
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch start = new CountDownLatch(1);
                Future<JsonNode> f1 = pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return first.call();
                });
                Future<JsonNode> f2 = pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return second.call();
                });
                start.countDown();
                waitForLockWaiters(2);
                lockConn.commit();
                List<JsonNode> results = new ArrayList<>();
                results.add(f1.get(20, TimeUnit.SECONDS));
                results.add(f2.get(20, TimeUnit.SECONDS));
                return results;
            } finally {
                lockConn.rollback();
                pool.shutdownNow();
            }
        }
    }

    private JsonNode raceRawJson(String method, String token, String origin, String path, String body) throws Exception {
        return rawJson(method, token, origin, path, body, -1);
    }

    private void waitForLockWaiters(int expected) throws Exception {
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
                    if (rs.next() && rs.getInt(1) >= expected) {
                        return;
                    }
                }
            }
            Thread.sleep(25);
        }
    }

    /**
     * 撤回写审计与任务状态更新同事务：审计插入失败时，任务状态、版本、变更事件与审计记录整笔回滚。
     */
    @Test
    void withdrawRollsBackWhenAuditInsertFails() throws Exception {
        insertUser("T79499", "撤回回滚教师", "teacher", "ENABLED");
        long studentId = insertUser("2023079499", "撤回回滚学生", "student", "ENABLED");
        String teacherToken = loginWeb("T79499");
        long courseId = createOpenCourse(teacherToken, "撤回审计回滚课", "回滚1班");
        addStudent(teacherToken, courseId, studentId, "2023079499");
        long kpId = createPoint(teacherToken, courseId, "撤回回滚知识点");
        long taskId = createAndPublish(teacherToken, courseId, kpId, "待撤回回滚任务", "说明",
                "REQUIRED", "NORMAL", 15, "2026-12-29T15:59:00Z");

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    CREATE OR REPLACE FUNCTION fail_task_withdraw_audit() RETURNS trigger AS $$
                    BEGIN
                        IF NEW.event_type = 'COURSE_TASK_WITHDRAWN' THEN
                            RAISE EXCEPTION 'simulated withdraw audit failure';
                        END IF;
                        RETURN NEW;
                    END;
                    $$ LANGUAGE plpgsql;
                    DROP TRIGGER IF EXISTS trg_fail_task_withdraw_audit ON sys_audit_log;
                    CREATE TRIGGER trg_fail_task_withdraw_audit
                        BEFORE INSERT ON sys_audit_log
                        FOR EACH ROW EXECUTE FUNCTION fail_task_withdraw_audit();
                    """);
        }
        try {
            HttpResponse<String> failedResp = send("POST", teacherToken, WEB_ORIGIN,
                    "/api/web/courses/" + courseId + "/tasks/" + taskId + "/withdraw",
                    "{\"version\":2,\"reason\":\"审计故障回滚校验\"}", null);
            assertTrue(failedResp.statusCode() >= 500
                    || objectMapper.readTree(failedResp.body()).path("code").asInt() != 0,
                    failedResp.body());
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                assertEquals("PUBLISHED", queryString(stmt, "SELECT status FROM course_task WHERE id = " + taskId));
                assertEquals(2, queryInt(stmt, "SELECT version FROM course_task WHERE id = " + taskId));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task WHERE id = " + taskId + " AND withdrawn_at IS NULL"));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id = " + taskId + " AND event_type = 'WITHDRAWN'"));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_TASK_WITHDRAWN' AND detail->>'taskId' = '" + taskId + "'"));
            }
        } finally {
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("DROP TRIGGER IF EXISTS trg_fail_task_withdraw_audit ON sys_audit_log");
                stmt.executeUpdate("DROP FUNCTION IF EXISTS fail_task_withdraw_audit()");
            }
        }

        JsonNode withdrawn = ok(postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/withdraw",
                "{\"version\":2,\"reason\":\"审计故障回滚校验\"}"));
        assertEquals("WITHDRAWN", withdrawn.path("status").asText());
        assertEquals(3, withdrawn.path("version").asInt());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("WITHDRAWN", queryString(stmt, "SELECT status FROM course_task WHERE id = " + taskId));
            assertEquals(3, queryInt(stmt, "SELECT version FROM course_task WHERE id = " + taskId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_event WHERE task_id = " + taskId + " AND event_type = 'WITHDRAWN'"));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_TASK_WITHDRAWN' AND detail->>'taskId' = '" + taskId + "'"));
        }
    }

    // ========== helpers ==========

    private long createOpenCourse(String teacherToken, String name, String className) throws Exception {
        return createOpenCourseWithDates(teacherToken, name, className, null, null);
    }

    private long createOpenCourseWithDates(String teacherToken,
                                           String name,
                                           String className,
                                           String startDate,
                                           String endDate) throws Exception {
        String dateFields = (startDate != null ? ",\"startDate\":\"" + startDate + "\"" : "")
                + (endDate != null ? ",\"endDate\":\"" + endDate + "\"" : "");
        JsonNode created = ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses", """
                {"name":"%s","className":"%s","academicYear":2026,"term":"FIRST"%s}
                """.formatted(name, className, dateFields)));
        long courseId = created.path("id").asLong();
        ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/open",
                "{\"version\":" + created.path("version").asInt() + "}"));
        return courseId;
    }

    private long createPreparingCourse(String teacherToken,
                                       String name,
                                       String className,
                                       String startDate,
                                       String endDate) throws Exception {
        JsonNode created = ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses", """
                {"name":"%s","className":"%s","academicYear":2026,"term":"FIRST",
                 "startDate":"%s","endDate":"%s"}
                """.formatted(name, className, startDate, endDate)));
        return created.path("id").asLong();
    }

    private void addStudent(String teacherToken, long courseId, long studentId, String username) throws Exception {
        ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + studentId + "\",\"username\":\"" + username + "\",\"memberRole\":\"STUDENT\"}"));
    }

    private void addTeacher(String teacherToken, long courseId, long teacherId, String username) throws Exception {
        ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + teacherId + "\",\"username\":\"" + username + "\",\"memberRole\":\"TEACHER\"}"));
    }

    private long createPoint(String teacherToken, long courseId, String name) throws Exception {
        return ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"" + name + "\"}")).path("id").asLong();
    }

    private long createAndPublish(String teacherToken,
                                  long courseId,
                                  long kpId,
                                  String title,
                                  String instructions,
                                  String requirement,
                                  String priority,
                                  int estimatedMinutes,
                                  String dueAtIso) throws Exception {
        String dueField = dueAtIso == null ? "" : ",\"dueAt\":\"" + dueAtIso + "\"";
        JsonNode created = ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"%s","taskType":"STUDY","instructions":"%s","requirement":"%s","priority":"%s",
                 "estimatedMinutes":%d,"pointIds":["%d"]%s}
                """.formatted(title, instructions, requirement, priority, estimatedMinutes, kpId, dueField)));
        long taskId = created.path("id").asLong();
        ok(postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                "{\"version\":" + created.path("version").asInt() + "}"));
        return taskId;
    }

    private long createAndPublishSubmissionTask(String teacherToken,
                                                long courseId,
                                                long kpId,
                                                String title,
                                                String priority,
                                                String dueAtIso) throws Exception {
        String dueField = dueAtIso == null ? "" : ",\"dueAt\":\"" + dueAtIso + "\"";
        JsonNode created = ok(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"%s","taskType":"STUDY","instructions":"作业说明","requirement":"REQUIRED","priority":"%s",
                 "completionMode":"SUBMISSION","estimatedMinutes":20,"pointIds":["%d"]%s}
                """.formatted(title, priority, kpId, dueField)));
        long taskId = created.path("id").asLong();
        ok(postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                "{\"version\":" + created.path("version").asInt() + "}"));
        return taskId;
    }

    private long countTaskProgressEvents(long taskId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            return queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id=" + taskId);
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
        return send("GET", token, origin, path, null, null);
    }

    private HttpResponse<String> post(String token, String origin, String path, String body) throws Exception {
        return send("POST", token, origin, path, body, null);
    }

    private JsonNode getRaw(String token, String origin, String path) throws Exception {
        return rawJson("GET", token, origin, path, null, -1);
    }

    private JsonNode postRaw(String token, String origin, String path, String body) throws Exception {
        return rawJson("POST", token, origin, path, body, -1);
    }

    private JsonNode postRawWithHeader(String token, String origin, String path, String body, String idempotencyKey) throws Exception {
        return rawJson("POST", token, origin, path, body, -1, idempotencyKey);
    }

    private JsonNode patch(String token, String origin, String path, String body) throws Exception {
        HttpResponse<String> resp = send("PATCH", token, origin, path, body, null);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), resp.body());
        return root.path("data");
    }

    private JsonNode patchRaw(String token, String origin, String path, String body) throws Exception {
        return rawJson("PATCH", token, origin, path, body, -1);
    }

    private JsonNode sendRaw(String method, String token, String origin, String path, String body) throws Exception {
        return rawJson(method, token, origin, path, body, -1);
    }

    private JsonNode postJson(String token, String origin, String path, String body) throws Exception {
        return rawJson("POST", token, origin, path, body, 0);
    }

    private JsonNode postJsonWithHeader(String token, String origin, String path, String idempotencyKey, String extra) throws Exception {
        return rawJson("POST", token, origin, path, "", 0, idempotencyKey);
    }

    private JsonNode rawJson(String method, String token, String origin, String path, String body, int expectedCode) throws Exception {
        return rawJson(method, token, origin, path, body, expectedCode, null);
    }

    private JsonNode rawJson(String method,
                             String token,
                             String origin,
                             String path,
                             String body,
                             int expectedCode,
                             String idempotencyKey) throws Exception {
        HttpResponse<String> resp = send(method, token, origin, path, body, idempotencyKey);
        if (expectedCode >= 0) {
            int expectedStatus = expectedCode == 403 ? 403 : 200;
            assertEquals(expectedStatus, resp.statusCode(), resp.body());
            JsonNode root = objectMapper.readTree(resp.body());
            assertEquals(expectedCode, root.path("code").asInt(), resp.body());
            return root;
        }
        return objectMapper.readTree(resp.body());
    }

    private HttpResponse<String> send(String method,
                                      String token,
                                      String origin,
                                      String path,
                                      String body,
                                      String idempotencyKey) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1");
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        if (body != null) {
            builder.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            if ("GET".equals(method)) {
                builder.GET();
            } else {
                builder.method(method, HttpRequest.BodyPublishers.ofString(body));
            }
        } else if ("GET".equals(method)) {
            builder.GET();
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode ok(HttpResponse<String> resp) throws Exception {
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), resp.body());
        return root.path("data");
    }

    private JsonNode ok(JsonNode root) {
        assertEquals(0, root.path("code").asInt(), root.toString());
        return root.path("data");
    }

    private int expectCode(JsonNode root, int code) {
        assertEquals(code, root.path("code").asInt(), root.toString());
        return code;
    }

    private void expectHttpStatus(HttpResponse<String> resp, int status) {
        assertEquals(status, resp.statusCode(), resp.body());
    }

    private static JsonNode findItemOrNull(JsonNode array, long id) {
        if (array != null) {
            for (JsonNode item : array) {
                if (Long.parseLong(item.path("id").asText()) == id) {
                    return item;
                }
            }
        }
        return null;
    }

    private static void execSql(String sql) throws Exception {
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
