package cn.learnloop.web;

import cn.learnloop.system.course.service.analytics.CourseAnalyticsBaselineBackfillService;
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

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.4 T10（Issue #80）真实 PostgreSQL + HTTP 学情统计集成测试：
 * F01 人次口径与零分母、F02 截止口径、F03 知识点去重、F04 成员/任务范围隔离、
 * F05/G02 权限与隐私隔离、H05 个人概览与无写入、归档/筹备门禁与 503。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseAnalyticsPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m24_t10_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m24t10:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "Analytics-2026!";
    private static final LocalDateTime DUE = LocalDateTime.of(2026, 12, 28, 15, 59, 0);
    private static final LocalDateTime LAST_ON_TIME = LocalDateTime.of(2026, 12, 28, 15, 59, 59, 999_999_000);
    private static final LocalDateTime FIRST_OVERDUE = LocalDateTime.of(2026, 12, 28, 16, 0, 0);
    private static final LocalDateTime FUTURE_DUE = LocalDateTime.of(2027, 1, 2, 15, 59, 0);
    private static final LocalDateTime PUBLISHED_AT = LocalDateTime.of(2026, 12, 1, 0, 0, 0);

    private static volatile Instant FIXED_NOW = Instant.parse("2026-12-28T16:00:00Z");

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @TestConfiguration
    static class AnalyticsTestConfig {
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

    @Autowired
    private CourseAnalyticsBaselineBackfillService baselineBackfillService;

    private final HttpClient http = HttpClient.newHttpClient();
    private String passHash;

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
        FIXED_NOW = Instant.parse("2026-12-28T16:00:00Z");
        if (passHash == null) {
            passHash = passwordEncoder.encode(PASS);
        }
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
    void f01RequiredCompletionUsesPersonTimesAndZeroDenominatorIsNull() throws Exception {
        long teacherId = insertUser("t_f01", "统计教师", "teacher", "ENABLED", "teacher");
        insertUser("admin_f01", "独立管理", "admin", "ENABLED", "admin");
        long s1 = insertUser("s_f01_1", "样本一", "student", "ENABLED", "student");
        long s2 = insertUser("s_f01_2", "样本二", "student", "ENABLED", "student");
        long s3 = insertUser("s_f01_3", "样本三", "student", "ENABLED", "student");
        long courseId = createCourse(teacherId, "F01统计课程", "ONGOING");
        addMember(courseId, s1, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        addMember(courseId, s2, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        addMember(courseId, s3, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        long t1 = createTask(courseId, "任务一", "REQUIRED", null, "PUBLISHED", teacherId);
        long t2 = createTask(courseId, "任务二", "REQUIRED", null, "PUBLISHED", teacherId);
        long t3 = createTask(courseId, "任务三", "REQUIRED", null, "PUBLISHED", teacherId);

        // 2/2、1/2、0/1 -> 按人次 3/5 = 60.0%，个人百分比平均会是 50.0%。
        assign(courseId, t1, s1, true);
        assign(courseId, t2, s1, true);
        assign(courseId, t1, s2, true);
        assign(courseId, t2, s2, true);
        assign(courseId, t3, s3, true);
        complete(courseId, t1, s1, LAST_ON_TIME);
        complete(courseId, t2, s1, LAST_ON_TIME);
        complete(courseId, t1, s2, LAST_ON_TIME);

        String token = loginWeb("t_f01");
        JsonNode overview = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertMeta(overview.path("meta"), "2026-12-28T16:00:00Z");
        assertEquals(3, overview.path("activeStudentCount").asInt());
        assertEquals(3, overview.path("requiredCompletion").path("numerator").asInt());
        assertEquals(5, overview.path("requiredCompletion").path("denominator").asInt());
        assertDecimal("60.0", overview.path("requiredCompletion").path("percent"));
        assertEquals(2, overview.path("statusDistribution").path("pendingIncomplete").asInt());
        assertEquals(3, overview.path("statusDistribution").path("noDueCompleted").asInt());
        assertEquals(5, overview.path("statusDistribution").path("onTimeCompleted").asInt()
                + overview.path("statusDistribution").path("pendingIncomplete").asInt()
                + overview.path("statusDistribution").path("overdueCompleted").asInt()
                + overview.path("statusDistribution").path("overdueIncomplete").asInt()
                + overview.path("statusDistribution").path("noDueCompleted").asInt());

        JsonNode students = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/students?scope=CURRENT"));
        assertEquals(3, students.path("total").asInt());
        assertTrue(students.path("items").size() == 3);
        for (JsonNode item : students.path("items")) {
            if (s1 == Long.parseLong(item.path("userId").asText())) {
                assertDecimal("100.0", item.path("requiredCompletion").path("percent"));
            } else if (s2 == Long.parseLong(item.path("userId").asText())) {
                assertDecimal("50.0", item.path("requiredCompletion").path("percent"));
            } else {
                assertDecimal("0.0", item.path("requiredCompletion").path("percent"));
            }
        }

        // 零分母课程：无有效必做人次时必须返回 percent=null，而不是 0.0。
        long teacher2 = insertUser("t_f01_zero", "零分母教师", "teacher", "ENABLED", "teacher");
        long sZero = insertUser("s_f01_zero", "零分母学生", "student", "ENABLED", "student");
        long zeroCourse = createCourse(teacher2, "零分母课程", "ONGOING");
        addMember(zeroCourse, sZero, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        long opt = createTask(zeroCourse, "只有选做", "OPTIONAL", null, "PUBLISHED", teacher2);
        assign(zeroCourse, opt, sZero, true);
        complete(zeroCourse, opt, sZero, LAST_ON_TIME);
        String token2 = loginWeb("t_f01_zero");
        JsonNode zero = ok(get(token2, WEB_ORIGIN, "/api/web/courses/" + zeroCourse + "/analytics"));
        assertTrue(zero.path("requiredCompletion").path("percent").isNull(), zero.toString());
        assertEquals(0, zero.path("requiredCompletion").path("denominator").asInt());
        assertEquals(0, zero.path("deadlines").path("denominator").asInt());
        assertTrue(zero.path("deadlines").path("onTime").path("percent").isNull());
        assertEquals(0, zero.path("lowCompletionTasks").size());

        JsonNode zeroTask = ok(get(token2, WEB_ORIGIN, "/api/web/courses/" + zeroCourse + "/analytics/tasks"));
        assertEquals(1, zeroTask.path("total").asInt());
        assertTrue(zeroTask.path("items").get(0).path("requiredCompletion").isNull());
        assertEquals(1, zeroTask.path("items").get(0).path("optionalParticipation").path("numerator").asInt());
        assertEquals(1, zeroTask.path("items").get(0).path("optionalParticipation").path("denominator").asInt());

        JsonNode zeroStudents = ok(get(token2, WEB_ORIGIN, "/api/web/courses/" + zeroCourse + "/analytics/students"));
        assertTrue(zeroStudents.path("items").get(0).path("requiredCompletion").path("percent").isNull());
        assertEquals(0, zeroStudents.path("items").get(0).path("requiredCompletion").path("denominator").asInt());
    }

    @Test
    void f02DeadlinesClassifyOnTimeOverdueCompletedOverdueIncompleteAndDedupeStudents() throws Exception {
        long teacherId = insertUser("t_f02", "截止教师", "teacher", "ENABLED", "teacher");
        long courseId = createCourse(teacherId, "F02截止课程", "ONGOING");
        List<Long> students = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            long sid = insertUser("s_f02_" + i, "学生" + i, "student", "ENABLED", "student");
            students.add(sid);
            addMember(courseId, sid, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        }
        // 禁用账号即使成员 ACTIVE 也不在当前有效学生中。
        long disabled = insertUser("s_f02_disabled", "禁用学生", "student", "DISABLED", "student");
        addMember(courseId, disabled, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");

        long t1 = createTask(courseId, "按时一", "REQUIRED", DUE, "PUBLISHED", teacherId);
        long t2 = createTask(courseId, "按时二", "REQUIRED", DUE, "PUBLISHED", teacherId);
        long t3 = createTask(courseId, "按时三", "REQUIRED", DUE, "PUBLISHED", teacherId);
        long t4 = createTask(courseId, "混合任务", "REQUIRED", DUE, "PUBLISHED", teacherId);
        for (long t : List.of(t1, t2, t3)) {
            for (long sid : students) {
                assign(courseId, t, sid, true);
                complete(courseId, t, sid, LAST_ON_TIME);
            }
        }
        for (int i = 0; i < 20; i++) {
            long sid = students.get(i);
            assign(courseId, t4, sid, true);
            if (i < 10) {
                complete(courseId, t4, sid, LAST_ON_TIME);
            } else {
                complete(courseId, t4, sid, FIRST_OVERDUE);
            }
        }
        // 20 个逾期未完成人次来自仅 5 名学生（4 个任务 × 5 人）。
        for (int taskIndex = 0; taskIndex < 4; taskIndex++) {
            long t = createTask(courseId, "逾期未完成" + taskIndex, "REQUIRED", DUE, "PUBLISHED", teacherId);
            for (int i = 0; i < 5; i++) {
                assign(courseId, t, students.get(i), true);
            }
        }
        // 未到期提前完成/未完成，不进已到期分母；提前完成计为按时完成状态。
        long future = createTask(courseId, "未来任务", "REQUIRED", FUTURE_DUE, "PUBLISHED", teacherId);
        assign(courseId, future, students.get(0), true);
        complete(courseId, future, students.get(0), LocalDateTime.of(2026, 12, 25, 16, 0, 0));
        assign(courseId, future, students.get(1), true);
        // 无截止任务：完成单列无截止完成，未完成归未逾期且未完成。
        long noDue = createTask(courseId, "无截止任务", "REQUIRED", null, "PUBLISHED", teacherId);
        assign(courseId, noDue, students.get(0), true);
        complete(courseId, noDue, students.get(0), LocalDateTime.of(2026, 12, 27, 0, 0, 0));
        assign(courseId, noDue, students.get(1), true);
        // 历史补学、选做、撤回、草稿均不得进入当前必做与截止口径。
        long historical = createTask(courseId, "历史补学任务", "REQUIRED", DUE, "PUBLISHED", teacherId);
        assign(courseId, historical, students.get(0), false);
        complete(courseId, historical, students.get(0), LAST_ON_TIME);
        long optional = createTask(courseId, "选做", "OPTIONAL", DUE, "PUBLISHED", teacherId);
        assign(courseId, optional, students.get(0), true);
        complete(courseId, optional, students.get(0), LAST_ON_TIME);
        long withdrawn = createTask(courseId, "已撤回", "REQUIRED", DUE, "WITHDRAWN", teacherId);
        assign(courseId, withdrawn, students.get(0), true);
        complete(courseId, withdrawn, students.get(0), LAST_ON_TIME);
        long draft = createTask(courseId, "草稿", "REQUIRED", DUE, "DRAFT", teacherId);
        assign(courseId, draft, students.get(0), true);
        complete(courseId, draft, students.get(0), LAST_ON_TIME);

        String token = loginWeb("t_f02");
        JsonNode overview = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertMeta(overview.path("meta"), "2026-12-28T16:00:00Z");
        assertEquals(20, overview.path("activeStudentCount").asInt());
        assertEquals(12, overview.path("publishedTaskCount").asInt());
        assertEquals(11, overview.path("requiredTaskCount").asInt());
        assertEquals(1, overview.path("optionalTaskCount").asInt());
        assertEquals(82, overview.path("requiredCompletion").path("numerator").asInt());
        assertEquals(104, overview.path("requiredCompletion").path("denominator").asInt());
        assertDecimal("78.8", overview.path("requiredCompletion").path("percent"));

        JsonNode deadlines = overview.path("deadlines");
        assertEquals(100, deadlines.path("denominator").asInt());
        assertRatio(deadlines.path("onTime"), 70, 100, "70.0");
        assertRatio(deadlines.path("overdueCompleted"), 10, 100, "10.0");
        assertRatio(deadlines.path("overdueIncomplete"), 20, 100, "20.0");
        assertRatio(deadlines.path("dueCompleted"), 80, 100, "80.0");
        assertEquals(5, deadlines.path("overdueStudentCount").asInt(), "逾期人数必须按学生去重");

        JsonNode dist = overview.path("statusDistribution");
        assertEquals(2, dist.path("pendingIncomplete").asInt());
        assertEquals(71, dist.path("onTimeCompleted").asInt());
        assertEquals(10, dist.path("overdueCompleted").asInt());
        assertEquals(20, dist.path("overdueIncomplete").asInt());
        assertEquals(1, dist.path("noDueCompleted").asInt());

        JsonNode low = overview.path("lowCompletionTasks");
        assertEquals(5, low.size());
        for (int i = 0; i < 4; i++) {
            assertDecimal("0.0", low.get(i).path("requiredCompletion").path("percent"));
            assertEquals(5, low.get(i).path("requiredCompletion").path("denominator").asInt());
        }
        assertDecimal("50.0", low.get(4).path("requiredCompletion").path("percent"));
        assertEquals(2, low.get(4).path("requiredCompletion").path("denominator").asInt());
        for (JsonNode item : low) {
            assertTrue(item.path("requiredCompletion").path("denominator").asInt() > 0);
        }

        // 截止分钟边界：北京时间 23:59（UTC 15:59）仍按时；UTC 16:00:00 起逾期。
        FIXED_NOW = Instant.parse("2026-12-28T15:59:59.999999Z");
        JsonNode atBoundary = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        // 15:59:59.999999 尚未超过 due+1min=16:00:00，因此全部 100 个到期任务尚未到期。
        assertEquals(0, atBoundary.path("deadlines").path("denominator").asInt());
        assertTrue(atBoundary.path("deadlines").path("onTime").path("percent").isNull());

        FIXED_NOW = Instant.parse("2026-12-28T16:00:00Z");
    }

    @Test
    void f03KnowledgePointsDeduplicateChapterAndCourseAndKeepArchivedReferencedPoints() throws Exception {
        long teacherId = insertUser("t_f03", "知识点教师", "teacher", "ENABLED", "teacher");
        long courseId = createCourse(teacherId, "F03知识点课程", "ONGOING");
        long s1 = insertUser("s_f03_1", "知识学生一", "student", "ENABLED", "student");
        long s2 = insertUser("s_f03_2", "知识学生二", "student", "ENABLED", "student");
        addMember(courseId, s1, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        addMember(courseId, s2, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");

        long chapter = createPoint(courseId, null, "CHAPTER", "第一章", "ACTIVE", 0);
        long p1 = createPoint(courseId, chapter, "POINT", "知识点一", "ACTIVE", 0);
        long p2 = createPoint(courseId, chapter, "POINT", "知识点二", "ACTIVE", 1);
        long p3 = createPoint(courseId, chapter, "POINT", "知识点三", "ACTIVE", 2);
        long archived = createPoint(courseId, chapter, "POINT", "停用知识点", "ARCHIVED", 3);
        long unlinkedId = createPoint(courseId, chapter, "POINT", "未关联知识点", "ACTIVE", 4);

        long required = createTask(courseId, "综合必做任务", "REQUIRED", null, "PUBLISHED", teacherId);
        long optional = createTask(courseId, "选做任务", "OPTIONAL", null, "PUBLISHED", teacherId);
        linkTask(courseId, required, p1);
        linkTask(courseId, required, p2);
        linkTask(courseId, required, p3);
        linkTask(courseId, required, archived);
        linkTask(courseId, optional, p1);
        assign(courseId, required, s1, true);
        complete(courseId, required, s1, LAST_ON_TIME);
        assign(courseId, required, s2, true);
        assign(courseId, optional, s1, true);
        complete(courseId, optional, s1, LAST_ON_TIME);

        String token = loginWeb("t_f03");
        JsonNode knowledge = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/knowledge-points"));
        assertMeta(knowledge.path("meta"), "2026-12-28T16:00:00Z");
        assertEquals(2, knowledge.path("activeStudentCount").asInt());
        JsonNode items = knowledge.path("items");
        assertEquals(6, items.size());

        for (long leafId : new long[]{p1, p2, p3, archived}) {
            JsonNode leaf = findById(items, leafId);
            assertNotNull(leaf, "missing leaf " + leafId);
            assertEquals(1, leaf.path("requiredTaskCount").asInt());
            assertEquals(2, leaf.path("involvedStudentCount").asInt());
            assertRatio(leaf.path("requiredCompletion"), 1, 2, "50.0");
            assertEquals("第一章 / " + leaf.path("name").asString(), leaf.path("fullPath").asString());
        }
        JsonNode p1Item = findById(items, p1);
        assertEquals(1, p1Item.path("optionalTaskCount").asInt());
        assertEquals("ACTIVE", p1Item.path("status").asString());
        JsonNode archivedItem = findById(items, archived);
        assertEquals("ARCHIVED", archivedItem.path("status").asString());
        assertEquals(0, archivedItem.path("optionalTaskCount").asInt());

        JsonNode chapterItem = findById(items, chapter);
        assertEquals("CHAPTER", chapterItem.path("nodeType").asString());
        assertEquals(1, chapterItem.path("requiredTaskCount").asInt());
        assertEquals(1, chapterItem.path("optionalTaskCount").asInt());
        assertEquals(2, chapterItem.path("involvedStudentCount").asInt());
        // 同一任务关联同章三个知识点：章内按 (taskId, studentId) 去重 -> 1/2，而非 3/6 或 1/3。
        assertRatio(chapterItem.path("requiredCompletion"), 1, 2, "50.0");

        JsonNode unlinked = findById(items, unlinkedId);
        assertEquals(0, unlinked.path("requiredTaskCount").asInt());
        assertEquals(0, unlinked.path("involvedStudentCount").asInt());
        assertTrue(unlinked.path("requiredCompletion").path("percent").isNull());

        // 移动端本人知识点关联任务进度：仅本人，不因其他学生变化。
        JsonNode mobile = ok(get(loginMobile("s_f03_1"), MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/me"));
        assertEquals(4, mobile.path("knowledgePoints").size());
        for (JsonNode item : mobile.path("knowledgePoints")) {
            assertEquals(1, item.path("completedCount").asInt());
            assertEquals(1, item.path("totalCount").asInt());
            assertDecimal("100.0", item.path("percent"));
            assertFalse(item.has("completion"));
        }
        assertFalse(mobile.path("deadlines").has("overdueStudentCount"));
        assertFalse(mobile.toString().contains("s_f03_2"));
        assertFalse(mobile.path("knowledgePoints").toString().contains("掌握度"));
    }

    @Test
    void f04MembershipChangesOptionalHistoricalAndWithdrawnAreSeparated() throws Exception {
        long teacherId = insertUser("t_f04", "范围教师", "teacher", "ENABLED", "teacher");
        long courseId = createCourse(teacherId, "F04范围课程", "ONGOING");
        long activeA = insertUser("s_f04_a", "在课甲", "student", "ENABLED", "student");
        long activeB = insertUser("s_f04_b", "在课乙", "student", "ENABLED", "student");
        long activeC = insertUser("s_f04_c", "无任务丙", "student", "ENABLED", "student");
        long leftUser = insertUser("s_f04_left", "已退学", "student", "ENABLED", "student");
        long removedUser = insertUser("s_f04_removed", "已移除", "student", "ENABLED", "student");
        long disabledUser = insertUser("s_f04_disabled", "已禁用成员", "student", "DISABLED", "student");
        addMember(courseId, activeA, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        addMember(courseId, activeB, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        addMember(courseId, activeC, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        addMember(courseId, leftUser, "STUDENT", "LEFT", "STUDENT_SINGLE_ADD");
        addMember(courseId, removedUser, "STUDENT", "REMOVED", "STUDENT_SINGLE_ADD");
        addMember(courseId, disabledUser, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");

        long t1 = createTask(courseId, "必做任务一", "REQUIRED", DUE, "PUBLISHED", teacherId);
        long t2 = createTask(courseId, "选做任务二", "OPTIONAL", null, "PUBLISHED", teacherId);
        long t3 = createTask(courseId, "历史补学任务三", "REQUIRED", null, "PUBLISHED", teacherId);
        long withdrawn = createTask(courseId, "已撤回任务", "REQUIRED", DUE, "WITHDRAWN", teacherId);

        assign(courseId, t1, activeA, true);
        complete(courseId, t1, activeA, LAST_ON_TIME);
        assign(courseId, t1, activeB, true);
        assign(courseId, t1, leftUser, true);
        complete(courseId, t1, leftUser, LAST_ON_TIME);
        assign(courseId, t1, removedUser, true);
        complete(courseId, t1, removedUser, LAST_ON_TIME);
        assign(courseId, t1, disabledUser, true);
        complete(courseId, t1, disabledUser, LAST_ON_TIME);

        assign(courseId, t2, activeA, true);
        complete(courseId, t2, activeA, LAST_ON_TIME);
        assign(courseId, t2, activeB, true);

        assign(courseId, t3, activeA, false);
        complete(courseId, t3, activeA, LAST_ON_TIME);
        assign(courseId, t3, activeB, true);

        assign(courseId, withdrawn, activeA, true);
        complete(courseId, withdrawn, activeA, LAST_ON_TIME);

        String token = loginWeb("t_f04");
        JsonNode overview = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertEquals(3, overview.path("activeStudentCount").asInt());
        assertEquals(3, overview.path("publishedTaskCount").asInt());
        assertEquals(2, overview.path("requiredTaskCount").asInt());
        assertEquals(1, overview.path("optionalTaskCount").asInt());
        // 当前必做：T1 A完成+B未完成；T3 B未完成（A为历史补学排除） -> 1/3。
        assertRatio(overview.path("requiredCompletion"), 1, 3, "33.3");
        assertEquals(2, overview.path("deadlines").path("denominator").asInt());
        assertRatio(overview.path("deadlines").path("onTime"), 1, 2, "50.0");
        assertRatio(overview.path("deadlines").path("overdueIncomplete"), 1, 2, "50.0");
        assertEquals(1, overview.path("deadlines").path("overdueStudentCount").asInt());

        JsonNode taskPage = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/tasks"));
        assertEquals(3, taskPage.path("total").asInt());
        for (JsonNode item : taskPage.path("items")) {
            assertFalse("已撤回任务".equals(item.path("title").asString()));
        }
        JsonNode t3Item = findByTaskId(taskPage.path("items"), t3);
        assertRatio(t3Item.path("requiredCompletion"), 0, 1, "0.0");
        assertFalse(t3Item.has("historicalExcludedCount"));
        JsonNode t2Item = findByTaskId(taskPage.path("items"), t2);
        assertTrue(t2Item.path("requiredCompletion").isNull());
        assertTrue(t2Item.path("deadlines").isNull());
        // 选做参与率 = 完成选做的有效学生去重数 / 当前有效学生总数 = 1/3。
        assertRatio(t2Item.path("optionalParticipation"), 1, 3, "33.3");
        JsonNode t1Item = findByTaskId(taskPage.path("items"), t1);
        assertRatio(t1Item.path("requiredCompletion"), 1, 2, "50.0");
        assertTrue(t1Item.path("optionalParticipation").isNull());

        JsonNode current = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/students?scope=CURRENT"));
        assertEquals(3, current.path("total").asInt());
        assertEquals(3, current.path("activeStudentCount").asInt());
        JsonNode rowA = findByUserId(current.path("items"), activeA);
        assertEquals(true, rowA.path("includedInCurrentStats").asBoolean());
        assertRatio(rowA.path("requiredCompletion"), 1, 1, "100.0");
        assertEquals(1, rowA.path("optionalAssignedCount").asInt());
        assertEquals(1, rowA.path("optionalCompletedCount").asInt());
        assertEquals(1, rowA.path("historicalAssignedCount").asInt());
        assertEquals(0, rowA.path("overdueIncompleteCount").asInt());
        JsonNode rowB = findByUserId(current.path("items"), activeB);
        assertRatio(rowB.path("requiredCompletion"), 0, 2, "0.0");
        assertEquals(1, rowB.path("optionalAssignedCount").asInt());
        assertEquals(0, rowB.path("optionalCompletedCount").asInt());
        assertEquals(1, rowB.path("overdueIncompleteCount").asInt());
        JsonNode rowC = findByUserId(current.path("items"), activeC);
        assertEquals(true, rowC.path("includedInCurrentStats").asBoolean());
        assertEquals(0, rowC.path("requiredCompletion").path("denominator").asInt());
        assertTrue(rowC.path("requiredCompletion").path("percent").isNull());
        assertNull(findByUserIdOrNull(current.path("items"), leftUser));
        assertNull(findByUserIdOrNull(current.path("items"), disabledUser));

        JsonNode historical = ok(get(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students?scope=HISTORICAL"));
        assertEquals(3, historical.path("total").asInt());
        assertEquals("HISTORICAL", historical.path("scope").asString());
        assertEquals(3, historical.path("activeStudentCount").asInt());
        assertNotNull(findByUserId(historical.path("items"), leftUser));
        assertEquals(false, findByUserId(historical.path("items"), leftUser).path("includedInCurrentStats").asBoolean());
        assertEquals("LEFT", findByUserId(historical.path("items"), leftUser).path("memberStatus").asString());
        assertEquals("REMOVED", findByUserId(historical.path("items"), removedUser).path("memberStatus").asString());
        JsonNode disabledRow = findByUserId(historical.path("items"), disabledUser);
        assertEquals("ACTIVE", disabledRow.path("memberStatus").asString());
        assertEquals("DISABLED", disabledRow.path("accountStatus").asString());
        for (JsonNode row : historical.path("items")) {
            assertTrue(row.path("requiredCompletion").isNull());
            assertTrue(row.path("overdueIncompleteCount").isNull());
            assertEquals(1, row.path("recordedTaskCount").asInt());
            assertEquals(1, row.path("recordedCompletedCount").asInt());
        }

        JsonNode detailA = ok(get(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students/" + activeA));
        assertEquals(true, detailA.path("includedInCurrentStats").asBoolean());
        assertRatio(detailA.path("requiredCompletion"), 1, 1, "100.0");
        assertEquals(1, detailA.path("historicalAssignedCount").asInt());
        assertEquals(0, detailA.path("pendingRequiredTasks").size());

        JsonNode detailB = ok(get(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students/" + activeB));
        assertEquals(true, detailB.path("includedInCurrentStats").asBoolean());
        assertEquals(2, detailB.path("pendingRequiredTasks").size());
        JsonNode firstPending = detailB.path("pendingRequiredTasks").get(0);
        assertEquals(String.valueOf(t1), firstPending.path("taskId").asString());
        assertEquals(true, firstPending.path("overdue").asBoolean());
        assertEquals(false, detailB.path("pendingRequiredTasks").get(1).path("overdue").asBoolean());

        JsonNode detailLeft = ok(get(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students/" + leftUser));
        assertEquals(false, detailLeft.path("includedInCurrentStats").asBoolean());
        assertEquals("LEFT", detailLeft.path("memberStatus").asString());
        assertTrue(detailLeft.path("requiredCompletion").isNull());
        assertEquals(1, detailLeft.path("recordedTasks").size());
        assertEquals(true, detailLeft.path("recordedTasks").get(0).path("completed").asBoolean());
        assertEquals("REQUIRED", detailLeft.path("recordedTasks").get(0).path("assignmentScope").asString());

        // 目标不是本课程学生成员（教师、陌生用户）必须 403 并记录资源不匹配拒绝。
        assertEquals(403, get(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students/" + teacherId).statusCode());
        int deniedTeacherTarget = countAccessDenied(teacherId, courseId);
        assertEquals(1, deniedTeacherTarget);
        long stranger = insertUser("s_f04_stranger", "非成员学生", "student", "ENABLED", "student");
        assertEquals(403, get(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students/" + stranger).statusCode());
        assertEquals(2, countAccessDenied(teacherId, courseId));

        // 成员退课后立即从当前统计移出，进入历史分组；重入后恢复当前统计。
        exec("UPDATE course_member SET member_status = 'LEFT', ended_at = NOW() WHERE course_id = " + courseId
                + " AND user_id = " + activeA);
        JsonNode afterLeave = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertEquals(2, afterLeave.path("activeStudentCount").asInt());
        assertRatio(afterLeave.path("requiredCompletion"), 0, 2, "0.0");
        JsonNode afterLeaveTasks = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/tasks"));
        JsonNode t2AfterLeave = findByTaskId(afterLeaveTasks.path("items"), t2);
        assertRatio(t2AfterLeave.path("optionalParticipation"), 0, 2, "0.0");
        JsonNode historicalAfterLeave = ok(get(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students?scope=HISTORICAL"));
        assertEquals(4, historicalAfterLeave.path("total").asInt());
        JsonNode leftA = findByUserId(historicalAfterLeave.path("items"), activeA);
        assertEquals(false, leftA.path("includedInCurrentStats").asBoolean());
        assertEquals(3, leftA.path("recordedTaskCount").asInt());
        assertEquals(3, leftA.path("recordedCompletedCount").asInt());

        exec("UPDATE course_member SET member_status = 'ACTIVE', ended_at = NULL WHERE course_id = " + courseId
                + " AND user_id = " + activeA);
        JsonNode afterRejoin = ok(get(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertEquals(3, afterRejoin.path("activeStudentCount").asInt());
        assertRatio(afterRejoin.path("requiredCompletion"), 1, 3, "33.3");
    }

    @Test
    void f05G02H05PermissionsPrivacyNoWriteArchivedPreparingAnd503() throws Exception {
        long ownerId = insertUser("t_f05_owner", "负责人教师", "teacher", "ENABLED", "teacher");
        long collabId = insertUser("t_f05_collab", "协作教师", "teacher", "ENABLED", "teacher");
        long otherId = insertUser("t_f05_other", "其他教师", "teacher", "ENABLED", "teacher");
        long adminId = insertUser("t_f05_admin", "独立管理员", "admin", "ENABLED", "admin");
        long dualId = insertUser("t_f05_dual", "兼任教师", "teacher", "ENABLED", "teacher", "admin");
        long s1 = insertUser("s_f05_1", "隐私学生一", "student", "ENABLED", "student");
        long s2 = insertUser("s_f05_2", "隐私学生二", "student", "ENABLED", "student");
        long courseId = createCourse(ownerId, "F05隐私课程", "ONGOING");
        addMember(courseId, collabId, "TEACHER", "ACTIVE", "TEACHER_ADD");
        addMember(courseId, s1, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        addMember(courseId, s2, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");

        long t1 = createTask(courseId, "隐私必做", "REQUIRED", DUE, "PUBLISHED", ownerId);
        long t2 = createTask(courseId, "隐私选做", "OPTIONAL", null, "PUBLISHED", ownerId);
        assign(courseId, t1, s1, true);
        complete(courseId, t1, s1, LAST_ON_TIME);
        assign(courseId, t1, s2, true);
        progressViewed(courseId, t1, s2, LocalDateTime.of(2026, 12, 1, 0, 0, 0));
        assign(courseId, t2, s1, true);
        complete(courseId, t2, s1, LAST_ON_TIME);

        String ownerToken = loginWeb("t_f05_owner");
        String collabToken = loginWeb("t_f05_collab");
        String otherToken = loginWeb("t_f05_other");
        String adminToken = loginWeb("t_f05_admin");
        String dualToken = loginWeb("t_f05_dual");
        String s1Token = loginMobile("s_f05_1");
        String s2Token = loginMobile("s_f05_2");

        long auditBefore = countAllAudit();
        long progressBefore = countTable("course_task_progress");
        long progressEventsBefore = countTable("course_task_progress_event");
        String lastViewedBefore = queryString("SELECT last_viewed_at::text FROM course_task_progress WHERE course_id = "
                + courseId + " AND task_id = " + t1 + " AND student_id = " + s2);

        JsonNode ownerOverview = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertMeta(ownerOverview.path("meta"), "2026-12-28T16:00:00Z");
        assertRatio(ownerOverview.path("requiredCompletion"), 1, 2, "50.0");
        for (String path : List.of("/tasks", "/students?scope=CURRENT", "/students?scope=HISTORICAL",
                "/students/" + s1, "/knowledge-points")) {
            ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics" + path));
        }
        ok(get(collabToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));

        JsonNode mobile = ok(get(s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/me"));
        assertMeta(mobile.path("meta"), "2026-12-28T16:00:00Z");
        assertRatio(mobile.path("requiredCompletion"), 1, 1, "100.0");
        assertEquals(1, mobile.path("requiredCompletedCount").asInt());
        assertEquals(0, mobile.path("requiredIncompleteCount").asInt());
        assertRatio(mobile.path("deadlines").path("onTime"), 1, 1, "100.0");
        assertEquals(1, mobile.path("optionalAssignedCount").asInt());
        assertEquals(1, mobile.path("optionalCompletedCount").asInt());
        assertEquals(0, mobile.path("historicalAssignedCount").asInt());
        assertFalse(mobile.has("activeStudentCount"));
        assertFalse(mobile.has("students"));
        assertFalse(mobile.has("rank"));
        assertFalse(mobile.has("mastery"));
        assertFalse(mobile.path("deadlines").has("overdueStudentCount"));
        assertFalse(mobile.toString().contains("隐私学生二"));
        assertFalse(mobile.toString().contains("s_f05_2"));

        // 读取学情不写查看时间、进度、事件或成功审计。
        assertEquals(auditBefore, countAllAudit());
        assertEquals(progressBefore, countTable("course_task_progress"));
        assertEquals(progressEventsBefore, countTable("course_task_progress_event"));
        assertEquals(lastViewedBefore, queryString(
                "SELECT last_viewed_at::text FROM course_task_progress WHERE course_id = " + courseId
                        + " AND task_id = " + t1 + " AND student_id = " + s2));

        // 移动端带入他人 studentId 参数不改变范围。
        JsonNode mobileWithSpoof = ok(get(s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/me?studentId=" + s2));
        assertEquals(mobile.path("requiredCompletion").toString(), mobileWithSpoof.path("requiredCompletion").toString());
        assertEquals(mobile.path("optionalCompletedCount").asInt(), mobileWithSpoof.path("optionalCompletedCount").asInt());
        assertFalse(mobileWithSpoof.toString().contains("隐私学生二"));

        // 其他教师、非成员兼任管理员、独立管理员均 403。
        assertEquals(403, get(otherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics").statusCode());
        assertEquals(1, countAccessDenied(otherId, courseId));
        assertEquals(403, get(dualToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics").statusCode());
        assertEquals(1, countAccessDenied(dualId, courseId));
        assertEquals(403, get(adminToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics").statusCode());
        // 教师身份不能调用移动端本人概览权限。
        assertEquals(403, get(ownerToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/me").statusCode());

        // 跨课程：其他教师自己的课程对 owner 不可见；学情明细目标必须属于路径课程。
        long otherCourse = createCourse(otherId, "F05另一课程", "ONGOING");
        addMember(otherCourse, s2, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        assertEquals(200, get(otherToken, WEB_ORIGIN, "/api/web/courses/" + otherCourse + "/analytics").statusCode());
        assertEquals(403, get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + otherCourse + "/analytics").statusCode());
        assertEquals(1, countAccessDenied(ownerId, otherCourse));
        assertEquals(403, get(s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + otherCourse + "/analytics/me").statusCode());
        assertEquals(1, countAccessDenied(s1, otherCourse));
        // s2 属于 C1，因此 C1 明细允许；外课学生在本课程明细中必须 403 资源不匹配。
        assertEquals(200, get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students/" + s2).statusCode());
        long outsider = insertUser("s_f05_outsider", "外课学生", "student", "ENABLED", "student");
        addMember(otherCourse, outsider, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        int deniedBefore = countAccessDenied(ownerId, courseId);
        assertEquals(403, get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students/" + outsider).statusCode());
        assertEquals(deniedBefore + 1, countAccessDenied(ownerId, courseId));

        // 归档课程：授权后返回 200601，绝不返回实时值或伪造零值。
        exec("UPDATE course SET status = 'ARCHIVED', archived_at = NOW() WHERE id = " + courseId);
        HttpResponse<String> archivedTeacher = get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics");
        assertEquals(200, archivedTeacher.statusCode(), archivedTeacher.body());
        JsonNode archivedTeacherBody = objectMapper.readTree(archivedTeacher.body());
        assertEquals(200601, archivedTeacherBody.path("code").asInt(), archivedTeacher.body());
        assertTrue(archivedTeacherBody.path("data").isNull(), archivedTeacher.body());
        HttpResponse<String> archivedMobile = get(s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/me");
        assertEquals(200601, objectMapper.readTree(archivedMobile.body()).path("code").asInt(), archivedMobile.body());
        assertTrue(objectMapper.readTree(archivedMobile.body()).path("data").isNull());

        // 筹备中：教师 200002，学生沿用课程不可见 403 并记录拒绝。
        exec("UPDATE course SET status = 'PREPARING', archived_at = NULL WHERE id = " + courseId);
        HttpResponse<String> preparingTeacher = get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics");
        assertEquals(200, preparingTeacher.statusCode(), preparingTeacher.body());
        assertEquals(200002, objectMapper.readTree(preparingTeacher.body()).path("code").asInt(), preparingTeacher.body());
        int s1DeniedBefore = countAccessDenied(s1, courseId);
        HttpResponse<String> preparingMobile = get(s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/me");
        assertEquals(403, preparingMobile.statusCode(), preparingMobile.body());
        assertEquals(s1DeniedBefore + 1, countAccessDenied(s1, courseId));

        // 数据库/查询失败返回 503，而不是空数据或“暂无数据”。
        exec("UPDATE course SET status = 'ONGOING', archived_at = NULL WHERE id = " + courseId);
        exec("ALTER TABLE course_task_assignment RENAME TO course_task_assignment_analytics_broken");
        try {
            HttpResponse<String> failed = get(ownerToken, WEB_ORIGIN,
                    "/api/web/courses/" + courseId + "/analytics");
            assertEquals(503, failed.statusCode(), failed.body());
            JsonNode failedBody = objectMapper.readTree(failed.body());
            assertEquals(503, failedBody.path("code").asInt(), failed.body());
            assertTrue(failedBody.path("data").isNull());
        } finally {
            exec("ALTER TABLE course_task_assignment_analytics_broken RENAME TO course_task_assignment");
        }
    }

    @Test
    void t11ArchiveSnapshotIsFrozenHistoricalReadsRecheckCurrentAccessAndAreImmutable() throws Exception {
        long ownerId = insertUser("t_t11_owner", "快照负责人", "teacher", "ENABLED", "teacher");
        long collabId = insertUser("t_t11_collab", "快照协作", "teacher", "ENABLED", "teacher");
        long s1 = insertUser("s_t11_1", "快照学生一", "student", "ENABLED", "student");
        long s2 = insertUser("s_t11_2", "快照学生二", "student", "ENABLED", "student");
        long courseId = createCourse(ownerId, "快照冻结课程", "ONGOING");
        addMember(courseId, collabId, "TEACHER", "ACTIVE", "TEACHER_ADD");
        addMember(courseId, s1, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        addMember(courseId, s2, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        long chapter = createPoint(courseId, null, "CHAPTER", "旧章节", "ACTIVE", 1);
        long point = createPoint(courseId, chapter, "POINT", "旧知识点", "ACTIVE", 1);
        long task = createTask(courseId, "旧任务标题", "REQUIRED", DUE, "PUBLISHED", ownerId);
        linkTask(courseId, task, point);
        assign(courseId, task, s1, true);
        complete(courseId, task, s1, LAST_ON_TIME);
        assign(courseId, task, s2, true);
        progressViewed(courseId, task, s2, LocalDateTime.of(2026, 12, 1, 0, 0, 0));

        String ownerToken = loginWeb("t_t11_owner");
        String collabToken = loginWeb("t_t11_collab");
        String s1Token = loginMobile("s_t11_1");

        JsonNode beforeList = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/snapshots"));
        assertEquals(0, beforeList.path("items").size());
        assertTrue(beforeList.path("defaultSnapshotId").isNull());

        JsonNode archived = expectCode(postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                "{\"version\":1}"), 0).path("data");
        assertEquals("ARCHIVED", archived.path("status").asString());
        assertEquals(1, countTable("course_analytics_snapshot"));
        assertEquals("ARCHIVE", queryString("SELECT source FROM course_analytics_snapshot WHERE course_id = " + courseId));
        assertEquals(String.valueOf(ownerId), queryString(
                "SELECT actor_user_id::text FROM course_analytics_snapshot WHERE course_id = " + courseId));
        assertEquals(1, countWhere("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = " + courseId
                + " AND archived_at = captured_at AND archived_at = TIMESTAMP '2026-12-28 16:00:00'"));

        JsonNode overview = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        JsonNode meta = overview.path("meta");
        assertEquals("ARCHIVE", meta.path("source").asString());
        assertEquals("2026-12-28T16:00:00Z", meta.path("asOf").asString());
        assertEquals("2026-12-28T16:00:00Z", meta.path("archivedAt").asString());
        assertEquals("2026-12-28T16:00:00Z", meta.path("capturedAt").asString());
        assertEquals(1, meta.path("sequenceNo").asInt());
        String firstSnapshotId = meta.path("snapshotId").asString();
        assertFalse(firstSnapshotId.isBlank());
        assertEquals(2, overview.path("activeStudentCount").asInt());
        assertRatio(overview.path("requiredCompletion"), 1, 2, "50.0");
        assertEquals("ARCHIVED", overview.path("courseStatus").asString());
        JsonNode tasks = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/tasks"));
        assertEquals("旧任务标题", findByTaskId(tasks.path("items"), task).path("title").asString());
        JsonNode students = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students?scope=CURRENT"));
        assertEquals("快照学生一", findByUserId(students.path("items"), s1).path("realName").asString());
        JsonNode knowledge = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/knowledge-points"));
        assertEquals("旧知识点", findById(knowledge.path("items"), point).path("name").asString());

        JsonNode snapshotList = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/snapshots"));
        assertEquals(firstSnapshotId, snapshotList.path("defaultSnapshotId").asString());
        assertEquals(1, snapshotList.path("items").size());
        assertEquals("ARCHIVE", snapshotList.path("items").get(0).path("source").asString());
        assertTrue(snapshotList.path("items").get(0).path("defaultSnapshot").asBoolean());

        JsonNode mobile = ok(get(s1Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/me"));
        assertEquals("ARCHIVE", mobile.path("meta").path("source").asString());
        assertEquals(firstSnapshotId, mobile.path("meta").path("snapshotId").asString());
        assertRatio(mobile.path("requiredCompletion"), 1, 1, "100.0");
        assertEquals(1, mobile.path("knowledgePoints").size());

        // 归档后修改当前表与成员状态，读取快照仍冻结当时姓名/任务/知识点/学生范围。
        exec("UPDATE course_task SET title = '改名后的任务' WHERE id = " + task);
        exec("UPDATE sys_user SET real_name = '改名后的学生' WHERE id = " + s1);
        exec("UPDATE knowledge_point SET name = '改名后的知识点' WHERE id = " + point);
        exec("UPDATE course_member SET member_status = 'LEFT', ended_at = NOW() WHERE course_id = " + courseId
                + " AND user_id = " + s2);
        JsonNode frozenTasks = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/tasks"));
        assertEquals("旧任务标题", findByTaskId(frozenTasks.path("items"), task).path("title").asString());
        JsonNode frozenStudents = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students?scope=CURRENT"));
        assertEquals("快照学生一", findByUserId(frozenStudents.path("items"), s1).path("realName").asString());
        assertNotNull(findByUserIdOrNull(frozenStudents.path("items"), s2));
        JsonNode frozenKnowledge = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/knowledge-points"));
        assertEquals("旧知识点", findById(frozenKnowledge.path("items"), point).path("name").asString());
        JsonNode frozenDetail = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students/" + s1));
        assertEquals("快照学生一", frozenDetail.path("realName").asString());

        // 旧快照不可变：数据库触发器拒绝更新/删除。
        assertThrows(Exception.class, () -> exec(
                "UPDATE course_analytics_snapshot SET metric_version = 'tampered' WHERE course_id = " + courseId));
        assertThrows(Exception.class, () -> exec(
                "DELETE FROM course_analytics_snapshot WHERE course_id = " + courseId));
        assertThrows(Exception.class, () -> exec(
                "UPDATE course_analytics_snapshot_detail SET item_key = 'tampered' WHERE course_id = " + courseId));
        assertThrows(Exception.class, () -> exec(
                "DELETE FROM course_analytics_snapshot_detail WHERE course_id = " + courseId));

        // 失去当前教师资格后，即使携带旧 snapshotId 也先被当前资格拒绝并记录审计。
        exec("UPDATE course_member SET member_status = 'REMOVED', ended_at = NOW() WHERE course_id = " + courseId
                + " AND user_id = " + collabId);
        int deniedBefore = countAccessDenied(collabId, courseId);
        assertEquals(403, get(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics").statusCode());
        assertEquals(403, get(collabToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics?snapshotId=" + firstSnapshotId).statusCode());
        assertEquals(deniedBefore + 2, countAccessDenied(collabId, courseId));

        // 恢复后默认返回实时统计，旧快照仍可通过显式 snapshotId 回读。
        expectCode(postJson("/api/web/courses/" + courseId + "/restore", ownerToken, null,
                "{\"version\":2}"), 0);
        JsonNode live = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertEquals("LIVE", live.path("meta").path("source").asString());
        assertTrue(live.path("meta").path("snapshotId").isNull());
        assertEquals(1, live.path("activeStudentCount").asInt());
        JsonNode oldExplicit = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics?snapshotId=" + firstSnapshotId));
        assertEquals("ARCHIVE", oldExplicit.path("meta").path("source").asString());
        assertEquals(firstSnapshotId, oldExplicit.path("meta").path("snapshotId").asString());
        assertEquals(2, oldExplicit.path("activeStudentCount").asInt());
        JsonNode explicitTasks = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/tasks?snapshotId=" + firstSnapshotId));
        assertEquals("旧任务标题", findByTaskId(explicitTasks.path("items"), task).path("title").asString());
        JsonNode liveTasks = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/tasks"));
        assertEquals("改名后的任务", findByTaskId(liveTasks.path("items"), task).path("title").asString());

        // 再归档生成新批次并保留旧批次，旧批次内容不变。
        expectCode(postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                "{\"version\":3}"), 0);
        JsonNode latest = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertEquals("ARCHIVE", latest.path("meta").path("source").asString());
        assertEquals(2, latest.path("meta").path("sequenceNo").asInt());
        String secondSnapshotId = latest.path("meta").path("snapshotId").asString();
        assertFalse(secondSnapshotId.equals(firstSnapshotId));
        assertEquals(1, latest.path("activeStudentCount").asInt());
        JsonNode latestTasks = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/tasks"));
        assertEquals("改名后的任务", findByTaskId(latestTasks.path("items"), task).path("title").asString());
        JsonNode oldAfterReArchive = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics?snapshotId=" + firstSnapshotId));
        assertEquals(2, oldAfterReArchive.path("activeStudentCount").asInt());
        JsonNode listAfter = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/snapshots"));
        assertEquals(2, listAfter.path("items").size());
        assertEquals(secondSnapshotId, listAfter.path("defaultSnapshotId").asString());
        assertEquals(2, countTable("course_analytics_snapshot"));

        // 跨课快照按资源不匹配 403 并记拒绝审计；不存在的本课批次 200601。
        long otherTeacher = insertUser("t_t11_other", "他课教师", "teacher", "ENABLED", "teacher");
        long otherCourse = createCourse(otherTeacher, "他课", "ONGOING");
        String otherToken = loginWeb("t_t11_other");
        expectCode(postJson("/api/web/courses/" + otherCourse + "/archive", otherToken, null,
                "{\"version\":1}"), 0);
        String otherSnapshotId = queryString(
                "SELECT id::text FROM course_analytics_snapshot WHERE course_id = " + otherCourse);
        int crossDeniedBefore = countAccessDenied(ownerId, courseId);
        assertEquals(403, get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics?snapshotId=" + otherSnapshotId).statusCode());
        assertEquals(crossDeniedBefore + 1, countAccessDenied(ownerId, courseId));
        HttpResponse<String> missingBatch = get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics?snapshotId=99999999");
        assertEquals(200, missingBatch.statusCode(), missingBatch.body());
        assertEquals(200601, objectMapper.readTree(missingBatch.body()).path("code").asInt(), missingBatch.body());
    }

    @Test
    void t11EmptyCourseSnapshotKeepsHeaderZeroCountsAndNullRatios() throws Exception {
        long ownerId = insertUser("t_t11_empty", "空课教师", "teacher", "ENABLED", "teacher");
        long courseId = createCourse(ownerId, "空归档课程", "ONGOING");
        String ownerToken = loginWeb("t_t11_empty");

        expectCode(postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                "{\"version\":1}"), 0);
        assertEquals(1, countTable("course_analytics_snapshot"));
        assertEquals(0, countTable("course_analytics_snapshot_detail"));

        JsonNode overview = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertEquals("ARCHIVE", overview.path("meta").path("source").asString());
        assertEquals(0, overview.path("activeStudentCount").asInt());
        assertEquals(0, overview.path("publishedTaskCount").asInt());
        assertEquals(0, overview.path("requiredTaskCount").asInt());
        assertEquals(0, overview.path("optionalTaskCount").asInt());
        assertNullRatio(overview.path("requiredCompletion"), 0, 0);
        assertEquals(0, overview.path("lowCompletionTasks").size());
        assertNullRatio(overview.path("deadlines").path("onTime"), 0, 0);
        assertNullRatio(overview.path("deadlines").path("dueCompleted"), 0, 0);
        assertEquals(0, overview.path("deadlines").path("overdueStudentCount").asInt());
        JsonNode tasks = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/tasks"));
        assertEquals(0, tasks.path("total").asInt());
        assertEquals(0, tasks.path("items").size());
        JsonNode students = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/students"));
        assertEquals(0, students.path("total").asInt());
        JsonNode knowledge = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/knowledge-points"));
        assertEquals(0, knowledge.path("items").size());
    }

    @Test
    void t11SnapshotFailureRollsBackCourseInvitationSnapshotAndAuditThenRetrySucceeds() throws Exception {
        long ownerId = insertUser("t_t11_fail", "失败教师", "teacher", "ENABLED", "teacher");
        long studentId = insertUser("s_t11_fail", "失败学生", "student", "ENABLED", "student");
        long courseId = createCourse(ownerId, "失败回滚课程", "ONGOING");
        addMember(courseId, studentId, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        long task = createTask(courseId, "回滚任务", "REQUIRED", DUE, "PUBLISHED", ownerId);
        assign(courseId, task, studentId, true);
        complete(courseId, task, studentId, LAST_ON_TIME);
        exec("INSERT INTO course_invitation "
                + "(course_id, code_verifier, code_hint, state, expires_at, issued_by, issued_at) VALUES ("
                + courseId + ", 'verifier-fail', 'HINT', 'OPEN', "
                + "TIMESTAMP '2026-12-29 00:00:00', " + ownerId + ", TIMESTAMP '2026-12-28 00:00:00')");
        String ownerToken = loginWeb("t_t11_fail");

        exec("ALTER TABLE course_analytics_snapshot_detail RENAME TO course_analytics_snapshot_detail_broken");
        try {
            HttpResponse<String> failed = postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                    "{\"version\":1}");
            assertTrue(failed.statusCode() != 200 || objectMapper.readTree(failed.body()).path("code").asInt() != 0,
                    failed.body());
            assertEquals("ONGOING", queryString("SELECT status FROM course WHERE id = " + courseId));
            assertEquals("1", queryString("SELECT version::text FROM course WHERE id = " + courseId));
            assertEquals("OPEN", queryString("SELECT state FROM course_invitation WHERE course_id = " + courseId));
            assertEquals(0, countTable("course_analytics_snapshot"));
            assertEquals(0, countWhere("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_ARCHIVED'"));
        } finally {
            exec("ALTER TABLE course_analytics_snapshot_detail_broken RENAME TO course_analytics_snapshot_detail");
        }

        JsonNode retried = expectCode(postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                "{\"version\":1}"), 0).path("data");
        assertEquals("ARCHIVED", retried.path("status").asString());
        assertEquals("CLOSED", queryString("SELECT state FROM course_invitation WHERE course_id = " + courseId));
        assertEquals(1, countTable("course_analytics_snapshot"));
        assertEquals(1, countWhere("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_ARCHIVED'"));
    }

    @Test
    void t11UpgradeBaselineBackfillIsIdempotentConcurrentSafeAndKeepsArchiveBatches() throws Exception {
        long ownerId = insertUser("t_t11_base", "基线教师", "teacher", "ENABLED", "teacher");
        long studentId = insertUser("s_t11_base", "基线学生", "student", "ENABLED", "student");

        // 存量归档课一：有 archived_at，无快照。
        long legacyWithTime = createCourse(ownerId, "存量归档一", "ARCHIVED");
        exec("UPDATE course SET archived_at = TIMESTAMP '2026-11-01 10:00:00' WHERE id = " + legacyWithTime);
        addMember(legacyWithTime, studentId, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        long legacyTask = createTask(legacyWithTime, "存量任务", "REQUIRED", DUE, "PUBLISHED", ownerId);
        assign(legacyWithTime, legacyTask, studentId, true);
        complete(legacyWithTime, legacyTask, studentId, LAST_ON_TIME);

        // 存量归档课二：archived_at 为空，不得伪造归档时间。
        long legacyNoTime = createCourse(ownerId, "存量归档二", "ARCHIVED");
        addMember(legacyNoTime, studentId, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");

        // 已有正常 ARCHIVE 快照的课程不得被补建覆盖。
        long normalCourse = createCourse(ownerId, "正常归档课", "ONGOING");
        addMember(normalCourse, studentId, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        String ownerToken = loginWeb("t_t11_base");
        expectCode(postJson("/api/web/courses/" + normalCourse + "/archive", ownerToken, null,
                "{\"version\":1}"), 0);
        String normalSnapshotId = queryString(
                "SELECT id::text FROM course_analytics_snapshot WHERE course_id = " + normalCourse);

        int firstRun = baselineBackfillService.backfillMissing();
        assertEquals(2, firstRun);
        assertEquals(0, baselineBackfillService.backfillMissing());

        assertEquals(1, countWhere("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = " + legacyWithTime));
        assertEquals(1, countWhere("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = " + legacyNoTime));
        assertEquals(0, baselineBackfillService.backfillMissing());

        assertEquals("UPGRADE_BASELINE", queryString(
                "SELECT source FROM course_analytics_snapshot WHERE course_id = " + legacyWithTime));
        assertEquals("0", queryString(
                "SELECT COUNT(*)::text FROM course_analytics_snapshot WHERE course_id = " + legacyWithTime
                        + " AND actor_user_id IS NOT NULL"));
        assertEquals(1, countWhere("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = "
                + legacyWithTime + " AND archived_at = TIMESTAMP '2026-11-01 10:00:00'"
                + " AND captured_at = TIMESTAMP '2026-12-28 16:00:00'"));
        assertEquals(1, countWhere("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = "
                + legacyNoTime + " AND archived_at IS NULL AND captured_at = TIMESTAMP '2026-12-28 16:00:00'"));
        assertEquals(normalSnapshotId, queryString(
                "SELECT id::text FROM course_analytics_snapshot WHERE course_id = " + normalCourse));
        assertEquals("ARCHIVE", queryString(
                "SELECT source FROM course_analytics_snapshot WHERE course_id = " + normalCourse));
        assertEquals(1, countWhere("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = " + normalCourse));

        JsonNode baseline = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + legacyWithTime + "/analytics"));
        JsonNode meta = baseline.path("meta");
        assertEquals("UPGRADE_BASELINE", meta.path("source").asString());
        assertEquals("2026-12-28T16:00:00Z", meta.path("asOf").asString());
        assertEquals("2026-12-28T16:00:00Z", meta.path("capturedAt").asString());
        assertEquals("2026-11-01T10:00:00Z", meta.path("archivedAt").asString());
        assertEquals(1, meta.path("sequenceNo").asInt());
        assertRatio(baseline.path("requiredCompletion"), 1, 1, "100.0");

        JsonNode noTimeBaseline = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + legacyNoTime + "/analytics"));
        assertTrue(noTimeBaseline.path("meta").path("archivedAt").isNull());
        assertEquals("UPGRADE_BASELINE", noTimeBaseline.path("meta").path("source").asString());

        // 并发补建：两路同时扫描，仍只有一条基线。
        long concurrentCourse = createCourse(ownerId, "并发补建课", "ARCHIVED");
        addMember(concurrentCourse, studentId, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> f1 = executor.submit(() -> {
                ready.countDown();
                go.await();
                return baselineBackfillService.backfillMissing();
            });
            Future<Integer> f2 = executor.submit(() -> {
                ready.countDown();
                go.await();
                return baselineBackfillService.backfillMissing();
            });
            ready.await();
            go.countDown();
            assertEquals(1, f1.get() + f2.get());
        } finally {
            executor.shutdownNow();
        }
        assertEquals(1, countWhere(
                "SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = " + concurrentCourse));
        assertEquals("UPGRADE_BASELINE", queryString(
                "SELECT source FROM course_analytics_snapshot WHERE course_id = " + concurrentCourse));
    }

    @Test
    void t11ConcurrentArchiveOnlyOneWinsAndLateCompletionLeavesSnapshotUnchanged() throws Exception {
        long ownerId = insertUser("t_t11_race", "并发归档教师", "teacher", "ENABLED", "teacher");
        long studentId = insertUser("s_t11_race", "并发归档学生", "student", "ENABLED", "student");
        long courseId = createCourse(ownerId, "并发归档课程", "ONGOING");
        addMember(courseId, studentId, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        long task = createTask(courseId, "并发归档任务", "REQUIRED", DUE, "PUBLISHED", ownerId);
        assign(courseId, task, studentId, true);
        String ownerToken = loginWeb("t_t11_race");
        String studentToken = loginMobile("s_t11_race");

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<HttpResponse<String>> f1 = executor.submit(() -> {
                ready.countDown();
                go.await();
                return postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                        "{\"version\":1}");
            });
            Future<HttpResponse<String>> f2 = executor.submit(() -> {
                ready.countDown();
                go.await();
                return postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                        "{\"version\":1}");
            });
            ready.await();
            go.countDown();
            HttpResponse<String> resp1 = f1.get();
            HttpResponse<String> resp2 = f2.get();
            assertEquals(200, resp1.statusCode(), resp1.body());
            assertEquals(200, resp2.statusCode(), resp2.body());
            int code1 = objectMapper.readTree(resp1.body()).path("code").asInt();
            int code2 = objectMapper.readTree(resp2.body()).path("code").asInt();
            assertTrue((code1 == 0 && code2 == 200901) || (code1 == 200901 && code2 == 0),
                    resp1.body() + " / " + resp2.body());
        } finally {
            executor.shutdownNow();
        }
        assertEquals("ARCHIVED", queryString("SELECT status FROM course WHERE id = " + courseId));
        assertEquals(1, countWhere("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = " + courseId));
        assertEquals("ARCHIVE", queryString(
                "SELECT source FROM course_analytics_snapshot WHERE course_id = " + courseId));
        assertEquals(1, countWhere("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_ARCHIVED'"));

        // 归档已提交后迟到的完成写入必须被拒绝，且不改变冻结快照。
        HttpResponse<String> late = putJson(
                "/api/mobile/courses/" + courseId + "/tasks/" + task + "/completion",
                studentToken,
                MOBILE_ORIGIN,
                "{\"completed\":true,\"progressVersion\":1}");
        expectCode(late, 200002);
        assertEquals(0, countWhere("SELECT COUNT(*) FROM course_task_progress WHERE course_id = " + courseId
                + " AND task_id = " + task + " AND student_id = " + studentId + " AND completed = TRUE"));
        assertEquals(0, countWhere("SELECT COUNT(*) FROM course_task_progress_event WHERE course_id = " + courseId
                + " AND task_id = " + task + " AND student_id = " + studentId));
        JsonNode overview = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertEquals("ARCHIVE", overview.path("meta").path("source").asString());
        assertRatio(overview.path("requiredCompletion"), 0, 1, "0.0");
        assertEquals(1, countWhere("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = " + courseId));
    }

    private HttpResponse<String> postJson(String path, String token, String origin, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin == null ? WEB_ORIGIN : origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> putJson(String path, String token, String origin, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin == null ? WEB_ORIGIN : origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .PUT(HttpRequest.BodyPublishers.ofString(body));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode expectCode(HttpResponse<String> resp, int expectedCode) throws Exception {
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(expectedCode, root.path("code").asInt(), resp.body());
        return root;
    }

    private int countWhere(String sql) throws Exception {
        return Integer.parseInt(queryString(sql));
    }

    // ---------- seed helpers ----------

    private long insertUser(String username, String realName, String userType, String status, String... roles) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long uid;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                    VALUES (?, ?, ?, ?, ?, FALSE) RETURNING id
                    """)) {
                ps.setString(1, username);
                ps.setString(2, passHash);
                ps.setString(3, realName);
                ps.setString(4, userType);
                ps.setString(5, status);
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

    private long createCourse(long ownerId, String name, String status) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            conn.setAutoCommit(false);
            try {
                long courseId;
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id, status)
                        VALUES (?, ?, '统计班级', 2026, 'FIRST', ?, ?) RETURNING id
                        """)) {
                    ps.setString(1, "LL-2026-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
                    ps.setString(2, name);
                    ps.setLong(3, ownerId);
                    ps.setString(4, status);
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
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    private void addMember(long courseId, long userId, String role, String status, String joinSource) throws Exception {
        exec("INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source) VALUES ("
                + courseId + ", " + userId + ", '" + role + "', '" + status + "', '" + joinSource + "')");
    }

    private long createPoint(long courseId, Long parentId, String nodeType, String name, String status, int sortOrder) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO knowledge_point (course_id, parent_id, node_type, name, sort_order, status)
                     VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            if (parentId == null) {
                ps.setNull(2, Types.BIGINT);
            } else {
                ps.setLong(2, parentId);
            }
            ps.setString(3, nodeType);
            ps.setString(4, name);
            ps.setInt(5, sortOrder);
            ps.setString(6, status);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long createTask(long courseId, String title, String requirement, LocalDateTime dueAt,
                            String status, long publishedBy) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_task (course_id, title, task_type, instructions, priority, requirement, due_at,
                                              status, source, created_by, updated_by, published_by, published_at,
                                              withdrawn_at, version, creator, updater)
                     VALUES (?, ?, 'STUDY', 'instructions', 'NORMAL', ?, ?, ?, 'MANUAL', ?, ?, ?, ?, ?, 1, 'test', 'test')
                     RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setString(2, title);
            ps.setString(3, requirement);
            if (dueAt == null) {
                ps.setNull(4, Types.TIMESTAMP);
            } else {
                ps.setTimestamp(4, Timestamp.valueOf(dueAt));
            }
            ps.setString(5, status);
            ps.setLong(6, publishedBy);
            ps.setLong(7, publishedBy);
            if ("DRAFT".equals(status)) {
                ps.setNull(8, Types.BIGINT);
                ps.setNull(9, Types.TIMESTAMP);
            } else {
                ps.setLong(8, publishedBy);
                ps.setTimestamp(9, Timestamp.valueOf(PUBLISHED_AT));
            }
            if ("WITHDRAWN".equals(status)) {
                ps.setTimestamp(10, Timestamp.valueOf(LocalDateTime.of(2026, 12, 2, 0, 0, 0)));
            } else {
                ps.setNull(10, Types.TIMESTAMP);
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private void linkTask(long courseId, long taskId, long pointId) throws Exception {
        exec("INSERT INTO course_task_knowledge_point (course_id, task_id, point_id) VALUES ("
                + courseId + ", " + taskId + ", " + pointId + ")");
    }

    private void assign(long courseId, long taskId, long studentId, boolean requiredForStudent) throws Exception {
        exec("INSERT INTO course_task_assignment (course_id, task_id, student_id, source, required_for_student) VALUES ("
                + courseId + ", " + taskId + ", " + studentId + ", 'PUBLISH', "
                + (requiredForStudent ? "TRUE" : "FALSE") + ")");
    }

    private void complete(long courseId, long taskId, long studentId, LocalDateTime completedAt) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_task_progress (course_id, task_id, student_id, first_viewed_at, last_viewed_at,
                                                       completed, completed_at, version)
                     VALUES (?, ?, ?, ?, ?, TRUE, ?, 1)
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, taskId);
            ps.setLong(3, studentId);
            ps.setTimestamp(4, Timestamp.valueOf(PUBLISHED_AT));
            ps.setTimestamp(5, Timestamp.valueOf(completedAt));
            ps.setTimestamp(6, Timestamp.valueOf(completedAt));
            ps.executeUpdate();
        }
    }

    private void progressViewed(long courseId, long taskId, long studentId, LocalDateTime lastViewedAt) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_task_progress (course_id, task_id, student_id, first_viewed_at, last_viewed_at,
                                                       completed, completed_at, version)
                     VALUES (?, ?, ?, ?, ?, FALSE, NULL, 1)
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, taskId);
            ps.setLong(3, studentId);
            ps.setTimestamp(4, Timestamp.valueOf(lastViewedAt));
            ps.setTimestamp(5, Timestamp.valueOf(lastViewedAt));
            ps.executeUpdate();
        }
    }

    private void exec(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(sql);
        }
    }

    private long countAllAudit() throws Exception {
        return countTable("sys_audit_log");
    }

    private long countTable(String table) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private int countAccessDenied(long actorUserId, long courseId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT COUNT(*) FROM sys_audit_log
                     WHERE event_type = 'COURSE_ACCESS_DENIED'
                       AND actor_user_id = ?
                       AND detail ->> 'courseId' = ?
                     """)) {
            ps.setLong(1, actorUserId);
            ps.setString(2, String.valueOf(courseId));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private String queryString(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    // ---------- HTTP helpers ----------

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
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .GET()
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode ok(HttpResponse<String> resp) throws Exception {
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), resp.body());
        return root.path("data");
    }

    private static JsonNode findByUserId(JsonNode items, long userId) {
        JsonNode found = findByUserIdOrNull(items, userId);
        assertNotNull(found, "item not found for userId=" + userId + " in " + items);
        return found;
    }

    private static JsonNode findByUserIdOrNull(JsonNode items, long userId) {
        for (JsonNode item : items) {
            if (Long.parseLong(item.path("userId").asText()) == userId) {
                return item;
            }
        }
        return null;
    }

    private static JsonNode findByTaskId(JsonNode items, long taskId) {
        for (JsonNode item : items) {
            if (Long.parseLong(item.path("taskId").asText()) == taskId) {
                return item;
            }
        }
        throw new AssertionError("task not found: " + taskId + " in " + items);
    }

    private static JsonNode findById(JsonNode items, long pointId) {
        for (JsonNode item : items) {
            if (Long.parseLong(item.path("pointId").asText()) == pointId) {
                return item;
            }
        }
        return null;
    }

    private static void assertMeta(JsonNode meta, String expectedAsOf) {
        assertEquals("LIVE", meta.path("source").asString());
        assertEquals(expectedAsOf, meta.path("asOf").asString());
        assertEquals("M2.4-v1", meta.path("metricVersion").asString());
        assertTrue(meta.path("snapshotId").isNull(), meta.toString());
    }

    private static void assertNullRatio(JsonNode ratio, long numerator, long denominator) {
        assertEquals(numerator, ratio.path("numerator").asLong(), ratio.toString());
        assertEquals(denominator, ratio.path("denominator").asLong(), ratio.toString());
        assertTrue(ratio.path("percent").isNull(), ratio.toString());
    }

    private static void assertRatio(JsonNode ratio, long numerator, long denominator, String percent) {
        assertEquals(numerator, ratio.path("numerator").asLong(), ratio.toString());
        assertEquals(denominator, ratio.path("denominator").asLong(), ratio.toString());
        assertDecimal(percent, ratio.path("percent"));
    }

    private static void assertDecimal(String expected, JsonNode actual) {
        assertFalse(actual.isNull(), "expected decimal " + expected + " but was null");
        assertEquals(new BigDecimal(expected), new BigDecimal(actual.asString()));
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
