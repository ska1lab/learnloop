package cn.learnloop.web;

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
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 T02 真实 HTTP 安全链 + PostgreSQL + Redis 集成测试。
 * <p>覆盖：A05、A06、C05、D01、D04、D07，以及需改密账号不得获取正常会话、旧会话退出不误伤新会话。</p>
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WebAuthPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m1_t02_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:t02:" + TEST_ID + ":";
    private static final String TRUSTED_ORIGIN = "http://localhost:5173";
    private static final String ADMIN_PASSWORD = "AdminTestPassphrase-2026!";

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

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
        registry.add("learnloop.auth.login-account-max-failures", () -> "3");
    }

    @AfterAll
    static void tearDownRedisPrefix() {
        clearScopedRedis();
    }

    @Test
    void fullAdminLoginMeLogoutSecurityAndAuditFlow() throws Exception {
        String sentinelKey = "learnloop:unrelated:sentinel:" + UUID.randomUUID();
        RedissonClient sentinelClient = createRawRedis();
        RBucket<String> sentinelBucket = sentinelClient.getBucket(sentinelKey);
        sentinelBucket.set("keep-me");
        try {
            clearScopedRedis();
            assertTrue(sentinelBucket.isExists(), "Scoped cleanup must never delete unrelated Redis keys");

        seedUser("t02_admin", "admin", "ENABLED", false, ADMIN_PASSWORD, "admin");
        seedUser("t02_disabled", "admin", "DISABLED", false, ADMIN_PASSWORD, "admin");
        seedUser("t02_student", "student", "ENABLED", false, ADMIN_PASSWORD, "student");
        seedUser("t02_mustchange", "admin", "ENABLED", true, ADMIN_PASSWORD, "admin");

        HttpClient client = HttpClient.newHttpClient();

        // D04: Missing X-LearnLoop-Request header -> 403
        HttpResponse<String> noHeader = postJson(client, "/api/web/auth/login",
                "{\"username\":\"t02_admin\",\"password\":\"" + ADMIN_PASSWORD + "\"}",
                TRUSTED_ORIGIN, null, null, null);
        assertEquals(403, noHeader.statusCode());

        // D04: Untrusted Origin -> 403
        HttpResponse<String> badOrigin = postJson(client, "/api/web/auth/login",
                "{\"username\":\"t02_admin\",\"password\":\"" + ADMIN_PASSWORD + "\"}",
                "https://evil.example", "1", null, null);
        assertEquals(403, badOrigin.statusCode());

        // Anonymous /auth/me -> 401
        HttpResponse<String> anonMe = get(client, "/api/web/auth/me", null);
        assertEquals(401, anonMe.statusCode());
        assertTrue(anonMe.body().contains("\"code\":401"));

        // A05 & A06: Unknown, wrong password, disabled, wrong client -> identical unified error message
        HttpResponse<String> unknown = loginWeb(client, "t02_missing", ADMIN_PASSWORD);
        HttpResponse<String> wrongPw = loginWeb(client, "t02_admin", "WrongPassword-2026!");
        HttpResponse<String> disabled = loginWeb(client, "t02_disabled", ADMIN_PASSWORD);
        HttpResponse<String> studentOnWeb = loginWeb(client, "t02_student", ADMIN_PASSWORD);

        for (HttpResponse<String> resp : List.of(unknown, wrongPw, disabled, studentOnWeb)) {
            assertEquals(200, resp.statusCode());
            assertTrue(resp.body().contains("\"code\":100010"), resp.body());
            assertTrue(resp.body().contains("账号或密码错误"), resp.body());
            assertFalse(resp.headers().firstValue("Set-Cookie").isPresent());
        }

        // must_change_password account receives restricted token ONLY (no normal session or cookie)
        HttpResponse<String> mustChange = loginWeb(client, "t02_mustchange", ADMIN_PASSWORD);
        assertTrue(mustChange.body().contains("\"loginState\":\"PASSWORD_CHANGE_REQUIRED\""), mustChange.body());
        assertTrue(mustChange.body().contains("\"changePasswordToken\""), mustChange.body());
        assertFalse(mustChange.body().contains("accessToken"));
        assertFalse(mustChange.headers().firstValue("Set-Cookie").isPresent());

        // Real admin login -> HttpOnly cookie + no-store + memory accessToken
        HttpResponse<String> loginOk = loginWeb(client, "  T02_ADMIN ", ADMIN_PASSWORD);
        assertEquals(200, loginOk.statusCode());
        assertTrue(loginOk.body().contains("\"code\":0"));
        assertTrue(loginOk.body().contains("\"loginState\":\"AUTHENTICATED\""));
        assertEquals("no-store", loginOk.headers().firstValue("Cache-Control").orElse(""));
        String setCookie = loginOk.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(setCookie.contains("ll_web_refresh="));
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("Path=/api/web/auth"));
        assertFalse(loginOk.body().contains("refreshToken"));
        String accessToken = extractJsonString(loginOk.body(), "accessToken");
        String refreshCookiePair = setCookie.split(";", 2)[0];
        String rawRefreshToken = refreshCookiePair.split("=", 2)[1];
        assertNotNull(accessToken);

        // /auth/me returns decimal string ID, roles, and explicit permissions
        HttpResponse<String> meOk = get(client, "/api/web/auth/me", accessToken);
        assertEquals(200, meOk.statusCode());
        assertTrue(meOk.body().contains("\"userType\":\"admin\""));
        assertTrue(meOk.body().contains("\"system:user:list\""));
        assertFalse(meOk.body().contains("passwordHash"));

        // Verify raw tokens are NOT persisted in DB or audit logs (D07)
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            ResultSet rs = stmt.executeQuery("SELECT encode(access_token_hash, 'hex'), encode(refresh_token_hash, 'hex') FROM sys_session_token");
            assertTrue(rs.next());
            assertEquals(64, rs.getString(1).length());
            assertEquals(64, rs.getString(2).length());
            assertFalse(rs.getString(1).contains(accessToken));
            assertFalse(rs.getString(2).contains(rawRefreshToken));

            int leaked = queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE detail::text LIKE '%" + ADMIN_PASSWORD + "%' OR detail::text LIKE '%" + accessToken + "%'");
            assertEquals(0, leaked);
        }

        // Second session (to verify old logout does not disturb new session)
        HttpResponse<String> login2 = loginWeb(client, "t02_admin", ADMIN_PASSWORD);
        String accessToken2 = extractJsonString(login2.body(), "accessToken");
        String refreshCookiePair2 = login2.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];

        // C05: Logout session 1 while accidentally sending session 2's cookie -> must NOT clear cookie or revoke session 2
        HttpResponse<String> logout1 = postJson(client, "/api/web/auth/logout", "", TRUSTED_ORIGIN, "1", accessToken, refreshCookiePair2);
        assertEquals(200, logout1.statusCode());
        assertTrue(logout1.body().contains("\"code\":0"));
        assertFalse(logout1.headers().firstValue("Set-Cookie").isPresent(), "Stale session logout must not clear newer session cookie");

        // Session 1 access token immediately rejected (100003)
        HttpResponse<String> meAfterLogout1 = get(client, "/api/web/auth/me", accessToken);
        assertEquals(401, meAfterLogout1.statusCode());
        assertTrue(meAfterLogout1.body().contains("\"code\":100003"), meAfterLogout1.body());

        // Repeat logout on session 1 is idempotent success
        HttpResponse<String> repeatLogout1 = postJson(client, "/api/web/auth/logout", "", TRUSTED_ORIGIN, "1", accessToken, null);
        assertEquals(200, repeatLogout1.statusCode());
        assertTrue(repeatLogout1.body().contains("\"code\":0"));

        // Session 2 still works!
        HttpResponse<String> me2 = get(client, "/api/web/auth/me", accessToken2);
        assertEquals(200, me2.statusCode());
        assertTrue(me2.body().contains("\"code\":0"));

        // D01: Rate limit after 3 failures on same normalized username -> HTTP 429 (and verify atomic TTL > 0)
        clearScopedRedis();
        loginWeb(client, "t02_rl_user", "bad-1");
        long countTtlMs = sentinelClient.getKeys().remainTimeToLive(REDIS_PREFIX + "rl:login:acct:cnt:t02_rl_user");
        assertTrue(countTtlMs > 0, "Rate limit counter key must always have a positive TTL, got " + countTtlMs);
        loginWeb(client, "t02_rl_user", "bad-2");
        loginWeb(client, "t02_rl_user", "bad-3");
        long blockTtlMs = sentinelClient.getKeys().remainTimeToLive(REDIS_PREFIX + "rl:login:acct:blk:t02_rl_user");
        assertTrue(blockTtlMs > 0, "Rate limit block key must always have a positive TTL, got " + blockTtlMs);
        HttpResponse<String> rateLimited = loginWeb(client, "t02_rl_user", "bad-4");
        assertEquals(429, rateLimited.statusCode());
        assertTrue(rateLimited.body().contains("\"code\":429"));
        clearScopedRedis();

        assertEquals("keep-me", sentinelBucket.get(), "Unrelated sentinel key must remain untouched after test & cleanup");
        } finally {
            try {
                sentinelBucket.delete();
            } finally {
                sentinelClient.shutdown();
            }
        }
    }

    private void seedUser(String username, String userType, String status, boolean mustChange, String rawPassword, String roleCode) throws Exception {
        String hash = passwordEncoder.encode(rawPassword);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) " +
                            "VALUES (?, ?, ?, ?, ?, ?) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, "测试_" + username);
                ps.setString(4, userType);
                ps.setString(5, status);
                ps.setBoolean(6, mustChange);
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

    private HttpResponse<String> loginWeb(HttpClient client, String username, String password) throws Exception {
        String json = String.format("{\"username\":\"%s\",\"password\":\"%s\"}", username, password);
        return postJson(client, "/api/web/auth/login", json, TRUSTED_ORIGIN, "1", null, null);
    }

    private HttpResponse<String> postJson(HttpClient client, String path, String body, String origin, String reqHeader, String bearer, String cookie) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (origin != null) b.header("Origin", origin);
        if (reqHeader != null) b.header("X-LearnLoop-Request", reqHeader);
        if (bearer != null) b.header("Authorization", "Bearer " + bearer);
        if (cookie != null) b.header("Cookie", cookie);
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(HttpClient client, String path, String bearer) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .GET();
        if (bearer != null) b.header("Authorization", "Bearer " + bearer);
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static RedissonClient createRawRedis() {
        Config config = new Config();
        String host = envOrDefault("REDIS_HOST", "127.0.0.1");
        String redisPort = envOrDefault("REDIS_PORT", "6379");
        config.useSingleServer().setAddress("redis://" + host + ":" + redisPort);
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

    private static int queryInt(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
