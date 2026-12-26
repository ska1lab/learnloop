package cn.learnloop.web;

import cn.learnloop.web.support.TestRedisClientFactory;
import org.dhatim.fastexcel.Workbook;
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

import java.io.ByteArrayOutputStream;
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
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.3 T07 Step ③：五入口补分配、真实启用时点（E01–E03）与并发发布 × 入课/启用防重防漏（G05）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseTaskAssignmentPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m23_asg_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m23asg:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "TaskAsg-2026!";

    private static volatile Instant FIXED_NOW = Instant.parse("2026-12-01T02:00:00Z");

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @TestConfiguration
    static class AssignmentTestConfig {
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
        FIXED_NOW = Instant.parse("2026-12-01T02:00:00Z");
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
    void backfillsOnPublishSingleAddInvitationRejoinAndAccountEnableUsingRealEnableTime() throws Exception {
        long adminId = insertUser("admin_t77", "独立管理员", "admin", "ENABLED");
        long teacherId = insertUser("T77201", "王老师", "teacher", "ENABLED");
        long sInClassId = insertUser("2023007201", "在课生", "student", "ENABLED");
        long sLateId = insertUser("2023007202", "迟入生", "student", "ENABLED");
        long sRejoinId = insertUser("2023007203", "重入生", "student", "ENABLED");
        long sDisabledId = insertUser("2023007204", "禁用在课生", "student", "ENABLED");
        long sRemovedId = insertUser("2023007205", "禁用已移除生", "student", "ENABLED");

        String adminToken = loginWeb("admin_t77");
        String teacherToken = loginWeb("T77201");
        String rejoinToken = loginMobile("2023007203");
        String lateToken = loginMobile("2023007202");

        // Setup ONGOING course with sInClass, sRejoin, sDisabled, sRemoved
        JsonNode course = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses", """
                {"name":"计算机网络","className":"网络1班","academicYear":2026,"term":"FIRST"}
                """);
        long courseId = course.path("data").path("id").asLong();
        postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/open", "{\"version\":1}");
        postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + sInClassId + "\",\"username\":\"2023007201\",\"memberRole\":\"STUDENT\"}");
        postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + sRejoinId + "\",\"username\":\"2023007203\",\"memberRole\":\"STUDENT\"}");
        postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + sDisabledId + "\",\"username\":\"2023007204\",\"memberRole\":\"STUDENT\"}");
        postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + sRemovedId + "\",\"username\":\"2023007205\",\"memberRole\":\"STUDENT\"}");
        long kpId = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"TCP 握手\"}").path("data").path("id").asLong();

        // Open invitation code (valid 30 days)
        String inviteCode = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/invitation/open",
                "{\"validForSeconds\":2592000}").path("data").path("code").asText();

        // Baseline task published at Dec 1 while everyone is enabled -> all 4 get REQUIRED
        long baseTaskId = createAndPublish(teacherToken, courseId, kpId, "基线必做", "REQUIRED", "2026-12-03T15:59:00Z");

        // Now sRejoin leaves, sDisabled & sRemoved are disabled, and sRemoved is removed while disabled
        assertEquals(0, postJson(rejoinToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/leave", "{}").path("code").asInt());
        assertEquals(0, putJson(adminToken, WEB_ORIGIN, "/api/web/system/users/" + sDisabledId + "/status",
                "{\"status\":\"DISABLED\"}").path("code").asInt());
        assertEquals(0, putJson(adminToken, WEB_ORIGIN, "/api/web/system/users/" + sRemovedId + "/status",
                "{\"status\":\"DISABLED\"}").path("code").asInt());
        assertEquals(0, deleteJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/members/" + sRemovedId).path("code").asInt());

        // Publish 3 mandatory + 1 optional while sRejoin is LEFT and sDisabled/sRemoved are DISABLED:
        // t1 due Dec 5 23:59 BJT (UTC Dec 5 15:59)
        // t2 due Dec 10 23:59 BJT (UTC Dec 10 15:59)
        // t3 no due date
        // tOpt optional due Dec 5 23:59 BJT
        long t1Id = createAndPublish(teacherToken, courseId, kpId, "必做一(5日截止)", "REQUIRED", "2026-12-05T15:59:00Z");
        long t2Id = createAndPublish(teacherToken, courseId, kpId, "必做二(10日截止)", "REQUIRED", "2026-12-10T15:59:00Z");
        long t3Id = createAndPublish(teacherToken, courseId, kpId, "必做三(无截止)", "REQUIRED", null);
        long tOptId = createAndPublish(teacherToken, courseId, kpId, "选做(5日截止)", "OPTIONAL", "2026-12-05T15:59:00Z");

        // E01 + E02 + E03: Advance clock to Dec 8 10:00 BJT (UTC Dec 8 02:00)
        // - baseTask & t1 & tOpt are PAST due
        // - t2 & t3 are NOT past due
        FIXED_NOW = Instant.parse("2026-12-08T02:00:00Z");

        // E01: sLate joins via invitation code on Dec 8 -> t1 is HISTORICAL (required_for_student=false), t2/t3 REQUIRED, tOpt OPTIONAL
        assertEquals(0, postJson(lateToken, MOBILE_ORIGIN, "/api/mobile/course-invitations/join",
                "{\"code\":\"" + inviteCode + "\"}").path("code").asInt());

        // E02: sRejoin rejoins via invitation code on Dec 8 -> preserves baseTask (required=true!), backfills t1(false)/t2(true)/t3(true)/tOpt(false)
        assertEquals(0, postJson(rejoinToken, MOBILE_ORIGIN, "/api/mobile/course-invitations/join",
                "{\"code\":\"" + inviteCode + "\"}").path("code").asInt());

        // E03: Admin enables sDisabled & sRemoved on Dec 8 02:00 UTC (even before first login!)
        assertEquals(0, putJson(adminToken, WEB_ORIGIN, "/api/web/system/users/" + sDisabledId + "/status",
                "{\"status\":\"ENABLED\"}").path("code").asInt());
        assertEquals(0, putJson(adminToken, WEB_ORIGIN, "/api/web/system/users/" + sRemovedId + "/status",
                "{\"status\":\"ENABLED\"}").path("code").asInt());

        // Test teacher single-add backfill on a late student using Dec 8 clock
        long sSingleLateId = insertUser("2023007206", "单加迟入生", "student", "ENABLED");
        assertEquals(0, postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + sSingleLateId + "\",\"username\":\"2023007206\",\"memberRole\":\"STUDENT\"}").path("code").asInt());

        // Advance clock PAST t2 deadline (Dec 12) before sDisabled logs in for the first time
        FIXED_NOW = Instant.parse("2026-12-12T02:00:00Z");
        loginMobile("2023007204");

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            // E01: sLate
            assertEquals("false", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + t1Id + " AND student_id=" + sLateId));
            assertEquals("true", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + t2Id + " AND student_id=" + sLateId));
            assertEquals("true", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + t3Id + " AND student_id=" + sLateId));
            assertEquals("false", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + tOptId + " AND student_id=" + sLateId));

            // E01: sSingleLate (single add on Dec 8)
            assertEquals("STUDENT_ADD", queryString(stmt, "SELECT source FROM course_task_assignment WHERE task_id=" + t1Id + " AND student_id=" + sSingleLateId));
            assertEquals("false", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + t1Id + " AND student_id=" + sSingleLateId));
            assertEquals("true", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + t2Id + " AND student_id=" + sSingleLateId));

            // E02: sRejoin preserved original baseTask (source=PUBLISH, required=true) & got STUDENT_REJOIN on missing
            assertEquals("PUBLISH", queryString(stmt, "SELECT source FROM course_task_assignment WHERE task_id=" + baseTaskId + " AND student_id=" + sRejoinId));
            assertEquals("true", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + baseTaskId + " AND student_id=" + sRejoinId));
            assertEquals("STUDENT_REJOIN", queryString(stmt, "SELECT source FROM course_task_assignment WHERE task_id=" + t1Id + " AND student_id=" + sRejoinId));
            assertEquals("false", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + t1Id + " AND student_id=" + sRejoinId));
            assertEquals("true", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + t2Id + " AND student_id=" + sRejoinId));

            // E03: sDisabled judged by real enable time (Dec 8), NOT first login (Dec 12)!
            assertEquals("PUBLISH", queryString(stmt, "SELECT source FROM course_task_assignment WHERE task_id=" + baseTaskId + " AND student_id=" + sDisabledId));
            assertEquals("ACCOUNT_ENABLE", queryString(stmt, "SELECT source FROM course_task_assignment WHERE task_id=" + t1Id + " AND student_id=" + sDisabledId));
            assertEquals("false", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + t1Id + " AND student_id=" + sDisabledId));
            assertEquals("true", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + t2Id + " AND student_id=" + sDisabledId));
            assertEquals("true", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + t3Id + " AND student_id=" + sDisabledId));

            // E03: sRemoved must NOT get any newly backfilled tasks upon account enable (only original baseTask preserved)
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE course_id=" + courseId + " AND student_id=" + sRemovedId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + baseTaskId + " AND student_id=" + sRemovedId));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + t1Id + " AND student_id=" + sRemovedId));
        }
        assertTrue(adminId > 0 && teacherId > 0 && sInClassId > 0);
    }

    @Test
    void concurrentPublishAndAccountEnableProduceExactlyOneAssignmentWithoutDeadlock() throws Exception {
        insertUser("admin_g05", "独立管理员", "admin", "ENABLED");
        insertUser("T77301", "负责人", "teacher", "ENABLED");
        long studentId = insertUser("2023007301", "并发学生", "student", "ENABLED");
        long student2Id = insertUser("2023007302", "并发加人学生", "student", "ENABLED");

        String adminToken = loginWeb("admin_g05");
        String teacherToken = loginWeb("T77301");

        long courseId = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses", """
                {"name":"并发课程","className":"1班","academicYear":2026,"term":"FIRST"}
                """).path("data").path("id").asLong();
        postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/open", "{\"version\":1}");
        postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + studentId + "\",\"username\":\"2023007301\",\"memberRole\":\"STUDENT\"}");
        long kpId = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"锁机制\"}").path("data").path("id").asLong();

        // Disable student before racing enable vs publish
        assertEquals(0, putJson(adminToken, WEB_ORIGIN, "/api/web/system/users/" + studentId + "/status",
                "{\"status\":\"DISABLED\"}").path("code").asInt());

        long draftId = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"并发任务","taskType":"STUDY","instructions":"测试并发发布与启用",
                 "requirement":"REQUIRED","pointIds":["%d"]}
                """.formatted(kpId)).path("data").path("id").asLong();

        // Hold course row lock briefly so publish and account enable race cleanly!
        try (Connection lockConn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            lockConn.setAutoCommit(false);
            try (PreparedStatement ps = lockConn.prepareStatement("SELECT id FROM course WHERE id = ? FOR UPDATE")) {
                ps.setLong(1, courseId);
                ps.executeQuery().close();
            }

            ExecutorService pool = Executors.newFixedThreadPool(3);
            try {
                CountDownLatch start = new CountDownLatch(1);
                Callable<JsonNode> publishTask = () -> {
                    start.await(5, TimeUnit.SECONDS);
                    return postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks/" + draftId + "/publish",
                            "{\"version\":1}");
                };
                Callable<JsonNode> enableStudent = () -> {
                    start.await(5, TimeUnit.SECONDS);
                    return putJson(adminToken, WEB_ORIGIN, "/api/web/system/users/" + studentId + "/status",
                            "{\"status\":\"ENABLED\"}");
                };
                Callable<JsonNode> addStudent = () -> {
                    start.await(5, TimeUnit.SECONDS);
                    return postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                            "{\"userId\":\"" + student2Id + "\",\"username\":\"2023007302\",\"memberRole\":\"STUDENT\"}");
                };

                Future<JsonNode> fPub = pool.submit(publishTask);
                Future<JsonNode> fEn = pool.submit(enableStudent);
                Future<JsonNode> fAdd = pool.submit(addStudent);
                start.countDown();

                waitForLockWaiters(3);
                lockConn.commit();

                assertEquals(0, fPub.get(20, TimeUnit.SECONDS).path("code").asInt());
                assertEquals(0, fEn.get(20, TimeUnit.SECONDS).path("code").asInt());
                assertEquals(0, fAdd.get(20, TimeUnit.SECONDS).path("code").asInt());
            } finally {
                lockConn.rollback();
                pool.shutdownNow();
            }
        }

        // G05 invariant: both students have EXACTLY 1 assignment each (0 dup, 0 miss)
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + draftId + " AND student_id=" + studentId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + draftId + " AND student_id=" + student2Id));
        }
    }

    @Test
    void batchImportAndConcurrentPublishBackfillWithoutDuplicateOrMiss() throws Exception {
        insertUser("T77401", "负责人", "teacher", "ENABLED");
        long sNewId = insertUser("2023007401", "导入新生", "student", "ENABLED");
        long sLeftId = insertUser("2023007402", "导入重入生", "student", "ENABLED");
        long sRaceId = insertUser("2023007403", "并发导入生", "student", "ENABLED");

        String teacherToken = loginWeb("T77401");
        String leftToken = loginMobile("2023007402");

        long courseId = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses", """
                {"name":"批量导入并发课","className":"1班","academicYear":2026,"term":"FIRST"}
                """).path("data").path("id").asLong();
        postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/open", "{\"version\":1}");
        long kpId = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/knowledge-points",
                "{\"nodeType\":\"POINT\",\"name\":\"索引并发\"}").path("data").path("id").asLong();

        // Add sLeft and let them leave before publishing tasks
        postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/members",
                "{\"userId\":\"" + sLeftId + "\",\"username\":\"2023007402\",\"memberRole\":\"STUDENT\"}");
        long baseTaskId = createAndPublish(teacherToken, courseId, kpId, "基线任务", "REQUIRED", "2026-12-03T15:59:00Z");
        assertEquals(0, postJson(leftToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/leave", "{}").path("code").asInt());

        // Publish one past-due and one upcoming task while sNew is not enrolled and sLeft has left
        long pastTaskId = createAndPublish(teacherToken, courseId, kpId, "已截止必做", "REQUIRED", "2026-12-05T15:59:00Z");
        long futureTaskId = createAndPublish(teacherToken, courseId, kpId, "未截止必做", "REQUIRED", "2026-12-10T15:59:00Z");

        FIXED_NOW = Instant.parse("2026-12-08T02:00:00Z");
        byte[] xlsxFirst = buildStudentImportXlsx(new String[][]{
                {"2023007401", "导入新生"},
                {"2023007402", "导入重入生"}
        });
        JsonNode importRes = postMultipartXlsx(teacherToken, "/api/web/courses/" + courseId + "/members/import", xlsxFirst);
        assertEquals(0, importRes.path("code").asInt(), importRes.toString());
        assertEquals(2, importRes.path("data").path("successCount").asInt());

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            // New student gets STUDENT_IMPORT; past task -> HISTORICAL (false), future task -> REQUIRED (true)
            assertEquals("STUDENT_IMPORT", queryString(stmt, "SELECT source FROM course_task_assignment WHERE task_id=" + pastTaskId + " AND student_id=" + sNewId));
            assertEquals("false", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + pastTaskId + " AND student_id=" + sNewId));
            assertEquals("true", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + futureTaskId + " AND student_id=" + sNewId));

            // Left student preserves original PUBLISH assignment and gets STUDENT_REJOIN on missing tasks
            assertEquals("PUBLISH", queryString(stmt, "SELECT source FROM course_task_assignment WHERE task_id=" + baseTaskId + " AND student_id=" + sLeftId));
            assertEquals("STUDENT_REJOIN", queryString(stmt, "SELECT source FROM course_task_assignment WHERE task_id=" + pastTaskId + " AND student_id=" + sLeftId));
            assertEquals("false", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + pastTaskId + " AND student_id=" + sLeftId));
            assertEquals("true", queryString(stmt, "SELECT required_for_student::text FROM course_task_assignment WHERE task_id=" + futureTaskId + " AND student_id=" + sLeftId));
        }

        // G05: Race batch import of sRace against publishing a brand-new task behind course FOR UPDATE lock
        long raceDraftId = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"并发发布导入任务","taskType":"STUDY","instructions":"验证 G05",
                 "requirement":"REQUIRED","pointIds":["%d"]}
                """.formatted(kpId)).path("data").path("id").asLong();
        byte[] xlsxRace = buildStudentImportXlsx(new String[][]{
                {"2023007403", "并发导入生"}
        });

        try (Connection lockConn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            lockConn.setAutoCommit(false);
            try (PreparedStatement ps = lockConn.prepareStatement("SELECT id FROM course WHERE id = ? FOR UPDATE")) {
                ps.setLong(1, courseId);
                ps.executeQuery().close();
            }

            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch start = new CountDownLatch(1);
                Future<JsonNode> fPub = pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks/" + raceDraftId + "/publish",
                            "{\"version\":1}");
                });
                Future<JsonNode> fImp = pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return postMultipartXlsx(teacherToken, "/api/web/courses/" + courseId + "/members/import", xlsxRace);
                });
                start.countDown();

                waitForLockWaiters(2);
                lockConn.commit();

                assertEquals(0, fPub.get(20, TimeUnit.SECONDS).path("code").asInt());
                assertEquals(0, fImp.get(20, TimeUnit.SECONDS).path("code").asInt());
            } finally {
                lockConn.rollback();
                pool.shutdownNow();
            }
        }

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + raceDraftId + " AND student_id=" + sRaceId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment WHERE task_id=" + futureTaskId + " AND student_id=" + sRaceId));
        }
    }

    private byte[] buildStudentImportXlsx(String[][] rows) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Workbook wb = new Workbook(out, "LearnLoop", "1.0")) {
            var sheet = wb.newWorksheet("学生入课");
            sheet.value(0, 0, "学号");
            sheet.value(0, 1, "姓名");
            for (int i = 0; i < rows.length; i++) {
                sheet.value(i + 1, 0, rows[i][0]);
                sheet.value(i + 1, 1, rows[i][1]);
            }
        }
        return out.toByteArray();
    }

    private JsonNode postMultipartXlsx(String token, String path, byte[] xlsxBytes) throws Exception {
        String boundary = "----LearnLoopBoundary" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        String partHeader = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"students.xlsx\"\r\n"
                + "Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n";
        body.write(partHeader.getBytes(StandardCharsets.UTF_8));
        body.write(xlsxBytes);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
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

    private long createAndPublish(String teacherToken,
                                  long courseId,
                                  long kpId,
                                  String title,
                                  String requirement,
                                  String dueAtIso) throws Exception {
        String dueField = dueAtIso == null ? "" : ",\"dueAt\":\"" + dueAtIso + "\"";
        JsonNode created = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks", """
                {"title":"%s","taskType":"STUDY","instructions":"说明内容","requirement":"%s","pointIds":["%d"]%s}
                """.formatted(title, requirement, kpId, dueField));
        assertEquals(0, created.path("code").asInt(), created.toString());
        long taskId = created.path("data").path("id").asLong();
        JsonNode published = postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/tasks/" + taskId + "/publish",
                "{\"version\":1}");
        assertEquals(0, published.path("code").asInt(), published.toString());
        return taskId;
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
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/login"))
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), resp.body());
        return root.path("data").path("accessToken").asText();
    }

    private String loginMobile(String username) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/mobile/auth/login"))
                .header("Origin", MOBILE_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode root = objectMapper.readTree(resp.body());
        assertEquals(0, root.path("code").asInt(), resp.body());
        return root.path("data").path("accessToken").asText();
    }

    private JsonNode postJson(String token, String origin, String path, String body) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode putJson(String token, String origin, String path, String body) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .method("PUT", HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), resp.body());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode deleteJson(String token, String origin, String path) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .DELETE().build(), HttpResponse.BodyHandlers.ofString());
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
