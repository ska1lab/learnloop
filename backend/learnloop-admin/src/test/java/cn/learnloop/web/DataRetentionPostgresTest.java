package cn.learnloop.web;

import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.retention.DataRetentionProperties;
import cn.learnloop.system.system.service.retention.DataRetentionScheduler;
import cn.learnloop.system.system.service.retention.IDataRetentionService;
import cn.learnloop.system.system.service.retention.RetentionCleanupResult;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.3 T23 历史令牌、会话及安全审计留存清理集成测试（真实 PostgreSQL + 可控 Clock）。
 * <p>覆盖临界时刻、C04 重用检测窗口保护、外键删除顺序、多批次、partial batch 兜底、
 * D05 待补偿事件保留、重复执行幂等性及留存期限可配置性。</p>
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DataRetentionPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t23_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t23:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "RetentionTestPass-2026!";

    private static final Instant BASE_INSTANT = Instant.parse("2026-12-25T00:00:00Z");
    private static final LocalDateTime T = LocalDateTime.ofInstant(BASE_INSTANT, ZoneOffset.UTC);

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private IDataRetentionService dataRetentionService;

    @Autowired
    private DataRetentionProperties retentionProperties;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private PasswordEncoder passwordEncoder;

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void setInstant(Instant next) {
            this.current.set(next);
        }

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
            return current.get();
        }
    }

    @TestConfiguration
    static class TestClockConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(BASE_INSTANT);
        }
    }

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

        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
        registry.add("learnloop.retention.enabled", () -> "false");
        registry.add("learnloop.retention.batch-size", () -> "3");
        registry.add("learnloop.retention.max-batches-per-run", () -> "20");
    }

    @AfterAll
    static void tearDownRedisPrefix() {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
    }

    @Test
    void enforcesBoundariesC04WindowFkOrderMultiBatchOutboxProtectionAndIdempotency() throws Exception {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
        truncateRetentionTables();
        mutableClock.setInstant(BASE_INSTANT);
        retentionProperties.setBatchSize(3);
        retentionProperties.setMaxBatchesPerRun(20);
        retentionProperties.setSessionRetention(Duration.ofDays(30));
        retentionProperties.setAuditLogRetention(Duration.ofDays(180));

        long userId = seedTeacher("T80001");

        // --- A. Real C04 detection-window session (login + refresh -> gen 1 rotated, gen 2 active) ---
        HttpClient client = HttpClient.newHttpClient();
        String cookieGen1 = loginAndGetRefreshCookie(client, "T80001");
        HttpResponse<String> refreshRes = refresh(client, cookieGen1);
        assertEquals(200, refreshRes.statusCode(), refreshRes.body());
        long c04SessionId = Long.parseLong(extractJsonString(refreshRes.body(), "sessionId"));
        setSessionTimes(c04SessionId, T.minusDays(6), T.plusSeconds(1), null);

        // --- B. Active session (expires T + 1h) -> keep session & token ---
        long activeSid = insertSession(userId, T.minusHours(1), T.plusHours(1), null);
        insertToken(activeSid, 1, T.minusHours(1), T.plusHours(1), null);

        // --- C. Token boundary: revoked at T - 10s, expires at T + 1s -> keep both ---
        long revokedWithinWindowSid = insertSession(userId, T.minusDays(1), T.plusSeconds(1), T.minusSeconds(10));
        insertToken(revokedWithinWindowSid, 1, T.minusDays(1), T.plusSeconds(1), null);

        // --- D. Token boundary: expires exactly at T (3 gens) -> delete 3 tokens, KEEP session ---
        long expAtTSid = insertSession(userId, T.minusDays(1), T, null);
        insertToken(expAtTSid, 1, T.minusDays(1), T, T.minusHours(2));
        insertToken(expAtTSid, 2, T.minusHours(2), T, T.minusHours(1));
        insertToken(expAtTSid, 3, T.minusHours(1), T, null);

        // --- E. Token boundary: expires at T - 1s -> delete 1 token, KEEP session ---
        long expBeforeTSid = insertSession(userId, T.minusDays(1), T.minusSeconds(1), null);
        insertToken(expBeforeTSid, 1, T.minusDays(1), T.minusSeconds(1), null);

        // --- F. Session 30d boundary: natural expiry T - 30d + 1s -> delete token, KEEP session ---
        long natKeepSid = insertSession(userId, T.minusDays(37), T.minusDays(30).plusSeconds(1), null);
        insertToken(natKeepSid, 1, T.minusDays(37), T.minusDays(30).plusSeconds(1), null);

        // --- G. Session 30d boundary: natural expiry T - 30d (3 gens) -> delete 3 tokens THEN session ---
        long natDelSid = insertSession(userId, T.minusDays(37), T.minusDays(30), null);
        insertToken(natDelSid, 1, T.minusDays(37), T.minusDays(30), T.minusDays(36));
        insertToken(natDelSid, 2, T.minusDays(36), T.minusDays(30), T.minusDays(35));
        insertToken(natDelSid, 3, T.minusDays(35), T.minusDays(30), null);

        // --- H. Session 30d boundary: early revoked T - 30d + 1s, expires T - 20d -> delete token, KEEP session ---
        long revKeepSid = insertSession(userId, T.minusDays(31), T.minusDays(20), T.minusDays(30).plusSeconds(1));
        insertToken(revKeepSid, 1, T.minusDays(31), T.minusDays(20), null);

        // --- I. Session 30d boundary: early revoked T - 30d, expires T - 20d (2 gens) -> delete tokens THEN session ---
        long revDelSid = insertSession(userId, T.minusDays(31), T.minusDays(20), T.minusDays(30));
        insertToken(revDelSid, 1, T.minusDays(31), T.minusDays(20), T.minusDays(30).minusHours(1));
        insertToken(revDelSid, 2, T.minusDays(30).minusHours(1), T.minusDays(20), null);

        // --- J. Extreme guard: revoked T - 31d, but expires T + 1d -> KEEP BOTH until clock passes T + 1d ---
        long extremeSid = insertSession(userId, T.minusDays(32), T.plusDays(1), T.minusDays(31));
        insertToken(extremeSid, 1, T.minusDays(32), T.plusDays(1), null);

        // --- K. Extra overdue sessions & tokens for multi-batch verification (batchSize=3) ---
        for (int i = 0; i < 5; i++) {
            long s = insertSession(userId, T.minusDays(45), T.minusDays(35), null);
            insertToken(s, 1, T.minusDays(45), T.minusDays(35), null);
        }

        // --- L. Audit 180d boundary + multi-batch (10 overdue + 1 just inside + login audit) ---
        long keepAuditId = insertAuditLog("USER_UPDATED", T.minusDays(180).plusSeconds(1));
        long exactAuditId = insertAuditLog("USER_UPDATED", T.minusDays(180));
        for (int i = 0; i < 9; i++) {
            insertAuditLog("USER_UPDATED", T.minusDays(181 + i));
        }

        // --- M. D05 Outbox absolute protection: 365-day-old pending outbox row ---
        String outboxEventId = UUID.randomUUID().toString();
        insertOutboxRow(outboxEventId, T.minusDays(365));

        // Expected deletions at T:
        // Tokens: D(3) + E(1) + F(1) + G(3) + H(1) + I(2) + K(5) = 16
        // Sessions: G(1) + I(1) + K(5) = 7
        // Audit logs: exactAuditId(1) + 9 older = 10
        RetentionCleanupResult result = dataRetentionService.cleanupAll();
        assertEquals(16L, result.tokensDeleted());
        assertEquals(7L, result.sessionsDeleted());
        assertEquals(10L, result.auditLogsDeleted());

        // Verify retained records
        assertEquals(2, countTokensBySession(c04SessionId));
        assertTrue(sessionExists(c04SessionId));
        assertTrue(sessionExists(activeSid));
        assertEquals(1, countTokensBySession(activeSid));
        assertTrue(sessionExists(revokedWithinWindowSid));
        assertEquals(1, countTokensBySession(revokedWithinWindowSid));
        assertTrue(sessionExists(expAtTSid));
        assertEquals(0, countTokensBySession(expAtTSid));
        assertTrue(sessionExists(expBeforeTSid));
        assertEquals(0, countTokensBySession(expBeforeTSid));
        assertTrue(sessionExists(natKeepSid));
        assertEquals(0, countTokensBySession(natKeepSid));
        assertFalse(sessionExists(natDelSid));
        assertTrue(sessionExists(revKeepSid));
        assertEquals(0, countTokensBySession(revKeepSid));
        assertFalse(sessionExists(revDelSid));
        assertTrue(sessionExists(extremeSid));
        assertEquals(1, countTokensBySession(extremeSid));
        assertTrue(auditExists(keepAuditId));
        assertFalse(auditExists(exactAuditId));

        // Verify idempotent re-run at same instant
        long auditCountBeforeRepeat = countTable("sys_audit_log");
        RetentionCleanupResult repeat = dataRetentionService.cleanupAll();
        assertEquals(0L, repeat.totalDeleted());
        assertEquals(auditCountBeforeRepeat, countTable("sys_audit_log"));

        // Verify D05 outbox record aged 365 days was NOT deleted by cleanupAll() (checked BEFORE flushing outbox)
        assertEquals(1, countOutboxByEventId(outboxEventId));

        // Verify C04 end-to-end replay STILL triggers TOKEN_REUSE_DETECTED after cleanup!
        HttpResponse<String> replay = refresh(client, cookieGen1);
        assertEquals(401, replay.statusCode(), replay.body());
        auditLogService.flushOutboxBatch(20);
        assertTrue(countReuseDetectedEvents(c04SessionId) >= 1,
                "Replaying rotated token retained within C04 window must trigger TOKEN_REUSE_DETECTED");

        // Verify the 365-day-old D05 outbox record was replayed cleanly into sys_audit_log
        assertEquals(0, countOutboxByEventId(outboxEventId));
        assertEquals(1, countAuditByEventId(outboxEventId));

        // Advance clock past extremeSid expiry (T + 1d + 1s) -> extremeSid & its token are now deleted!
        mutableClock.setInstant(BASE_INSTANT.plus(Duration.ofDays(1)).plusSeconds(1));
        RetentionCleanupResult afterAdvance = dataRetentionService.cleanupAll();
        assertTrue(afterAdvance.tokensDeleted() >= 1);
        assertTrue(afterAdvance.sessionsDeleted() >= 1);
        assertFalse(sessionExists(extremeSid));
        assertEquals(0, countTokensBySession(extremeSid));

        // --- N. Partial token batch FK safety (maxBatchesPerRun=1, batchSize=2, 3 overdue tokens on 1 overdue session) ---
        long partialSid = insertSession(userId, T.minusDays(50), T.minusDays(40), null);
        insertToken(partialSid, 1, T.minusDays(50), T.minusDays(40), T.minusDays(49));
        insertToken(partialSid, 2, T.minusDays(49), T.minusDays(40), T.minusDays(48));
        insertToken(partialSid, 3, T.minusDays(48), T.minusDays(40), null);

        try {
            retentionProperties.setBatchSize(2);
            retentionProperties.setMaxBatchesPerRun(1);
            RetentionCleanupResult partialRun = dataRetentionService.cleanupAll();
            assertEquals(2L, partialRun.tokensDeleted());
            assertEquals(0L, partialRun.sessionsDeleted(), "Session must NOT be deleted while 1 child token remains");
            assertTrue(sessionExists(partialSid));
            assertEquals(1, countTokensBySession(partialSid));

            RetentionCleanupResult finishRun = dataRetentionService.cleanupAll();
            assertEquals(1L, finishRun.tokensDeleted());
            assertEquals(1L, finishRun.sessionsDeleted());
            assertFalse(sessionExists(partialSid));
        } finally {
            retentionProperties.setBatchSize(3);
            retentionProperties.setMaxBatchesPerRun(20);
        }
    }

    @Test
    void respectsOverriddenRetentionDurations() throws Exception {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
        truncateRetentionTables();
        mutableClock.setInstant(BASE_INSTANT);

        long userId = seedTeacher("T80002");
        long delSid = insertSession(userId, T.minusDays(15), T.minusDays(8), null);
        insertToken(delSid, 1, T.minusDays(15), T.minusDays(8), null);
        long keepSid = insertSession(userId, T.minusDays(13), T.minusDays(6), null);
        insertToken(keepSid, 1, T.minusDays(13), T.minusDays(6), null);

        long delAuditId = insertAuditLog("USER_UPDATED", T.minusDays(91));
        long keepAuditId = insertAuditLog("USER_UPDATED", T.minusDays(89));

        try {
            retentionProperties.setSessionRetention(Duration.ofDays(7));
            retentionProperties.setAuditLogRetention(Duration.ofDays(90));
            RetentionCleanupResult result = dataRetentionService.cleanupAll();
            assertEquals(2L, result.tokensDeleted());
            assertEquals(1L, result.sessionsDeleted());
            assertEquals(1L, result.auditLogsDeleted());
            assertFalse(sessionExists(delSid));
            assertTrue(sessionExists(keepSid));
            assertFalse(auditExists(delAuditId));
            assertTrue(auditExists(keepAuditId));
        } finally {
            retentionProperties.setSessionRetention(Duration.ofDays(30));
            retentionProperties.setAuditLogRetention(Duration.ofDays(180));
        }
    }

    // Intentionally NOT annotated with @Configuration so @SpringBootTest still bootstraps LearnLoopApplication
    @EnableConfigurationProperties(DataRetentionProperties.class)
    static class BindingTestConfig {
        @Bean
        IDataRetentionService noopRetentionService() {
            return new IDataRetentionService() {
                @Override
                public RetentionCleanupResult cleanupAll() {
                    return new RetentionCleanupResult(0, 0, 0);
                }

                @Override
                public long cleanupExpiredTokens() {
                    return 0;
                }

                @Override
                public long cleanupExpiredSessions() {
                    return 0;
                }

                @Override
                public long cleanupExpiredAuditLogs() {
                    return 0;
                }
            };
        }
    }

    @Test
    void bindsSpringPropertiesAndTogglesSchedulerConditionally() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(BindingTestConfig.class, DataRetentionScheduler.class);

        runner.withPropertyValues(
                "learnloop.retention.enabled=true",
                "learnloop.retention.cron=0 0 4 * * *",
                "learnloop.retention.zone=Asia/Shanghai",
                "learnloop.retention.session-retention=P7D",
                "learnloop.retention.audit-log-retention=P90D",
                "learnloop.retention.batch-size=123",
                "learnloop.retention.max-batches-per-run=5"
        ).run(ctx -> {
            DataRetentionProperties bound = ctx.getBean(DataRetentionProperties.class);
            assertEquals(Duration.ofDays(7), bound.getSessionRetention());
            assertEquals(Duration.ofDays(90), bound.getAuditLogRetention());
            assertEquals(123, bound.getBatchSize());
            assertEquals(5, bound.getMaxBatchesPerRun());
            assertEquals("0 0 4 * * *", bound.getCron());
            assertEquals("Asia/Shanghai", bound.getZone());
            assertTrue(ctx.containsBean("dataRetentionScheduler"));
        });

        runner.withPropertyValues("learnloop.retention.enabled=false")
                .run(ctx -> assertFalse(ctx.containsBean("dataRetentionScheduler")));
    }

    private void truncateRetentionTables() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DELETE FROM sys_session_token");
            stmt.executeUpdate("DELETE FROM sys_session");
            stmt.executeUpdate("DELETE FROM sys_audit_log");
            stmt.executeUpdate("DELETE FROM sys_audit_outbox");
        }
    }

    private long seedTeacher(String username) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long existing = queryLongOrDefault(conn,
                    "SELECT id FROM sys_user WHERE lower(btrim(username)) = lower(btrim('" + username + "'))", -1L);
            if (existing > 0) {
                return existing;
            }
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) "
                            + "VALUES (?, ?, '留存测试教师', 'teacher', 'ENABLED', false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ResultSet rs = ps.executeQuery();
                assertTrue(rs.next());
                userId = rs.getLong(1);
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = 'teacher'")) {
                ps.setLong(1, userId);
                ps.executeUpdate();
            }
            return userId;
        }
    }

    private long insertSession(long userId, LocalDateTime loginAt, LocalDateTime expiresAt, LocalDateTime revokedAt) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO sys_session (user_id, client_type, login_at, last_active_at, expires_at, revoked_at, revoke_reason) "
                             + "VALUES (?, 'Web', ?, ?, ?, ?, ?) RETURNING id")) {
            ps.setLong(1, userId);
            ps.setObject(2, loginAt);
            ps.setObject(3, loginAt);
            ps.setObject(4, expiresAt);
            if (revokedAt == null) {
                ps.setNull(5, java.sql.Types.TIMESTAMP);
                ps.setNull(6, java.sql.Types.VARCHAR);
            } else {
                ps.setObject(5, revokedAt);
                ps.setString(6, "TEST_REVOKE");
            }
            ResultSet rs = ps.executeQuery();
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private void setSessionTimes(long sessionId, LocalDateTime loginAt, LocalDateTime expiresAt, LocalDateTime revokedAt) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE sys_session SET login_at = ?, last_active_at = ?, expires_at = ?, revoked_at = ? WHERE id = ?");
             PreparedStatement psTok = conn.prepareStatement(
                     "UPDATE sys_session_token SET refresh_expires_at = ? WHERE session_id = ?")) {
            ps.setObject(1, loginAt);
            ps.setObject(2, loginAt);
            ps.setObject(3, expiresAt);
            if (revokedAt == null) {
                ps.setNull(4, java.sql.Types.TIMESTAMP);
            } else {
                ps.setObject(4, revokedAt);
            }
            ps.setLong(5, sessionId);
            ps.executeUpdate();
            psTok.setObject(1, expiresAt);
            psTok.setLong(2, sessionId);
            psTok.executeUpdate();
        }
    }

    private void insertToken(long sessionId, int generation, LocalDateTime issuedAt,
                             LocalDateTime expiresAt, LocalDateTime rotatedAt) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] accessHash = sha.digest(("acc-" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8));
        byte[] refreshHash = sha.digest(("ref-" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8));
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO sys_session_token (session_id, generation, access_token_hash, refresh_token_hash, "
                             + "issued_at, access_expires_at, refresh_expires_at, rotated_at) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, sessionId);
            ps.setInt(2, generation);
            ps.setBytes(3, accessHash);
            ps.setBytes(4, refreshHash);
            ps.setObject(5, issuedAt);
            ps.setObject(6, expiresAt);
            ps.setObject(7, expiresAt);
            if (rotatedAt == null) {
                ps.setNull(8, java.sql.Types.TIMESTAMP);
            } else {
                ps.setObject(8, rotatedAt);
            }
            ps.executeUpdate();
        }
    }

    private long insertAuditLog(String eventType, LocalDateTime occurredAt) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO sys_audit_log (event_id, event_type, result, detail, occurred_at) "
                             + "VALUES (?, ?, 'SUCCESS', '{}'::jsonb, ?) RETURNING id")) {
            ps.setString(1, UUID.randomUUID().toString());
            ps.setString(2, eventType);
            ps.setObject(3, occurredAt);
            ResultSet rs = ps.executeQuery();
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private void insertOutboxRow(String eventId, LocalDateTime createdAt) throws Exception {
        String payload = String.format(
                "{\"eventId\":\"%s\",\"eventType\":\"SESSION_REVOKED\",\"actorUserId\":1,\"targetUserId\":1,"
                        + "\"sessionId\":1,\"clientType\":\"Web\",\"ipAddress\":\"127.0.0.1\",\"result\":\"SUCCESS\","
                        + "\"reasonCode\":\"ADMIN_FORCE_LOGOUT\",\"detail\":{\"reason\":\"ADMIN_FORCE_LOGOUT\"},"
                        + "\"occurredAt\":\"%s\"}",
                eventId, createdAt.toInstant(ZoneOffset.UTC)
        );
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO sys_audit_outbox (event_id, event_type, payload, retry_count, next_retry_at, created_at) "
                             + "VALUES (?, 'SESSION_REVOKED', CAST(? AS jsonb), 0, ?, ?)")) {
            ps.setString(1, eventId);
            ps.setString(2, payload);
            ps.setObject(3, LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
            ps.setObject(4, createdAt);
            ps.executeUpdate();
        }
    }

    private String loginAndGetRefreshCookie(HttpClient client, String username) throws Exception {
        String body = "{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}";
        HttpResponse<String> res = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/login"))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode(), res.body());
        String setCookie = res.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("ll_web_refresh="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing ll_web_refresh"));
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    private HttpResponse<String> refresh(HttpClient client, String cookie) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/refresh"))
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Cookie", cookie)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private boolean sessionExists(long id) throws Exception {
        return countScalar("SELECT COUNT(*) FROM sys_session WHERE id = " + id) == 1;
    }

    private boolean auditExists(long id) throws Exception {
        return countScalar("SELECT COUNT(*) FROM sys_audit_log WHERE id = " + id) == 1;
    }

    private long countTokensBySession(long sessionId) throws Exception {
        return countScalar("SELECT COUNT(*) FROM sys_session_token WHERE session_id = " + sessionId);
    }

    private long countOutboxByEventId(String eventId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM sys_audit_outbox WHERE event_id = ?")) {
            ps.setString(1, eventId);
            ResultSet rs = ps.executeQuery();
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private long countAuditByEventId(String eventId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM sys_audit_log WHERE event_id = ?")) {
            ps.setString(1, eventId);
            ResultSet rs = ps.executeQuery();
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private long countReuseDetectedEvents(long sessionId) throws Exception {
        return countScalar("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'TOKEN_REUSE_DETECTED' AND session_id = " + sessionId);
    }

    private long countTable(String table) throws Exception {
        return countScalar("SELECT COUNT(*) FROM " + table);
    }

    private long countScalar(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private static long queryLongOrDefault(Connection conn, String sql, long fallback) throws Exception {
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            return rs.next() ? rs.getLong(1) : fallback;
        }
    }

    private static String extractJsonString(String json, String key) {
        String marker = "\"" + key + "\":\"";
        int idx = json.indexOf(marker);
        if (idx < 0) return null;
        int start = idx + marker.length();
        int end = json.indexOf('"', start);
        return end > start ? json.substring(start, end) : null;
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
