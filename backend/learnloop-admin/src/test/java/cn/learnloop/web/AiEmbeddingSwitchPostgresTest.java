package cn.learnloop.web;

import cn.learnloop.system.ai.service.model.EmbeddingSpaceSwitchContext;
import cn.learnloop.system.ai.service.model.EmbeddingSpaceSwitchSupport;
import cn.learnloop.web.support.TestRedisClientFactory;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 向量空间语义切换门禁与 SPI（E06 重建能力占位替身）集成测试：确认后原子切换、旧空间退役、失败整体回滚。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AiEmbeddingSwitchPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m3_e02_switch_" + TEST_ID;
    private static final String REDIS_PREFIX = "ll:96:test:aiswitch:" + TEST_ID + ":";
    private static final String SEED_PASS = "dummy-admin-pass-96";
    private static final String EMBED_SECRET_X = "dummy-embed-switch-x-12345678";
    private static final String EMBED_SECRET_Y = "dummy-embed-switch-y-12345678";
    private static final String MASTER_KEY = Base64.getEncoder()
            .encodeToString("fedcba9876543210fedcba9876543210".getBytes(StandardCharsets.UTF_8));
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String EMBEDDING_VECTOR = "0.1,".repeat(127) + "0.1";

    static final List<EmbeddingSpaceSwitchContext> SWITCHES = new ArrayList<>();
    static final AtomicBoolean FAIL_SWITCH = new AtomicBoolean(false);

    private static HttpServer embeddingServer;
    private static String embeddingBaseUrl;
    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private HttpClient http;

    @TestConfiguration
    static class SwitchSupportConfig {
        @Bean
        @Primary
        EmbeddingSpaceSwitchSupport testEmbeddingSpaceSwitchSupport() {
            return context -> {
                if (FAIL_SWITCH.get()) {
                    throw new IllegalStateException("simulated switch support failure");
                }
                SWITCHES.add(context);
            };
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) throws Exception {
        startEmbeddingServer();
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
        registry.add("learnloop.ai.security.master-keys", () -> "v1:" + MASTER_KEY);
        registry.add("learnloop.ai.security.active-key-version", () -> "v1");
        registry.add("learnloop.ai.outbound.approved-targets[0]", () -> embeddingBaseUrl);
        registry.add("learnloop.ai.outbound.allow-local-targets", () -> "true");
        registry.add("learnloop.ai.registry.drain-timeout", () -> "PT1S");
    }

    private static void startEmbeddingServer() throws IOException {
        if (embeddingServer != null) {
            return;
        }
        embeddingServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        embeddingServer.setExecutor(Executors.newCachedThreadPool());
        embeddingServer.createContext("/v1/embeddings", AiEmbeddingSwitchPostgresTest::handleEmbedding);
        embeddingServer.start();
        int embedPort = embeddingServer.getAddress().getPort();
        embeddingBaseUrl = "http://127.0.0.1:" + embedPort + "/v1";
    }

    private static void handleEmbedding(HttpExchange exchange) throws IOException {
        try {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int idx = body.indexOf("\"model\"");
            String model = "unknown";
            if (idx >= 0) {
                int start = body.indexOf('"', body.indexOf(':', idx) + 1) + 1;
                int end = body.indexOf('"', start);
                if (start > 0 && end > start) {
                    model = body.substring(start, end);
                }
            }
            String response = """
                    {"object":"list","data":[{"object":"embedding","index":0,"embedding":[%s]}],
                     "model":"%s-obs","usage":{"prompt_tokens":2,"total_tokens":2}}
                    """.formatted(EMBEDDING_VECTOR, model);
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } catch (IOException ignored) {
            // client disconnected
        }
    }

    @AfterAll
    static void tearDown() {
        FAIL_SWITCH.set(false);
        SWITCHES.clear();
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
        if (embeddingServer != null) {
            embeddingServer.stop(0);
        }
    }

    @Test
    void semanticSwitchRequiresConfirmCallsSupportAtomicallyAndRollsBackOnFailure() throws Exception {
        http = HttpClient.newHttpClient();
        long adminId = seedAdmin("ai_switch_admin");
        String token = login("ai_switch_admin");

        String createBody = """
                {"modelType":"EMBEDDING","name":"可切换向量模型","provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"embed-x","credentialAction":"REPLACE","apiKey":"%s",
                 "timeoutMs":5000,"maxRetries":0,"dimensions":128,"maxInputLength":512,
                 "maxBatchSize":16,"outputDimensionsEnabled":false,"inputProcessingVersion":"v1"}
                """.formatted(embeddingBaseUrl, EMBED_SECRET_X);
        long configId = Long.parseLong(okData(send("POST", "/api/web/system/ai-models", token, createBody)).path("id").asText());
        okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/test", token, "{}", "sw-idem-x1"));
        okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/activate", token,
                "{\"expectedConfigVersion\":1,\"confirmed\":true}", null));
        long spaceX;
        String keyX;
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space"));
            spaceX = queryLong(stmt, "SELECT id FROM ai_embedding_space WHERE retired_at IS NULL");
            keyX = queryString(stmt, "SELECT space_key FROM ai_embedding_space WHERE id = " + spaceX);
            assertNotNull(keyX);
        }

        // 新版本改用不同模型名（同维度仍语义不同）
        String v2Body = """
                {"expectedConfigVersion":2,"provider":"OPENAI_COMPATIBLE","baseUrl":"%s","modelName":"embed-y",
                 "credentialAction":"REPLACE","apiKey":"%s","timeoutMs":5000,"maxRetries":0,"dimensions":128,
                 "maxInputLength":512,"maxBatchSize":16,"outputDimensionsEnabled":false,"inputProcessingVersion":"v1"}
                """.formatted(embeddingBaseUrl, EMBED_SECRET_Y);
        okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions", token, v2Body));
        JsonNode tested = okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/2/test", token, "{}", "sw-idem-y"));
        assertEquals("PASSED", tested.path("testStatus").asText());
        assertEquals("embed-y-obs", tested.path("observedModel").asText());

        // 未显式确认空间切换 -> 拒绝且原状态不变
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/2/activate", token,
                "{\"expectedConfigVersion\":3,\"confirmed\":true}", null), 200, 300202);
        assertTrue(SWITCHES.isEmpty());
        assertState(configId, 1, spaceX, false);

        // SPI 抛异常 -> 整个启用事务回滚（新空间/退役/状态均不落库）
        FAIL_SWITCH.set(true);
        HttpResponse<String> failed = send("POST", "/api/web/system/ai-models/" + configId + "/versions/2/activate", token,
                "{\"expectedConfigVersion\":3,\"confirmed\":true,\"confirmSpaceChange\":true}", null);
        FAIL_SWITCH.set(false);
        assertEquals(200, failed.statusCode(), failed.body());
        assertEquals(500, JSON.readTree(failed.body()).path("code").asInt(), failed.body());
        assertState(configId, 1, spaceX, false);
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space"));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space WHERE retired_at IS NOT NULL"));
        }

        // 显式确认后原子切换：支持 SPI 收到完整上下文，旧空间退役，新空间生效
        JsonNode activated = okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/2/activate", token,
                "{\"expectedConfigVersion\":3,\"confirmed\":true,\"confirmSpaceChange\":true}", null));
        assertEquals(4, activated.path("version").asInt());
        assertEquals(2, activated.path("activeVersion").path("versionNo").asInt());
        assertEquals(1, SWITCHES.size());
        EmbeddingSpaceSwitchContext ctx = SWITCHES.get(0);
        assertEquals(configId, ctx.configId());
        assertEquals(2, ctx.versionNo());
        assertEquals(adminId, ctx.actorUserId());
        assertEquals(spaceX, ctx.previousSpaceId());
        assertEquals(keyX, ctx.previousSpaceKey());
        assertEquals("OPENAI_COMPATIBLE", ctx.provider());
        assertEquals("embed-y", ctx.modelName());
        assertEquals("embed-y-obs", ctx.observedModelRevision());
        assertEquals(128, ctx.dimensions());
        assertEquals("v1", ctx.inputProcessingVersion());
        assertNotEquals(keyX, ctx.nextSpaceKey());
        long spaceY = ctx.nextSpaceId();
        assertNotEquals(spaceX, spaceY);
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(2, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space"));
            assertNotNull(queryString(stmt, "SELECT retired_at::text FROM ai_embedding_space WHERE id = " + spaceX));
            assertNull(queryString(stmt, "SELECT retired_at::text FROM ai_embedding_space WHERE id = " + spaceY));
            assertEquals(spaceY, queryLong(stmt, "SELECT embedding_space_id FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 2"));
            assertEquals(spaceX, queryLong(stmt, "SELECT embedding_space_id FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 1"));
            assertEquals("ACTIVE", queryString(stmt, "SELECT status FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 2"));
            assertEquals("SUPERSEDED", queryString(stmt, "SELECT status FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 1"));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AI_MODEL_ACTIVATED' AND detail->>'configId' = '" + configId + "' AND detail->>'versionNo' = '2' AND detail->>'spaceId' = '" + spaceY + "' AND detail->>'previousSpaceId' = '" + spaceX + "'"));
        }

        // 切回原模型：再次确认后复活已退役空间并退役当前空间
        SWITCHES.clear();
        String v3Body = """
                {"expectedConfigVersion":4,"provider":"OPENAI_COMPATIBLE","baseUrl":"%s","modelName":"embed-x",
                 "credentialAction":"REPLACE","apiKey":"%s","timeoutMs":5000,"maxRetries":0,"dimensions":128,
                 "maxInputLength":512,"maxBatchSize":16,"outputDimensionsEnabled":false,"inputProcessingVersion":"v1"}
                """.formatted(embeddingBaseUrl, EMBED_SECRET_X);
        okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions", token, v3Body));
        okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/3/test", token, "{}", "sw-idem-x3"));
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/3/activate", token,
                "{\"expectedConfigVersion\":5,\"confirmed\":true}", null), 200, 300202);
        okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/3/activate", token,
                "{\"expectedConfigVersion\":5,\"confirmed\":true,\"confirmSpaceChange\":true}", null));
        assertEquals(1, SWITCHES.size());
        assertEquals(spaceY, SWITCHES.get(0).previousSpaceId());
        assertEquals(spaceX, SWITCHES.get(0).nextSpaceId());
        assertEquals(keyX, SWITCHES.get(0).nextSpaceKey());
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(2, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space"));
            assertNull(queryString(stmt, "SELECT retired_at::text FROM ai_embedding_space WHERE id = " + spaceX));
            assertNotNull(queryString(stmt, "SELECT retired_at::text FROM ai_embedding_space WHERE id = " + spaceY));
            assertEquals(spaceX, queryLong(stmt, "SELECT embedding_space_id FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 3"));
            assertEquals("ACTIVE", queryString(stmt, "SELECT status FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 3"));
            assertEquals("SUPERSEDED", queryString(stmt, "SELECT status FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 2"));
        }
        assertFalse(activated.path("activeVersion").isMissingNode());
    }

    private void assertState(long configId, int expectedActiveVersionNo, long expectedSpaceId, boolean spaceRetired) throws Exception {
        JsonNode detail = okData(send("GET", "/api/web/system/ai-models/" + configId, adminToken(), null, null));
        assertEquals(expectedActiveVersionNo, detail.path("activeVersion").path("versionNo").asInt());
        assertEquals(String.valueOf(expectedSpaceId), detail.path("activeVersion").path("embeddingSpaceId").asText());
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(expectedActiveVersionNo, queryInt(stmt, "SELECT version_no FROM ai_model_config_version WHERE id = (SELECT active_version_id FROM ai_model_config WHERE id = " + configId + ")"));
            String retiredAt = queryString(stmt, "SELECT retired_at::text FROM ai_embedding_space WHERE id = " + expectedSpaceId);
            if (spaceRetired) {
                assertNotNull(retiredAt);
            } else {
                assertNull(retiredAt);
            }
        }
    }

    private String cachedToken;

    private String adminToken() {
        return cachedToken;
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(dbUrl, dbUser, dbPassword);
    }

    private long seedAdmin(String username) throws Exception {
        try (Connection conn = jdbc()) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) "
                            + "VALUES (?, ?, ?, 'admin', 'ENABLED', false) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, passwordEncoder.encode(SEED_PASS));
                ps.setString(3, "切换管理员");
                ResultSet rs = ps.executeQuery();
                rs.next();
                userId = rs.getLong(1);
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = 'admin'")) {
                ps.setLong(1, userId);
                ps.executeUpdate();
            }
            return userId;
        }
    }

    private String login(String username) throws Exception {
        String body = "{\"username\":\"" + username + "\",\"password\":\"" + SEED_PASS + "\"}";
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
        cachedToken = root.path("data").path("accessToken").asText();
        assertFalse(cachedToken.isBlank());
        return cachedToken;
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        return send(method, path, token, body, null);
    }

    private HttpResponse<String> send(String method, String path, String token, String body, String idempotencyKey) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        if (body != null) {
            builder.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            builder.method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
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
        assertEquals(businessCode, JSON.readTree(response.body()).path("code").asInt(), response.body());
    }

    private static int queryInt(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private static long queryLong(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private static String queryString(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getString(1);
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
