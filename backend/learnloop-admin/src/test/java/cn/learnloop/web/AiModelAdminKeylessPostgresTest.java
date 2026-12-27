package cn.learnloop.web;

import cn.learnloop.system.ai.service.model.AiCredentialCipher;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 未配置主密钥时的免密本地目标管理集成测试（真实 PostgreSQL + 本地批准目标）。
 * 验证无主密钥只关闭凭据加解密路径，不阻断 CLEAR 与免密 KEEP；需要加解密的 REPLACE / 带旧凭据 KEEP 保持失败关闭。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AiModelAdminKeylessPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m3_e02_keyless_" + TEST_ID;
    private static final String REDIS_PREFIX = "ll:96:test:aikeyless:" + TEST_ID + ":";
    private static final String SEED_PASS = "dummy-admin-pass-96";
    private static final String LOCAL_BASE_URL = "http://127.0.0.1:18099/v1";
    private static final String NEW_SECRET = "{{SECRET_gq6l5n7k}}";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;
    private static long adminId;
    private static String adminToken;
    private static HttpClient http;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AiCredentialCipher credentialCipher;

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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "4");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
        registry.add("learnloop.ai.security.master-keys", () -> "");
        registry.add("learnloop.ai.security.active-key-version", () -> "v1");
        registry.add("learnloop.ai.outbound.approved-targets[0]", () -> LOCAL_BASE_URL);
        registry.add("learnloop.ai.outbound.allow-local-targets", () -> "true");
        registry.add("learnloop.ai.registry.drain-timeout", () -> "PT1S");
    }

    @AfterAll
    static void tearDown() {
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
    }

    @Test
    void keylessClearAndKeylessKeepSucceedWithoutMasterKey() throws Exception {
        ensureAdmin();
        assertFalse(credentialCipher.isConfigured(), "test must run without a configured cipher master key");

        String name = "免密模型-" + TEST_ID;
        String createBody = """
                {"modelType":"CHAT","name":"%s","provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"chat-model","credentialAction":"CLEAR",
                 "timeoutMs":5000,"maxRetries":0,"temperature":0.2,"maxOutputTokens":128,
                 "contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(name, LOCAL_BASE_URL);
        HttpResponse<String> createRes = send("POST", "/api/web/system/ai-models", adminToken, createBody);
        JsonNode created = okData(createRes);
        long configId = Long.parseLong(created.path("id").asText());
        assertEquals(1, created.path("version").asInt());
        JsonNode draft = created.path("draftVersion");
        assertEquals(1, draft.path("versionNo").asInt());
        assertEquals("DRAFT", draft.path("status").asText());
        assertFalse(draft.path("credentialPresent").asBoolean());
        assertTrue(draft.path("credentialMask").isNull() || draft.path("credentialMask").isMissingNode());

        String keepBody = """
                {"expectedConfigVersion":1,"provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"chat-model","credentialAction":"KEEP",
                 "timeoutMs":5000,"maxRetries":0,"temperature":0.2,"maxOutputTokens":128,
                 "contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(LOCAL_BASE_URL);
        HttpResponse<String> keepRes = send("POST", "/api/web/system/ai-models/" + configId + "/versions", adminToken, keepBody);
        JsonNode kept = okData(keepRes);
        assertEquals(2, kept.path("version").asInt());
        JsonNode keptDraft = kept.path("draftVersion");
        assertEquals(2, keptDraft.path("versionNo").asInt());
        assertEquals("DRAFT", keptDraft.path("status").asText());
        assertFalse(keptDraft.path("credentialPresent").asBoolean());
        assertTrue(keptDraft.path("credentialMask").isNull() || keptDraft.path("credentialMask").isMissingNode());
        assertFalse(keepRes.body().contains(NEW_SECRET));

        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(2, queryInt(stmt,
                    "SELECT COUNT(*) FROM ai_model_config_version WHERE config_id = " + configId
                            + " AND credential_present = FALSE AND credential_ciphertext IS NULL"
                            + " AND credential_nonce IS NULL AND credential_key_version IS NULL"
                            + " AND credential_mask IS NULL"));
            assertEquals(2, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type IN ('AI_MODEL_CONFIG_CREATED','AI_MODEL_CONFIG_UPDATED')"
                            + " AND detail->>'configId' = '" + configId + "'"
                            + " AND detail->>'credentialAction' IN ('CLEAR','KEEP')"));
        }
    }

    @Test
    void credentialedReplaceAndKeepFailClosedWithoutMasterKey() throws Exception {
        ensureAdmin();
        assertFalse(credentialCipher.isConfigured());

        String keylessName = "免密失败关闭模型-" + TEST_ID;
        String createKeyless = """
                {"modelType":"CHAT","name":"%s","provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"chat-model","credentialAction":"CLEAR",
                 "timeoutMs":5000,"maxRetries":0,"temperature":0.2,"maxOutputTokens":128,
                 "contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(keylessName, LOCAL_BASE_URL);
        long configId = Long.parseLong(okData(send("POST", "/api/web/system/ai-models", adminToken, createKeyless))
                .path("id").asText());
        int auditsBefore;
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            auditsBefore = queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type IN ('AI_MODEL_CONFIG_CREATED','AI_MODEL_CONFIG_UPDATED')");
        }

        // 无主密钥新建 REPLACE 配置 -> 300306，事务回滚不落库、不写审计
        String replaceName = "凭据新建被拒-" + TEST_ID;
        String createReplace = """
                {"modelType":"CHAT","name":"%s","provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"chat-model","credentialAction":"REPLACE","apiKey":"%s",
                 "timeoutMs":5000,"maxRetries":0,"temperature":0.2,"maxOutputTokens":128,
                 "contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(replaceName, LOCAL_BASE_URL, NEW_SECRET);
        HttpResponse<String> replaceCreateRes = send("POST", "/api/web/system/ai-models", adminToken, createReplace);
        expectCode(replaceCreateRes, 200, 300306);
        assertFalse(replaceCreateRes.body().contains(NEW_SECRET));

        // 无主密钥对免密配置新建 REPLACE 版本 -> 300306，版本与配置版本回滚不变
        String replaceVersion = """
                {"expectedConfigVersion":1,"provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"chat-model","credentialAction":"REPLACE","apiKey":"%s",
                 "timeoutMs":5000,"maxRetries":0,"temperature":0.2,"maxOutputTokens":128,
                 "contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(LOCAL_BASE_URL, NEW_SECRET);
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions", adminToken, replaceVersion),
                200, 300306);

        // 无主密钥对带旧凭据的最新版本 KEEP -> 300306，事务回滚
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("UPDATE ai_model_config_version SET credential_present = TRUE,"
                    + " credential_ciphertext = 'legacy-ciphertext', credential_nonce = 'legacy-nonce',"
                    + " credential_key_version = 'v1', credential_mask = '****1234'"
                    + " WHERE config_id = " + configId + " AND version_no = 1");
        }
        String keepCredentialed = """
                {"expectedConfigVersion":1,"provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"chat-model","credentialAction":"KEEP",
                 "timeoutMs":5000,"maxRetries":0,"temperature":0.2,"maxOutputTokens":128,
                 "contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(LOCAL_BASE_URL);
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions", adminToken, keepCredentialed),
                200, 300306);

        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM ai_model_config WHERE name = '" + replaceName + "' AND deleted = FALSE"));
            assertEquals(1, queryInt(stmt, "SELECT version FROM ai_model_config WHERE id = " + configId));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM ai_model_config_version WHERE config_id = " + configId));
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM ai_model_config_version WHERE config_id = " + configId
                            + " AND version_no = 1 AND status = 'DRAFT' AND credential_present = TRUE"));
            assertEquals(auditsBefore, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type IN ('AI_MODEL_CONFIG_CREATED','AI_MODEL_CONFIG_UPDATED')"));
        }
    }

    private void ensureAdmin() throws Exception {
        if (http == null) {
            http = HttpClient.newHttpClient();
        }
        if (adminId > 0) {
            return;
        }
        String hash = passwordEncoder.encode(SEED_PASS);
        try (Connection conn = jdbc()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) "
                            + "VALUES (?, ?, ?, 'admin', 'ENABLED', false) RETURNING id")) {
                ps.setString(1, "ai_keyless_admin_" + TEST_ID);
                ps.setString(2, hash);
                ps.setString(3, "免密管理员");
                ResultSet rs = ps.executeQuery();
                rs.next();
                adminId = rs.getLong(1);
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = 'admin'")) {
                ps.setLong(1, adminId);
                ps.executeUpdate();
            }
        }
        String body = "{\"username\":\"ai_keyless_admin_" + TEST_ID + "\",\"password\":\"" + SEED_PASS + "\"}";
        HttpResponse<String> res = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/login"))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", "http://localhost:5173")
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode(), res.body());
        JsonNode root = JSON.readTree(res.body());
        assertEquals(0, root.path("code").asInt(), res.body());
        adminToken = root.path("data").path("accessToken").asText();
        assertFalse(adminToken.isBlank());
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        builder.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
        builder.method(method, HttpRequest.BodyPublishers.ofString(body));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode okData(HttpResponse<String> response) {
        assertEquals(200, response.statusCode(), response.body());
        JsonNode root = JSON.readTree(response.body());
        assertEquals(0, root.path("code").asInt(), response.body());
        return root.path("data");
    }

    private static void expectCode(HttpResponse<String> response, int httpStatus, int businessCode) {
        assertEquals(httpStatus, response.statusCode(), response.body());
        JsonNode root = JSON.readTree(response.body());
        assertEquals(businessCode, root.path("code").asInt(), response.body());
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(dbUrl, dbUser, dbPassword);
    }

    private static int queryInt(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private static String envOrDefault(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val;
    }

    private static String replaceDatabase(String jdbcUrl, String dbName) {
        int lastSlash = jdbcUrl.lastIndexOf('/');
        if (lastSlash < 0) {
            return "jdbc:postgresql://127.0.0.1:5434/postgres";
        }
        int queryIdx = jdbcUrl.indexOf('?', lastSlash);
        String suffix = queryIdx >= 0 ? jdbcUrl.substring(queryIdx) : "";
        return jdbcUrl.substring(0, lastSlash + 1) + dbName + suffix;
    }
}
