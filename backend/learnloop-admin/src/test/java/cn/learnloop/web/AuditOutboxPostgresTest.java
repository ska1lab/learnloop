package cn.learnloop.web;

import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysAuditMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.AuthServiceImpl;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P0-11 审计补偿表（outbox）重试、单条隔离、并发 SKIP LOCKED 幂等与撤销事务回滚集成测试。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuditOutboxPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_outbox_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:outbox:" + TEST_ID + ":";

    static final AtomicBoolean FAIL_OUTBOX_INSERT = new AtomicBoolean(false);
    static volatile String FAIL_AUDIT_EVENT_ID = null;

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private AuthServiceImpl authService;

    @Autowired
    private SysAuditMapper sysAuditMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @TestConfiguration
    static class AuditFaultProxyConfig {
        @Bean
        static BeanPostProcessor auditFaultPostProcessor() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                    if (bean instanceof SysAuditMapper realMapper) {
                        return Proxy.newProxyInstance(
                                SysAuditMapper.class.getClassLoader(),
                                new Class<?>[]{SysAuditMapper.class},
                                (proxy, method, args) -> {
                                    if (FAIL_OUTBOX_INSERT.get() && "insertOutbox".equals(method.getName())) {
                                        throw new org.springframework.dao.DataAccessResourceFailureException("Simulated outbox insert failure");
                                    }
                                    if (FAIL_AUDIT_EVENT_ID != null
                                            && "insertAuditLogIgnoreDuplicate".equals(method.getName())
                                            && FAIL_AUDIT_EVENT_ID.equals(args[0])) {
                                        throw new org.springframework.dao.DataAccessResourceFailureException("Simulated audit insert failure");
                                    }
                                    return method.invoke(realMapper, args);
                                }
                        );
                    }
                    return bean;
                }
            };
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
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
    }

    @AfterAll
    static void tearDownRedisPrefix() {
        FAIL_OUTBOX_INSERT.set(false);
        FAIL_AUDIT_EVENT_ID = null;
        Config config = new Config();
        config.useSingleServer().setAddress("redis://" + envOrDefault("REDIS_HOST", "127.0.0.1") + ":" + envOrDefault("REDIS_PORT", "6379"));
        RedissonClient client = Redisson.create(config);
        try {
            client.getKeys().deleteByPattern(REDIS_PREFIX + "*");
        } finally {
            client.shutdown();
        }
    }

    @Test
    void retriesBadRowWithoutBlockingHealthyRowDeduplicatesConcurrentlyAndRollsBackFailedRevocation() throws Exception {
        FAIL_OUTBOX_INSERT.set(false);
        FAIL_AUDIT_EVENT_ID = null;

        try {
            String badEventId = UUID.randomUUID().toString();
            String goodEventId = UUID.randomUUID().toString();
            LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1);

            insertOutboxRow(badEventId, nowUtc);
            insertOutboxRow(goodEventId, nowUtc);

            // 1. Simulated insert failure on bad row: bad row stays with retry_count=1 and future next_retry_at,
            //    while healthy row in the same batch STILL flushes cleanly!
            FAIL_AUDIT_EVENT_ID = badEventId;
            int flushedFirst = auditLogService.flushOutboxBatch(10);
            assertEquals(1, flushedFirst);

            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement psBad = conn.prepareStatement("SELECT retry_count, next_retry_at > (NOW() AT TIME ZONE 'UTC') FROM sys_audit_outbox WHERE event_id = ?");
                 PreparedStatement psGood = conn.prepareStatement("SELECT COUNT(*) FROM sys_audit_log WHERE event_id = ?")) {
                psBad.setString(1, badEventId);
                ResultSet rsBad = psBad.executeQuery();
                assertTrue(rsBad.next());
                assertEquals(1, rsBad.getInt(1));
                assertTrue(rsBad.getBoolean(2), "next_retry_at must be pushed into the future");

                psGood.setString(1, goodEventId);
                ResultSet rsGood = psGood.executeQuery();
                rsGood.next();
                assertEquals(1, rsGood.getInt(1));
            }

            // 2. Make bad row due again and run concurrent duplicate flushOutboxBatch calls -> EXACTLY 1 audit row written
            FAIL_AUDIT_EVENT_ID = null;
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement ps = conn.prepareStatement("UPDATE sys_audit_outbox SET next_retry_at = ? WHERE event_id = ?")) {
                ps.setObject(1, LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
                ps.setString(2, badEventId);
                ps.executeUpdate();
            }
            ExecutorService pool = Executors.newFixedThreadPool(4);
            try {
                Callable<Integer> task = () -> auditLogService.flushOutboxBatch(10);
                List<Future<Integer>> futures = pool.invokeAll(List.of(task, task, task, task));
                int totalFlushed = 0;
                for (Future<Integer> f : futures) {
                    totalFlushed += f.get();
                }
                assertEquals(1, totalFlushed, "SKIP LOCKED must ensure only one worker claims and deletes the row");
            } finally {
                pool.shutdownNow();
            }

            // Re-insert same event_id outbox row to simulate crash replay after audit write -> STILL exactly 1 row in sys_audit_log!
            insertOutboxRow(badEventId, LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
            assertEquals(1, auditLogService.flushOutboxBatch(10));
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement psAudit = conn.prepareStatement("SELECT COUNT(*) FROM sys_audit_log WHERE event_id = ?");
                 PreparedStatement psOutbox = conn.prepareStatement("SELECT COUNT(*) FROM sys_audit_outbox WHERE event_id = ?")) {
                psAudit.setString(1, badEventId);
                ResultSet rsAudit = psAudit.executeQuery();
                rsAudit.next();
                assertEquals(1, rsAudit.getInt(1));

                psOutbox.setString(1, badEventId);
                ResultSet rsOutbox = psOutbox.executeQuery();
                rsOutbox.next();
                assertEquals(0, rsOutbox.getInt(1));
            }

            // 3. Failed revocation DB transaction (outbox enqueue fails) MUST roll back session revocation!
            long userId = seedUser("outbox_user");
            long sessionId = seedSession(userId);
            SysSession session = new SysSession();
            session.setId(sessionId);
            session.setUserId(userId);
            session.setClientType("Web");

            FAIL_OUTBOX_INSERT.set(true);
            assertThrows(RuntimeException.class, () ->
                    authService.revokeSessionInCurrentTx(session, userId, "LOGOUT", AuditEventType.LOGOUT, "127.0.0.1"));
            FAIL_OUTBOX_INSERT.set(false);

            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement ps = conn.prepareStatement("SELECT revoked_at FROM sys_session WHERE id = ?")) {
                ps.setLong(1, sessionId);
                ResultSet rs = ps.executeQuery();
                assertTrue(rs.next());
                assertEquals(null, rs.getTimestamp(1), "Session revocation must roll back when outbox enqueue fails");
            }
        } finally {
            FAIL_OUTBOX_INSERT.set(false);
            FAIL_AUDIT_EVENT_ID = null;
        }
    }

    private void insertOutboxRow(String eventId, LocalDateTime dueAt) {
        String payloadJson = String.format(
                "{\"eventId\":\"%s\",\"eventType\":\"SESSION_REVOKED\",\"actorUserId\":1,\"targetUserId\":1,"
                        + "\"sessionId\":1,\"clientType\":\"Web\",\"ipAddress\":\"127.0.0.1\",\"result\":\"SUCCESS\","
                        + "\"reasonCode\":\"LOGOUT\",\"detail\":{\"reason\":\"LOGOUT\"},\"occurredAt\":\"%s\"}",
                eventId, Instant.now()
        );
        sysAuditMapper.insertOutbox(eventId, "SESSION_REVOKED", payloadJson, dueAt, dueAt);
    }

    private long seedUser(String username) throws Exception {
        String hash = passwordEncoder.encode("OutboxPassphrase-2026!");
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) "
                             + "VALUES (?, ?, '补偿测试', 'teacher', 'ENABLED', false) RETURNING id")) {
            ps.setString(1, username);
            ps.setString(2, hash);
            ResultSet rs = ps.executeQuery();
            rs.next();
            return rs.getLong(1);
        }
    }

    private long seedSession(long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO sys_session (user_id, client_type, login_at, last_active_at, expires_at) "
                             + "VALUES (?, 'Web', NOW() AT TIME ZONE 'UTC', NOW() AT TIME ZONE 'UTC', NOW() AT TIME ZONE 'UTC' + INTERVAL '1 day') RETURNING id")) {
            ps.setLong(1, userId);
            ResultSet rs = ps.executeQuery();
            rs.next();
            return rs.getLong(1);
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
