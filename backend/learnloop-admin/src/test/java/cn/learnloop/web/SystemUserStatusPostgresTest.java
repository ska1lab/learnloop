package cn.learnloop.web;

import cn.learnloop.system.system.mapper.SysAuditMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.OpaqueTokenService;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.redisson.api.RedissonClient;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.2 T13（#42）账号启停、独立管理员并发保护与 D05 审计补偿真实 PostgreSQL + Redis 集成测试（B07、B08、C06、D03、D05、D07）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SystemUserStatusPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t13_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t13:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "StatusTestPassphrase-2026!";

    static final AtomicBoolean SIMULATE_REDIS_DOWN = new AtomicBoolean(false);
    static final AtomicBoolean FAIL_OUTBOX_INSERT = new AtomicBoolean(false);
    static final AtomicBoolean FAIL_AUDIT_INSERT = new AtomicBoolean(false);

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private OpaqueTokenService opaqueTokenService;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private SysAuditMapper sysAuditMapper;

    @TestConfiguration
    static class FaultProxyConfig {
        @Bean
        static BeanPostProcessor statusFaultPostProcessor() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                    if (bean instanceof RedissonClient realClient) {
                        return Proxy.newProxyInstance(
                                RedissonClient.class.getClassLoader(),
                                new Class<?>[]{RedissonClient.class},
                                (proxy, method, args) -> {
                                    if (SIMULATE_REDIS_DOWN.get() && !"shutdown".equals(method.getName())) {
                                        throw new RuntimeException("Simulated Redis outage");
                                    }
                                    return method.invoke(realClient, args);
                                }
                        );
                    }
                    if (bean instanceof SysAuditMapper realMapper) {
                        return Proxy.newProxyInstance(
                                SysAuditMapper.class.getClassLoader(),
                                new Class<?>[]{SysAuditMapper.class},
                                (proxy, method, args) -> {
                                    if (FAIL_OUTBOX_INSERT.get() && "insertOutbox".equals(method.getName())) {
                                        throw new DataAccessResourceFailureException("Simulated outbox failure");
                                    }
                                    if (FAIL_AUDIT_INSERT.get() && "insertAuditLogIgnoreDuplicate".equals(method.getName())) {
                                        throw new DataAccessResourceFailureException("Simulated audit log failure");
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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "8");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "2");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
    }

    @AfterAll
    static void tearDownRedisPrefix() {
        SIMULATE_REDIS_DOWN.set(false);
        FAIL_OUTBOX_INSERT.set(false);
        FAIL_AUDIT_INSERT.set(false);
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
    }

    @ExtendWith(OutputCaptureExtension.class)
    @Test
    void enforcesScopeSelfProtectionRevocationCacheConsistencyConcurrencyAndAuditOutbox(CapturedOutput output) throws Exception {
        SIMULATE_REDIS_DOWN.set(false);
        FAIL_OUTBOX_INSERT.set(false);
        FAIL_AUDIT_INSERT.set(false);
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);

        long adminA = seedUser("t13_admin_a", "管理员甲", "admin", "ENABLED", false, new String[]{"admin"});
        long adminB = seedUser("t13_admin_b", "管理员乙", "admin", "ENABLED", false, new String[]{"admin"});
        long dualTeacher = seedUser("t13_dual", "兼管教师", "teacher", "ENABLED", false, new String[]{"teacher", "admin"});
        long otherDual = seedUser("t13_dual_2", "兼管教师二", "teacher", "ENABLED", false, new String[]{"teacher", "admin"});
        long normalTeacher = seedUser("t13_teacher", "普通教师", "teacher", "ENABLED", false, new String[]{"teacher"});
        long mustChangeUser = seedUser("t13_mustchg", "待改密教师", "teacher", "ENABLED", true, new String[]{"teacher"});

        HttpClient client = HttpClient.newHttpClient();
        RedissonClient rawRedis = TestRedisClientFactory.create();
        try {
            LoginSession sessionAdminA = login(client, "t13_admin_a");
            LoginSession sessionAdminB = login(client, "t13_admin_b");
            LoginSession sessionDual = login(client, "t13_dual");
            LoginSession sessionNormal = login(client, "t13_teacher");

            // 1. Scope, self-protection, unknown field, nonexistent user
            assertEquals(403, putStatus(client, sessionNormal.accessToken(), dualTeacher, "{\"status\":\"DISABLED\"}").statusCode());
            assertEquals(403, putStatus(client, sessionDual.accessToken(), adminA, "{\"status\":\"DISABLED\"}").statusCode());
            assertEquals(403, putStatus(client, sessionDual.accessToken(), otherDual, "{\"status\":\"DISABLED\"}").statusCode());
            assertEquals(403, putStatus(client, sessionDual.accessToken(), dualTeacher, "{\"status\":\"DISABLED\"}").statusCode());
            // Operator session preserved after 403
            assertEquals(200, getMe(client, sessionDual.accessToken()).statusCode());

            // Independent admin cannot disable self
            HttpResponse<String> selfResp = putStatus(client, sessionAdminA.accessToken(), adminA, "{\"status\":\"DISABLED\"}");
            assertEquals(200, selfResp.statusCode());
            assertTrue(selfResp.body().contains("\"code\":400"), selfResp.body());

            // Unknown fields & invalid status & nonexistent target
            assertTrue(putStatus(client, sessionAdminA.accessToken(), normalTeacher,
                    "{\"status\":\"DISABLED\",\"roles\":[\"admin\"]}").body().contains("\"code\":400"));
            assertTrue(putStatus(client, sessionAdminA.accessToken(), normalTeacher,
                    "{\"status\":\"FROZEN\"}").body().contains("\"code\":400"));
            assertTrue(putStatus(client, sessionAdminA.accessToken(), 999999L,
                    "{\"status\":\"DISABLED\"}").body().contains("\"code\":101003"));

            // 2. C06 + D03 + A06 + restricted credential revocation + re-enable requires re-login
            LoginSession targetFirst = login(client, "t13_teacher");
            String firstCacheKey = REDIS_PREFIX + "auth:at:" + opaqueTokenService.sha256Hex(targetFirst.accessToken());
            assertEquals(200, getMe(client, targetFirst.accessToken()).statusCode());
            assertTrue(rawRedis.getBucket(firstCacheKey).isExists(), "Target token must be cached in Redis before outage");

            // Issue restricted password-change credential for mustChangeUser
            HttpResponse<String> restrictedLogin = loginRaw(client, "t13_mustchg", PASS);
            String pwChgToken = extractJsonString(restrictedLogin.body(), "changePasswordToken");
            assertNotNull(pwChgToken);

            // Simulate Redis outage while disabling normalTeacher -> stale Redis key stays intact
            SIMULATE_REDIS_DOWN.set(true);
            HttpResponse<String> disableResp = putStatus(client, sessionAdminA.accessToken(), normalTeacher, "{\"status\":\"DISABLED\"}");
            assertEquals(200, disableResp.statusCode());
            assertTrue(disableResp.body().contains("\"code\":0"), disableResp.body());
            assertTrue(rawRedis.getBucket(firstCacheKey).isExists(), "Stale cache key simulates missed eviction during outage");

            // Restore Redis: stale cache MUST NOT allow old token!
            SIMULATE_REDIS_DOWN.set(false);
            HttpResponse<String> oldMeAfterRecovery = getMe(client, targetFirst.accessToken());
            assertEquals(401, oldMeAfterRecovery.statusCode());
            assertTrue(oldMeAfterRecovery.body().contains("\"code\":100003"), oldMeAfterRecovery.body());
            assertFalse(rawRedis.getBucket(firstCacheKey).isExists(), "Stale key must be evicted upon authoritative rejection");
            assertEquals(401, getMe(client, sessionNormal.accessToken()).statusCode());
            assertEquals(401, refresh(client, targetFirst.refreshCookie()).statusCode());

            // Disabled account login uses uniform rejection identical to wrong-password response (no status disclosure)
            HttpResponse<String> disabledLogin = loginRaw(client, "t13_teacher", PASS);
            HttpResponse<String> wrongPassLogin = loginRaw(client, "t13_mustchg", "WrongPass-2026!");
            assertEquals(200, disabledLogin.statusCode());
            assertEquals(wrongPassLogin.statusCode(), disabledLogin.statusCode());
            assertEquals(wrongPassLogin.body(), disabledLogin.body());
            assertTrue(disabledLogin.body().contains("\"code\":100010"), disabledLogin.body());
            assertTrue(disabledLogin.body().contains("账号或密码错误"), disabledLogin.body());

            // Profile, username and history retained; credential_version incremented
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement ps = conn.prepareStatement("SELECT username, real_name, status, credential_version FROM sys_user WHERE id = ?")) {
                ps.setLong(1, normalTeacher);
                ResultSet rs = ps.executeQuery();
                assertTrue(rs.next());
                assertEquals("t13_teacher", rs.getString(1));
                assertEquals("普通教师", rs.getString(2));
                assertEquals("DISABLED", rs.getString(3));
                assertTrue(rs.getLong(4) >= 2L);
            }

            // Disable mustChangeUser -> restricted token immediately invalid even after re-enable
            assertTrue(putStatus(client, sessionAdminA.accessToken(), mustChangeUser, "{\"status\":\"DISABLED\"}")
                    .body().contains("\"code\":0"));
            HttpResponse<String> pwChgDisabled = submitRequiredPasswordChange(client, pwChgToken);
            assertEquals(401, pwChgDisabled.statusCode());
            assertTrue(pwChgDisabled.body().contains("\"code\":100005"), pwChgDisabled.body());

            assertTrue(putStatus(client, sessionAdminA.accessToken(), mustChangeUser, "{\"status\":\"ENABLED\"}")
                    .body().contains("\"code\":0"));
            HttpResponse<String> pwChgReEnabled = submitRequiredPasswordChange(client, pwChgToken);
            assertEquals(401, pwChgReEnabled.statusCode());
            assertTrue(pwChgReEnabled.body().contains("\"code\":100005"), pwChgReEnabled.body());

            // Re-enable normalTeacher: old sessions stay 401, must log in freshly
            assertTrue(putStatus(client, sessionAdminA.accessToken(), normalTeacher, "{\"status\":\"ENABLED\"}")
                    .body().contains("\"code\":0"));
            assertEquals(401, getMe(client, targetFirst.accessToken()).statusCode());
            assertEquals(401, refresh(client, targetFirst.refreshCookie()).statusCode());
            LoginSession freshAfterEnable = login(client, "t13_teacher");
            assertEquals(200, getMe(client, freshAfterEnable.accessToken()).statusCode());

            // 3. B07 & B08: Last 2 independent admins concurrently disable each other across 3 rounds
            for (int round = 0; round < 3; round++) {
                enableAdminsInDb(adminA, adminB);
                LoginSession roundA = login(client, "t13_admin_a");
                LoginSession roundB = login(client, "t13_admin_b");
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch go = new CountDownLatch(1);
                ExecutorService pool = Executors.newFixedThreadPool(2);
                try {
                    Future<HttpResponse<String>> fA = pool.submit(() -> {
                        ready.countDown();
                        go.await();
                        return putStatus(client, roundA.accessToken(), adminB, "{\"status\":\"DISABLED\"}");
                    });
                    Future<HttpResponse<String>> fB = pool.submit(() -> {
                        ready.countDown();
                        go.await();
                        return putStatus(client, roundB.accessToken(), adminA, "{\"status\":\"DISABLED\"}");
                    });
                    ready.await();
                    go.countDown();
                    HttpResponse<String> rA = fA.get();
                    HttpResponse<String> rB = fB.get();

                    int successCount = (rA.body().contains("\"code\":0") ? 1 : 0)
                            + (rB.body().contains("\"code\":0") ? 1 : 0);
                    int rejectedCount = (rA.body().contains("\"code\":400") ? 1 : 0)
                            + (rB.body().contains("\"code\":400") ? 1 : 0);
                    assertEquals(1, successCount, "Round " + round + " rA=" + rA.body() + " rB=" + rB.body());
                    assertEquals(1, rejectedCount, "Round " + round + " rA=" + rA.body() + " rB=" + rB.body());
                } finally {
                    pool.shutdownNow();
                }

                assertEquals(1L, countEnabledIndependentAdmins());
                boolean adminAEnabled = isEnabled(adminA);
                assertEquals(adminAEnabled ? 200 : 401, getMe(client, roundA.accessToken()).statusCode());
                assertEquals(adminAEnabled ? 401 : 200, getMe(client, roundB.accessToken()).statusCode());
            }

            // Re-enable whichever admin was disabled so adminA is active again for D05 checks
            enableAdminsInDb(adminA, adminB);
            LoginSession activeAdmin = login(client, "t13_admin_a");
            LoginSession d05Target = login(client, "t13_teacher");

            // 4. D05: Fault injection
            // 4a. Outbox insert failure on disable MUST fail and roll back status & session revocation
            FAIL_OUTBOX_INSERT.set(true);
            HttpResponse<String> disableTxFail = putStatus(client, activeAdmin.accessToken(), normalTeacher, "{\"status\":\"DISABLED\"}");
            FAIL_OUTBOX_INSERT.set(false);
            assertEquals(503, disableTxFail.statusCode(), disableTxFail.body());
            assertTrue(isEnabled(normalTeacher), "Disable must roll back when outbox enqueue fails");
            assertEquals(200, getMe(client, d05Target.accessToken()).statusCode(), "Session must remain active on rollback");

            // 4b. Audit direct-insert failure on enable MUST fail and roll back enable
            assertTrue(putStatus(client, activeAdmin.accessToken(), normalTeacher, "{\"status\":\"DISABLED\"}")
                    .body().contains("\"code\":0"));
            assertFalse(isEnabled(normalTeacher));

            FAIL_AUDIT_INSERT.set(true);
            HttpResponse<String> enableAuditFail = putStatus(client, activeAdmin.accessToken(), normalTeacher, "{\"status\":\"ENABLED\"}");
            FAIL_AUDIT_INSERT.set(false);
            assertEquals(503, enableAuditFail.statusCode(), enableAuditFail.body());
            assertFalse(isEnabled(normalTeacher), "Enable must roll back when USER_ENABLED audit write fails");

            // 4c. Formal audit write failure on disable: disable SUCCEEDS immediately, outbox retains pending events,
            //     and after recovery concurrent + duplicate replay produces EXACTLY ONE formal audit log per event_id!
            assertTrue(putStatus(client, activeAdmin.accessToken(), normalTeacher, "{\"status\":\"ENABLED\"}")
                    .body().contains("\"code\":0"));
            LoginSession d05OutboxTarget = login(client, "t13_teacher");
            auditLogService.flushOutboxBatch(100);
            clearOutbox();

            FAIL_AUDIT_INSERT.set(true);
            HttpResponse<String> disableWithAuditDown = putStatus(client, activeAdmin.accessToken(), normalTeacher, "{\"status\":\"DISABLED\"}");
            assertEquals(200, disableWithAuditDown.statusCode(), disableWithAuditDown.body());
            assertTrue(disableWithAuditDown.body().contains("\"code\":0"));
            assertFalse(isEnabled(normalTeacher));
            assertEquals(401, getMe(client, d05OutboxTarget.accessToken()).statusCode());

            String userDisabledEventId;
            String userDisabledPayload;
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT event_id, payload::text, retry_count FROM sys_audit_outbox WHERE event_type = 'USER_DISABLED'")) {
                ResultSet rs = ps.executeQuery();
                assertTrue(rs.next(), "USER_DISABLED must remain in outbox when formal audit insert fails");
                userDisabledEventId = rs.getString(1);
                userDisabledPayload = rs.getString(2);
                assertEquals(1, rs.getInt(3), "Coalesced afterCommit flush must run once and increment retry_count to 1");
                assertFalse(rs.next());
            }

            // Recover audit DB write, force due, flush concurrently across 4 workers
            FAIL_AUDIT_INSERT.set(false);
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement ps = conn.prepareStatement(
                         "UPDATE sys_audit_outbox SET next_retry_at = ?")) {
                ps.setObject(1, LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
                ps.executeUpdate();
            }

            ExecutorService replayPool = Executors.newFixedThreadPool(4);
            try {
                Callable<Integer> flushTask = () -> auditLogService.flushOutboxBatch(20);
                List<Future<Integer>> results = replayPool.invokeAll(List.of(flushTask, flushTask, flushTask, flushTask));
                int totalFlushed = 0;
                for (Future<Integer> f : results) {
                    totalFlushed += f.get();
                }
                assertTrue(totalFlushed >= 2, "Should flush USER_DISABLED + SESSION_REVOKED rows");
            } finally {
                replayPool.shutdownNow();
            }

            // Re-insert identical event_id to simulate duplicate replay after crash -> STILL exactly 1 formal log
            LocalDateTime dueNow = LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1);
            sysAuditMapper.insertOutbox(userDisabledEventId, "USER_DISABLED", userDisabledPayload, dueNow, dueNow);
            assertEquals(1, auditLogService.flushOutboxBatch(20));

            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement psLog = conn.prepareStatement("SELECT COUNT(*) FROM sys_audit_log WHERE event_id = ?");
                 PreparedStatement psOutbox = conn.prepareStatement("SELECT COUNT(*) FROM sys_audit_outbox")) {
                psLog.setString(1, userDisabledEventId);
                ResultSet rsLog = psLog.executeQuery();
                rsLog.next();
                assertEquals(1, rsLog.getInt(1), "Duplicate outbox replay must keep exactly 1 formal audit row");

                ResultSet rsOutbox = psOutbox.executeQuery();
                rsOutbox.next();
                assertEquals(0, rsOutbox.getInt(1));
            }

            // 5. D07: verify no secrets leaked in logs or audit tables
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                ResultSet rs = stmt.executeQuery("SELECT COALESCE(json_agg(l)::text, '') FROM sys_audit_log l");
                rs.next();
                String auditDump = rs.getString(1);
                for (String secret : List.of(PASS, targetFirst.accessToken(), sessionAdminA.accessToken(), pwChgToken)) {
                    assertFalse(auditDump.contains(secret), "Audit log must not contain secrets");
                    assertFalse(output.getAll().contains(secret), "Application logs must not contain secrets");
                }
            }
        } finally {
            SIMULATE_REDIS_DOWN.set(false);
            FAIL_OUTBOX_INSERT.set(false);
            FAIL_AUDIT_INSERT.set(false);
            rawRedis.shutdown();
        }
    }

    private void enableAdminsInDb(long adminA, long adminB) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("UPDATE sys_user SET status = 'ENABLED' WHERE id IN (?, ?)")) {
            ps.setLong(1, adminA);
            ps.setLong(2, adminB);
            ps.executeUpdate();
        }
    }

    private long countEnabledIndependentAdmins() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sys_user WHERE user_type = 'admin' AND status = 'ENABLED' AND deleted = FALSE");
            rs.next();
            return rs.getLong(1);
        }
    }

    private boolean isEnabled(long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT status FROM sys_user WHERE id = ?")) {
            ps.setLong(1, userId);
            ResultSet rs = ps.executeQuery();
            assertTrue(rs.next());
            return "ENABLED".equals(rs.getString(1));
        }
    }

    private void clearOutbox() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DELETE FROM sys_audit_outbox");
        }
    }

    private long seedUser(String username,
                          String realName,
                          String userType,
                          String status,
                          boolean mustChange,
                          String[] roles) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, ?, ?, ?, ?) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
                ps.setString(4, userType);
                ps.setString(5, status);
                ps.setBoolean(6, mustChange);
                ResultSet rs = ps.executeQuery();
                rs.next();
                userId = rs.getLong(1);
            }
            for (String role : roles) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = ?")) {
                    ps.setLong(1, userId);
                    ps.setString(2, role);
                    ps.executeUpdate();
                }
            }
            return userId;
        }
    }

    private LoginSession login(HttpClient client, String username) throws Exception {
        HttpResponse<String> resp = loginRaw(client, username, PASS);
        assertEquals(200, resp.statusCode(), resp.body());
        String token = extractJsonString(resp.body(), "accessToken");
        assertNotNull(token, resp.body());
        String cookie = resp.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        return new LoginSession(token, cookie);
    }

    private HttpResponse<String> loginRaw(HttpClient client, String username, String password) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/login"))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> putStatus(HttpClient client, String bearer, long userId, String body) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/system/users/" + userId + "/status"))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Authorization", "Bearer " + bearer)
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> getMe(HttpClient client, String bearer) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/me"))
                .header("Authorization", "Bearer " + bearer)
                .GET()
                .build(), HttpResponse.BodyHandlers.ofString());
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

    private HttpResponse<String> submitRequiredPasswordChange(HttpClient client, String pwChgToken) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/change-required-password"))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("X-Password-Change-Token", pwChgToken)
                .POST(HttpRequest.BodyPublishers.ofString("{\"newPassword\":\"UpdatedStrongPass-2026!\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private record LoginSession(String accessToken, String refreshCookie) {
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
