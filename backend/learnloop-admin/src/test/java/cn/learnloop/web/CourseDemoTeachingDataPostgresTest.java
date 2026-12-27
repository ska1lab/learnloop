package cn.learnloop.web;

import cn.learnloop.system.course.service.analytics.CourseAnalyticsBaselineBackfillService;
import cn.learnloop.system.course.service.bootstrap.CourseDemoDataBootstrapService;
import cn.learnloop.system.course.service.bootstrap.CourseDemoTeachingDataBootstrapService;
import cn.learnloop.system.system.service.bootstrap.DemoDataBootstrapService;
import cn.learnloop.system.system.service.bootstrap.DemoDataProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P0→P1 门槛 G10：虚构教学数据完整、两次初始化零新增、C4 升级基线且不误伤同名真实账号。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseDemoTeachingDataPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_demo_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:demo:" + TEST_ID + ":";

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @Autowired
    private DemoDataProperties demoDataProperties;

    @Autowired
    private DemoDataBootstrapService demoDataBootstrapService;

    @Autowired
    private CourseDemoDataBootstrapService courseDemoDataBootstrapService;

    @Autowired
    private CourseDemoTeachingDataBootstrapService teachingDataBootstrapService;

    @Autowired
    private CourseAnalyticsBaselineBackfillService baselineBackfillService;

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
            }
        }));

        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.demo.enabled", () -> "false");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.course.invitation.verifier-secret", () -> UUID.randomUUID().toString());
    }

    @Test
    void demoTeachingDataIsCompleteIdempotentAndProducesArchivedBaseline() throws Exception {
        demoDataProperties.setEnabled(true);
        demoDataProperties.setPassword("Aa1!" + UUID.randomUUID());

        int usersFirst = demoDataBootstrapService.seedDemoUsers();
        int usersSecond = demoDataBootstrapService.seedDemoUsers();
        int coursesFirst = courseDemoDataBootstrapService.seedDemoCourses();
        int coursesSecond = courseDemoDataBootstrapService.seedDemoCourses();
        int teachingFirst = teachingDataBootstrapService.seedDemoTeachingData();
        int teachingSecond = teachingDataBootstrapService.seedDemoTeachingData();

        assertEquals(45, usersFirst);
        assertEquals(0, usersSecond);
        assertEquals(4, coursesFirst);
        assertEquals(0, coursesSecond);
        assertTrue(teachingFirst > 0, "first demo teaching seed must add rows");
        assertEquals(0, teachingSecond, "second demo teaching seed must add nothing");

        long c1Id = queryLong("SELECT id FROM course WHERE course_no = 'LL-DEMO-C1'");
        long c2Id = queryLong("SELECT id FROM course WHERE course_no = 'LL-DEMO-C2'");
        long c3Id = queryLong("SELECT id FROM course WHERE course_no = 'LL-DEMO-C3'");
        long c4Id = queryLong("SELECT id FROM course WHERE course_no = 'LL-DEMO-C4'");

        // C1 教学数据规模：35 名有效在读、39 条学生成员、6 章 22 点、12 项任务（必做/选做）
        assertEquals(39L, queryLong("SELECT COUNT(*) FROM course_member WHERE course_id = ? AND member_role = 'STUDENT'", c1Id));
        assertEquals(35L, queryLong("""
                SELECT COUNT(*) FROM course_member cm JOIN sys_user u ON u.id = cm.user_id
                WHERE cm.course_id = ? AND cm.member_role = 'STUDENT'
                  AND cm.member_status = 'ACTIVE' AND u.status = 'ENABLED' AND u.deleted = FALSE
                """, c1Id));
        assertEquals(28L, queryLong("SELECT COUNT(*) FROM knowledge_point WHERE course_id = ? AND deleted = FALSE", c1Id));
        assertEquals(6L, queryLong("SELECT COUNT(*) FROM knowledge_point WHERE course_id = ? AND node_type = 'CHAPTER' AND deleted = FALSE", c1Id));
        assertEquals(22L, queryLong("SELECT COUNT(*) FROM knowledge_point WHERE course_id = ? AND node_type = 'POINT' AND deleted = FALSE", c1Id));
        assertEquals(12L, queryLong("SELECT COUNT(*) FROM course_task WHERE course_id = ? AND deleted = FALSE", c1Id));
        assertEquals(11L, queryLong("SELECT COUNT(*) FROM course_task WHERE course_id = ? AND requirement = 'REQUIRED' AND deleted = FALSE", c1Id));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM course_task WHERE course_id = ? AND requirement = 'OPTIONAL' AND deleted = FALSE", c1Id));
        assertEquals(463L, queryLong("SELECT COUNT(*) FROM course_task_assignment WHERE course_id = ?", c1Id));
        assertEquals(4L, queryLong("""
                SELECT COUNT(*) FROM course_member
                WHERE course_id = ? AND member_role = 'STUDENT'
                  AND (member_status IN ('LEFT', 'REMOVED') OR user_id IN (
                      SELECT id FROM sys_user WHERE status <> 'ENABLED'
                  ))
                """, c1Id));

        // 撤销后跨日重做：仅保留最终有效完成时间，事件保留 COMPLETED/REVOKED/COMPLETED
        long s1Id = queryLong("SELECT id FROM sys_user WHERE lower(username) = '2023001001'");
        long t04Id = queryLong("SELECT id FROM course_task WHERE course_id = ? AND title = '函数依赖与范式判断'", c1Id);
        assertEquals(1L, queryLong("""
                SELECT COUNT(*) FROM course_task_progress
                WHERE course_id = ? AND task_id = ? AND student_id = ?
                  AND completed = TRUE AND version = 4 AND last_revoked_at IS NOT NULL
                """, c1Id, t04Id, s1Id));
        assertEquals(3L, queryLong("""
                SELECT COUNT(*) FROM course_task_progress_event
                WHERE course_id = ? AND task_id = ? AND student_id = ?
                """, c1Id, t04Id, s1Id));
        assertEquals(2L, queryLong("""
                SELECT COUNT(*) FROM course_task_progress_event
                WHERE course_id = ? AND task_id = ? AND student_id = ? AND event_type = 'COMPLETED'
                """, c1Id, t04Id, s1Id));
        assertEquals(1L, queryLong("""
                SELECT COUNT(*) FROM course_task_progress_event
                WHERE course_id = ? AND task_id = ? AND student_id = ? AND event_type = 'REVOKED'
                """, c1Id, t04Id, s1Id));

        // 历史补学样本：退课重入/新入课对已截止任务不是当前有效必做；长未查看样本无进度行
        long rejoinId = queryLong("SELECT id FROM sys_user WHERE lower(username) = '2023001190'");
        long t01Id = queryLong("SELECT id FROM course_task WHERE course_id = ? AND title = '数据库基础与关系模型预习'", c1Id);
        assertEquals("f", querySingleString("""
                SELECT required_for_student FROM course_task_assignment
                WHERE course_id = ? AND task_id = ? AND student_id = ?
                """, c1Id, t01Id, rejoinId));
        long longUnviewedId = queryLong("SELECT id FROM sys_user WHERE lower(username) = '2023001104'");
        long t11Id = queryLong("SELECT id FROM course_task WHERE course_id = ? AND title = '课程综合项目设计'", c1Id);
        assertEquals(0L, queryLong("""
                SELECT COUNT(*) FROM course_task_progress
                WHERE course_id = ? AND task_id = ? AND student_id = ?
                """, c1Id, t11Id, longUnviewedId));

        // C2 同名不同班共享学生；C3 兼任管理员教师为负责人
        assertEquals(2L, queryLong("SELECT COUNT(*) FROM course_member WHERE course_id = ? AND member_role = 'STUDENT'", c2Id));
        assertTrue(queryLong("""
                SELECT COUNT(*) FROM course_member a
                JOIN course_member b ON a.user_id = b.user_id
                WHERE a.course_id = ? AND b.course_id = ? AND a.member_role = 'STUDENT' AND b.member_role = 'STUDENT'
                """, c1Id, c2Id) >= 1L);
        assertEquals("T10002", querySingleString("""
                SELECT u.username FROM course c JOIN sys_user u ON u.id = c.owner_user_id WHERE c.id = ?
                """, c3Id));
        assertTrue(queryLong("""
                SELECT COUNT(*) FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id
                JOIN sys_user u ON u.id = ur.user_id
                WHERE lower(u.username) = 't10002' AND r.role_code = 'admin'
                """) >= 1L);

        // C4 归档课程完整教学数据与升级基线快照
        assertEquals("ARCHIVED", querySingleString("SELECT status FROM course WHERE id = ?", c4Id));
        assertEquals(28L, queryLong("SELECT COUNT(*) FROM knowledge_point WHERE course_id = ? AND deleted = FALSE", c4Id));
        assertEquals(12L, queryLong("SELECT COUNT(*) FROM course_task WHERE course_id = ? AND deleted = FALSE", c4Id));
        assertEquals(7L, queryLong("SELECT COUNT(*) FROM course_member WHERE course_id = ? AND member_role = 'STUDENT'", c4Id));
        assertEquals(5L, queryLong("""
                SELECT COUNT(*) FROM course_member cm JOIN sys_user u ON u.id = cm.user_id
                WHERE cm.course_id = ? AND cm.member_role = 'STUDENT'
                  AND cm.member_status = 'ACTIVE' AND u.status = 'ENABLED' AND u.deleted = FALSE
                """, c4Id));
        assertEquals(0L, queryLong("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = ?", c4Id));

        int baselineFirst = baselineBackfillService.backfillMissing();
        int baselineSecond = baselineBackfillService.backfillMissing();
        assertEquals(1, baselineFirst);
        assertEquals(0, baselineSecond);
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM course_analytics_snapshot WHERE course_id = ?", c4Id));
        assertEquals("UPGRADE_BASELINE", querySingleString("SELECT source FROM course_analytics_snapshot WHERE course_id = ?", c4Id));
        assertEquals(47L, queryLong("""
                SELECT COUNT(*) FROM course_analytics_snapshot_detail d
                JOIN course_analytics_snapshot s ON s.course_id = d.course_id AND s.id = d.snapshot_id
                WHERE s.course_id = ?
                """, c4Id));
        assertEquals("5", querySingleString("SELECT summary->>'activeStudentCount' FROM course_analytics_snapshot WHERE course_id = ?", c4Id));

        // 第二次全量初始化（账号/课程/教学/基线）所有表零新增
        long usersBefore = queryLong("SELECT COUNT(*) FROM sys_user");
        long membersBefore = queryLong("SELECT COUNT(*) FROM course_member");
        long pointsBefore = queryLong("SELECT COUNT(*) FROM knowledge_point");
        long tasksBefore = queryLong("SELECT COUNT(*) FROM course_task");
        long assignmentsBefore = queryLong("SELECT COUNT(*) FROM course_task_assignment");
        long progressBefore = queryLong("SELECT COUNT(*) FROM course_task_progress");
        long eventsBefore = queryLong("SELECT COUNT(*) FROM course_task_progress_event");
        long snapshotsBefore = queryLong("SELECT COUNT(*) FROM course_analytics_snapshot");
        long detailsBefore = queryLong("SELECT COUNT(*) FROM course_analytics_snapshot_detail");

        assertEquals(0, demoDataBootstrapService.seedDemoUsers());
        assertEquals(0, courseDemoDataBootstrapService.seedDemoCourses());
        assertEquals(0, teachingDataBootstrapService.seedDemoTeachingData());
        assertEquals(0, baselineBackfillService.backfillMissing());

        assertEquals(usersBefore, queryLong("SELECT COUNT(*) FROM sys_user"));
        assertEquals(membersBefore, queryLong("SELECT COUNT(*) FROM course_member"));
        assertEquals(pointsBefore, queryLong("SELECT COUNT(*) FROM knowledge_point"));
        assertEquals(tasksBefore, queryLong("SELECT COUNT(*) FROM course_task"));
        assertEquals(assignmentsBefore, queryLong("SELECT COUNT(*) FROM course_task_assignment"));
        assertEquals(progressBefore, queryLong("SELECT COUNT(*) FROM course_task_progress"));
        assertEquals(eventsBefore, queryLong("SELECT COUNT(*) FROM course_task_progress_event"));
        assertEquals(snapshotsBefore, queryLong("SELECT COUNT(*) FROM course_analytics_snapshot"));
        assertEquals(detailsBefore, queryLong("SELECT COUNT(*) FROM course_analytics_snapshot_detail"));
        assertFalse(querySingleString("SELECT summary->>'courseStatus' FROM course_analytics_snapshot WHERE course_id = ?", c4Id).isBlank());
        assertNotNull(querySingleString("SELECT captured_at::text FROM course_analytics_snapshot WHERE course_id = ?", c4Id));
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String replaceDatabase(String jdbcUrl, String database) {
        int slash = jdbcUrl.lastIndexOf('/');
        int query = jdbcUrl.indexOf('?', slash);
        String prefix = jdbcUrl.substring(0, slash + 1);
        return prefix + database + (query >= 0 ? jdbcUrl.substring(query) : "");
    }

    private long queryLong(String sql, Object... params) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getLong(1);
            }
        }
    }

    private String querySingleString(String sql, Object... params) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getString(1);
            }
        }
    }
}
