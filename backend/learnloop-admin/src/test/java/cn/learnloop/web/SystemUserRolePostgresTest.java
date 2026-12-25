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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.2 T14（#43）教师兼任管理员、授权撤销与 D05 审计补偿真实 PostgreSQL + Redis 集成测试（B05、B06、B09、D03、D05、D07）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SystemUserRolePostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t14_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t14:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "RoleTestPassphrase-2026!";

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
        static BeanPostProcessor roleFaultPostProcessor() {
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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "6");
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
    void enforcesRoleRulesSessionRevocationCacheRecoveryAndAuditConsistency(CapturedOutput output) throws Exception {
        SIMULATE_REDIS_DOWN.set(false);
        FAIL_OUTBOX_INSERT.set(false);
        FAIL_AUDIT_INSERT.set(false);
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);

        long adminId = seedUser("t14_admin", "独立管理员", "admin", new String[]{"admin"});
        long dualId = seedUser("t14_dual", "兼管教师", "teacher", new String[]{"teacher", "admin"});
        long teacherId = seedUser("t14_teacher", "普通教师", "teacher", new String[]{"teacher"});
        long studentId = seedUser("t14_student", "普通学生", "student", new String[]{"student"});

        HttpClient client = HttpClient.newHttpClient();
        RedissonClient rawRedis = TestRedisClientFactory.create();
        try {
            LoginSession adminSession = login(client, "/api/web/auth/login", WEB_ORIGIN, "t14_admin");
            LoginSession dualSession = login(client, "/api/web/auth/login", WEB_ORIGIN, "t14_dual");
            LoginSession teacherSession = login(client, "/api/web/auth/login", WEB_ORIGIN, "t14_teacher");
            LoginSession studentSession = login(client, "/api/mobile/auth/login", MOBILE_ORIGIN, "t14_student");

            // 1. GET /api/web/system/roles (independent admin allowed, dual-role teacher denied)
            HttpResponse<String> rolesResp = get(client, "/api/web/system/roles", adminSession.accessToken());
            assertEquals(200, rolesResp.statusCode(), rolesResp.body());
            assertEquals("no-store", rolesResp.headers().firstValue("Cache-Control").orElse(""));
            assertTrue(rolesResp.body().contains("\"roleCode\":\"student\""), rolesResp.body());
            assertTrue(rolesResp.body().contains("\"roleCode\":\"teacher\""), rolesResp.body());
            assertTrue(rolesResp.body().contains("\"roleCode\":\"admin\""), rolesResp.body());

            // 2. B06: dual-role teacher cannot list roles or assign/revoke roles
            assertEquals(403, get(client, "/api/web/system/roles", dualSession.accessToken()).statusCode());
            assertEquals(403, putRoles(client, dualSession.accessToken(), teacherId, "{\"roles\":[\"teacher\",\"admin\"]}").statusCode());
            assertEquals(403, putRoles(client, dualSession.accessToken(), dualId, "{\"roles\":[\"teacher\"]}").statusCode());
            assertEquals(403, putRoles(client, dualSession.accessToken(), studentId, "{\"roles\":[\"student\",\"admin\"]}").statusCode());
            assertEquals(403, putRoles(client, dualSession.accessToken(), adminId, "{\"roles\":[\"admin\"]}").statusCode());
            assertEquals(200, get(client, "/api/web/auth/me", dualSession.accessToken()).statusCode());
            assertEquals(5, countAudit("MANAGEMENT_SCOPE_DENIED", dualId),
                    "B06: all 5 dual-role teacher role requests must record MANAGEMENT_SCOPE_DENIED");

            // 3. B09: student & normal teacher cannot modify own roles
            assertEquals(403, putRoles(client, studentSession.accessToken(), studentId, "{\"roles\":[\"student\",\"admin\"]}").statusCode());
            assertEquals(403, putRoles(client, teacherSession.accessToken(), teacherId, "{\"roles\":[\"teacher\",\"admin\"]}").statusCode());
            assertEquals(List.of("student"), queryRoles(studentId));
            assertEquals(List.of("teacher"), queryRoles(teacherId));
            assertEquals(1, countAudit("ACCESS_DENIED", studentId),
                    "B09: student cross-client/unauthorized role edit must record ACCESS_DENIED");
            assertEquals(1, countAudit("ACCESS_DENIED", teacherId),
                    "B09: normal teacher unauthorized role edit must record ACCESS_DENIED");

            // 4. Illegal combinations, self-modification, forged fields, nonexistent target
            assertTrue(putRoles(client, adminSession.accessToken(), adminId, "{\"roles\":[\"admin\"]}").body().contains("\"code\":400"));
            assertTrue(putRoles(client, adminSession.accessToken(), studentId, "{\"roles\":[\"student\",\"admin\"]}").body().contains("\"code\":400"));
            assertTrue(putRoles(client, adminSession.accessToken(), teacherId, "{\"roles\":[\"admin\"]}").body().contains("\"code\":400"));
            assertTrue(putRoles(client, adminSession.accessToken(), teacherId, "{\"roles\":[\"teacher\",\"student\"]}").body().contains("\"code\":400"));
            assertTrue(putRoles(client, adminSession.accessToken(), teacherId, "{\"roles\":[\"teacher\",\"admin\"],\"userType\":\"admin\"}").body().contains("\"code\":400"));
            assertTrue(putRoles(client, adminSession.accessToken(), teacherId, "{\"roles\":[\"teacher\",\"teacher\"]}").body().contains("\"code\":400"));
            assertTrue(putRoles(client, adminSession.accessToken(), teacherId, "{\"roles\":[\"unknown\"]}").body().contains("\"code\":400"));
            assertTrue(putRoles(client, adminSession.accessToken(), teacherId, "{\"roles\":[\" teacher \"]}").body().contains("\"code\":400"));
            assertTrue(putRoles(client, adminSession.accessToken(), 999999L, "{\"roles\":[\"teacher\",\"admin\"]}").body().contains("\"code\":101003"));
            assertEquals(List.of("teacher"), queryRoles(teacherId));
            assertEquals(403, get(client, "/api/web/system/users", teacherSession.accessToken()).statusCode());

            // 5. D05 (grant failure MUST roll back role insert AND session revocation)
            FAIL_AUDIT_INSERT.set(true);
            HttpResponse<String> grantFailResp = putRoles(client, adminSession.accessToken(), teacherId, "{\"roles\":[\"teacher\",\"admin\"]}");
            FAIL_AUDIT_INSERT.set(false);
            assertEquals(503, grantFailResp.statusCode(), grantFailResp.body());
            assertEquals(List.of("teacher"), queryRoles(teacherId), "Grant failure must roll back sys_user_role");
            assertEquals(200, get(client, "/api/web/auth/me", teacherSession.accessToken()).statusCode(),
                    "Grant failure must roll back session revocation");
            assertEquals(0, countOutbox(), "Grant failure must not leave outbox rows behind");
            assertEquals(0, countAudit("ROLE_GRANTED", adminId), "Failed grant must not write ROLE_GRANTED");

            // 6. B05: Grant admin role to normal teacher -> old session immediately invalid, re-login gets scoped admin access
            HttpResponse<String> grantOk = putRoles(client, adminSession.accessToken(), teacherId, "{\"roles\":[\"teacher\",\"admin\"]}");
            assertEquals(200, grantOk.statusCode(), grantOk.body());
            assertTrue(grantOk.body().contains("\"code\":0"), grantOk.body());
            assertEquals(List.of("admin", "teacher"), queryRoles(teacherId));
            assertEquals(1, countAudit("ROLE_GRANTED", adminId), "Successful grant must record ROLE_GRANTED");
            assertEquals(401, get(client, "/api/web/auth/me", teacherSession.accessToken()).statusCode());
            assertEquals(401, refresh(client, teacherSession.refreshCookie()).statusCode());

            LoginSession promotedSession = login(client, "/api/web/auth/login", WEB_ORIGIN, "t14_teacher");
            HttpResponse<String> promotedMe = get(client, "/api/web/auth/me", promotedSession.accessToken());
            assertEquals(200, promotedMe.statusCode());
            assertTrue(promotedMe.body().contains("\"userType\":\"teacher\""), promotedMe.body());
            assertTrue(promotedMe.body().contains("\"admin\""), promotedMe.body());
            assertTrue(promotedMe.body().contains("\"system:user:list\""), promotedMe.body());

            // Scoped user query allowed for promoted teacher, excluding independent & dual-role admins
            HttpResponse<String> usersForPromoted = get(client, "/api/web/system/users?pageNo=1&pageSize=20", promotedSession.accessToken());
            assertEquals(200, usersForPromoted.statusCode(), usersForPromoted.body());
            assertTrue(usersForPromoted.body().contains("t14_student"), usersForPromoted.body());
            assertFalse(usersForPromoted.body().contains("t14_admin"), usersForPromoted.body());
            assertFalse(usersForPromoted.body().contains("t14_dual"), usersForPromoted.body());

            // 7. D05 (revoke outbox failure MUST roll back role deletion & session revocation)
            FAIL_OUTBOX_INSERT.set(true);
            HttpResponse<String> revokeTxFail = putRoles(client, adminSession.accessToken(), teacherId, "{\"roles\":[\"teacher\"]}");
            FAIL_OUTBOX_INSERT.set(false);
            assertEquals(503, revokeTxFail.statusCode(), revokeTxFail.body());
            assertEquals(List.of("admin", "teacher"), queryRoles(teacherId));
            assertEquals(200, get(client, "/api/web/auth/me", promotedSession.accessToken()).statusCode());

            // 8. D03 + D05: Cache promoted teacher token in real Redis -> simulate Redis outage & formal audit insert failure -> revoke admin
            String promotedCacheKey = REDIS_PREFIX + "auth:at:" + opaqueTokenService.sha256Hex(promotedSession.accessToken());
            assertTrue(rawRedis.getBucket(promotedCacheKey).isExists(), "Promoted token must be cached in Redis");
            auditLogService.flushOutboxBatch(100);
            clearOutbox();

            SIMULATE_REDIS_DOWN.set(true);
            FAIL_AUDIT_INSERT.set(true);
            HttpResponse<String> revokeOk = putRoles(client, adminSession.accessToken(), teacherId, "{\"roles\":[\"teacher\"]}");
            assertEquals(200, revokeOk.statusCode(), revokeOk.body());
            assertTrue(revokeOk.body().contains("\"code\":0"), revokeOk.body());
            assertEquals(List.of("teacher"), queryRoles(teacherId));
            assertTrue(rawRedis.getBucket(promotedCacheKey).isExists(), "Stale cache key simulates missed eviction during outage");

            // Restore Redis: stale cache MUST NOT grant access to admin endpoints or /auth/me
            SIMULATE_REDIS_DOWN.set(false);
            HttpResponse<String> oldUsersAfterRevoke = get(client, "/api/web/system/users", promotedSession.accessToken());
            assertEquals(401, oldUsersAfterRevoke.statusCode());
            assertTrue(oldUsersAfterRevoke.body().contains("\"code\":100003"), oldUsersAfterRevoke.body());
            assertFalse(rawRedis.getBucket(promotedCacheKey).isExists(), "Stale key must be evicted on rejection");
            assertEquals(401, refresh(client, promotedSession.refreshCookie()).statusCode());

            // Verify outbox retained ROLE_REVOKED (single coalesced afterCommit attempt -> retry_count == 1)
            String roleRevokedEventId;
            String roleRevokedPayload;
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT event_id, payload::text, retry_count FROM sys_audit_outbox WHERE event_type = 'ROLE_REVOKED'")) {
                ResultSet rs = ps.executeQuery();
                assertTrue(rs.next(), "ROLE_REVOKED must stay in outbox when formal audit write fails");
                roleRevokedEventId = rs.getString(1);
                roleRevokedPayload = rs.getString(2);
                assertEquals(1, rs.getInt(3), "Coalesced afterCommit flush must run once");
                assertFalse(rs.next());
            }

            // Recover formal audit insert, verify re-login loses admin permissions, then flush concurrently & replay duplicate event_id
            FAIL_AUDIT_INSERT.set(false);
            LoginSession demotedSession = login(client, "/api/web/auth/login", WEB_ORIGIN, "t14_teacher");
            HttpResponse<String> demotedMe = get(client, "/api/web/auth/me", demotedSession.accessToken());
            assertEquals(200, demotedMe.statusCode());
            assertTrue(demotedMe.body().contains("\"roles\":[\"teacher\"]"), demotedMe.body());
            assertFalse(demotedMe.body().contains("system:"), demotedMe.body());
            assertTrue(demotedMe.body().contains("\"course:course:create\""), demotedMe.body());
            assertTrue(demotedMe.body().contains("\"course:course:list\""), demotedMe.body());
            assertEquals(403, get(client, "/api/web/system/users", demotedSession.accessToken()).statusCode());

            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement ps = conn.prepareStatement("UPDATE sys_audit_outbox SET next_retry_at = ?")) {
                ps.setObject(1, LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
                ps.executeUpdate();
            }
            ExecutorService pool = Executors.newFixedThreadPool(4);
            try {
                Callable<Integer> task = () -> auditLogService.flushOutboxBatch(20);
                List<Future<Integer>> futures = pool.invokeAll(List.of(task, task, task, task));
                int totalFlushed = 0;
                for (Future<Integer> f : futures) {
                    totalFlushed += f.get();
                }
                assertTrue(totalFlushed >= 2, "Should flush ROLE_REVOKED and SESSION_REVOKED rows");
            } finally {
                pool.shutdownNow();
            }

            LocalDateTime dueNow = LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1);
            sysAuditMapper.insertOutbox(roleRevokedEventId, "ROLE_REVOKED", roleRevokedPayload, dueNow, dueNow);
            assertEquals(1, auditLogService.flushOutboxBatch(20));

            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement psLog = conn.prepareStatement("SELECT COUNT(*) FROM sys_audit_log WHERE event_id = ?");
                 Statement stmt = conn.createStatement()) {
                psLog.setString(1, roleRevokedEventId);
                ResultSet rsLog = psLog.executeQuery();
                rsLog.next();
                assertEquals(1, rsLog.getInt(1), "Duplicate replay must keep strictly 1 ROLE_REVOKED audit log");

                ResultSet rsOutbox = stmt.executeQuery("SELECT COUNT(*) FROM sys_audit_outbox");
                rsOutbox.next();
                assertEquals(0, rsOutbox.getInt(1));

                ResultSet rsAuditDump = stmt.executeQuery("SELECT COALESCE(json_agg(l)::text, '') FROM sys_audit_log l");
                rsAuditDump.next();
                String dump = rsAuditDump.getString(1);
                for (String secret : List.of(PASS, teacherSession.accessToken(), promotedSession.accessToken(), adminSession.accessToken())) {
                    assertFalse(dump.contains(secret), "Audit log must not contain secrets");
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

    private List<String> queryRoles(long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT r.role_code FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id " +
                             "WHERE ur.user_id = ? ORDER BY r.role_code ASC")) {
            ps.setLong(1, userId);
            ResultSet rs = ps.executeQuery();
            java.util.ArrayList<String> roles = new java.util.ArrayList<>();
            while (rs.next()) {
                roles.add(rs.getString(1));
            }
            return roles;
        }
    }

    private int countAudit(String eventType, long actorUserId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = ? AND actor_user_id = ?")) {
            ps.setString(1, eventType);
            ps.setLong(2, actorUserId);
            ResultSet rs = ps.executeQuery();
            rs.next();
            return rs.getInt(1);
        }
    }

    private int countOutbox() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM sys_audit_outbox");
            rs.next();
            return rs.getInt(1);
        }
    }

    private void clearOutbox() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DELETE FROM sys_audit_outbox");
        }
    }

    private long seedUser(String username, String realName, String userType, String[] roles) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, ?, ?, 'ENABLED', false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
                ps.setString(4, userType);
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

    private LoginSession login(HttpClient client, String path, String origin, String username) throws Exception {
        HttpResponse<String> resp = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(), resp.body());
        String token = extractJsonString(resp.body(), "accessToken");
        assertNotNull(token, resp.body());
        String cookie = resp.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        return new LoginSession(token, cookie);
    }

    private HttpResponse<String> putRoles(HttpClient client, String bearer, long userId, String body) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/system/users/" + userId + "/roles"))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Authorization", "Bearer " + bearer)
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(HttpClient client, String path, String bearer) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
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
