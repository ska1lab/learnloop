package cn.learnloop.web;

import cn.learnloop.system.system.service.auth.AuthProperties;
import cn.learnloop.system.system.service.auth.AuthRateLimiter;
import cn.learnloop.system.system.service.auth.OpaqueTokenService;
import cn.learnloop.system.system.service.auth.SessionCacheService;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 T06 令牌原子轮换、重用检测与会话绝对期限集成测试（覆盖 C01、C03、C04、C05）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TokenRotationPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t06_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t06:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "RotatePassphrase-2026!";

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
    private SessionCacheService sessionCacheService;

    @Autowired
    private AuthRateLimiter authRateLimiter;

    @Autowired
    private AuthProperties authProperties;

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
    }

    @AfterAll
    static void tearDownRedisPrefix() {
        clearScopedRedis();
    }

    @Test
    void rotatesAtomicallyPreservesExpiryDetectsReuseAndHandlesConcurrency() throws Exception {
        clearScopedRedis();

        seedTeacher("t06_teacher");
        HttpClient client = HttpClient.newHttpClient();

        // Login -> gen 1
        HttpResponse<String> login = postJson(client, "/api/web/auth/login",
                "{\"username\":\"t06_teacher\",\"password\":\"" + PASS + "\"}", null);
        assertEquals(200, login.statusCode());
        String at1 = extractJsonString(login.body(), "accessToken");
        String exp1 = extractJsonString(login.body(), "sessionExpiresAt");
        String sessionId1 = extractJsonString(login.body(), "sessionId");
        String cookie1 = login.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        assertNotNull(at1);
        assertNotNull(sessionId1, "LoginVO must include non-secret sessionId");
        assertTrue(sessionId1.matches("\\d+"), "sessionId must be a decimal string: " + sessionId1);
        // R10-T12: sessionId alone must never grant authentication
        assertEquals(401, get(client, "/api/web/auth/me", sessionId1).statusCode());

        // C01: Refresh -> gen 2, absolute expiry NOT extended, sessionId STABLE, old access token invalid
        HttpResponse<String> ref1 = postJson(client, "/api/web/auth/refresh", "", cookie1);
        assertEquals(200, ref1.statusCode());
        assertEquals("no-store", ref1.headers().firstValue("Cache-Control").orElse(""));
        String at2 = extractJsonString(ref1.body(), "accessToken");
        String exp2 = extractJsonString(ref1.body(), "sessionExpiresAt");
        String sessionId2 = extractJsonString(ref1.body(), "sessionId");
        String cookie2 = ref1.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        assertNotEquals(at1, at2);
        assertNotEquals(cookie1, cookie2);
        assertEquals(exp1, exp2, "Token rotation must NOT extend absolute session expiration");
        assertEquals(sessionId1, sessionId2, "Token rotation must preserve sessionId");

        // R10-T12: Same user logging in again must produce a DISTINCT sessionId
        HttpResponse<String> relogin = postJson(client, "/api/web/auth/login",
                "{\"username\":\"t06_teacher\",\"password\":\"" + PASS + "\"}", null);
        assertEquals(200, relogin.statusCode());
        String reloginSessionId = extractJsonString(relogin.body(), "sessionId");
        assertNotNull(reloginSessionId);
        assertNotEquals(sessionId1, reloginSessionId, "Same-user re-login must produce a new sessionId");

        HttpResponse<String> me1Hit = get(client, "/api/web/auth/me", at1);
        assertEquals(401, me1Hit.statusCode());
        assertTrue(me1Hit.body().contains("\"code\":100002"), me1Hit.body());
        assertEquals(200, get(client, "/api/web/auth/me", at2).statusCode());

        // P0-03: Stale gen-1 access token remaining in Redis (or written back concurrently) MUST be rejected with 401/100002
        String at1HashHex = opaqueTokenService.sha256Hex(at1);
        String at2HashHex = opaqueTokenService.sha256Hex(at2);
        SessionCacheService.CachedAccessToken validAt2Cache = sessionCacheService.get(at2HashHex).orElseThrow();
        sessionCacheService.put(at1HashHex, validAt2Cache, Duration.ofMinutes(10));
        RedissonClient rawRedis = createRawRedis();
        try {
            RBucket<String> staleBucket = rawRedis.getBucket(sessionCacheService.accessKey(at1HashHex));
            assertTrue(staleBucket.isExists());

            // Cache HIT on stale rotated gen-1 token must match cache MISS (401 / 100002) and evict stale key
            HttpResponse<String> staleHit = get(client, "/api/web/auth/me", at1);
            assertEquals(401, staleHit.statusCode());
            assertTrue(staleHit.body().contains("\"code\":100002"), staleHit.body());
            assertTrue(!staleBucket.isExists(), "Stale rotated access token key must be evicted");

            // Simulate concurrent stale cache write-back of gen-1 -> still cannot resurrect gen-1
            ExecutorService racePool = Executors.newFixedThreadPool(2);
            try {
                SessionCacheService.CachedAccessToken forgedStale = new SessionCacheService.CachedAccessToken(
                        validAt2Cache.getUserId(), validAt2Cache.getSessionId(), validAt2Cache.getClientType(),
                        validAt2Cache.getUserType(), Set.of("teacher"), Set.of(),
                        Instant.now().plusSeconds(600).getEpochSecond(),
                        Instant.now().plusSeconds(3600).getEpochSecond(),
                        validAt2Cache.getCredentialVersion()
                );
                Future<?> writer = racePool.submit(() -> {
                    for (int i = 0; i < 10; i++) {
                        sessionCacheService.put(at1HashHex, forgedStale, Duration.ofMinutes(10));
                    }
                });
                Future<?> reader = racePool.submit(() -> {
                    for (int i = 0; i < 10; i++) {
                        HttpResponse<String> r = get(client, "/api/web/auth/me", at1);
                        assertEquals(401, r.statusCode());
                        assertTrue(r.body().contains("\"code\":100002"), r.body());
                    }
                    return null;
                });
                writer.get();
                reader.get();
            } finally {
                racePool.shutdownNow();
            }
        } finally {
            rawRedis.shutdown();
        }

        // P0-05: Exhaust refresh rate limit FIRST, then replay consumed gen-1 refresh token ->
        // MUST STILL revoke session (401/100004, NOT 429) and write TOKEN_REUSE_DETECTED audit!
        long sessionId = validAt2Cache.getSessionId();
        RedissonClient rlRedis = createRawRedis();
        try {
            rlRedis.getAtomicLong(authRateLimiter.refreshCountKey(sessionId)).set(10L);
            rlRedis.getAtomicLong(authRateLimiter.refreshCountKey(sessionId)).expire(Duration.ofMinutes(1));
        } finally {
            rlRedis.shutdown();
        }

        // Valid gen-2 refresh IS rate-limited (429)
        HttpResponse<String> rateLimitedGen2 = postJson(client, "/api/web/auth/refresh", "", cookie2);
        assertEquals(429, rateLimitedGen2.statusCode());

        // C04 + P0-05: Reusing consumed refresh token (cookie1) STILL revokes ENTIRE session even when rate-limited!
        HttpResponse<String> reuse = postJson(client, "/api/web/auth/refresh", "", cookie1);
        assertEquals(401, reuse.statusCode());
        assertTrue(reuse.body().contains("\"code\":100004"), reuse.body());

        // New gen-2 access token is immediately revoked too (cache HIT and MISS both return 401/100003)!
        HttpResponse<String> meAfterReuseHit = get(client, "/api/web/auth/me", at2);
        assertEquals(401, meAfterReuseHit.statusCode());
        assertTrue(meAfterReuseHit.body().contains("\"code\":100003"), meAfterReuseHit.body());
        HttpResponse<String> meAfterReuseMiss = get(client, "/api/web/auth/me", at2);
        assertEquals(401, meAfterReuseMiss.statusCode());
        assertTrue(meAfterReuseMiss.body().contains("\"code\":100003"), meAfterReuseMiss.body());

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'TOKEN_REUSE_DETECTED'");
            rs.next();
            assertEquals(1, rs.getInt(1));
        }

        // Concurrent refresh with same valid cookie -> at most 1 succeeds; second triggers reuse revocation
        HttpResponse<String> loginB = postJson(client, "/api/web/auth/login",
                "{\"username\":\"t06_teacher\",\"password\":\"" + PASS + "\"}", null);
        String cookieB = loginB.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<HttpResponse<String>> call = () -> postJson(client, "/api/web/auth/refresh", "", cookieB);
            List<Future<HttpResponse<String>>> results = pool.invokeAll(List.of(call, call));
            int ok = 0;
            int fail = 0;
            for (Future<HttpResponse<String>> f : results) {
                HttpResponse<String> r = f.get();
                if (r.statusCode() == 200 && r.body().contains("\"code\":0")) ok++;
                else if (r.statusCode() == 401) fail++;
            }
            assertEquals(1, ok);
            assertEquals(1, fail);
        } finally {
            pool.shutdownNow();
        }

        // Expired absolute session rejects refresh
        HttpResponse<String> loginC = postJson(client, "/api/web/auth/login",
                "{\"username\":\"t06_teacher\",\"password\":\"" + PASS + "\"}", null);
        String cookieC = loginC.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("UPDATE sys_session SET login_at = NOW() AT TIME ZONE 'UTC' - INTERVAL '8 days', expires_at = NOW() AT TIME ZONE 'UTC' - INTERVAL '1 minute' WHERE revoked_at IS NULL");
        }
        HttpResponse<String> expiredRef = postJson(client, "/api/web/auth/refresh", "", cookieC);
        assertEquals(401, expiredRef.statusCode());
    }

    @Test
    void concurrentRefreshAtRateLimitBoundaryDetectsReuseInsteadOf429() throws Exception {
        clearScopedRedis();

        String username = "t06_r01_race";
        seedTeacher(username);
        HttpClient client = HttpClient.newHttpClient();

        // 1. Sequential legal refresh hitting rate limit returns 429 cleanly WITHOUT revoking session
        HttpResponse<String> seqLogin = postJson(client, "/api/web/auth/login",
                "{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}", null);
        assertEquals(200, seqLogin.statusCode());
        String seqAt1 = extractJsonString(seqLogin.body(), "accessToken");
        String seqCookie1 = seqLogin.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        long seqSessionId = sessionCacheService.get(opaqueTokenService.sha256Hex(seqAt1)).orElseThrow().getSessionId();
        int maxPerMin = authProperties.getSessionRefreshMaxPerMinute();

        RedissonClient rawRedis = createRawRedis();
        try {
            rawRedis.getAtomicLong(authRateLimiter.refreshCountKey(seqSessionId)).set(maxPerMin);
            rawRedis.getAtomicLong(authRateLimiter.refreshCountKey(seqSessionId)).expire(Duration.ofMinutes(1));
        } finally {
            rawRedis.shutdown();
        }

        HttpResponse<String> seqRateLimited = postJson(client, "/api/web/auth/refresh", "", seqCookie1);
        assertEquals(429, seqRateLimited.statusCode());
        assertEquals(200, get(client, "/api/web/auth/me", seqAt1).statusCode(),
                "Rate-limited legal refresh must NOT revoke the session");

        // 2. Deterministic concurrent refresh race at rate-limit boundary (max - 1):
        // Hold sys_session row lock so BOTH threads pass pre-lock selectByRefreshTokenHash (caching rotated_at == null
        // in their respective MyBatis L1 caches) and block at selectByIdForUpdate BEFORE releasing the lock.
        HttpResponse<String> raceLogin = postJson(client, "/api/web/auth/login",
                "{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}", null);
        assertEquals(200, raceLogin.statusCode());
        String raceAt1 = extractJsonString(raceLogin.body(), "accessToken");
        String raceCookie1 = raceLogin.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        long raceSessionId = sessionCacheService.get(opaqueTokenService.sha256Hex(raceAt1)).orElseThrow().getSessionId();

        rawRedis = createRawRedis();
        try {
            rawRedis.getAtomicLong(authRateLimiter.refreshCountKey(raceSessionId)).set(maxPerMin - 1L);
            rawRedis.getAtomicLong(authRateLimiter.refreshCountKey(raceSessionId)).expire(Duration.ofMinutes(1));
        } finally {
            rawRedis.shutdown();
        }

        int reuseBefore = countAuditEvents(raceSessionId, "TOKEN_REUSE_DETECTED");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection holder = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            holder.setAutoCommit(false);
            long holderPid;
            try (PreparedStatement ps = holder.prepareStatement("SELECT pg_backend_pid()")) {
                ResultSet rs = ps.executeQuery();
                rs.next();
                holderPid = rs.getLong(1);
            }
            try (PreparedStatement lockPs = holder.prepareStatement(
                    "SELECT id FROM sys_session WHERE id = ? FOR UPDATE")) {
                lockPs.setLong(1, raceSessionId);
                try (ResultSet rs = lockPs.executeQuery()) {
                    assertTrue(rs.next(), "Expected session row to exist for locking");
                }
            }

            CyclicBarrier barrier = new CyclicBarrier(2);
            Callable<HttpResponse<String>> refreshCall = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return postJson(client, "/api/web/auth/refresh", "", raceCookie1);
            };
            Future<HttpResponse<String>> f1 = pool.submit(refreshCall);
            Future<HttpResponse<String>> f2 = pool.submit(refreshCall);

            // Wait deterministically until BOTH HTTP requests have passed pre-lock lookup and blocked on holder's lock
            try {
                awaitBlockedBackends(holderPid, 2, Duration.ofSeconds(10));
            } finally {
                holder.rollback();
            }

            HttpResponse<String> r1 = f1.get(15, TimeUnit.SECONDS);
            HttpResponse<String> r2 = f2.get(15, TimeUnit.SECONDS);

            List<HttpResponse<String>> responses = List.of(r1, r2);
            HttpResponse<String> okResp = responses.stream()
                    .filter(r -> r.statusCode() == 200)
                    .findFirst()
                    .orElse(null);
            HttpResponse<String> reuseResp = responses.stream()
                    .filter(r -> r.statusCode() == 401)
                    .findFirst()
                    .orElse(null);

            assertNotNull(okResp, "Expected exactly one 200 rotation response, got: "
                    + r1.statusCode() + " / " + r2.statusCode() + " bodies=" + r1.body() + " | " + r2.body());
            assertNotNull(reuseResp, "Expected second request to return 401 (NOT 429), got: "
                    + r1.statusCode() + " / " + r2.statusCode() + " bodies=" + r1.body() + " | " + r2.body());
            assertTrue(reuseResp.body().contains("\"code\":100004"), reuseResp.body());

            String raceAt2 = extractJsonString(okResp.body(), "accessToken");
            assertNotNull(raceAt2);
            assertNotEquals(raceAt1, raceAt2);

            // Verify both gen-1 and gen-2 access tokens are rejected after reuse revocation
            HttpResponse<String> checkAt1 = get(client, "/api/web/auth/me", raceAt1);
            assertEquals(401, checkAt1.statusCode(), checkAt1.body());
            HttpResponse<String> checkAt2 = get(client, "/api/web/auth/me", raceAt2);
            assertEquals(401, checkAt2.statusCode(), checkAt2.body());
            assertTrue(checkAt2.body().contains("\"code\":100003"), checkAt2.body());

            // Verify session revoked and TOKEN_REUSE_DETECTED audit persisted
            try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT revoked_at, revoke_reason FROM sys_session WHERE id = ?")) {
                ps.setLong(1, raceSessionId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertNotNull(rs.getTimestamp("revoked_at"), "Session must be revoked on concurrent reuse");
                    assertEquals("TOKEN_REUSE_DETECTED", rs.getString("revoke_reason"));
                }
            }
            assertEquals(reuseBefore + 1, countAuditEvents(raceSessionId, "TOKEN_REUSE_DETECTED"));
        } finally {
            pool.shutdownNow();
        }
    }

    private void awaitBlockedBackends(long blockerPid, int expectedCount, Duration timeout) throws Exception {
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        // Second waiter may queue on the tuple lock behind the first waiter rather than directly on blockerPid.
        String sql = "SELECT COUNT(*) FROM pg_stat_activity "
                + "WHERE datname = current_database() AND pid <> pg_backend_pid() AND pid <> ? "
                + "AND wait_event_type = 'Lock' AND query LIKE '%FROM sys_session%FOR UPDATE%'";
        try (Connection observer = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = observer.prepareStatement(sql)) {
            ps.setLong(1, blockerPid);
            while (System.nanoTime() < deadlineNanos) {
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) >= expectedCount) {
                        return;
                    }
                }
                LockSupport.parkNanos(10_000_000L);
            }
        }
        throw new AssertionError("Timed out waiting for " + expectedCount
                + " backends to block on sys_session lock held by pid=" + blockerPid);
    }

    private int countAuditEvents(long sessionId, String eventType) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM sys_audit_log WHERE session_id = ? AND event_type = ?")) {
            ps.setLong(1, sessionId);
            ps.setString(2, eventType);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private void seedTeacher(String username) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, '轮换教师', 'teacher', 'ENABLED', false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ResultSet rs = ps.executeQuery();
                rs.next();
                userId = rs.getLong(1);
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = 'teacher'")) {
                ps.setLong(1, userId);
                ps.executeUpdate();
            }
        }
    }

    private HttpResponse<String> postJson(HttpClient client, String path, String body, String cookie) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) b.header("Cookie", cookie);
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(HttpClient client, String path, String bearer) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + bearer)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static RedissonClient createRawRedis() {
        return TestRedisClientFactory.create();
    }

    private static void clearScopedRedis() {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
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
