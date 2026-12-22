package cn.learnloop.web;

import cn.learnloop.system.system.service.auth.OpaqueTokenService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.Redisson;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 T05 强制改密与 Redis 受限凭据流程集成测试（覆盖 A07、A08）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ForcedPasswordChangePostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t05_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t05:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String TEMP_PASS = "TempInitPassword-2026!";
    private static final String NEW_CHINESE_PASS = "学习平台安全密码二十四字甲乙丙丁";

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private OpaqueTokenService opaqueTokenService;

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
    void enforcesRestrictedTokenCancelPolicyVersionAndConcurrentConsumption() throws Exception {
        clearScopedRedis();

        seedUser("t05_teacher", "teacher", "teacher");
        seedUser("002023005001", "student", "student");

        HttpClient client = HttpClient.newHttpClient();

        // A07: Login with temporary password -> restricted token ONLY (no accessToken, no cookie)
        HttpResponse<String> login1 = postJson(client, "/api/web/auth/login", WEB_ORIGIN,
                "{\"username\":\"t05_teacher\",\"password\":\"" + TEMP_PASS + "\"}", null);
        assertEquals(200, login1.statusCode());
        assertTrue(login1.body().contains("\"loginState\":\"PASSWORD_CHANGE_REQUIRED\""), login1.body());
        assertTrue(login1.body().contains("\"expiresIn\":600"), login1.body());
        assertFalse(login1.body().contains("accessToken"));
        assertFalse(login1.headers().firstValue("Set-Cookie").isPresent());
        String changeToken1 = extractJsonString(login1.body(), "changePasswordToken");
        assertNotNull(changeToken1);

        // Restricted token CANNOT access normal endpoint as Bearer token
        HttpResponse<String> forbiddenMe = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/me"))
                .header("Authorization", "Bearer " + changeToken1)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, forbiddenMe.statusCode());

        // Restricted token from Web CANNOT be used on Mobile endpoint
        HttpResponse<String> crossClient = postJson(client, "/api/mobile/auth/cancel-password-change", MOBILE_ORIGIN, "", changeToken1);
        assertEquals(401, crossClient.statusCode());
        assertTrue(crossClient.body().contains("\"code\":100005"));

        // Cancel invalidates token while keeping must_change_password = true
        HttpResponse<String> cancel = postJson(client, "/api/web/auth/cancel-password-change", WEB_ORIGIN, "", changeToken1);
        assertEquals(200, cancel.statusCode());
        HttpResponse<String> reuseCanceled = postJson(client, "/api/web/auth/change-required-password", WEB_ORIGIN,
                "{\"newPassword\":\"" + NEW_CHINESE_PASS + "\"}", changeToken1);
        assertEquals(401, reuseCanceled.statusCode());

        // Re-login still requires password change -> credential_version bump invalidates old token
        HttpResponse<String> login2 = postJson(client, "/api/web/auth/login", WEB_ORIGIN,
                "{\"username\":\"t05_teacher\",\"password\":\"" + TEMP_PASS + "\"}", null);
        String changeToken2 = extractJsonString(login2.body(), "changePasswordToken");
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("UPDATE sys_user SET credential_version = credential_version + 1 WHERE username = 't05_teacher'");
        }
        HttpResponse<String> staleVersion = postJson(client, "/api/web/auth/change-required-password", WEB_ORIGIN,
                "{\"newPassword\":\"" + NEW_CHINESE_PASS + "\"}", changeToken2);
        assertEquals(401, staleVersion.statusCode());
        assertTrue(staleVersion.body().contains("\"code\":100005"));

        // P1-02: Real expired restricted credential in Redis returns 401 / 100005
        HttpResponse<String> loginExp = postJson(client, "/api/web/auth/login", WEB_ORIGIN,
                "{\"username\":\"t05_teacher\",\"password\":\"" + TEMP_PASS + "\"}", null);
        assertEquals(200, loginExp.statusCode());
        String expiringToken = extractJsonString(loginExp.body(), "changePasswordToken");
        assertNotNull(expiringToken);
        RedissonClient rawRedis = createRawRedis();
        try {
            RBucket<String> bucket = rawRedis.getBucket(REDIS_PREFIX + "auth:pwchg:" + opaqueTokenService.sha256Hex(expiringToken));
            assertTrue(bucket.isExists());
            assertTrue(bucket.expire(Duration.ofMillis(100)));
            Thread.sleep(250L);
            assertFalse(bucket.isExists(), "Restricted credential key must have expired in Redis");
        } finally {
            rawRedis.shutdown();
        }
        HttpResponse<String> expiredChange = postJson(client, "/api/web/auth/change-required-password", WEB_ORIGIN,
                "{\"newPassword\":\"" + NEW_CHINESE_PASS + "\"}", expiringToken);
        assertEquals(401, expiredChange.statusCode());
        assertTrue(expiredChange.body().contains("\"code\":100005"), expiredChange.body());
        HttpResponse<String> expiredCancel = postJson(client, "/api/web/auth/cancel-password-change", WEB_ORIGIN, "", expiringToken);
        assertEquals(401, expiredCancel.statusCode());
        assertTrue(expiredCancel.body().contains("\"code\":100005"), expiredCancel.body());

        // Re-login again -> weak password fails (100012) WITHOUT consuming token
        HttpResponse<String> login3 = postJson(client, "/api/web/auth/login", WEB_ORIGIN,
                "{\"username\":\"t05_teacher\",\"password\":\"" + TEMP_PASS + "\"}", null);
        String changeToken3 = extractJsonString(login3.body(), "changePasswordToken");
        HttpResponse<String> weakResp = postJson(client, "/api/web/auth/change-required-password", WEB_ORIGIN,
                "{\"newPassword\":\"short\"}", changeToken3);
        assertEquals(200, weakResp.statusCode());
        assertTrue(weakResp.body().contains("\"code\":100012"));

        // Concurrent duplicate submissions -> at most ONE succeeds!
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<HttpResponse<String>> submit = () -> postJson(client, "/api/web/auth/change-required-password",
                    WEB_ORIGIN, "{\"newPassword\":\"" + NEW_CHINESE_PASS + "\"}", changeToken3);
            List<Future<HttpResponse<String>>> futures = pool.invokeAll(List.of(submit, submit));
            int okCount = 0;
            int failCount = 0;
            for (Future<HttpResponse<String>> f : futures) {
                HttpResponse<String> r = f.get();
                if (r.statusCode() == 200 && r.body().contains("\"code\":0")) okCount++;
                else if (r.statusCode() == 401 && r.body().contains("\"code\":100005")) failCount++;
            }
            assertEquals(1, okCount);
            assertEquals(1, failCount);
        } finally {
            pool.shutdownNow();
        }

        // A08: Old temporary password rejected, new Chinese password logs in cleanly
        HttpResponse<String> oldLogin = postJson(client, "/api/web/auth/login", WEB_ORIGIN,
                "{\"username\":\"t05_teacher\",\"password\":\"" + TEMP_PASS + "\"}", null);
        assertTrue(oldLogin.body().contains("\"code\":100010"));

        HttpResponse<String> newLogin = postJson(client, "/api/web/auth/login", WEB_ORIGIN,
                "{\"username\":\"t05_teacher\",\"password\":\"" + NEW_CHINESE_PASS + "\"}", null);
        assertEquals(200, newLogin.statusCode());
        assertTrue(newLogin.body().contains("\"loginState\":\"AUTHENTICATED\""));

        // Mobile student forced password change end-to-end
        HttpResponse<String> stuLogin = postJson(client, "/api/mobile/auth/login", MOBILE_ORIGIN,
                "{\"username\":\"002023005001\",\"password\":\"" + TEMP_PASS + "\"}", null);
        String stuChangeToken = extractJsonString(stuLogin.body(), "changePasswordToken");
        String stuNewPass = "Student New Safe Pass 2026";
        HttpResponse<String> stuChanged = postJson(client, "/api/mobile/auth/change-required-password", MOBILE_ORIGIN,
                "{\"newPassword\":\"" + stuNewPass + "\"}", stuChangeToken);
        assertEquals(200, stuChanged.statusCode());
        assertTrue(stuChanged.body().contains("\"code\":0"));
        HttpResponse<String> stuReLogin = postJson(client, "/api/mobile/auth/login", MOBILE_ORIGIN,
                "{\"username\":\"002023005001\",\"password\":\"" + stuNewPass + "\"}", null);
        assertTrue(stuReLogin.body().contains("\"loginState\":\"AUTHENTICATED\""));

        // Audit log contains PASSWORD_CHANGED and zero secrets
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'PASSWORD_CHANGED'");
            rs.next();
            assertEquals(2, rs.getInt(1));
            ResultSet leak = stmt.executeQuery("SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%" + NEW_CHINESE_PASS + "%' OR detail::text LIKE '%" + TEMP_PASS + "%'");
            leak.next();
            assertEquals(0, leak.getInt(1));
        }
    }

    private void seedUser(String username, String userType, String roleCode) throws Exception {
        String hash = passwordEncoder.encode(TEMP_PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, ?, ?, 'ENABLED', true) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, "改密测试_" + username);
                ps.setString(4, userType);
                ResultSet rs = ps.executeQuery();
                rs.next();
                userId = rs.getLong(1);
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = ?")) {
                ps.setLong(1, userId);
                ps.setString(2, roleCode);
                ps.executeUpdate();
            }
        }
    }

    private HttpResponse<String> postJson(HttpClient client, String path, String origin, String body, String changeToken) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (changeToken != null) {
            b.header("X-Password-Change-Token", changeToken);
        }
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static RedissonClient createRawRedis() {
        Config config = new Config();
        config.useSingleServer().setAddress("redis://" + envOrDefault("REDIS_HOST", "127.0.0.1") + ":" + envOrDefault("REDIS_PORT", "6379"));
        return Redisson.create(config);
    }

    private static void clearScopedRedis() {
        RedissonClient client = createRawRedis();
        try {
            client.getKeys().deleteByPattern(REDIS_PREFIX + "*");
        } finally {
            client.shutdown();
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
