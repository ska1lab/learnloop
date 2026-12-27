package cn.learnloop.web;

import cn.learnloop.system.course.domain.analytics.AnalyticsDataset;
import cn.learnloop.system.course.service.analytics.AnalyticsExportWorkbook;
import cn.learnloop.system.course.service.analytics.AnalyticsExportWorkbookGenerator;
import cn.learnloop.system.course.service.analytics.CourseAnalyticsBaselineBackfillService;
import org.apache.commons.compress.archivers.zip.ZipFile;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.dhatim.fastexcel.reader.Cell;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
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
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
    private static volatile boolean FAIL_WORKBOOK_GENERATION = false;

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

        @Bean
        @Primary
        AnalyticsExportWorkbookGenerator testWorkbookGenerator() {
            return new AnalyticsExportWorkbookGenerator() {
                @Override
                public AnalyticsExportWorkbook.GeneratedWorkbook generate(Long courseId, AnalyticsDataset dataset)
                        throws IOException {
                    if (FAIL_WORKBOOK_GENERATION) {
                        throw new IOException("injected workbook generation failure");
                    }
                    return super.generate(courseId, dataset);
                }
            };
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
        FAIL_WORKBOOK_GENERATION = false;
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
        JsonNode deniedDetail = latestAccessDeniedDetail(ownerId, courseId,
                "VIEW_COURSE_ANALYTICS_STUDENT_DETAIL");
        assertEquals("STUDENT_ANALYTICS", deniedDetail.path("resourceType").asString());
        assertEquals("COURSE_RESOURCE_MISMATCH", deniedDetail.path("reason").asString());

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

    // ---------- M2.4 T11 P1: 趋势、待关注、受控导出 ----------

    @Test
    void f09TrendUsesBeijingNaturalDaysCurrentCompletionAndIsolatesOverview() throws Exception {
        long ownerId = insertUser("t_f09", "趋势教师", "teacher", "ENABLED", "teacher");
        long s1 = insertUser("s_f09_1", "趋势学生一", "student", "ENABLED", "student");
        long s2 = insertUser("s_f09_2", "趋势学生二", "student", "ENABLED", "student");
        long courseId = createCourse(ownerId, "F09趋势课程", "ONGOING");
        addMember(courseId, s1, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        addMember(courseId, s2, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        long req = createTask(courseId, "趋势必做任务", "REQUIRED", FUTURE_DUE, "PUBLISHED", ownerId);
        long opt = createTask(courseId, "趋势选做任务", "OPTIONAL", null, "PUBLISHED", ownerId);
        assign(courseId, req, s1, true);
        assign(courseId, req, s2, true);
        assign(courseId, opt, s2, false);

        String ownerToken = loginWeb("t_f09");
        String s1Token = loginMobile("s_f09_1");
        String s2Token = loginMobile("s_f09_2");

        // 北京时间 2026-12-28 23:59:59 完成 -> 计入 12-28。
        FIXED_NOW = Instant.parse("2026-12-28T15:59:59Z");
        JsonNode completed = ok(putJson("/api/mobile/courses/" + courseId + "/tasks/" + req + "/completion",
                s1Token, MOBILE_ORIGIN, "{\"completed\":true,\"progressVersion\":1}"));
        assertTrue(completed.path("completed").asBoolean());
        assertEquals(2, completed.path("progressVersion").asInt());

        String custom = "/api/web/courses/" + courseId + "/analytics/trend?from=2026-12-27&to=2026-12-30";
        JsonNode t1 = ok(get(ownerToken, WEB_ORIGIN, custom));
        assertEquals("LIVE", t1.path("meta").path("source").asString());
        assertTrue(t1.path("meta").path("snapshotId").isNull());
        assertEquals("CUSTOM", t1.path("mode").asString());
        assertTrue(t1.path("presetDays").isNull());
        assertEquals("2026-12-27", t1.path("from").asString());
        assertEquals("2026-12-30", t1.path("to").asString());
        assertEquals(4, t1.path("items").size());
        assertTrendDay(t1, "2026-12-27", 0);
        assertTrendDay(t1, "2026-12-28", 1);
        assertTrendDay(t1, "2026-12-29", 0);
        assertTrendDay(t1, "2026-12-30", 0);
        assertEquals(1, t1.path("totalCompletedCount").asLong());

        // 北京时间 2026-12-29 00:00:00（UTC 12-28 16:00）完成选做任务 -> 计入 12-29。
        complete(courseId, opt, s2, LocalDateTime.of(2026, 12, 28, 16, 0, 0));
        JsonNode t2 = ok(get(ownerToken, WEB_ORIGIN, custom));
        assertTrendDay(t2, "2026-12-27", 0);
        assertTrendDay(t2, "2026-12-28", 1);
        assertTrendDay(t2, "2026-12-29", 1);
        assertTrendDay(t2, "2026-12-30", 0);
        assertEquals(2, t2.path("totalCompletedCount").asLong());

        JsonNode overviewBefore = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertRatio(overviewBefore.path("requiredCompletion"), 1, 2, "50.0");
        assertEquals(2, overviewBefore.path("activeStudentCount").asInt());

        // 撤销清掉原完成，不再计原日期。
        FIXED_NOW = Instant.parse("2026-12-29T02:00:00Z");
        JsonNode revoked = ok(putJson("/api/mobile/courses/" + courseId + "/tasks/" + req + "/completion",
                s1Token, MOBILE_ORIGIN, "{\"completed\":false,\"progressVersion\":2}"));
        assertFalse(revoked.path("completed").asBoolean());
        assertEquals(3, revoked.path("progressVersion").asInt());
        JsonNode t3 = ok(get(ownerToken, WEB_ORIGIN, custom));
        assertTrendDay(t3, "2026-12-28", 0);
        assertTrendDay(t3, "2026-12-29", 1);
        assertEquals(1, t3.path("totalCompletedCount").asLong());
        JsonNode overviewRevoked = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertRatio(overviewRevoked.path("requiredCompletion"), 0, 2, "0.0");

        // 北京时间 2026-12-30 00:30（UTC 12-29 16:30）重做 -> 只计新日期 12-30。
        FIXED_NOW = Instant.parse("2026-12-29T16:30:00Z");
        JsonNode redone = ok(putJson("/api/mobile/courses/" + courseId + "/tasks/" + req + "/completion",
                s1Token, MOBILE_ORIGIN, "{\"completed\":true,\"progressVersion\":3}"));
        assertTrue(redone.path("completed").asBoolean());
        assertEquals(4, redone.path("progressVersion").asInt());
        JsonNode t4 = ok(get(ownerToken, WEB_ORIGIN, custom));
        assertTrendDay(t4, "2026-12-27", 0);
        assertTrendDay(t4, "2026-12-28", 0);
        assertTrendDay(t4, "2026-12-29", 1);
        assertTrendDay(t4, "2026-12-30", 1);
        assertEquals(2, t4.path("totalCompletedCount").asLong());

        // 7/14/30 预设与默认 14 天以 asOf 的北京日期为结束日；切范围不动概览。
        JsonNode t7 = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/trend?range=7"));
        assertEquals("RANGE", t7.path("mode").asString());
        assertEquals(7, t7.path("presetDays").asInt());
        assertEquals("2026-12-24", t7.path("from").asString());
        assertEquals("2026-12-30", t7.path("to").asString());
        assertEquals(7, t7.path("items").size());
        assertEquals(2, t7.path("totalCompletedCount").asLong());
        JsonNode tDefault = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/trend"));
        assertEquals(14, tDefault.path("presetDays").asInt());
        assertEquals("2026-12-17", tDefault.path("from").asString());
        assertEquals("2026-12-30", tDefault.path("to").asString());
        assertEquals(14, tDefault.path("items").size());
        JsonNode t30 = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics/trend?range=30"));
        assertEquals(30, t30.path("presetDays").asInt());
        assertEquals("2026-12-01", t30.path("from").asString());
        assertEquals(30, t30.path("items").size());
        JsonNode overviewAfter = ok(get(ownerToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/analytics"));
        assertEquals(overviewBefore.path("activeStudentCount").asInt(), overviewAfter.path("activeStudentCount").asInt());
        assertEquals(overviewBefore.path("publishedTaskCount").asInt(), overviewAfter.path("publishedTaskCount").asInt());
        assertEquals(overviewBefore.path("requiredCompletion").path("numerator").asLong(),
                overviewAfter.path("requiredCompletion").path("numerator").asLong());
        assertEquals(overviewBefore.path("requiredCompletion").path("denominator").asLong(),
                overviewAfter.path("requiredCompletion").path("denominator").asLong());
        assertDecimal("50.0", overviewAfter.path("requiredCompletion").path("percent"));

        // 学生本人趋势只含本人当前有效完成，不含同学。
        JsonNode s2Trend = ok(get(s2Token, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId
                + "/analytics/me/trend?from=2026-12-27&to=2026-12-30"));
        assertEquals("LIVE", s2Trend.path("meta").path("source").asString());
        assertTrendDay(s2Trend, "2026-12-28", 0);
        assertTrendDay(s2Trend, "2026-12-29", 1);
        assertTrendDay(s2Trend, "2026-12-30", 0);
        assertEquals(1, s2Trend.path("totalCompletedCount").asLong());
        JsonNode s1Trend = ok(get(s1Token, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId
                + "/analytics/me/trend?from=2026-12-27&to=2026-12-30"));
        assertTrendDay(s1Trend, "2026-12-28", 0);
        assertTrendDay(s1Trend, "2026-12-29", 0);
        assertTrendDay(s1Trend, "2026-12-30", 1);
        assertEquals(1, s1Trend.path("totalCompletedCount").asLong());

        // 参数校验：非法 range、混用、缺失成对、非法日期、倒序、超过 366 天均 400。
        List<String> invalidQueries = List.of(
                "?range=15",
                "?range=7&from=2026-12-27",
                "?from=2026-12-27",
                "?to=2026-12-30",
                "?from=2026-13-01&to=2026-12-30",
                "?from=2026-12-30&to=2026-12-27",
                "?from=2026-01-01&to=2027-01-02",
                "?range=abc");
        for (String query : invalidQueries) {
            expectCode(get(ownerToken, WEB_ORIGIN,
                    "/api/web/courses/" + courseId + "/analytics/trend" + query), 400);
            expectCode(get(s1Token, MOBILE_ORIGIN,
                    "/api/mobile/courses/" + courseId + "/analytics/me/trend" + query), 400);
        }

        // 归档快照趋势以快照 asOf 的北京日期为锚，几个月后打开也不会空白。
        expectCode(postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                "{\"version\":1}"), 0);
        String snapshotId = queryString(
                "SELECT id::text FROM course_analytics_snapshot WHERE course_id = " + courseId);
        FIXED_NOW = Instant.parse("2027-03-01T00:00:00Z");
        JsonNode archivedTeacherTrend = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/trend"));
        assertEquals("ARCHIVE", archivedTeacherTrend.path("meta").path("source").asString());
        assertEquals(snapshotId, archivedTeacherTrend.path("meta").path("snapshotId").asString());
        assertEquals("2026-12-17", archivedTeacherTrend.path("from").asString());
        assertEquals("2026-12-30", archivedTeacherTrend.path("to").asString());
        assertTrendDay(archivedTeacherTrend, "2026-12-29", 1);
        assertTrendDay(archivedTeacherTrend, "2026-12-30", 1);
        assertEquals(2, archivedTeacherTrend.path("totalCompletedCount").asLong());
        JsonNode archivedStudentTrend = ok(get(s2Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/me/trend"));
        assertEquals("ARCHIVE", archivedStudentTrend.path("meta").path("source").asString());
        assertEquals(snapshotId, archivedStudentTrend.path("meta").path("snapshotId").asString());
        assertEquals("2026-12-17", archivedStudentTrend.path("from").asString());
        assertEquals("2026-12-30", archivedStudentTrend.path("to").asString());
        assertTrendDay(archivedStudentTrend, "2026-12-29", 1);
        assertEquals(1, archivedStudentTrend.path("totalCompletedCount").asLong());

        // 归档时不在统计学生中、归档后才加入的成员不伪造零值，返回 200601。
        long s3 = insertUser("s_f09_3", "归档后学生", "student", "ENABLED", "student");
        addMember(courseId, s3, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        String s3Token = loginMobile("s_f09_3");
        expectCode(get(s3Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/me/trend"), 200601);
        expectCode(get(s3Token, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/me"), 200601);
    }

    @Test
    void t11ArchivedSnapshotTrendExportRemainReadableByHandoverRecipient() throws Exception {
        long ownerId = insertUser("t_t11ho_owner", "交接待接教师", "teacher", "ENABLED", "teacher");
        long targetId = insertUser("t_t11ho_target", "交接待接目标", "teacher", "ENABLED", "teacher");
        insertUser("admin_t11ho", "交接管理员", "admin", "ENABLED", "admin");
        long s1 = insertUser("s_t11ho_1", "交接学生", "student", "ENABLED", "student");
        long courseId = createCourse(ownerId, "交接快照课程", "ONGOING");
        addMember(courseId, s1, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        long task = createTask(courseId, "交接冻结任务", "REQUIRED", DUE, "PUBLISHED", ownerId);
        assign(courseId, task, s1, true);
        complete(courseId, task, s1, LAST_ON_TIME);

        String ownerToken = loginWeb("t_t11ho_owner");
        JsonNode archived = expectCode(postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                "{\"version\":1}"), 0).path("data");
        assertEquals("ARCHIVED", archived.path("status").asString());
        String snapshotId = queryString(
                "SELECT id::text FROM course_analytics_snapshot WHERE course_id = " + courseId);

        // 负责人停用后由独立管理员接管；接管教师成为归档课程的新负责人，可读取冻结快照、趋势并导出。
        exec("UPDATE sys_user SET status = 'DISABLED' WHERE id = " + ownerId);
        String adminToken = loginWeb("admin_t11ho");
        JsonNode handover = expectCode(postJson("/api/web/system/course-handovers/" + courseId + "/transfer",
                adminToken, null, "{\"targetUserId\":\"" + targetId + "\",\"version\":"
                        + archived.path("version").asInt() + ",\"reason\":\"负责人停用后的异常交接验收\"}"), 0)
                .path("data");
        assertEquals("ARCHIVED", handover.path("status").asString());
        assertEquals(String.valueOf(targetId), queryString(
                "SELECT owner_user_id::text FROM course WHERE id = " + courseId));

        String targetToken = loginWeb("t_t11ho_target");
        JsonNode snapshots = ok(get(targetToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/snapshots"));
        assertEquals(snapshotId, snapshots.path("defaultSnapshotId").asString());
        JsonNode overview = ok(get(targetToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics"));
        assertEquals("ARCHIVE", overview.path("meta").path("source").asString());
        assertEquals(snapshotId, overview.path("meta").path("snapshotId").asString());
        assertRatio(overview.path("requiredCompletion"), 1, 1, "100.0");
        JsonNode tasks = ok(get(targetToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/tasks"));
        assertEquals("交接冻结任务", findByTaskId(tasks.path("items"), task).path("title").asString());

        JsonNode trend = ok(get(targetToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/trend"));
        assertEquals("ARCHIVE", trend.path("meta").path("source").asString());
        assertEquals(snapshotId, trend.path("meta").path("snapshotId").asString());
        assertTrendDay(trend, "2026-12-28", 1);
        assertEquals(1, trend.path("totalCompletedCount").asLong());

        HttpResponse<byte[]> exported = postExportBytes("/api/web/courses/" + courseId + "/analytics/export",
                targetToken, WEB_ORIGIN, "{\"confirmed\":true}");
        assertEquals(200, exported.statusCode());
        assertXlsxHeaders(exported, "course-analytics-" + courseId + "-snapshot-" + snapshotId + ".xlsx");
        List<SheetData> sheets = readSheets(exported.body());
        assertEquals("归档快照（ARCHIVE）", overviewMap(sheets.get(0).rows()).get("数据来源"));
        assertNotNull(findTaskRow(sheets.get(2).rows(), "交接冻结任务"));
        JsonNode detail = latestExportAuditDetail();
        assertEquals("ARCHIVE", detail.path("source").asString());
        assertEquals(snapshotId, detail.path("snapshotId").asString());
        assertEquals(String.valueOf(targetId), queryString(
                "SELECT actor_user_id::text FROM sys_audit_log WHERE event_type = 'COURSE_ANALYTICS_EXPORTED'"
                        + " ORDER BY id DESC LIMIT 1"));
    }

    @Test
    void t11CorruptedSnapshotFailsClosedWith503AcrossReadsTrendMobileAndExport() throws Exception {
        ExportSeed seed = seedExportCourse("corrupt", "0020231002");
        long courseId = seed.courseId();
        String ownerToken = seed.ownerToken();
        String studentToken = loginMobile("0020231002");
        expectCode(postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                "{\"version\":1}"), 0);
        String snapshotId = queryString(
                "SELECT id::text FROM course_analytics_snapshot WHERE course_id = " + courseId);
        long exportAuditBefore = exportAuditCount();

        exec("DROP TRIGGER trg_course_analytics_snapshot_immutable ON course_analytics_snapshot");
        try {
            exec("UPDATE course_analytics_snapshot SET summary = '{\"courseStatus\": {\"bad\": 1}}'::jsonb WHERE id = "
                    + snapshotId);

            HttpResponse<String> overview = get(ownerToken, WEB_ORIGIN,
                    "/api/web/courses/" + courseId + "/analytics");
            assertEquals(503, overview.statusCode(), overview.body());
            assertEquals(503, objectMapper.readTree(overview.body()).path("code").asInt(), overview.body());

            HttpResponse<String> teacherTrend = get(ownerToken, WEB_ORIGIN,
                    "/api/web/courses/" + courseId + "/analytics/trend");
            assertEquals(503, teacherTrend.statusCode(), teacherTrend.body());
            assertEquals(503, objectMapper.readTree(teacherTrend.body()).path("code").asInt(), teacherTrend.body());

            HttpResponse<String> mobile = get(studentToken, MOBILE_ORIGIN,
                    "/api/mobile/courses/" + courseId + "/analytics/me");
            assertEquals(503, mobile.statusCode(), mobile.body());
            assertEquals(503, objectMapper.readTree(mobile.body()).path("code").asInt(), mobile.body());

            HttpResponse<String> mobileTrend = get(studentToken, MOBILE_ORIGIN,
                    "/api/mobile/courses/" + courseId + "/analytics/me/trend");
            assertEquals(503, mobileTrend.statusCode(), mobileTrend.body());
            assertEquals(503, objectMapper.readTree(mobileTrend.body()).path("code").asInt(), mobileTrend.body());

            HttpResponse<byte[]> exported = postExportBytes(
                    "/api/web/courses/" + courseId + "/analytics/export",
                    ownerToken, WEB_ORIGIN, "{\"confirmed\":true}");
            assertNoFileResponse(exported, 503);
            assertEquals(exportAuditBefore, exportAuditCount());
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_course_analytics_snapshot_immutable ON course_analytics_snapshot");
            exec("CREATE TRIGGER trg_course_analytics_snapshot_immutable "
                    + "BEFORE UPDATE OR DELETE ON course_analytics_snapshot "
                    + "FOR EACH ROW EXECUTE FUNCTION reject_course_analytics_snapshot_mutation()");
        }
    }

    @Test
    void f10AttentionEvaluatesFourRulesAtBoundariesFrozenSnapshotsAndWritesNothing() throws Exception {
        long ownerId = insertUser("t_f10", "关注教师", "teacher", "ENABLED", "teacher");
        long sOverdue = insertUser("s_f10_a_overdue", "逾期三项", "student", "ENABLED", "student");
        long sBoundary = insertUser("s_f10_b_boundary", "边界七天", "student", "ENABLED", "student");
        long sRecent = insertUser("s_f10_c_recent", "最近查看", "student", "ENABLED", "student");
        long sSixty = insertUser("s_f10_d_sixty", "恰六十", "student", "ENABLED", "student");
        long sLow = insertUser("s_f10_e_low", "低于六十", "student", "ENABLED", "student");
        long sOptional = insertUser("s_f10_f_optional", "仅选做", "student", "ENABLED", "student");
        long courseId = createCourse(ownerId, "F10关注课程", "ONGOING");
        for (long sid : List.of(sOverdue, sBoundary, sRecent, sSixty, sLow, sOptional)) {
            addMember(courseId, sid, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        }
        long[] required = new long[5];
        for (int i = 0; i < required.length; i++) {
            required[i] = createTask(courseId, "必做任务" + (i + 1), "REQUIRED", DUE, "PUBLISHED", ownerId);
        }
        long futureTask = createTask(courseId, "未来必做任务", "REQUIRED", FUTURE_DUE, "PUBLISHED", ownerId);
        long optionalDueTask = createTask(courseId, "逾期选做任务", "OPTIONAL", DUE, "PUBLISHED", ownerId);

        // 默认所有学生入课/分配时间晚于 asOf-7d，避免意外触发长期未查看。
        for (long sid : List.of(sOverdue, sBoundary, sRecent, sSixty, sLow, sOptional)) {
            exec("UPDATE course_member SET joined_at = TIMESTAMP '2026-12-22 00:00:00' WHERE course_id = "
                    + courseId + " AND user_id = " + sid);
        }
        for (long sid : List.of(sBoundary, sRecent)) {
            exec("UPDATE course_member SET joined_at = TIMESTAMP '2026-12-21 16:00:00' WHERE course_id = "
                    + courseId + " AND user_id = " + sid);
        }
        LocalDateTime completedBeforeDue = LocalDateTime.of(2026, 12, 27, 10, 0, 0);

        // sOverdue：3 项逾期未完成必做 -> OVERDUE_REQUIRED + MULTIPLE_OVERDUE_REQUIRED。
        for (int i = 0; i < 3; i++) {
            assign(courseId, required[i], sOverdue, true);
        }
        // sBoundary：恰满 7 天未查看的待完成必做；额外逾期选做不计入。
        assign(courseId, futureTask, sBoundary, true);
        assign(courseId, optionalDueTask, sBoundary, false);
        // sRecent：查看时间比 7 天边界晚 1 秒，不触发长期未查看。
        assign(courseId, futureTask, sRecent, true);
        progressViewed(courseId, futureTask, sRecent, LocalDateTime.of(2026, 12, 21, 16, 0, 1));
        // sSixty：5 项到期必做完成 3 项，恰 60% 不触发完成率偏低；2 项逾期只触发单条。
        for (long taskId : required) {
            assign(courseId, taskId, sSixty, true);
        }
        for (int i = 0; i < 3; i++) {
            complete(courseId, required[i], sSixty, completedBeforeDue);
        }
        // sLow：5 项到期必做完成 2 项 = 40% < 60%，且 3 项逾期。
        for (long taskId : required) {
            assign(courseId, taskId, sLow, true);
        }
        for (int i = 0; i < 2; i++) {
            complete(courseId, required[i], sLow, completedBeforeDue);
        }
        // sOptional：仅逾期选做，不进入名单。
        assign(courseId, optionalDueTask, sOptional, false);

        exec("UPDATE course_task_assignment SET assigned_at = TIMESTAMP '2026-12-22 00:00:00' WHERE course_id = "
                + courseId);
        for (long sid : List.of(sBoundary, sRecent)) {
            exec("UPDATE course_task_assignment SET assigned_at = TIMESTAMP '2026-12-21 16:00:00' WHERE course_id = "
                    + courseId + " AND student_id = " + sid);
        }

        String ownerToken = loginWeb("t_f10");
        long auditBefore = countAllAudit();
        long progressEventsBefore = countTable("course_task_progress_event");
        long snapshotsBefore = countTable("course_analytics_snapshot");
        long progressRowsBefore = countTable("course_task_progress");
        long taskEventsBefore = countTable("course_task_event");
        JsonNode attention = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/attention"));
        assertEquals("LIVE", attention.path("meta").path("source").asString());
        assertTrue(attention.path("meta").path("snapshotId").isNull());
        assertEquals(String.valueOf(courseId), attention.path("courseId").asString());
        assertEquals("M2.4-attention-v1", attention.path("ruleVersion").asString());
        assertEquals(6, attention.path("activeStudentCount").asLong());
        JsonNode items = attention.path("items");
        assertEquals(4, items.size());
        assertEquals("s_f10_a_overdue", items.get(0).path("username").asString());
        assertEquals("s_f10_b_boundary", items.get(1).path("username").asString());
        assertEquals("s_f10_d_sixty", items.get(2).path("username").asString());
        assertEquals("s_f10_e_low", items.get(3).path("username").asString());

        JsonNode overdueItem = findByUserId(items, sOverdue);
        assertEquals(List.of("OVERDUE_REQUIRED", "MULTIPLE_OVERDUE_REQUIRED"), ruleCodes(overdueItem));
        JsonNode overdueRule = findRule(overdueItem, "OVERDUE_REQUIRED");
        assertEquals(3, overdueRule.path("overdueRequiredCount").asLong());
        assertEquals(3, overdueRule.path("relatedTasks").size());
        for (JsonNode task : overdueRule.path("relatedTasks")) {
            assertTrue(task.path("overdue").asBoolean(), task.toString());
            assertTrue(task.path("title").asString().startsWith("必做任务"), task.toString());
        }

        JsonNode boundaryItem = findByUserId(items, sBoundary);
        assertEquals(List.of("LONG_UNVIEWED_REQUIRED"), ruleCodes(boundaryItem));
        JsonNode boundaryRule = findRule(boundaryItem, "LONG_UNVIEWED_REQUIRED");
        assertEquals("2026-12-21T16:00:00Z", boundaryRule.path("joinedAt").asString());
        assertEquals("2026-12-21T16:00:00Z", boundaryRule.path("sevenDaysBeforeAsOf").asString());
        assertEquals(1, boundaryRule.path("relatedTasks").size());
        JsonNode boundaryTask = boundaryRule.path("relatedTasks").get(0);
        assertEquals(String.valueOf(futureTask), boundaryTask.path("taskId").asString());
        assertTrue(boundaryTask.path("lastViewedAt").isNull(), boundaryTask.toString());
        assertFalse(boundaryTask.path("overdue").asBoolean());
        assertNull(findByUserIdOrNull(items, sRecent));

        JsonNode sixtyItem = findByUserId(items, sSixty);
        assertEquals(List.of("OVERDUE_REQUIRED"), ruleCodes(sixtyItem));
        assertEquals(2, findRule(sixtyItem, "OVERDUE_REQUIRED").path("overdueRequiredCount").asLong());
        assertEquals(2, findRule(sixtyItem, "OVERDUE_REQUIRED").path("relatedTasks").size());

        JsonNode lowItem = findByUserId(items, sLow);
        assertEquals(List.of("OVERDUE_REQUIRED", "MULTIPLE_OVERDUE_REQUIRED", "LOW_DUE_COMPLETION"),
                ruleCodes(lowItem));
        JsonNode lowRule = findRule(lowItem, "LOW_DUE_COMPLETION");
        assertEquals(5, lowRule.path("dueRequiredDenominator").asLong());
        assertEquals(2, lowRule.path("dueCompletedCount").asLong());
        assertDecimal("40.0", lowRule.path("dueCompletion").path("percent"));
        assertEquals(3, lowRule.path("relatedTasks").size());
        assertNull(findByUserIdOrNull(items, sOptional));

        String rawAttention = attention.toString();
        for (String forbidden : List.of("risk", "score", "ability", "attitude", "风险", "态度")) {
            assertFalse(rawAttention.contains(forbidden), "不得出现评价性字段/措辞: " + forbidden);
        }

        // 计算只读：不生成审计、教学事件、进度、通知或快照。
        assertEquals(auditBefore, countAllAudit());
        assertEquals(progressEventsBefore, countTable("course_task_progress_event"));
        assertEquals(snapshotsBefore, countTable("course_analytics_snapshot"));
        assertEquals(progressRowsBefore, countTable("course_task_progress"));
        assertEquals(taskEventsBefore, countTable("course_task_event"));

        // 不提供 Mobile 待关注接口。
        String studentToken = loginMobile("s_f10_b_boundary");
        HttpResponse<String> mobileAttention = get(studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/analytics/attention");
        if (mobileAttention.statusCode() == 200) {
            assertEquals(true, objectMapper.readTree(mobileAttention.body()).path("code").asInt() != 0,
                    mobileAttention.body());
            assertFalse(mobileAttention.body().contains("LONG_UNVIEWED_REQUIRED"));
        } else {
            assertTrue(mobileAttention.statusCode() == 404 || mobileAttention.statusCode() == 405,
                    mobileAttention.body());
        }

        // 跨课快照按资源不匹配 403 并记拒绝审计。
        long otherTeacher = insertUser("t_f10_other", "他课教师", "teacher", "ENABLED", "teacher");
        long otherCourse = createCourse(otherTeacher, "他课关注课程", "ONGOING");
        String otherToken = loginWeb("t_f10_other");
        expectCode(postJson("/api/web/courses/" + otherCourse + "/archive", otherToken, null,
                "{\"version\":1}"), 0);
        String otherSnapshotId = queryString(
                "SELECT id::text FROM course_analytics_snapshot WHERE course_id = " + otherCourse);
        int deniedBefore = countAccessDenied(ownerId, courseId);
        HttpResponse<String> cross = get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/attention?snapshotId=" + otherSnapshotId);
        assertEquals(403, cross.statusCode(), cross.body());
        assertEquals(deniedBefore + 1, countAccessDenied(ownerId, courseId));

        // 归档后按快照事实出名单，不随当前数据修改而变化。
        expectCode(postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                "{\"version\":1}"), 0);
        String snapshotId = queryString(
                "SELECT id::text FROM course_analytics_snapshot WHERE course_id = " + courseId);
        exec("UPDATE course_task SET title = '归档后改名任务' WHERE id = " + required[0]);
        exec("UPDATE sys_user SET real_name = '归档后改名' WHERE id = " + sSixty);
        complete(courseId, required[3], sSixty, completedBeforeDue);
        complete(courseId, required[4], sSixty, completedBeforeDue);
        JsonNode archived = ok(get(ownerToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/analytics/attention"));
        assertEquals("ARCHIVE", archived.path("meta").path("source").asString());
        assertEquals(snapshotId, archived.path("meta").path("snapshotId").asString());
        assertEquals(6, archived.path("activeStudentCount").asLong());
        assertEquals(4, archived.path("items").size());
        JsonNode archivedSixty = findByUserId(archived.path("items"), sSixty);
        assertEquals("恰六十", archivedSixty.path("realName").asString());
        assertEquals(List.of("OVERDUE_REQUIRED"), ruleCodes(archivedSixty));
        assertEquals(2, findRule(archivedSixty, "OVERDUE_REQUIRED").path("overdueRequiredCount").asLong());
        assertEquals(2, findRule(archivedSixty, "OVERDUE_REQUIRED").path("relatedTasks").size());
        assertTrue(findRule(findByUserId(archived.path("items"), sOverdue), "OVERDUE_REQUIRED")
                .path("relatedTasks").toString().contains("必做任务1"));
        assertFalse(findRule(findByUserId(archived.path("items"), sOverdue), "OVERDUE_REQUIRED")
                .path("relatedTasks").toString().contains("归档后改名任务"));
    }

    @Test
    void f11ExportRequiresStrictBodyAndPermissionsExportsSafeWorkbookAndAuditsBeforeResponse() throws Exception {
        ExportSeed seed = seedExportCourse("f11a", "0020231001");
        long courseId = seed.courseId();
        String ownerToken = seed.ownerToken();

        createRoleWithPermissions("analytics_query_only_" + TEST_ID, "course:analytics:query");
        createRoleWithPermissions("analytics_export_only_" + TEST_ID, "course:analytics:export");
        long queryOnlyId = insertUser("t_f11a_query", "仅查询教师", "teacher", "ENABLED",
                "analytics_query_only_" + TEST_ID);
        long exportOnlyId = insertUser("t_f11a_export_only", "仅导出教师", "teacher", "ENABLED",
                "analytics_export_only_" + TEST_ID);
        addMember(courseId, queryOnlyId, "TEACHER", "ACTIVE", "TEACHER_ADD");
        addMember(courseId, exportOnlyId, "TEACHER", "ACTIVE", "TEACHER_ADD");
        long adminId = insertUser("admin_f11a", "独立管理员", "admin", "ENABLED", "admin");
        long outsiderTeacher = insertUser("t_f11a_outsider", "非成员教师", "teacher", "ENABLED", "teacher");

        String exportPath = "/api/web/courses/" + courseId + "/analytics/export";
        String validBody = "{\"confirmed\":true}";

        // 1. 严格请求体：缺确认、非布尔确认、未知字段、非法 snapshotId 全部 400，无文件/头/审计。
        long auditBeforeBadBodies = countAllAudit();
        long snapshotBeforeBadBodies = countTable("course_analytics_snapshot");
        List<String> badBodies = List.of(
                "",
                "{}",
                "{\"confirmed\":false}",
                "{\"confirmed\":\"true\"}",
                "{\"confirmed\":1}",
                "{\"confirmed\":null}",
                "{\"confirmed\":true,\"extra\":1}",
                "{\"confirmed\":true,\"studentId\":\"1\"}",
                "{\"confirmed\":true,\"snapshotId\":1}",
                "{\"confirmed\":true,\"snapshotId\":true}",
                "{\"confirmed\":true,\"snapshotId\":{}}",
                "{\"confirmed\":true,\"snapshotId\":[]}",
                "{\"confirmed\":true,\"snapshotId\":\"0\"}",
                "{\"confirmed\":true,\"snapshotId\":\"-1\"}",
                "{\"confirmed\":true,\"snapshotId\":\"001\"}",
                "{\"confirmed\":true,\"snapshotId\":\"\"}",
                "{\"confirmed\":true,\"snapshotId\":\"abc\"}",
                "{\"confirmed\":true,\"snapshotId\":\"999999999999999999999999\"}");
        for (String badBody : badBodies) {
            HttpResponse<byte[]> bad = postExportBytes(exportPath, ownerToken, WEB_ORIGIN, badBody);
            assertJsonErrorNoFile(bad, 200, 400);
        }
        assertEquals(auditBeforeBadBodies, countAllAudit());
        assertEquals(snapshotBeforeBadBodies, countTable("course_analytics_snapshot"));
        assertEquals(0, exportAuditCount());

        // 2. 权限组合：缺 export、缺 query、管理员、学生、非成员教师、跨课批次均拒绝且不泄内容。
        String queryOnlyToken = loginWeb("t_f11a_query");
        String exportOnlyToken = loginWeb("t_f11a_export_only");
        String adminToken = loginWeb("admin_f11a");
        String studentToken = loginMobile("0020231001");
        String outsiderToken = loginWeb("t_f11a_outsider");
        assertNoFileResponse(postExportBytes(exportPath, queryOnlyToken, WEB_ORIGIN, validBody), 403);
        assertNoFileResponse(postExportBytes(exportPath, exportOnlyToken, WEB_ORIGIN, validBody), 403);
        assertNoFileResponse(postExportBytes(exportPath, adminToken, WEB_ORIGIN, validBody), 403);
        assertNoFileResponse(postExportBytes(exportPath, studentToken, MOBILE_ORIGIN, validBody), 403);
        int outsiderDeniedBefore = countAccessDenied(outsiderTeacher, courseId);
        assertNoFileResponse(postExportBytes(exportPath, outsiderToken, WEB_ORIGIN, validBody), 403);
        assertEquals(outsiderDeniedBefore + 1, countAccessDenied(outsiderTeacher, courseId));

        long otherTeacher = insertUser("t_f11a_other", "他课教师", "teacher", "ENABLED", "teacher");
        long otherCourse = createCourse(otherTeacher, "F11他课", "ONGOING");
        String otherToken = loginWeb("t_f11a_other");
        expectCode(postJson("/api/web/courses/" + otherCourse + "/archive", otherToken, null,
                "{\"version\":1}"), 0);
        String otherSnapshotId = queryString(
                "SELECT id::text FROM course_analytics_snapshot WHERE course_id = " + otherCourse);
        int ownerDeniedBefore = countAccessDenied(seed.ownerId(), courseId);
        HttpResponse<byte[]> cross = postExportBytes(exportPath, ownerToken, WEB_ORIGIN,
                "{\"confirmed\":true,\"snapshotId\":\"" + otherSnapshotId + "\"}");
        assertNoFileResponse(cross, 403);
        assertEquals(ownerDeniedBefore + 1, countAccessDenied(seed.ownerId(), courseId));
        assertEquals(0, exportAuditCount());

        // 3. 成功实时导出：四表工作簿、前导零/文本中和/无公式、审计先成功再交付。
        long auditBeforeSuccess = countAllAudit();
        long eventsBeforeSuccess = countTable("course_task_progress_event");
        long snapshotsBeforeSuccess = countTable("course_analytics_snapshot");
        long progressBeforeSuccess = countTable("course_task_progress");
        HttpResponse<byte[]> live = postExportBytes(exportPath, ownerToken, WEB_ORIGIN, validBody);
        assertEquals(200, live.statusCode());
        assertXlsxHeaders(live, "course-analytics-" + courseId + "-live.xlsx");
        assertTrue(live.body().length > 4);
        assertTrue(new String(live.body(), 0, 2, StandardCharsets.US_ASCII).equals("PK"));
        assertEquals(String.valueOf(live.body().length),
                live.headers().firstValue("Content-Length").orElse(""));
        assertFalse(live.headers().firstValue("Content-Disposition").orElse("").contains(".."));

        List<SheetData> sheets = readSheets(live.body());
        assertEquals(List.of("课程概览", "学生学习进度", "教学任务分析", "知识点分析"),
                sheets.stream().map(SheetData::name).toList());
        assertEquals(30, sheets.get(0).rows().size());
        Map<String, String> overview = overviewMap(sheets.get(0).rows());
        assertEquals(String.valueOf(courseId), overview.get("课程ID"));
        assertEquals("F11导出课程-f11a", overview.get("课程名称"));
        assertEquals("'@班级", overview.get("教学班"));
        assertEquals("实时数据（LIVE）", overview.get("数据来源"));
        assertEquals("M2.4-v1", overview.get("指标版本"));
        assertTrue(overview.get("快照ID").isEmpty());
        assertTrue(overview.get("口径说明").contains("比率分母为 0 时留空"));

        List<Row> studentRows = sheets.get(1).rows();
        assertEquals(List.of("学号", "姓名", "班级", "应完成数", "已完成数", "逾期数"),
                headerTexts(studentRows.get(0), 6));
        assertEquals(3, studentRows.size());
        Row firstStudent = studentRows.get(1);
        assertEquals(CellType.STRING, firstStudent.getCell(0).getType());
        assertEquals("0020231001", firstStudent.getCell(0).getText());
        assertEquals("'=1+1", firstStudent.getCell(1).getText());
        assertEquals("'@班级", firstStudent.getCell(2).getText());
        assertNumberCell("1", firstStudent.getCell(3));
        assertNumberCell("1", firstStudent.getCell(4));
        assertNumberCell("0", firstStudent.getCell(5));
        Row secondStudent = studentRows.get(2);
        assertEquals("s_f11a_2", secondStudent.getCell(0).getText());
        assertEquals("'@学生二", secondStudent.getCell(1).getText());
        assertEquals("二班", secondStudent.getCell(2).getText());
        assertNumberCell("0", secondStudent.getCell(3));

        List<Row> taskRows = sheets.get(2).rows();
        Row requiredRow = null;
        Row optionalRow = null;
        for (Row row : taskRows.subList(1, taskRows.size())) {
            if ("'+危险任务".equals(row.getCell(0).getText())) {
                requiredRow = row;
            } else if ("'-选做任务".equals(row.getCell(0).getText())) {
                optionalRow = row;
            }
        }
        assertNotNull(requiredRow, "缺少必做任务行");
        assertNotNull(optionalRow, "缺少选做任务行");
        assertEquals("REQUIRED", requiredRow.getCell(2).getText());
        assertEquals("OPTIONAL", optionalRow.getCell(2).getText());
        List<Row> knowledgeRows = sheets.get(3).rows();
        assertEquals(2, knowledgeRows.size());
        assertEquals(List.of("知识点完整路径", "关联必做任务数", "关联选做任务数", "任务完成率(%)"),
                headerTexts(knowledgeRows.get(0), 4));
        assertEquals("'=危险知识点", knowledgeRows.get(1).getCell(0).getText());
        assertNumberCell("1", knowledgeRows.get(1).getCell(1));
        assertNumberCell("0", knowledgeRows.get(1).getCell(2));
        assertNumberCell("100.0", knowledgeRows.get(1).getCell(3));
        assertNoWorkbookFormulas(live.body());

        assertEquals(auditBeforeSuccess + 1, countAllAudit());
        assertEquals(eventsBeforeSuccess, countTable("course_task_progress_event"));
        assertEquals(snapshotsBeforeSuccess, countTable("course_analytics_snapshot"));
        assertEquals(progressBeforeSuccess, countTable("course_task_progress"));
        assertEquals(1, exportAuditCount());
        assertEquals(seed.ownerId(), Long.parseLong(queryString(
                "SELECT actor_user_id::text FROM sys_audit_log WHERE event_type = 'COURSE_ANALYTICS_EXPORTED'"
                        + " ORDER BY id DESC LIMIT 1")));
        JsonNode detail = latestExportAuditDetail();
        assertEquals(String.valueOf(courseId), detail.path("courseId").asString());
        assertEquals("EXPORT_COURSE_ANALYTICS", detail.path("action").asString());
        assertEquals("LIVE", detail.path("source").asString());
        assertTrue(detail.path("snapshotId").isMissingNode() || detail.path("snapshotId").isNull());
        assertTrue(detail.path("sequenceNo").isMissingNode() || detail.path("sequenceNo").isNull());
        assertEquals("M2.4-v1", detail.path("metricVersion").asString());
        assertEquals("OVERVIEW,STUDENT_PROGRESS,TASK_ANALYSIS,KNOWLEDGE_POINTS",
                detail.path("scope").asString());
        assertEquals(29, detail.path("overviewRowCount").asInt());
        assertEquals(2, detail.path("studentRowCount").asInt());
        assertEquals(2, detail.path("taskRowCount").asInt());
        assertEquals(1, detail.path("knowledgeRowCount").asInt());
        String auditDetailText = detail.toString();
        for (String forbidden : List.of("0020231001", "1+1", "危险", "学生二")) {
            assertFalse(auditDetailText.contains(forbidden), "审计不得记录表格内容: " + forbidden);
        }
        assertNotNull(adminId);
    }

    @Test
    void f11ExportUsesSnapshotAfterArchiveLiveAfterRestoreAndDeliversNoFileOnFailure() throws Exception {
        ExportSeed seed = seedExportCourse("f11b", "0020231001");
        long courseId = seed.courseId();
        String ownerToken = seed.ownerToken();
        String exportPath = "/api/web/courses/" + courseId + "/analytics/export";

        expectCode(postJson("/api/web/courses/" + courseId + "/archive", ownerToken, null,
                "{\"version\":1}"), 0);
        String snapshotId = queryString(
                "SELECT id::text FROM course_analytics_snapshot WHERE course_id = " + courseId);
        exec("UPDATE course_task SET title = '归档后改名任务' WHERE id = " + seed.requiredTask());
        exec("UPDATE course_task_progress SET completed = FALSE, completed_at = NULL WHERE course_id = " + courseId
                + " AND task_id = " + seed.requiredTask() + " AND student_id = " + seed.s1());
        assertEquals(0, countWhere("SELECT COUNT(*) FROM course_task_progress WHERE course_id = " + courseId
                + " AND task_id = " + seed.requiredTask() + " AND student_id = " + seed.s1()
                + " AND completed = TRUE"));

        // 归档默认导出冻结快照，不受当前表修改影响。
        HttpResponse<byte[]> archived = postExportBytes(exportPath, ownerToken, WEB_ORIGIN,
                "{\"confirmed\":true}");
        assertEquals(200, archived.statusCode());
        assertXlsxHeaders(archived, "course-analytics-" + courseId + "-snapshot-" + snapshotId + ".xlsx");
        List<SheetData> archivedSheets = readSheets(archived.body());
        assertEquals("归档快照（ARCHIVE）", overviewMap(archivedSheets.get(0).rows()).get("数据来源"));
        assertEquals(snapshotId, overviewMap(archivedSheets.get(0).rows()).get("快照ID"));
        assertEquals("1", overviewMap(archivedSheets.get(0).rows()).get("批次序号"));
        assertNumberCell("1", archivedSheets.get(1).rows().get(1).getCell(4));
        assertEquals("'+危险任务", findTaskRow(archivedSheets.get(2).rows(), "'+危险任务").getCell(0).getText());
        JsonNode archivedAudit = latestExportAuditDetail();
        assertEquals("ARCHIVE", archivedAudit.path("source").asString());
        assertEquals(snapshotId, archivedAudit.path("snapshotId").asString());
        assertEquals(1, archivedAudit.path("sequenceNo").asInt());
        assertEquals(1, exportAuditCount());

        // 恢复后默认导出实时；旧快照仍可显式指定。
        long courseVersion = Long.parseLong(queryString("SELECT version::text FROM course WHERE id = " + courseId));
        expectCode(postJson("/api/web/courses/" + courseId + "/restore", ownerToken, null,
                "{\"version\":" + courseVersion + "}"), 0);
        HttpResponse<byte[]> live = postExportBytes(exportPath, ownerToken, WEB_ORIGIN,
                "{\"confirmed\":true}");
        assertEquals(200, live.statusCode());
        assertXlsxHeaders(live, "course-analytics-" + courseId + "-live.xlsx");
        List<SheetData> liveSheets = readSheets(live.body());
        assertEquals("实时数据（LIVE）", overviewMap(liveSheets.get(0).rows()).get("数据来源"));
        assertNumberCell("0", liveSheets.get(1).rows().get(1).getCell(4));
        assertNotNull(findTaskRow(liveSheets.get(2).rows(), "归档后改名任务"));
        JsonNode liveAudit = latestExportAuditDetail();
        assertEquals("LIVE", liveAudit.path("source").asString());
        assertTrue(liveAudit.path("snapshotId").isMissingNode() || liveAudit.path("snapshotId").isNull());

        HttpResponse<byte[]> explicit = postExportBytes(exportPath, ownerToken, WEB_ORIGIN,
                "{\"confirmed\":true,\"snapshotId\":\"" + snapshotId + "\"}");
        assertEquals(200, explicit.statusCode());
        assertXlsxHeaders(explicit, "course-analytics-" + courseId + "-snapshot-" + snapshotId + ".xlsx");
        List<SheetData> explicitSheets = readSheets(explicit.body());
        assertEquals("归档快照（ARCHIVE）", overviewMap(explicitSheets.get(0).rows()).get("数据来源"));
        assertNumberCell("1", explicitSheets.get(1).rows().get(1).getCell(4));
        assertNotNull(findTaskRow(explicitSheets.get(2).rows(), "'+危险任务"));
        assertEquals(3, exportAuditCount());

        // 生成失败：返回 JSON 错误，不交付文件、不写导出审计、不改变业务事实。
        long auditBeforeGenFail = countAllAudit();
        long eventsBeforeGenFail = countTable("course_task_progress_event");
        long snapshotsBeforeGenFail = countTable("course_analytics_snapshot");
        long progressBeforeGenFail = countTable("course_task_progress");
        FAIL_WORKBOOK_GENERATION = true;
        try {
            HttpResponse<byte[]> genFailed = postExportBytes(exportPath, ownerToken, WEB_ORIGIN,
                    "{\"confirmed\":true}");
            assertJsonErrorNoFile(genFailed, 200, 500);
        } finally {
            FAIL_WORKBOOK_GENERATION = false;
        }
        assertEquals(auditBeforeGenFail, countAllAudit());
        assertEquals(eventsBeforeGenFail, countTable("course_task_progress_event"));
        assertEquals(snapshotsBeforeGenFail, countTable("course_analytics_snapshot"));
        assertEquals(progressBeforeGenFail, countTable("course_task_progress"));
        assertEquals(3, exportAuditCount());

        // 审计写入失败：独立事务失败回滚，控制器返回 JSON 503，无 XLSX 头/字节、无审计残留。
        long auditBeforeAuditFail = countAllAudit();
        long eventsBeforeAuditFail = countTable("course_task_progress_event");
        long snapshotsBeforeAuditFail = countTable("course_analytics_snapshot");
        long progressBeforeAuditFail = countTable("course_task_progress");
        exec("""
                CREATE OR REPLACE FUNCTION fail_course_analytics_export_audit() RETURNS trigger AS $$
                BEGIN
                    IF NEW.event_type = 'COURSE_ANALYTICS_EXPORTED' THEN
                        RAISE EXCEPTION 'injected export audit failure';
                    END IF;
                    RETURN NEW;
                END;
                $$ LANGUAGE plpgsql
                """);
        exec("CREATE TRIGGER trg_fail_course_analytics_export_audit BEFORE INSERT ON sys_audit_log "
                + "FOR EACH ROW EXECUTE FUNCTION fail_course_analytics_export_audit()");
        try {
            HttpResponse<byte[]> auditFailed = postExportBytes(exportPath, ownerToken, WEB_ORIGIN,
                    "{\"confirmed\":true}");
            assertJsonErrorNoFile(auditFailed, 503, 503);
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_fail_course_analytics_export_audit ON sys_audit_log");
            exec("DROP FUNCTION IF EXISTS fail_course_analytics_export_audit()");
        }
        assertEquals(auditBeforeAuditFail, countAllAudit());
        assertEquals(eventsBeforeAuditFail, countTable("course_task_progress_event"));
        assertEquals(snapshotsBeforeAuditFail, countTable("course_analytics_snapshot"));
        assertEquals(progressBeforeAuditFail, countTable("course_task_progress"));
        assertEquals(3, exportAuditCount());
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

    private JsonNode latestAccessDeniedDetail(long actorUserId, long courseId, String action) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT detail::text FROM sys_audit_log
                     WHERE event_type = 'COURSE_ACCESS_DENIED'
                       AND actor_user_id = ?
                       AND detail ->> 'courseId' = ?
                       AND detail ->> 'action' = ?
                     ORDER BY id DESC LIMIT 1
                     """)) {
            ps.setLong(1, actorUserId);
            ps.setString(2, String.valueOf(courseId));
            ps.setString(3, action);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "missing COURSE_ACCESS_DENIED audit detail");
                return objectMapper.readTree(rs.getString(1));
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

    private long exportAuditCount() throws Exception {
        return countWhere("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_ANALYTICS_EXPORTED'");
    }

    private JsonNode latestExportAuditDetail() throws Exception {
        String detail = queryString("SELECT detail::text FROM sys_audit_log "
                + "WHERE event_type = 'COURSE_ANALYTICS_EXPORTED' ORDER BY id DESC LIMIT 1");
        return objectMapper.readTree(detail);
    }

    private void createRoleWithPermissions(String roleCode, String... permissionCodes) throws Exception {
        exec("INSERT INTO sys_role (role_code, role_name) VALUES ('" + roleCode + "', '" + roleCode + "')");
        for (String permissionCode : permissionCodes) {
            exec("INSERT INTO sys_role_permission (role_id, permission_id) "
                    + "SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.permission_code = '"
                    + permissionCode + "' WHERE r.role_code = '" + roleCode + "'");
        }
    }

    private ExportSeed seedExportCourse(String tag, String studentNo) throws Exception {
        long ownerId = insertUser("t_" + tag + "_owner", "导出教师", "teacher", "ENABLED", "teacher");
        long s1 = insertUser(studentNo, "=1+1", "student", "ENABLED", "student");
        long s2 = insertUser("s_" + tag + "_2", "@学生二", "student", "ENABLED", "student");
        exec("INSERT INTO sys_student_profile (user_id, class_name) VALUES (" + s1 + ", '@班级')");
        exec("INSERT INTO sys_student_profile (user_id, class_name) VALUES (" + s2 + ", '二班')");
        long courseId = createCourse(ownerId, "F11导出课程-" + tag, "ONGOING");
        exec("UPDATE course SET class_name = '@班级' WHERE id = " + courseId);
        addMember(courseId, s1, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        addMember(courseId, s2, "STUDENT", "ACTIVE", "STUDENT_SINGLE_ADD");
        long requiredTask = createTask(courseId, "+危险任务", "REQUIRED", DUE, "PUBLISHED", ownerId);
        long optionalTask = createTask(courseId, "-选做任务", "OPTIONAL", null, "PUBLISHED", ownerId);
        long pointId = createPoint(courseId, null, "POINT", "=危险知识点", "ACTIVE", 1);
        linkTask(courseId, requiredTask, pointId);
        assign(courseId, requiredTask, s1, true);
        assign(courseId, optionalTask, s1, false);
        assign(courseId, optionalTask, s2, false);
        complete(courseId, requiredTask, s1, LocalDateTime.of(2026, 12, 27, 10, 0, 0));
        return new ExportSeed(ownerId, courseId, s1, s2, requiredTask, optionalTask, pointId,
                loginWeb("t_" + tag + "_owner"));
    }

    private HttpResponse<byte[]> postExportBytes(String path, String token, String origin, String body)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private void assertXlsxHeaders(HttpResponse<byte[]> resp, String expectedFileName) {
        assertEquals(200, resp.statusCode());
        String contentType = resp.headers().firstValue("Content-Type").orElse("");
        assertTrue(contentType.startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
                contentType);
        assertEquals("attachment; filename=\"" + expectedFileName + "\"",
                resp.headers().firstValue("Content-Disposition").orElse(""));
        assertTrue(resp.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertEquals("nosniff", resp.headers().firstValue("X-Content-Type-Options").orElse(""));
    }

    private void assertNoFileHeaders(HttpResponse<byte[]> resp) {
        String contentType = resp.headers().firstValue("Content-Type").orElse("");
        assertFalse(contentType.contains("spreadsheetml"), "失败时不得返回 XLSX Content-Type: " + contentType);
        assertTrue(resp.headers().firstValue("Content-Disposition").isEmpty(),
                "失败时不得返回下载 Content-Disposition");
        byte[] body = resp.body();
        if (body != null && body.length >= 2) {
            assertFalse(body[0] == 'P' && body[1] == 'K', "失败时不得返回 XLSX 字节");
        }
    }

    private void assertNoFileResponse(HttpResponse<byte[]> resp, int expectedStatus) throws Exception {
        assertEquals(expectedStatus, resp.statusCode(),
                resp.body() == null ? "" : new String(resp.body(), StandardCharsets.UTF_8));
        assertNoFileHeaders(resp);
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(expectedStatus, root.path("code").asInt(), new String(resp.body(), StandardCharsets.UTF_8));
        assertFalse(new String(resp.body(), StandardCharsets.UTF_8).contains("0020231001"));
        assertFalse(new String(resp.body(), StandardCharsets.UTF_8).contains("危险任务"));
    }

    private JsonNode assertJsonErrorNoFile(HttpResponse<byte[]> resp, int expectedStatus, int expectedCode)
            throws Exception {
        assertEquals(expectedStatus, resp.statusCode(),
                resp.body() == null ? "" : new String(resp.body(), StandardCharsets.UTF_8));
        assertNoFileHeaders(resp);
        String text = new String(resp.body(), StandardCharsets.UTF_8);
        JsonNode root = objectMapper.readTree(text);
        assertEquals(expectedCode, root.path("code").asInt(), text);
        assertFalse(text.contains("0020231001"));
        assertFalse(text.contains("危险任务"));
        return root;
    }

    private static List<SheetData> readSheets(byte[] bytes) throws Exception {
        List<SheetData> result = new ArrayList<>();
        try (ReadableWorkbook workbook = new ReadableWorkbook(new ByteArrayInputStream(bytes))) {
            for (org.dhatim.fastexcel.reader.Sheet sheet : workbook.getSheets().toList()) {
                result.add(new SheetData(sheet.getName(), sheet.read()));
            }
        }
        return result;
    }

    private static Map<String, String> overviewMap(List<Row> rows) {
        Map<String, String> map = new LinkedHashMap<>();
        for (Row row : rows.subList(1, rows.size())) {
            String value = row.getOptionalCell(1).map(Cell::getText).orElse("");
            map.put(row.getCellText(0), value);
        }
        return map;
    }

    private static List<String> headerTexts(Row row, int count) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            values.add(row.getCellText(i));
        }
        return values;
    }

    private static Row findTaskRow(List<Row> rows, String title) {
        for (Row row : rows.subList(1, rows.size())) {
            if (title.equals(row.getCellText(0))) {
                return row;
            }
        }
        throw new AssertionError("task row not found: " + title);
    }

    private static void assertNumberCell(String expected, Cell cell) {
        assertEquals(CellType.NUMBER, cell.getType(), "expected numeric cell " + expected);
        assertEquals(0, new BigDecimal(expected).compareTo(cell.asNumber()),
                "expected " + expected + " but was " + cell.asNumber());
    }

    private static void assertNoWorkbookFormulas(byte[] bytes) throws Exception {
        try (ZipFile zip = ZipFile.builder().setByteArray(bytes).get()) {
            var entries = zip.getEntries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                String name = entry.getName();
                assertFalse(name.toLowerCase().contains("vbaproject"), "不得包含宏: " + name);
                assertFalse(name.startsWith("xl/externalLinks/"), "不得包含外部链接: " + name);
                if (name.startsWith("xl/worksheets/") && name.endsWith(".xml")) {
                    String xml = new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
                    assertFalse(xml.contains("<f"), "不得包含公式: " + name);
                    assertFalse(xml.contains("<hyperlinks"), "不得包含超链接: " + name);
                }
            }
        }
    }

    private static void assertTrendDay(JsonNode trend, String date, long expected) {
        for (JsonNode item : trend.path("items")) {
            if (date.equals(item.path("date").asString())) {
                assertEquals(expected, item.path("completedCount").asLong(), item.toString());
                return;
            }
        }
        throw new AssertionError("trend date not found: " + date + " in " + trend);
    }

    private static List<String> ruleCodes(JsonNode item) {
        List<String> codes = new ArrayList<>();
        for (JsonNode rule : item.path("rules")) {
            codes.add(rule.path("code").asString());
        }
        return codes;
    }

    private static JsonNode findRule(JsonNode item, String code) {
        for (JsonNode rule : item.path("rules")) {
            if (code.equals(rule.path("code").asString())) {
                return rule;
            }
        }
        throw new AssertionError("rule not found: " + code + " in " + item);
    }

    private record ExportSeed(long ownerId, long courseId, long s1, long s2, long requiredTask,
                              long optionalTask, long pointId, String ownerToken) {
    }

    private record SheetData(String name, List<Row> rows) {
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
