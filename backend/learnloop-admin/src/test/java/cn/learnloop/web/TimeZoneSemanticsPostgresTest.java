package cn.learnloop.web;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.CourseTaskEvent;
import cn.learnloop.system.course.mapper.CourseTaskEventMapper;
import cn.learnloop.system.course.mapper.CourseTaskMapper;
import cn.learnloop.system.infra.service.IAvatarService;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * G09 时区语义回归测试：
 * 1) 验证 M1 既有无时区 TIMESTAMP 字面量在不同 JVM / PG 会话时区下读回零漂移；
 * 2) 验证新增写入路径（DefaultDBFieldHandler、AvatarServiceImpl/SysUserMapper.updateAvatar）统一为 UTC 语义；
 * 3) 验证 M2.3 T09 已发布任务延期/撤回与任务事件时间的新增写入及读回不随时区漂移。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TimeZoneSemanticsPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m2_tz_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:tz:" + TEST_ID + ":";

    private static final LocalDateTime LEGACY_USER_TIME = LocalDateTime.of(2026, 1, 15, 8, 30, 0);
    private static final LocalDateTime LEGACY_SESSION_LOGIN = LocalDateTime.of(2026, 2, 1, 14, 15, 20);
    private static final LocalDateTime LEGACY_SESSION_EXPIRES = LocalDateTime.of(2026, 2, 8, 14, 15, 20);
    private static final LocalDateTime LEGACY_AUDIT_TIME = LocalDateTime.of(2026, 3, 10, 23, 45, 59);

    @TempDir
    static Path avatarDir;

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private IAvatarService avatarService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private CourseTaskMapper courseTaskMapper;

    @Autowired
    private CourseTaskEventMapper courseTaskEventMapper;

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
                stmt.executeUpdate("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '" + TEMP_DB + "' AND pid <> pg_backend_pid()");
                stmt.executeUpdate("DROP DATABASE IF EXISTS \"" + TEMP_DB + "\"");
            } catch (Exception ignored) {
            }
        }));

        registry.add("learnloop.avatar.storage-dir", () -> avatarDir.toString());
        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
    }

    @AfterAll
    static void cleanupRedis() {
        try {
            RedissonClient client = TestRedisClientFactory.create();
            client.getKeys().deleteByPattern(REDIS_PREFIX + "*");
            client.shutdown();
        } catch (Exception ignored) {
        }
    }

    @Test
    void legacyM1TimestampsReadIdenticallyAcrossJvmAndPgSessionTimeZones() throws Exception {
        long userId;
        long sessionId;
        long auditId;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            userId = insertLegacyUser(conn, "tz_legacy_" + TEST_ID, LEGACY_USER_TIME);
            sessionId = insertLegacySession(conn, userId, LEGACY_SESSION_LOGIN, LEGACY_SESSION_EXPIRES);
            auditId = insertLegacyAudit(conn, userId, "tz_evt_" + TEST_ID, LEGACY_AUDIT_TIME);
        }

        List<String> jvmZones = List.of("UTC", "Asia/Shanghai", "America/New_York");
        List<String> pgZones = List.of("UTC", "Asia/Shanghai", "America/Los_Angeles");
        TimeZone original = TimeZone.getDefault();
        try {
            for (String jvmZone : jvmZones) {
                TimeZone.setDefault(TimeZone.getTimeZone(jvmZone));
                for (String pgZone : pgZones) {
                    try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                         Statement stmt = conn.createStatement()) {
                        stmt.execute("SET TIME ZONE '" + pgZone + "'");

                        LocalDateTime userCreate = readTimestamp(conn, "SELECT create_time FROM sys_user WHERE id = ?", userId);
                        LocalDateTime sessionLogin = readTimestamp(conn, "SELECT login_at FROM sys_session WHERE id = ?", sessionId);
                        LocalDateTime auditTime = readTimestamp(conn, "SELECT occurred_at FROM sys_audit_log WHERE id = ?", auditId);

                        String ctx = "jvm=" + jvmZone + ", pg=" + pgZone;
                        assertEquals(LEGACY_USER_TIME, userCreate, "sys_user.create_time drifted for " + ctx);
                        assertEquals("2026-01-15T08:30:00Z", UtcTimeUtils.formatUtc(userCreate), "user ISO drifted for " + ctx);
                        assertEquals(LEGACY_SESSION_LOGIN, sessionLogin, "sys_session.login_at drifted for " + ctx);
                        assertEquals("2026-02-01T14:15:20Z", UtcTimeUtils.formatUtc(sessionLogin), "session ISO drifted for " + ctx);
                        assertEquals(LEGACY_AUDIT_TIME, auditTime, "sys_audit_log.occurred_at drifted for " + ctx);
                        assertEquals("2026-03-10T23:45:59Z", UtcTimeUtils.formatUtc(auditTime), "audit ISO drifted for " + ctx);
                    }
                }
            }
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void newWritesViaMybatisPlusAndAvatarUpdateUseUtcAcrossTimeZones() throws Exception {
        TimeZone original = TimeZone.getDefault();
        byte[] png = tinyPng();
        try {
            // 1. MyBatis-Plus MetaObjectHandler insert path under non-UTC JVM timezone
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            Instant insertBefore = Instant.now().truncatedTo(ChronoUnit.MICROS);
            SysUser inserted = new SysUser();
            inserted.setUsername("tz_mp_" + TEST_ID);
            inserted.setPasswordHash("$2a$10$dummyhashvalue000000000000000000000000000000000000000");
            inserted.setRealName("时区测试");
            inserted.setUserType("teacher");
            inserted.setStatus("ENABLED");
            inserted.setMustChangePassword(false);
            inserted.setCredentialVersion(1L);
            sysUserMapper.insert(inserted);
            Instant insertAfter = Instant.now().truncatedTo(ChronoUnit.MICROS);

            assertNotNull(inserted.getId());
            LocalDateTime storedCreate = jdbcTemplate.queryForObject(
                    "SELECT create_time FROM sys_user WHERE id = ?", LocalDateTime.class, inserted.getId());
            assertWithinUtcRange(storedCreate, insertBefore, insertAfter, "sys_user insert create_time (JVM America/New_York)");

            long sessionId;
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
                sessionId = insertLegacySession(
                        conn,
                        inserted.getId(),
                        LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5).truncatedTo(ChronoUnit.MICROS),
                        LocalDateTime.now(ZoneOffset.UTC).plusHours(2).truncatedTo(ChronoUnit.MICROS)
                );
            }

            LoginUser actor = new LoginUser();
            actor.setUserId(inserted.getId());
            actor.setUserType("teacher");
            actor.setSessionId(sessionId);
            actor.setClientType("Web");
            actor.setRoles(Set.of("teacher"));
            actor.setPermissions(Set.of());

            // 2. Avatar update path under non-UTC PG session timezones
            for (String pgZone : List.of("Asia/Shanghai", "America/Los_Angeles", "UTC")) {
                Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);
                transactionTemplate.executeWithoutResult(status -> {
                    jdbcTemplate.execute("SET LOCAL TIME ZONE '" + pgZone + "'");
                    MockMultipartFile file = new MockMultipartFile("file", "avatar.png", "image/png", png);
                    avatarService.upload(
                            new IAvatarService.Target(actor, null, new HttpRequestMeta("127.0.0.1", "JUnit", "http://localhost:5173"), "/api/web/profile/avatar"),
                            file
                    );
                });
                Instant after = Instant.now().truncatedTo(ChronoUnit.MICROS);
                LocalDateTime updatedAt = jdbcTemplate.queryForObject(
                        "SELECT update_time FROM sys_user WHERE id = ?", LocalDateTime.class, inserted.getId());
                assertWithinUtcRange(updatedAt, before, after, "avatar update_time (PG " + pgZone + ")");
            }
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void courseTaskDueExtensionWithdrawAndEventsUseUtcAcrossTimeZones() throws Exception {
        LocalDateTime publishedAt = LocalDateTime.of(2026, 12, 27, 10, 0);
        LocalDateTime oldDue = LocalDateTime.of(2026, 12, 28, 15, 59);
        LocalDateTime newDue = LocalDateTime.of(2026, 12, 29, 15, 59);
        LocalDateTime updatedAt = LocalDateTime.of(2026, 12, 28, 16, 5, 0, 123_456_000);
        LocalDateTime withdrawnAt = LocalDateTime.of(2026, 12, 28, 16, 10, 0, 654_321_000);
        List<String> jvmZones = List.of("UTC", "Asia/Shanghai", "America/New_York");
        List<String> pgZones = List.of("UTC", "Asia/Shanghai", "America/Los_Angeles");
        List<long[]> fixtures = new ArrayList<>();

        long actorId;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            actorId = insertLegacyUser(conn, "tz_task_actor_" + TEST_ID, LEGACY_USER_TIME);
        }
        TimeZone original = TimeZone.getDefault();
        try {
            int fixtureIndex = 0;
            for (String jvmZone : jvmZones) {
                for (String pgZone : pgZones) {
                    long courseId;
                    long taskId;
                    try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
                        conn.setAutoCommit(false);
                        try {
                            courseId = insertTaskCourseFixture(conn, fixtureIndex, actorId, publishedAt);
                            try (PreparedStatement ps = conn.prepareStatement("""
                                    INSERT INTO course_member (course_id, user_id, member_role, member_status, joined_at, join_source)
                                    VALUES (?, ?, 'TEACHER', 'ACTIVE', ?, 'COURSE_CREATE')
                                    """)) {
                                ps.setLong(1, courseId);
                                ps.setLong(2, actorId);
                                ps.setObject(3, publishedAt);
                                ps.executeUpdate();
                            }
                            taskId = insertPublishedTaskFixture(
                                    conn, courseId, actorId, publishedAt, oldDue, fixtureIndex);
                            conn.commit();
                        } catch (Exception ex) {
                            conn.rollback();
                            throw ex;
                        }
                    }
                    TimeZone.setDefault(TimeZone.getTimeZone(jvmZone));
                    String ctx = "jvm=" + jvmZone + ", pg=" + pgZone;
                    transactionTemplate.executeWithoutResult(status -> {
                        jdbcTemplate.execute("SET LOCAL TIME ZONE '" + pgZone + "'");
                        assertEquals(1, courseTaskMapper.updatePublishedTask(
                                courseId, taskId, 1, "延期任务", "延期说明", null, 30, "URGENT",
                                newDue, actorId, String.valueOf(actorId), updatedAt), "extend write " + ctx);
                        courseTaskEventMapper.insertEvent(taskEvent(
                                courseId, taskId, actorId, "DUE_EXTENDED", 2, updatedAt));
                        assertEquals(1, courseTaskMapper.withdrawTask(
                                courseId, taskId, 2, actorId, String.valueOf(actorId), withdrawnAt),
                                "withdraw write " + ctx);
                        courseTaskEventMapper.insertEvent(taskEvent(
                                courseId, taskId, actorId, "WITHDRAWN", 3, withdrawnAt));
                    });
                    fixtures.add(new long[]{courseId, taskId});
                    fixtureIndex++;
                }
            }

            for (String jvmZone : jvmZones) {
                TimeZone.setDefault(TimeZone.getTimeZone(jvmZone));
                for (String pgZone : pgZones) {
                    String ctx = "read jvm=" + jvmZone + ", pg=" + pgZone;
                    try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                         Statement stmt = conn.createStatement()) {
                        stmt.execute("SET TIME ZONE '" + pgZone + "'");
                        for (long[] fixture : fixtures) {
                            long courseId = fixture[0];
                            long taskId = fixture[1];
                            LocalDateTime dueAt = readTimestamp(conn,
                                    "SELECT due_at FROM course_task WHERE id = ?", taskId);
                            LocalDateTime storedWithdrawnAt = readTimestamp(conn,
                                    "SELECT withdrawn_at FROM course_task WHERE id = ?", taskId);
                            LocalDateTime storedUpdateTime = readTimestamp(conn,
                                    "SELECT update_time FROM course_task WHERE id = ?", taskId);
                            assertEquals(newDue, dueAt, "course_task.due_at drifted for " + ctx);
                            assertEquals("2026-12-29T15:59:00Z", UtcTimeUtils.formatUtc(dueAt),
                                    "due ISO drifted for " + ctx);
                            assertEquals(withdrawnAt, storedWithdrawnAt,
                                    "course_task.withdrawn_at drifted for " + ctx);
                            assertEquals("2026-12-28T16:10:00Z", UtcTimeUtils.formatUtc(storedWithdrawnAt),
                                    "withdrawn ISO drifted for " + ctx);
                            assertEquals(withdrawnAt, storedUpdateTime,
                                    "course_task.update_time drifted for " + ctx);
                            assertEquals(updatedAt, readTaskEventTimestamp(conn, courseId, taskId, 2),
                                    "DUE_EXTENDED occurred_at drifted for " + ctx);
                            assertEquals(withdrawnAt, readTaskEventTimestamp(conn, courseId, taskId, 3),
                                    "WITHDRAWN occurred_at drifted for " + ctx);
                        }
                    }
                }
            }
        } finally {
            TimeZone.setDefault(original);
        }
    }

    private static CourseTaskEvent taskEvent(long courseId,
                                             long taskId,
                                             long actorId,
                                             String eventType,
                                             int taskVersion,
                                             LocalDateTime occurredAt) {
        CourseTaskEvent event = new CourseTaskEvent();
        event.setCourseId(courseId);
        event.setTaskId(taskId);
        event.setActorUserId(actorId);
        event.setEventType(eventType);
        event.setTaskVersion(taskVersion);
        event.setBeforeData("{}");
        event.setAfterData("{}");
        event.setOccurredAt(occurredAt);
        return event;
    }

    private static long insertTaskCourseFixture(Connection conn,
                                                int index,
                                                long ownerId,
                                                LocalDateTime createTime) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO course (
                    course_no, name, class_name, academic_year, term, owner_user_id,
                    status, version, creator, updater, create_time, update_time
                ) VALUES (?, ?, ?, 2026, 'FIRST', ?, 'ONGOING', 1, ?, ?, ?, ?)
                RETURNING id
                """)) {
            ps.setString(1, "tz_task_c_" + index + "_" + TEST_ID);
            ps.setString(2, "时区任务课程" + index);
            ps.setString(3, "时区" + index + "班");
            ps.setLong(4, ownerId);
            ps.setString(5, String.valueOf(ownerId));
            ps.setString(6, String.valueOf(ownerId));
            ps.setObject(7, createTime);
            ps.setObject(8, createTime);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertPublishedTaskFixture(Connection conn,
                                                   long courseId,
                                                   long actorId,
                                                   LocalDateTime publishedAt,
                                                   LocalDateTime dueAt,
                                                   int index) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO course_task (
                    course_id, title, task_type, instructions, due_at, status,
                    created_by, updated_by, published_by, published_at, version,
                    creator, updater, create_time, update_time
                ) VALUES (?, ?, 'STUDY', '原说明', ?, 'PUBLISHED', ?, ?, ?, ?, 1, ?, ?, ?, ?)
                RETURNING id
                """)) {
            ps.setLong(1, courseId);
            ps.setString(2, "时区任务" + index);
            ps.setObject(3, dueAt);
            ps.setLong(4, actorId);
            ps.setLong(5, actorId);
            ps.setLong(6, actorId);
            ps.setObject(7, publishedAt);
            ps.setString(8, String.valueOf(actorId));
            ps.setString(9, String.valueOf(actorId));
            ps.setObject(10, publishedAt);
            ps.setObject(11, publishedAt);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static LocalDateTime readTaskEventTimestamp(Connection conn,
                                                        long courseId,
                                                        long taskId,
                                                        int taskVersion) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT occurred_at FROM course_task_event
                WHERE course_id = ? AND task_id = ? AND task_version = ?
                """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, taskId);
            ps.setInt(3, taskVersion);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, LocalDateTime.class);
            }
        }
    }

    private static void assertWithinUtcRange(LocalDateTime actual, Instant before, Instant after, String label) {
        assertNotNull(actual, label + " must not be null");
        Instant actualUtc = actual.toInstant(ZoneOffset.UTC);
        // allow 1 second slack for PG/JVM clock jitter
        assertFalse(actualUtc.isBefore(before.minusSeconds(1)),
                label + " expected >= " + before.minusSeconds(1) + " but was " + actualUtc);
        assertFalse(actualUtc.isAfter(after.plusSeconds(1)),
                label + " expected <= " + after.plusSeconds(1) + " but was " + actualUtc);
    }

    private static long insertLegacyUser(Connection conn, String username, LocalDateTime ts) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO sys_user (username, password_hash, real_name, user_type, status, create_time, update_time)
                VALUES (?, '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '存量用户', 'student', 'ENABLED', ?, ?)
                RETURNING id
                """)) {
            ps.setString(1, username);
            ps.setObject(2, ts);
            ps.setObject(3, ts);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertLegacySession(Connection conn, long userId, LocalDateTime loginAt, LocalDateTime expiresAt) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO sys_session (user_id, client_type, login_at, last_active_at, expires_at)
                VALUES (?, 'Web', ?, ?, ?)
                RETURNING id
                """)) {
            ps.setLong(1, userId);
            ps.setObject(2, loginAt);
            ps.setObject(3, loginAt);
            ps.setObject(4, expiresAt);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertLegacyAudit(Connection conn, long userId, String eventId, LocalDateTime occurredAt) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO sys_audit_log (event_id, event_type, actor_user_id, result, detail, occurred_at)
                VALUES (?, 'LOGIN_SUCCESS', ?, 'SUCCESS', '{}'::jsonb, ?)
                RETURNING id
                """)) {
            ps.setString(1, eventId);
            ps.setLong(2, userId);
            ps.setObject(3, occurredAt);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static LocalDateTime readTimestamp(Connection conn, String sql, long id) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, LocalDateTime.class);
            }
        }
    }

    private static byte[] tinyPng() throws Exception {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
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
