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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.3 T08：学生任务执行、个人进度与学习首页（E01–E06、G02、G05；真实 Mobile 会话 + 可控 UTC 时钟 + PostgreSQL）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MobileCourseTaskPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m23_t08_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m23t08:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "TaskProgress2026!";

    private static volatile Instant FIXED_NOW = Instant.parse("2026-12-28T02:00:00Z");

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @TestConfiguration
    static class TaskProgressTestConfig {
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

    /**
     * E01/E04/E05/E06：待办排序与历史补学隔离、北京时间排他上界、查看语义、3 条有效进度事件与版本冲突。
     */
    @Test
    void todoListLifecycleBoundaryAndHistory() throws Exception {
        insertUser("T78101", "任务教师", "teacher", "ENABLED");
        long sMain = insertUser("2023078101", "主学生", "student", "ENABLED");
        long sLate = insertUser("2023078102", "迟入学生", "student", "ENABLED");

        String teacherToken = loginWeb("T78101");
        String mainToken = loginMobile("2023078101");
        String lateToken = loginMobile("2023078102");

        long courseId = createOpenCourse(teacherToken, "学生任务课", "任务1班");
        addStudent(teacherToken, courseId, sMain, "2023078101");
        long kpId = createPoint(teacherToken, courseId, "任务知识点");

        long rOverdueDue = createAndPublish(teacherToken, courseId, kpId, "必做-今日23:59截止", "REQUIRED",
                "NORMAL", "2026-12-28T15:59:00Z");
        long rOverduePending = createAndPublish(teacherToken, courseId, kpId, "必做-今日23:59截止未完成", "REQUIRED",
                "NORMAL", "2026-12-28T15:59:00Z");
        long rDueTomorrow = createAndPublish(teacherToken, courseId, kpId, "必做-明日截止", "REQUIRED",
                "NORMAL", "2026-12-29T15:59:00Z");
        long rNormalDueTomorrow = createAndPublish(teacherToken, courseId, kpId, "必做-明日截止二", "REQUIRED",
                "NORMAL", "2026-12-29T15:59:00Z");
        long rDueDayAfter = createAndPublish(teacherToken, courseId, kpId, "必做-后日截止加急", "REQUIRED",
                "URGENT", "2026-12-30T15:59:00Z");
        long rNoDueUrgent = createAndPublish(teacherToken, courseId, kpId, "必做-无截止加急", "REQUIRED",
                "URGENT", null);
        long rNoDueImportant = createAndPublish(teacherToken, courseId, kpId, "必做-无截止重要", "REQUIRED",
                "IMPORTANT", null);
        long rNoDueNormal = createAndPublish(teacherToken, courseId, kpId, "必做-无截止普通", "REQUIRED",
                "NORMAL", null);
        long oDue = createAndPublish(teacherToken, courseId, kpId, "选做-明日截止", "OPTIONAL",
                "NORMAL", "2026-12-29T15:59:00Z");
        long oNoDue = createAndPublish(teacherToken, courseId, kpId, "选做-无截止加急", "OPTIONAL",
                "URGENT", null);

        // E04: 北京时间 23:59:59.999999（UTC 15:59:59.999999）仍为未逾期
        FIXED_NOW = Instant.parse("2026-12-28T15:59:59.999999Z");
        JsonNode detailBeforeView = ok(get(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + rOverdueDue));
        assertEquals("NOT_STARTED", detailBeforeView.path("progressState").asText());
        assertFalse(detailBeforeView.path("overdue").asBoolean());
        assertFalse(detailBeforeView.path("viewed").asBoolean());
        assertEquals(1, detailBeforeView.path("progressVersion").asInt());
        assertEquals("2026-12-28T15:59:00Z", detailBeforeView.path("dueAt").asText());
        assertEquals(kpId, Long.parseLong(detailBeforeView.path("knowledgePoints").get(0).path("id").asText()));
        assertEquals("任务知识点", detailBeforeView.path("knowledgePoints").get(0).path("name").asText());
        assertEquals("任务说明", detailBeforeView.path("instructions").asText());

        // E05: 详情 GET 与两次列表加载均不写查看/进度
        int auditBefore = auditCount(null);
        ok(get(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        ok(get(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress"));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event"));
            assertEquals(auditBefore, auditCount(null));
        }

        // POST views: 首次写入 first/last，version 保持 1 且不产生事件
        JsonNode view1 = ok(post(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + rOverdueDue + "/views", ""));
        assertEquals("2026-12-28T15:59:59Z", view1.path("firstViewedAt").asText());
        assertEquals("2026-12-28T15:59:59Z", view1.path("lastViewedAt").asText());
        assertEquals(1, view1.path("progressVersion").asInt());
        String firstViewedDb;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + rOverdueDue + " AND student_id=" + sMain));
            assertEquals("2026-12-28 15:59:59.999999", queryString(stmt,
                    "SELECT to_char(first_viewed_at, 'YYYY-MM-DD HH24:MI:SS.US') FROM course_task_progress WHERE task_id=" + rOverdueDue + " AND student_id=" + sMain));
            assertEquals("1", queryString(stmt, "SELECT version::text FROM course_task_progress WHERE task_id=" + rOverdueDue + " AND student_id=" + sMain));
            assertEquals("false", queryString(stmt, "SELECT completed::text FROM course_task_progress WHERE task_id=" + rOverdueDue + " AND student_id=" + sMain));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event"));
            firstViewedDb = queryString(stmt,
                    "SELECT to_char(first_viewed_at, 'YYYY-MM-DD HH24:MI:SS.US') FROM course_task_progress WHERE task_id=" + rOverdueDue + " AND student_id=" + sMain);
        }

        // 查看后再次 GET 详情/列表不改变查看时间，状态变为 PENDING
        FIXED_NOW = Instant.parse("2026-12-28T15:59:59.500000Z");
        JsonNode detailAfterView = ok(get(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + rOverdueDue));
        assertEquals("PENDING", detailAfterView.path("progressState").asText());
        assertTrue(detailAfterView.path("viewed").asBoolean());
        JsonNode listBeforeComplete = ok(get(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        assertEquals("PENDING", findItem(listBeforeComplete.path("items"), rOverdueDue).path("progressState").asText());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(firstViewedDb, queryString(stmt,
                    "SELECT to_char(first_viewed_at, 'YYYY-MM-DD HH24:MI:SS.US') FROM course_task_progress WHERE task_id=" + rOverdueDue + " AND student_id=" + sMain));
            assertEquals("2026-12-28 15:59:59.999999", queryString(stmt,
                    "SELECT to_char(last_viewed_at, 'YYYY-MM-DD HH24:MI:SS.US') FROM course_task_progress WHERE task_id=" + rOverdueDue + " AND student_id=" + sMain));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + rDueTomorrow));
        }

        // 边界内完成：15:59:59.999999 完成判按时 COMPLETED，版本 2，事件版本 2
        FIXED_NOW = Instant.parse("2026-12-28T15:59:59.999999Z");
        JsonNode complete1 = putCompletion(mainToken, courseId, rOverdueDue, true, 1);
        assertEquals(0, complete1.path("code").asInt(), complete1.toString());
        assertEquals(true, complete1.path("data").path("completed").asBoolean());
        assertEquals("2026-12-28T15:59:59Z", complete1.path("data").path("completedAt").asText());
        assertEquals("COMPLETED", complete1.path("data").path("progressState").asText());
        assertFalse(complete1.path("data").path("overdue").asBoolean());
        assertEquals(2, complete1.path("data").path("progressVersion").asInt());
        assertTrue(complete1.path("data").path("viewed").asBoolean());
        assertTrue(complete1.path("data").path("canComplete").asBoolean());
        assertFalse(complete1.path("data").path("readOnly").asBoolean());

        // 重复同目标完成（即使携带旧版本 1）幂等无新事件
        JsonNode dupComplete = putCompletion(mainToken, courseId, rOverdueDue, true, 1);
        assertEquals(0, dupComplete.path("code").asInt(), dupComplete.toString());
        assertEquals(2, dupComplete.path("data").path("progressVersion").asInt());
        assertEquals("COMPLETED", dupComplete.path("data").path("progressState").asText());

        // 次日北京时间 00:00（UTC 16:00）：未完成必做判逾期
        FIXED_NOW = Instant.parse("2026-12-28T16:00:00Z");
        JsonNode overdueDetail = ok(get(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + rDueTomorrow));
        assertEquals("NOT_STARTED", overdueDetail.path("progressState").asText());
        JsonNode listAtBoundary = ok(get(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        assertEquals("COMPLETED", findItem(listAtBoundary.path("items"), rOverdueDue).path("progressState").asText());
        assertFalse(findItem(listAtBoundary.path("items"), rOverdueDue).path("overdue").asBoolean());
        JsonNode pendingAtBoundary = findItem(listAtBoundary.path("items"), rOverduePending);
        assertEquals("OVERDUE", pendingAtBoundary.path("progressState").asText());
        assertTrue(pendingAtBoundary.path("overdue").asBoolean());
        assertEquals("NOT_STARTED", findItem(listAtBoundary.path("items"), rDueTomorrow).path("progressState").asText());
        assertFalse(findItem(listAtBoundary.path("items"), rDueTomorrow).path("overdue").asBoolean());

        // 逾期后仍可撤销；重复撤销幂等
        JsonNode revoke = putCompletion(mainToken, courseId, rOverdueDue, false, 2);
        assertEquals(0, revoke.path("code").asInt(), revoke.toString());
        assertFalse(revoke.path("data").path("completed").asBoolean());
        assertTrue(revoke.path("data").path("completedAt").isNull());
        assertEquals("OVERDUE", revoke.path("data").path("progressState").asText());
        assertTrue(revoke.path("data").path("overdue").asBoolean());
        assertEquals(3, revoke.path("data").path("progressVersion").asInt());
        JsonNode dupRevoke = putCompletion(mainToken, courseId, rOverdueDue, false, 2);
        assertEquals(0, dupRevoke.path("code").asInt());
        assertEquals(3, dupRevoke.path("data").path("progressVersion").asInt());

        // 再次完成：采用新完成时间（已逾期 → OVERDUE_COMPLETED），版本 4
        FIXED_NOW = Instant.parse("2026-12-28T16:00:05Z");
        JsonNode recomplete = putCompletion(mainToken, courseId, rOverdueDue, true, 3);
        assertEquals(0, recomplete.path("code").asInt(), recomplete.toString());
        assertTrue(recomplete.path("data").path("completed").asBoolean());
        assertEquals("2026-12-28T16:00:05Z", recomplete.path("data").path("completedAt").asText());
        assertEquals("OVERDUE_COMPLETED", recomplete.path("data").path("progressState").asText());
        assertFalse(recomplete.path("data").path("overdue").asBoolean());
        assertEquals(4, recomplete.path("data").path("progressVersion").asInt());

        // 旧版本相反操作被拒绝 200501，不覆盖当前进度
        JsonNode stale = putCompletion(mainToken, courseId, rOverdueDue, false, 3);
        assertEquals(200501, stale.path("code").asInt(), stale.toString());

        // 历史事件恰为 3 条且倒序可追溯
        JsonNode events = ok(get(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + rOverdueDue + "/progress-events"));
        assertEquals(3, events.path("events").size(), events.toString());
        assertEquals("COMPLETED", events.path("events").get(0).path("eventType").asText());
        assertEquals(4, events.path("events").get(0).path("progressVersion").asInt());
        assertEquals("2026-12-28T16:00:05Z", events.path("events").get(0).path("occurredAt").asText());
        assertEquals("REVOKED", events.path("events").get(1).path("eventType").asText());
        assertEquals(3, events.path("events").get(1).path("progressVersion").asInt());
        assertEquals("COMPLETED", events.path("events").get(2).path("eventType").asText());
        assertEquals(2, events.path("events").get(2).path("progressVersion").asInt());

        // 再次查看：首次查看不变、最近查看更新、完成/版本/事件不受影响
        FIXED_NOW = Instant.parse("2026-12-28T16:00:06Z");
        JsonNode view2 = ok(post(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + rOverdueDue + "/views", ""));
        assertEquals("2026-12-28T15:59:59Z", view2.path("firstViewedAt").asText());
        assertEquals("2026-12-28T16:00:06Z", view2.path("lastViewedAt").asText());
        assertEquals(4, view2.path("progressVersion").asInt());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("true", queryString(stmt, "SELECT completed::text FROM course_task_progress WHERE task_id=" + rOverdueDue + " AND student_id=" + sMain));
            assertEquals("4", queryString(stmt, "SELECT version::text FROM course_task_progress WHERE task_id=" + rOverdueDue + " AND student_id=" + sMain));
            assertEquals(3, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id=" + rOverdueDue));
        }

        // 请求体严格校验：未知字段/非法版本/缺失字段 → 400
        assertEquals(400, rawJson("PUT", mainToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + rOverdueDue + "/completion",
                "{\"completed\":true,\"progressVersion\":4,\"studentId\":\"" + sLate + "\"}").path("code").asInt());
        assertEquals(400, putCompletion(mainToken, courseId, rOverdueDue, true, 0).path("code").asInt());
        assertEquals(400, putCompletion(mainToken, courseId, rOverdueDue, true, -1).path("code").asInt());
        assertEquals(400, rawJson("PUT", mainToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + rOverdueDue + "/completion",
                "{\"progressVersion\":4}").path("code").asInt());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(3, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id=" + rOverdueDue));
        }

        // 主学生待办：已完成项剔除，逾期必做优先 → 截止升序 → 无截止优先级 → id
        JsonNode mainTodo = ok(get(mainToken, MOBILE_ORIGIN, "/api/mobile/tasks/todo"));
        assertEquals(1, mainTodo.path("ongoingCourseCount").asLong());
        assertEquals(9, mainTodo.path("pendingCount").asInt());
        assertEquals(1, mainTodo.path("overdueRequiredCount").asInt());
        assertEquals(List.of(rOverduePending, rDueTomorrow, rNormalDueTomorrow, rDueDayAfter, rNoDueUrgent, rNoDueImportant, rNoDueNormal),
                ids(mainTodo.path("requiredTasks")));
        assertEquals(List.of(oDue, oNoDue), ids(mainTodo.path("optionalTasks")));
        for (JsonNode item : mainTodo.path("optionalTasks")) {
            assertEquals("OPTIONAL", item.path("assignmentScope").asText());
            assertFalse(item.path("overdue").asBoolean());
        }

        // 新增迟入学生（16:00:06 加入）：已过截止必做 → HISTORICAL，不进待办/逾期/必做口径
        addStudent(teacherToken, courseId, sLate, "2023078102");
        JsonNode lateTodo = ok(get(lateToken, MOBILE_ORIGIN, "/api/mobile/tasks/todo"));
        assertEquals(1, lateTodo.path("ongoingCourseCount").asLong());
        assertEquals(0, lateTodo.path("overdueRequiredCount").asInt());
        assertEquals(8, lateTodo.path("pendingCount").asInt());
        assertEquals(List.of(rDueTomorrow, rNormalDueTomorrow, rDueDayAfter, rNoDueUrgent, rNoDueImportant, rNoDueNormal),
                ids(lateTodo.path("requiredTasks")));
        assertEquals(List.of(oDue, oNoDue), ids(lateTodo.path("optionalTasks")));

        JsonNode lateList = ok(get(lateToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        assertEquals("ONGOING", lateList.path("courseStatus").asText());
        assertFalse(lateList.path("readOnly").asBoolean());
        assertEquals(6, lateList.path("counts").path("requiredTotal").asInt());
        assertEquals(6, lateList.path("counts").path("requiredIncomplete").asInt());
        assertEquals(2, lateList.path("counts").path("optionalTotal").asInt());
        assertEquals(2, lateList.path("counts").path("optionalIncomplete").asInt());
        assertEquals(2, lateList.path("counts").path("historicalTotal").asInt());
        assertEquals(2, lateList.path("counts").path("historicalIncomplete").asInt());
        JsonNode lateHistorical = findItem(lateList.path("items"), rOverdueDue);
        assertEquals("HISTORICAL", lateHistorical.path("assignmentScope").asText());
        assertEquals("INCOMPLETE", lateHistorical.path("progressState").asText());
        assertFalse(lateHistorical.path("overdue").asBoolean());

        JsonNode historicalOnly = ok(get(lateToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks?scope=HISTORICAL&completion=INCOMPLETE"));
        assertEquals(List.of(rOverdueDue, rOverduePending), ids(historicalOnly.path("items")));
        JsonNode emptyOverdue = ok(get(lateToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks?scope=REQUIRED&due=OVERDUE"));
        assertEquals(0, emptyOverdue.path("items").size());
        assertEquals(400, rawJson("GET", lateToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks?scope=ALL", null).path("code").asInt());
        assertEquals(400, rawJson("GET", lateToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks?due=PAST", null).path("code").asInt());

        // 历史补学可操作：完成/撤销/再完成，状态恒为 COMPLETED/INCOMPLETE 且不计逾期
        JsonNode histComplete = putCompletion(lateToken, courseId, rOverdueDue, true, 1);
        assertEquals(0, histComplete.path("code").asInt(), histComplete.toString());
        assertTrue(histComplete.path("data").path("completed").asBoolean());
        assertEquals("COMPLETED", histComplete.path("data").path("progressState").asText());
        assertFalse(histComplete.path("data").path("overdue").asBoolean());
        assertEquals(2, histComplete.path("data").path("progressVersion").asInt());
        JsonNode histRevoke = putCompletion(lateToken, courseId, rOverdueDue, false, 2);
        assertEquals(0, histRevoke.path("code").asInt());
        assertEquals("INCOMPLETE", histRevoke.path("data").path("progressState").asText());
        JsonNode histAgain = putCompletion(lateToken, courseId, rOverdueDue, true, 3);
        assertEquals(0, histAgain.path("code").asInt());
        assertEquals(4, histAgain.path("data").path("progressVersion").asInt());
        JsonNode lateListAfter = ok(get(lateToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        assertEquals(1, lateListAfter.path("counts").path("historicalIncomplete").asInt());
        assertEquals(2, lateListAfter.path("counts").path("historicalTotal").asInt());
        assertEquals("COMPLETED", findItem(lateListAfter.path("items"), rOverdueDue).path("progressState").asText());
        JsonNode lateTodoAfter = ok(get(lateToken, MOBILE_ORIGIN, "/api/mobile/tasks/todo"));
        assertEquals(0, lateTodoAfter.path("overdueRequiredCount").asInt());
        assertEquals(8, lateTodoAfter.path("pendingCount").asInt());

        // 主学生列表筛选与统计（筛选前统计 + 逾期只算未完成必做）
        JsonNode mainList = ok(get(mainToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        assertEquals(8, mainList.path("counts").path("requiredTotal").asInt());
        assertEquals(7, mainList.path("counts").path("requiredIncomplete").asInt());
        JsonNode mainPending = findItem(mainList.path("items"), rOverduePending);
        assertEquals("OVERDUE", mainPending.path("progressState").asText());
        assertTrue(mainPending.path("overdue").asBoolean());
        JsonNode mainDone = findItem(mainList.path("items"), rOverdueDue);
        assertEquals("OVERDUE_COMPLETED", mainDone.path("progressState").asText());
        assertFalse(mainDone.path("overdue").asBoolean());
        JsonNode overdueFilter = ok(get(mainToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks?due=OVERDUE"));
        assertEquals(List.of(rOverduePending), ids(overdueFilter.path("items")));
        JsonNode completedFilter = ok(get(mainToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks?completion=COMPLETED"));
        assertEquals(List.of(rOverdueDue), ids(completedFilter.path("items")));
        // 完成项排在列表末尾
        List<Long> mainAllIds = ids(mainList.path("items"));
        assertEquals(rOverdueDue, mainAllIds.get(mainAllIds.size() - 1));
    }

    /**
     * E02/E03 重入与账号启用补分配、知识点关联任务双向联动、撤回 200402 与归档只读零写入。
     */
    @Test
    void rejoinAccountEnableKnowledgeLinkedTasksAndArchivedReadOnly() throws Exception {
        insertUser("admin_t08", "独立管理员", "admin", "ENABLED");
        insertUser("T78201", "任务教师", "teacher", "ENABLED");
        long sRejoin = insertUser("2023078201", "重入学生", "student", "ENABLED");
        long sDisabled = insertUser("2023078202", "禁用学生", "student", "ENABLED");

        String adminToken = loginWeb("admin_t08");
        String teacherToken = loginWeb("T78201");
        String rejoinToken = loginMobile("2023078201");
        String disabledToken = loginMobile("2023078202");

        long courseId = createOpenCourse(teacherToken, "重入联动课", "联动1班");
        addStudent(teacherToken, courseId, sRejoin, "2023078201");
        addStudent(teacherToken, courseId, sDisabled, "2023078202");
        long p1 = createPoint(teacherToken, courseId, "知识点一");
        JsonNode p2Res = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"知识点二\"}");
        long p2 = p2Res.path("data").path("id").asLong();
        int p2Version = p2Res.path("data").path("version").asInt();

        long taskA = createAndPublish(teacherToken, courseId, new long[]{p1, p2}, "必做任务A", "REQUIRED",
                "NORMAL", "2026-12-29T15:59:00Z");
        long taskB = createAndPublish(teacherToken, courseId, new long[]{p1}, "选做任务B", "OPTIONAL",
                "NORMAL", "2026-12-30T15:59:00Z");
        String inviteCode = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/invitation/open",
                "{\"validForSeconds\":2592000}").path("data").path("code").asText();

        // 重入学生在退课前完成任务 A（后续任务发布前先产生进度）
        JsonNode aDone = putCompletion(rejoinToken, courseId, taskA, true, 1);
        assertEquals(0, aDone.path("code").asInt(), aDone.toString());
        assertEquals("COMPLETED", aDone.path("data").path("progressState").asText());
        JsonNode leave = ok(post(rejoinToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/leave", "{}"));
        assertTrue(leave != null);

        // 禁用学生在发布任务 C 前被禁用
        assertEquals(0, putJson(adminToken, WEB_ORIGIN, "/api/web/system/users/" + sDisabled + "/status",
                "{\"status\":\"DISABLED\"}").path("code").asInt());
        long taskC = createAndPublish(teacherToken, courseId, p1, "必做任务C-已截止", "REQUIRED",
                "NORMAL", "2026-12-28T15:59:00Z");
        // 任务 D 稍后直接置为 WITHDRAWN 验证 200402；任务 E 无截止，用于验证 E02/E03 无截止任务仍为 REQUIRED
        long taskD = createAndPublish(teacherToken, courseId, p1, "待撤回任务D", "REQUIRED",
                "NORMAL", "2026-12-31T15:59:00Z");
        long taskE = createAndPublish(teacherToken, courseId, p1, "必做任务E-无截止", "REQUIRED",
                "NORMAL", null);

        // 时钟推进至 16:00（任务 C 已截止）
        FIXED_NOW = Instant.parse("2026-12-28T16:00:00Z");
        // E03：启用禁用学生 → 按启用时点补分配：任务 C 已截止 → HISTORICAL，其余保留
        assertEquals(0, putJson(adminToken, WEB_ORIGIN, "/api/web/system/users/" + sDisabled + "/status",
                "{\"status\":\"ENABLED\"}").path("code").asInt());
        // 账号停用会撤销其既有会话，启用后需重新登录
        disabledToken = loginMobile("2023078202");
        JsonNode disabledTodo = ok(get(disabledToken, MOBILE_ORIGIN, "/api/mobile/tasks/todo"));
        List<Long> disabledTodoIds = new ArrayList<>(ids(disabledTodo.path("requiredTasks")));
        assertFalse(disabledTodoIds.contains(taskC), "账号启用时已截止的任务应为 HISTORICAL，不进待办");
        assertTrue(disabledTodoIds.contains(taskA));
        assertTrue(disabledTodoIds.contains(taskD));
        assertTrue(disabledTodoIds.contains(taskE), "无截止必做任务在启用时补分配并保持 REQUIRED");
        assertEquals(0, disabledTodo.path("overdueRequiredCount").asInt());
        JsonNode disabledList = ok(get(disabledToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        assertEquals("HISTORICAL", findItem(disabledList.path("items"), taskC).path("assignmentScope").asText());
        assertEquals("REQUIRED", findItem(disabledList.path("items"), taskA).path("assignmentScope").asText());
        assertEquals("REQUIRED", findItem(disabledList.path("items"), taskE).path("assignmentScope").asText());
        assertTrue(findItem(disabledList.path("items"), taskE).path("dueAt").isNull());
        assertEquals("NOT_STARTED", findItem(disabledList.path("items"), taskE).path("progressState").asText());
        assertEquals(1, disabledList.path("counts").path("historicalTotal").asInt());

        // E02：重入学生经邀请码重入 → 保留任务 A 进度与事件，缺失任务 C 按重入时点补分配为 HISTORICAL
        assertEquals(0, postJson(rejoinToken, MOBILE_ORIGIN, "/api/mobile/course-invitations/join",
                "{\"code\":\"" + inviteCode + "\"}").path("code").asInt());
        JsonNode rejoinTodo = ok(get(rejoinToken, MOBILE_ORIGIN, "/api/mobile/tasks/todo"));
        assertEquals(0, rejoinTodo.path("overdueRequiredCount").asInt());
        assertEquals(List.of(taskB), ids(rejoinTodo.path("optionalTasks")));
        List<Long> rejoinRequired = ids(rejoinTodo.path("requiredTasks"));
        assertFalse(rejoinRequired.contains(taskA), "已完成任务 A 不应进待办");
        assertFalse(rejoinRequired.contains(taskC), "重入时已截止任务 C 应为 HISTORICAL");
        assertEquals(taskD, rejoinRequired.stream().filter(id -> id == taskD).findFirst().orElse(-1L));
        assertEquals(taskE, rejoinRequired.stream().filter(id -> id == taskE).findFirst().orElse(-1L),
                "重入时补分配的无截止必做任务应进入 REQUIRED 待办");
        JsonNode rejoinList = ok(get(rejoinToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        JsonNode aItem = findItem(rejoinList.path("items"), taskA);
        assertEquals("REQUIRED", aItem.path("assignmentScope").asText());
        assertTrue(aItem.path("completed").asBoolean());
        assertEquals("COMPLETED", aItem.path("progressState").asText());
        assertEquals(2, aItem.path("progressVersion").asInt());
        assertEquals("HISTORICAL", findItem(rejoinList.path("items"), taskC).path("assignmentScope").asText());
        assertEquals("REQUIRED", findItem(rejoinList.path("items"), taskE).path("assignmentScope").asText());
        JsonNode aEvents = ok(get(rejoinToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskA + "/progress-events"));
        assertEquals(1, aEvents.path("events").size());
        assertEquals("COMPLETED", aEvents.path("events").get(0).path("eventType").asText());

        // 知识点关联任务：仅本人数据、完成状态同步、排序与任务列表一致、不写查看
        JsonNode p1Detail = ok(get(rejoinToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/knowledge-points/" + p1));
        List<Long> linkedIds = ids(p1Detail.path("linkedTasks"));
        assertTrue(linkedIds.contains(taskA));
        assertTrue(linkedIds.contains(taskB));
        assertTrue(linkedIds.contains(taskC));
        assertTrue(linkedIds.contains(taskE));
        assertEquals("HISTORICAL", findItem(p1Detail.path("linkedTasks"), taskC).path("assignmentScope").asText());
        assertEquals("INCOMPLETE", findItem(p1Detail.path("linkedTasks"), taskC).path("progressState").asText());
        JsonNode linkedA = findItem(p1Detail.path("linkedTasks"), taskA);
        assertTrue(linkedA.path("completed").asBoolean());
        assertEquals("COMPLETED", linkedA.path("progressState").asText());
        assertEquals("REQUIRED", linkedA.path("assignmentScope").asText());
        JsonNode linkedB = findItem(p1Detail.path("linkedTasks"), taskB);
        assertFalse(linkedB.path("completed").asBoolean());
        assertEquals("INCOMPLETE", linkedB.path("progressState").asText());
        assertEquals("OPTIONAL", linkedB.path("assignmentScope").asText());
        // 未完成项排在已完成项之前
        assertTrue(linkedIds.indexOf(taskB) < linkedIds.indexOf(taskA));
        assertTrue(linkedB.path("firstViewedAt").isNull());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + taskB + " AND student_id=" + sRejoin));
        }
        // 另一学生看到本人的未完成状态，不泄露他人进度
        JsonNode p1ForDisabled = ok(get(disabledToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/knowledge-points/" + p1));
        JsonNode linkedAForDisabled = findItem(p1ForDisabled.path("linkedTasks"), taskA);
        assertFalse(linkedAForDisabled.path("completed").asBoolean());
        assertFalse(linkedAForDisabled.path("viewed").asBoolean());
        assertEquals("NOT_STARTED", linkedAForDisabled.path("progressState").asText());

        // 停用知识点二后，任务 A 详情不再返回已停用知识点（无死链）
        assertEquals(0, putJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/knowledge-points/" + p2 + "/status",
                "{\"version\":" + p2Version + ",\"status\":\"ARCHIVED\"}").path("code").asInt());
        JsonNode taskADetail = ok(get(rejoinToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + taskA));
        assertEquals(1, taskADetail.path("knowledgePoints").size());
        assertEquals(p1, Long.parseLong(taskADetail.path("knowledgePoints").get(0).path("id").asText()));
        assertFalse(taskADetail.path("knowledgePoints").get(0).path("fullPath").asText().isEmpty());

        // 任务 D 撤回（当前无教师撤回接口，按 T09 预留语义直接落库验证 200402）
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("UPDATE course_task SET status='WITHDRAWN', withdrawn_at='2026-12-28 16:00:00' WHERE id=" + taskD);
        }
        assertEquals(200402, rawJson("GET", rejoinToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskD, null).path("code").asInt());
        assertEquals(200402, rawJson("GET", rejoinToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskD + "/progress-events", null).path("code").asInt());
        assertEquals(200402, rawJson("POST", rejoinToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskD + "/views", "").path("code").asInt());
        assertEquals(200402, putCompletion(rejoinToken, courseId, taskD, true, 1).path("code").asInt());
        JsonNode listWithoutWithdrawn = ok(get(rejoinToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        assertFalse(ids(listWithoutWithdrawn.path("items")).contains(taskD));
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + taskD));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE task_id=" + taskD));
        }

        // 归档课程：只读可查，查看上报与完成/撤销均 200002 且零写入；待办剔除归档
        archiveCourse(teacherToken, courseId);
        JsonNode archivedDetail = ok(get(rejoinToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks/" + taskB));
        assertTrue(archivedDetail.path("readOnly").asBoolean());
        assertFalse(archivedDetail.path("canComplete").asBoolean());
        assertEquals("INCOMPLETE", archivedDetail.path("progressState").asText());
        JsonNode archivedList = ok(get(rejoinToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/tasks"));
        assertEquals("ARCHIVED", archivedList.path("courseStatus").asText());
        assertTrue(archivedList.path("readOnly").asBoolean());
        assertFalse(findItem(archivedList.path("items"), taskB).path("canComplete").asBoolean());
        assertEquals(200002, rawJson("POST", rejoinToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskB + "/views", "").path("code").asInt());
        assertEquals(200002, putCompletion(rejoinToken, courseId, taskB, true, 1).path("code").asInt());
        assertEquals(200002, putCompletion(rejoinToken, courseId, taskA, false, 2).path("code").asInt());
        JsonNode archivedEvents = ok(get(rejoinToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskA + "/progress-events"));
        assertEquals(1, archivedEvents.path("events").size());
        JsonNode archivedKnowledge = ok(get(rejoinToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/knowledge-points/" + p1));
        assertTrue(findItem(archivedKnowledge.path("linkedTasks"), taskB).path("readOnly").asBoolean());
        assertFalse(findItem(archivedKnowledge.path("linkedTasks"), taskB).path("canComplete").asBoolean());
        JsonNode archivedTodo = ok(get(rejoinToken, MOBILE_ORIGIN, "/api/mobile/tasks/todo"));
        assertEquals(0, archivedTodo.path("ongoingCourseCount").asLong());
        assertEquals(0, archivedTodo.path("pendingCount").asInt());
        assertEquals(0, archivedTodo.path("requiredTasks").size());
        assertEquals(0, archivedTodo.path("optionalTasks").size());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE task_id=" + taskB));
            assertEquals("2", queryString(stmt, "SELECT version::text FROM course_task_progress WHERE task_id=" + taskA + " AND student_id=" + sRejoin));
            assertEquals("true", queryString(stmt, "SELECT completed::text FROM course_task_progress WHERE task_id=" + taskA + " AND student_id=" + sRejoin));
        }
    }

    /**
     * G02：教师/管理员调用被拒、跨课程/非成员/草稿/未分配/已移除/权限撤销/退课后写入均被拒并留审计，无代标入口。
     */
    @Test
    void securityRejectsCrossUserTeacherAndRevokedEligibility() throws Exception {
        insertUser("admin_g02", "独立管理员", "admin", "ENABLED");
        insertUser("T78301", "课程教师", "teacher", "ENABLED");
        insertUser("T78302", "另一教师", "teacher", "ENABLED");
        long s1 = insertUser("2023078301", "学生一", "student", "ENABLED");
        long s2 = insertUser("2023078302", "学生二", "student", "ENABLED");
        long s3 = insertUser("2023078303", "学生三", "student", "ENABLED");

        String adminToken = loginWeb("admin_g02");
        String teacherToken = loginWeb("T78301");
        String otherTeacherToken = loginWeb("T78302");
        String s1Token = loginMobile("2023078301");
        String s2Token = loginMobile("2023078302");
        String s3Token = loginMobile("2023078303");

        long course1 = createOpenCourse(teacherToken, "安全课程一", "安全1班");
        addStudent(teacherToken, course1, s1, "2023078301");
        addStudent(teacherToken, course1, s3, "2023078303");
        long kp1 = createPoint(teacherToken, course1, "安全知识点");
        long t1 = createAndPublish(teacherToken, course1, kp1, "课程一任务", "REQUIRED", "NORMAL", "2026-12-30T15:59:00Z");
        long draftId = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + course1 + "/tasks", """
                {"title":"草稿任务","taskType":"STUDY","instructions":"草稿说明","requirement":"REQUIRED","pointIds":["%d"]}
                """.formatted(kp1)).path("data").path("id").asLong();
        long unassignedTask = createAndPublish(teacherToken, course1, kp1, "未分配任务", "REQUIRED", "NORMAL", "2026-12-30T15:59:00Z");
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            // 无进度行时移除分配，构造“已发布但本人无分配”的任务
            assertEquals(1, stmt.executeUpdate("DELETE FROM course_task_assignment WHERE course_id=" + course1
                    + " AND task_id=" + unassignedTask + " AND student_id=" + s1));
        }

        // 另一门课程与任务（不同教师/学生二）
        long course2 = createOpenCourse(otherTeacherToken, "安全课程二", "安全2班");
        addStudent(otherTeacherToken, course2, s2, "2023078302");
        long kp2 = createPoint(otherTeacherToken, course2, "二课知识点");
        long t2 = createAndPublish(otherTeacherToken, course2, kp2, "课程二任务", "REQUIRED", "NORMAL", "2026-12-30T15:59:00Z");

        // 教师与管理员调用 Mobile 学生接口全部 403
        assertEquals(403, status("GET", teacherToken, WEB_ORIGIN, "/api/mobile/tasks/todo", null));
        assertEquals(403, status("GET", teacherToken, WEB_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks", null));
        assertEquals(403, status("GET", teacherToken, WEB_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1, null));
        assertEquals(403, status("POST", teacherToken, WEB_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/views", ""));
        assertEquals(403, status("PUT", teacherToken, WEB_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        assertEquals(403, status("GET", teacherToken, WEB_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/progress-events", null));
        assertEquals(403, status("GET", adminToken, WEB_ORIGIN, "/api/mobile/tasks/todo", null));
        assertEquals(403, status("GET", adminToken, WEB_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks", null));
        assertEquals(403, status("PUT", adminToken, WEB_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        // 教师不能在 Mobile 通道代学生标记完成（即使带 studentId 参数也被拒绝）
        assertEquals(403, status("PUT", teacherToken, WEB_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/completion",
                "{\"completed\":true,\"progressVersion\":1,\"studentId\":\"" + s1 + "\"}"));

        // 学生一：跨课程 taskId / 非成员课程 / 草稿 / 未分配 → 403 且记录 COURSE_ACCESS_DENIED
        int denyBefore = auditCount("COURSE_ACCESS_DENIED");
        assertEquals(403, status("GET", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t2, null));
        assertEquals(403, status("GET", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course2 + "/tasks", null));
        assertEquals(403, status("GET", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course2 + "/tasks/" + t2, null));
        assertEquals(403, status("GET", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + draftId, null));
        assertEquals(403, status("POST", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + draftId + "/views", ""));
        assertEquals(403, status("PUT", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + draftId + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        assertEquals(403, status("GET", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + unassignedTask, null));
        assertEquals(403, status("POST", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + unassignedTask + "/views", ""));
        assertEquals(403, status("PUT", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + unassignedTask + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        assertEquals(403, status("GET", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t2 + "/progress-events", null));
        assertTrue(auditCount("COURSE_ACCESS_DENIED") >= denyBefore + 10);
        // 越权写单独计数：跨课任务、草稿与未分配任务的查看/完成写入均记 COURSE_ACCESS_DENIED
        int denyWriteBefore = auditCount("COURSE_ACCESS_DENIED");
        assertEquals(403, status("PUT", s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + course1 + "/tasks/" + t2 + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        assertEquals(403, status("POST", s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + course1 + "/tasks/" + draftId + "/views", ""));
        assertEquals(403, status("PUT", s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + course1 + "/tasks/" + draftId + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        assertEquals(403, status("POST", s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + course1 + "/tasks/" + unassignedTask + "/views", ""));
        assertEquals(403, status("PUT", s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + course1 + "/tasks/" + unassignedTask + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        assertEquals(denyWriteBefore + 5, auditCount("COURSE_ACCESS_DENIED"),
                "越权写入应逐次记录 COURSE_ACCESS_DENIED");
        // 403 拒绝保留登录会话，随后访问本人有权接口仍成功
        assertEquals(200, status("GET", s1Token, MOBILE_ORIGIN, "/api/mobile/tasks/todo", null));
        assertEquals(200, status("GET", teacherToken, WEB_ORIGIN, "/api/web/courses/" + course1, null));

        // 学生二不能读取学生一课程/任务/事件/进度
        assertEquals(403, status("GET", s2Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks", null));
        assertEquals(403, status("GET", s2Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1, null));
        assertEquals(403, status("GET", s2Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/progress-events", null));
        assertEquals(403, status("POST", s2Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/views", ""));
        assertEquals(403, status("PUT", s2Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));

        // 学生一本人数据不含其他课程/他人任务；未知字段严格拒绝
        JsonNode s1List = ok(get(s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks"));
        List<Long> s1Ids = ids(s1List.path("items"));
        assertTrue(s1Ids.contains(t1));
        assertFalse(s1Ids.contains(t2));
        assertFalse(s1Ids.contains(draftId));
        assertFalse(s1Ids.contains(unassignedTask));
        assertFalse(s1List.toString().contains("课程二任务"));
        JsonNode s1Todo = ok(get(s1Token, MOBILE_ORIGIN, "/api/mobile/tasks/todo"));
        assertFalse(s1Todo.toString().contains("课程二任务"));
        assertEquals(400, rawJson("PUT", s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/completion",
                "{\"completed\":true,\"progressVersion\":1,\"studentId\":\"" + s3 + "\"}").path("code").asInt());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress"));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event"));
        }

        // 权限撤销：移除学生的任务完成/查看 RBAC 权限后接口 403（服务层/控制器双重护栏）
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    DELETE FROM sys_role_permission rp
                    USING sys_role r, sys_permission p
                    WHERE rp.role_id = r.id AND rp.permission_id = p.id
                      AND r.role_code = 'student' AND p.permission_code IN ('course:task:complete', 'course:task:view')
                    """);
        }
        try {
            assertEquals(403, status("PUT", s3Token, MOBILE_ORIGIN,
                    "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/completion",
                    "{\"completed\":true,\"progressVersion\":1}"));
            assertEquals(403, status("POST", s3Token, MOBILE_ORIGIN,
                    "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/views", ""));
            // 仅有查询权限的详情/列表仍可使用
            assertEquals(0, ok(get(s3Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1)).path("code").asInt());
            // 再移除读取类权限后重新登录，待办/列表/详情/历史均因缺少操作权限返回 403
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("""
                        DELETE FROM sys_role_permission rp
                        USING sys_role r, sys_permission p
                        WHERE rp.role_id = r.id AND rp.permission_id = p.id
                          AND r.role_code = 'student'
                          AND p.permission_code IN ('course:task:list', 'course:task:query', 'course:task:todo', 'course:task:history')
                        """);
            }
            // 六项权限均缺失时重新登录，读取类接口也因缺操作权限返回 403（不保留旧权限快照）
            String s3MissingReadToken = loginMobile("2023078303");
            try {
                assertEquals(403, status("GET", s3MissingReadToken, MOBILE_ORIGIN, "/api/mobile/tasks/todo", null));
                assertEquals(403, status("GET", s3MissingReadToken, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks", null));
                assertEquals(403, status("GET", s3MissingReadToken, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1, null));
                assertEquals(403, status("GET", s3MissingReadToken, MOBILE_ORIGIN,
                        "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/progress-events", null));
            } finally {
                try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                     Statement stmt = conn.createStatement()) {
                    stmt.executeUpdate("""
                            INSERT INTO sys_role_permission (role_id, permission_id)
                            SELECT r.id, p.id FROM sys_role r, sys_permission p
                            WHERE r.role_code = 'student'
                              AND p.permission_code IN ('course:task:list', 'course:task:query', 'course:task:todo', 'course:task:history')
                            ON CONFLICT (role_id, permission_id) DO NOTHING
                            """);
                }
            }
        } finally {
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("""
                        INSERT INTO sys_role_permission (role_id, permission_id)
                        SELECT r.id, p.id FROM sys_role r, sys_permission p
                        WHERE r.role_code = 'student' AND p.permission_code IN ('course:task:complete', 'course:task:view')
                        ON CONFLICT (role_id, permission_id) DO NOTHING
                        """);
            }
        }
        // 权限恢复后原会话仍有效：403 不撤销会话，读取接口恢复可用
        assertEquals(200, status("GET", s3Token, MOBILE_ORIGIN, "/api/mobile/tasks/todo", null));
        assertEquals(0, ok(get(s3Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1)).path("code").asInt());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE student_id=" + s3));
        }

        // 主动退课后（成员 LEFT）读取/查看/完成均 403 且无写入
        assertEquals(0, ok(post(s3Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/leave", "{}")).path("code").asInt());
        assertEquals(403, status("GET", s3Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks", null));
        assertEquals(403, status("GET", s3Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1, null));
        assertEquals(403, status("POST", s3Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/views", ""));
        assertEquals(403, status("PUT", s3Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE student_id=" + s3));
        }

        // 被教师移除后同样 403 且无写入
        assertEquals(200, status("DELETE", teacherToken, WEB_ORIGIN, "/api/web/courses/" + course1 + "/members/" + s1, null));
        assertEquals(403, status("GET", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks", null));
        assertEquals(403, status("PUT", s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + course1 + "/tasks/" + t1 + "/completion",
                "{\"completed\":true,\"progressVersion\":1}"));
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE student_id=" + s1));
        }
    }

    /**
     * G05：并发完成 × 归档双向顺序、重复并发完成唯一事件、完成/撤销版本串行、完成 × 移除/退课无死锁无越权写入。
     */
    @Test
    void concurrentCompletionArchiveDuplicateAndRevokeAreConsistent() throws Exception {
        insertUser("T78401", "并发教师", "teacher", "ENABLED");
        long studentId = insertUser("2023078401", "并发学生", "student", "ENABLED");
        String teacherToken = loginWeb("T78401");
        String studentToken = loginMobile("2023078401");

        // 顺序一：先完成提交再归档 → 归档保留该进度与事件
        long course1 = createOpenCourse(teacherToken, "并发顺序完成先", "并发1班");
        addStudent(teacherToken, course1, studentId, "2023078401");
        long kp1 = createPoint(teacherToken, course1, "并发知识点一");
        long task1 = createAndPublish(teacherToken, course1, kp1, "顺序完成先任务", "REQUIRED", "NORMAL", "2026-12-30T15:59:00Z");
        assertEquals(0, putCompletion(studentToken, course1, task1, true, 1).path("code").asInt());
        archiveCourse(teacherToken, course1);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("true", queryString(stmt, "SELECT completed::text FROM course_task_progress WHERE course_id=" + course1 + " AND task_id=" + task1));
            assertEquals("2", queryString(stmt, "SELECT version::text FROM course_task_progress WHERE course_id=" + course1 + " AND task_id=" + task1));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + course1));
        }

        // 顺序二：先归档再完成/查看 → 200002 且零写入
        long course2 = createOpenCourse(teacherToken, "并发顺序归档先", "并发2班");
        addStudent(teacherToken, course2, studentId, "2023078401");
        long kp2 = createPoint(teacherToken, course2, "并发知识点二");
        long task2 = createAndPublish(teacherToken, course2, kp2, "顺序归档先任务", "REQUIRED", "NORMAL", "2026-12-30T15:59:00Z");
        archiveCourse(teacherToken, course2);
        assertEquals(200002, putCompletion(studentToken, course2, task2, true, 1).path("code").asInt());
        assertEquals(200002, rawJson("POST", studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + course2 + "/tasks/" + task2 + "/views", "").path("code").asInt());
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE course_id=" + course2));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + course2));
        }

        // 并发完成 × 归档：课程行锁串行，任一顺序结果均自洽且无死锁
        for (int round = 0; round < 2; round++) {
            long raceCourse = createOpenCourse(teacherToken, "并发完成归档" + round, "并发R" + round + "班");
            addStudent(teacherToken, raceCourse, studentId, "2023078401");
            long raceKp = createPoint(teacherToken, raceCourse, "并发点" + round);
            long raceTask = createAndPublish(teacherToken, raceCourse, raceKp, "并发完成任务" + round, "REQUIRED", "NORMAL", "2026-12-30T15:59:00Z");
            int archivedVersion = ok(get(teacherToken, WEB_ORIGIN, "/api/web/courses/" + raceCourse)).path("version").asInt();

            JsonNode completionRes;
            try (Connection lockConn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
                lockConn.setAutoCommit(false);
                try (PreparedStatement ps = lockConn.prepareStatement("SELECT id FROM course WHERE id = ? FOR UPDATE")) {
                    ps.setLong(1, raceCourse);
                    ps.executeQuery().close();
                }
                ExecutorService pool = Executors.newFixedThreadPool(2);
                try {
                    CountDownLatch start = new CountDownLatch(1);
                    Future<JsonNode> fComplete = pool.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        return putCompletion(studentToken, raceCourse, raceTask, true, 1);
                    });
                    Future<Integer> fArchive = pool.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        return status("POST", teacherToken, WEB_ORIGIN,
                                "/api/web/courses/" + raceCourse + "/archive", "{\"version\":" + archivedVersion + "}");
                    });
                    start.countDown();
                    waitForLockWaiters(2);
                    lockConn.commit();
                    completionRes = fComplete.get(20, TimeUnit.SECONDS);
                    int archiveStatus = fArchive.get(20, TimeUnit.SECONDS);
                    assertEquals(200, archiveStatus);
                } finally {
                    lockConn.rollback();
                    pool.shutdownNow();
                }
            }
            int completionCode = completionRes.path("code").asInt();
            assertTrue(completionCode == 0 || completionCode == 200002,
                    "完成/归档并发只允许成功或 200002: " + completionRes);
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                assertEquals("ARCHIVED", queryString(stmt, "SELECT status FROM course WHERE id=" + raceCourse));
                if (completionCode == 0) {
                    assertEquals("true", queryString(stmt,
                            "SELECT completed::text FROM course_task_progress WHERE course_id=" + raceCourse + " AND task_id=" + raceTask));
                    assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + raceCourse));
                } else {
                    assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE course_id=" + raceCourse));
                    assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + raceCourse));
                }
            }
        }

        // 并发重复完成：只产生 1 条事件与 1 次版本递增，两个响应均返回版本 2
        long dupCourse = createOpenCourse(teacherToken, "并发重复完成", "并发D班");
        addStudent(teacherToken, dupCourse, studentId, "2023078401");
        long dupKp = createPoint(teacherToken, dupCourse, "并发重复点");
        long dupTask = createAndPublish(teacherToken, dupCourse, dupKp, "重复完成任务", "REQUIRED", "NORMAL", "2026-12-30T15:59:00Z");
        List<JsonNode> dupResults = raceSameStudent(dupCourse, () -> putCompletion(studentToken, dupCourse, dupTask, true, 1),
                () -> putCompletion(studentToken, dupCourse, dupTask, true, 1));
        assertEquals(2, dupResults.size());
        for (JsonNode res : dupResults) {
            assertEquals(0, res.path("code").asInt(), res.toString());
            assertEquals(2, res.path("data").path("progressVersion").asInt());
            assertTrue(res.path("data").path("completed").asBoolean());
        }
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("2", queryString(stmt, "SELECT version::text FROM course_task_progress WHERE course_id=" + dupCourse + " AND task_id=" + dupTask));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + dupCourse + " AND task_id=" + dupTask));
            assertEquals("COMPLETED", queryString(stmt, "SELECT event_type FROM course_task_progress_event WHERE course_id=" + dupCourse));
        }

        // 并发完成 × 撤销（同版本 2）：课程锁串行，最终撤销成功（版本 3），事件恰为 2 条，无重复/覆盖
        long toggleCourse = createOpenCourse(teacherToken, "并发完成撤销", "并发T班");
        addStudent(teacherToken, toggleCourse, studentId, "2023078401");
        long toggleKp = createPoint(teacherToken, toggleCourse, "并发切换点");
        long toggleTask = createAndPublish(teacherToken, toggleCourse, toggleKp, "切换完成任务", "REQUIRED", "NORMAL", "2026-12-30T15:59:00Z");
        assertEquals(0, putCompletion(studentToken, toggleCourse, toggleTask, true, 1).path("code").asInt());
        List<JsonNode> toggleResults = raceSameStudent(toggleCourse,
                () -> putCompletion(studentToken, toggleCourse, toggleTask, false, 2),
                () -> putCompletion(studentToken, toggleCourse, toggleTask, true, 2));
        for (JsonNode res : toggleResults) {
            int code = res.path("code").asInt();
            assertTrue(code == 0 || code == 200501, "完成/撤销并发只允许成功或 200501: " + res);
        }
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("false", queryString(stmt, "SELECT completed::text FROM course_task_progress WHERE course_id=" + toggleCourse + " AND task_id=" + toggleTask));
            assertEquals("3", queryString(stmt, "SELECT version::text FROM course_task_progress WHERE course_id=" + toggleCourse + " AND task_id=" + toggleTask));
            assertEquals(2, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + toggleCourse + " AND task_id=" + toggleTask));
            assertEquals("REVOKED", queryString(stmt, "SELECT event_type FROM course_task_progress_event WHERE course_id=" + toggleCourse + " ORDER BY id DESC LIMIT 1"));
            // 旧版本相反操作仍被拒绝
            assertEquals(200501, putCompletion(studentToken, toggleCourse, toggleTask, true, 2).path("code").asInt());
        }

        // 并发完成 × 教师移除：无死锁；完成先行则进度保留且随后无越权写入，移除先行则完成 403 且零写入
        long removeCourse = createOpenCourse(teacherToken, "并发完成移除", "并发M班");
        addStudent(teacherToken, removeCourse, studentId, "2023078401");
        long removeKp = createPoint(teacherToken, removeCourse, "并发移除点");
        long removeTask = createAndPublish(teacherToken, removeCourse, removeKp, "移除并发任务", "REQUIRED", "NORMAL", "2026-12-30T15:59:00Z");
        JsonNode removeCompletionRes;
        try (Connection lockConn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            lockConn.setAutoCommit(false);
            try (PreparedStatement ps = lockConn.prepareStatement("SELECT id FROM course WHERE id = ? FOR UPDATE")) {
                ps.setLong(1, removeCourse);
                ps.executeQuery().close();
            }
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch start = new CountDownLatch(1);
                Future<JsonNode> fComplete = pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return putCompletionForRace(studentToken, removeCourse, removeTask, true, 1);
                });
                Future<Integer> fRemove = pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return status("DELETE", teacherToken, WEB_ORIGIN,
                            "/api/web/courses/" + removeCourse + "/members/" + studentId, null);
                });
                start.countDown();
                waitForLockWaiters(2);
                lockConn.commit();
                removeCompletionRes = fComplete.get(20, TimeUnit.SECONDS);
                assertEquals(200, fRemove.get(20, TimeUnit.SECONDS));
            } finally {
                lockConn.rollback();
                pool.shutdownNow();
            }
        }
        int removeCompletionCode = removeCompletionRes.path("code").asInt();
        assertTrue(removeCompletionCode == 0 || removeCompletionCode == 403 || removeCompletionCode == 200402,
                "完成/移除并发返回异常: " + removeCompletionRes);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("REMOVED", queryString(stmt,
                    "SELECT member_status FROM course_member WHERE course_id=" + removeCourse + " AND user_id=" + studentId));
            if (removeCompletionCode == 0) {
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE course_id=" + removeCourse));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + removeCourse));
            } else {
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE course_id=" + removeCourse));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + removeCourse));
            }
        }
        // 移除后任何再次写入都会被拒绝且不改变已有数据
        int eventsAfterRemove = countTaskEvents(removeCourse);
        int revokeStatus = status("PUT", studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + removeCourse + "/tasks/" + removeTask + "/completion",
                "{\"completed\":false,\"progressVersion\":2}");
        assertEquals(403, revokeStatus);
        assertEquals(eventsAfterRemove, countTaskEvents(removeCourse));

        // 并发完成 × 学生主动退课：课程行锁串行，无死锁；退课先行则完成 403 且零写入，完成后退课保留既有进度
        long leaveCourse = createOpenCourse(teacherToken, "并发完成退课", "并发L班");
        addStudent(teacherToken, leaveCourse, studentId, "2023078401");
        long leaveKp = createPoint(teacherToken, leaveCourse, "并发退课点");
        long leaveTask = createAndPublish(teacherToken, leaveCourse, leaveKp, "退课并发任务", "REQUIRED", "NORMAL", "2026-12-30T15:59:00Z");
        JsonNode leaveCompletionRes;
        try (Connection lockConn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            lockConn.setAutoCommit(false);
            try (PreparedStatement ps = lockConn.prepareStatement("SELECT id FROM course WHERE id = ? FOR UPDATE")) {
                ps.setLong(1, leaveCourse);
                ps.executeQuery().close();
            }
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch start = new CountDownLatch(1);
                Future<JsonNode> fComplete = pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return putCompletionForRace(studentToken, leaveCourse, leaveTask, true, 1);
                });
                Future<Integer> fLeave = pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return status("POST", studentToken, MOBILE_ORIGIN,
                            "/api/mobile/courses/" + leaveCourse + "/leave", "{}");
                });
                start.countDown();
                waitForLockWaiters(2);
                lockConn.commit();
                leaveCompletionRes = fComplete.get(20, TimeUnit.SECONDS);
                assertEquals(200, fLeave.get(20, TimeUnit.SECONDS));
            } finally {
                lockConn.rollback();
                pool.shutdownNow();
            }
        }
        int leaveCompletionCode = leaveCompletionRes.path("code").asInt();
        assertTrue(leaveCompletionCode == 0 || leaveCompletionCode == 403,
                "完成/主动退课并发只允许成功或 403: " + leaveCompletionRes);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals("LEFT", queryString(stmt,
                    "SELECT member_status FROM course_member WHERE course_id=" + leaveCourse + " AND user_id=" + studentId));
            if (leaveCompletionCode == 0) {
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE course_id=" + leaveCourse));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + leaveCourse));
            } else {
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress WHERE course_id=" + leaveCourse));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + leaveCourse));
            }
        }
        // 退课后尝试撤销既有无进度修改又被拒（403），不新增事件
        int eventsAfterLeave = countTaskEvents(leaveCourse);
        int revokeAfterLeaveStatus = status("PUT", studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + leaveCourse + "/tasks/" + leaveTask + "/completion",
                "{\"completed\":false,\"progressVersion\":2}");
        assertEquals(403, revokeAfterLeaveStatus);
        assertEquals(eventsAfterLeave, countTaskEvents(leaveCourse));
    }

    private List<JsonNode> raceSameStudent(long courseId, Callable<JsonNode> first, Callable<JsonNode> second) throws Exception {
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

    private int countTaskEvents(long courseId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            return queryInt(stmt, "SELECT COUNT(*) FROM course_task_progress_event WHERE course_id=" + courseId);
        }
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

    private int auditCount(String eventType) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            if (eventType == null) {
                return queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log");
            }
            return queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = '" + eventType + "'");
        }
    }

    private long createOpenCourse(String teacherToken, String name, String className) throws Exception {
        JsonNode created = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses", """
                {"name":"%s","className":"%s","academicYear":2026,"term":"FIRST"}
                """.formatted(name, className));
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

    private long createAndPublish(String teacherToken,
                                  long courseId,
                                  long kpId,
                                  String title,
                                  String requirement,
                                  String priority,
                                  String dueAtIso) throws Exception {
        return createAndPublish(teacherToken, courseId, new long[]{kpId}, title, requirement, priority, dueAtIso);
    }

    private long createAndPublish(String teacherToken,
                                  long courseId,
                                  long[] kpIds,
                                  String title,
                                  String requirement,
                                  String priority,
                                  String dueAtIso) throws Exception {
        String dueField = dueAtIso == null ? "" : ",\"dueAt\":\"" + dueAtIso + "\"";
        StringBuilder pointIds = new StringBuilder();
        for (int i = 0; i < kpIds.length; i++) {
            if (i > 0) {
                pointIds.append(',');
            }
            pointIds.append('"').append(kpIds[i]).append('"');
        }
        JsonNode created = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"%s","taskType":"STUDY","instructions":"任务说明","requirement":"%s","priority":"%s","pointIds":[%s]%s}
                """.formatted(title, requirement, priority, pointIds, dueField));
        assertEquals(0, created.path("code").asInt(), created.toString());
        long taskId = created.path("data").path("id").asLong();
        JsonNode published = postJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish", "{\"version\":1}");
        assertEquals(0, published.path("code").asInt(), published.toString());
        return taskId;
    }

    private void archiveCourse(String teacherToken, long courseId) throws Exception {
        JsonNode detail = ok(get(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId));
        int version = detail.path("version").asInt();
        JsonNode archived = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/archive",
                "{\"version\":" + version + "}");
        assertEquals(0, archived.path("code").asInt(), archived.toString());
    }

    private JsonNode putCompletionForRace(String token, long courseId, long taskId, boolean completed, int progressVersion) throws Exception {
        HttpResponse<String> resp = send("PUT", token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/completion",
                "{\"completed\":" + completed + ",\"progressVersion\":" + progressVersion + "}");
        assertTrue(resp.statusCode() == 200 || resp.statusCode() == 403, resp.body());
        JsonNode root = objectMapper.readTree(resp.body());
        if (resp.statusCode() == 403) {
            assertEquals(403, root.path("code").asInt(), resp.body());
        }
        return root;
    }

    private JsonNode putCompletion(String token, long courseId, long taskId, boolean completed, int progressVersion) throws Exception {
        return rawJson("PUT", token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/tasks/" + taskId + "/completion",
                "{\"completed\":" + completed + ",\"progressVersion\":" + progressVersion + "}");
    }

    private JsonNode ok(HttpResponse<String> resp) throws Exception {
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), resp.body());
        return root.path("data");
    }

    private static List<Long> ids(JsonNode array) {
        List<Long> ids = new ArrayList<>();
        if (array != null) {
            for (JsonNode item : array) {
                ids.add(Long.parseLong(item.path("id").asText()));
            }
        }
        return ids;
    }

    private static JsonNode findItem(JsonNode array, long id) {
        for (JsonNode item : array) {
            if (Long.parseLong(item.path("id").asText()) == id) {
                return item;
            }
        }
        throw new AssertionError("item not found: " + id + " in " + array);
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

    private int status(String method, String token, String origin, String path, String body) throws Exception {
        return send(method, token, origin, path, body).statusCode();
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
        } else if ("DELETE".equals(method)) {
            builder.DELETE();
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode rawJson(String method, String token, String origin, String path, String body) throws Exception {
        HttpResponse<String> resp = send(method, token, origin, path, body);
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode postJson(String token, String origin, String path, String body) throws Exception {
        HttpResponse<String> resp = send("POST", token, origin, path, body);
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode putJson(String token, String origin, String path, String body) throws Exception {
        HttpResponse<String> resp = send("PUT", token, origin, path, body);
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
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
