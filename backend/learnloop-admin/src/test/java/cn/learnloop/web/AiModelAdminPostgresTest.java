package cn.learnloop.web;

import cn.learnloop.system.ai.config.AiProperties;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.service.model.AiCallExecutor;
import cn.learnloop.system.ai.service.model.AiCallOutput;
import cn.learnloop.system.ai.service.model.AiCallResult;
import cn.learnloop.system.ai.service.model.AiLeaseUnavailableException;
import cn.learnloop.system.ai.service.model.DynamicAiModelRegistry;
import cn.learnloop.system.ai.service.model.ModelLease;
import cn.learnloop.system.system.mapper.SysAuditMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.web.support.TestRedisClientFactory;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M3-E02 动态模型接入、密钥保护、权限隔离、向量空间门禁、幂等及审计故障集成测试（真实 PostgreSQL + 本地受控 HTTP 替身）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AiModelAdminPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m3_e02_" + TEST_ID;
    private static final String REDIS_PREFIX = "ll:96:test:aiadmin:" + TEST_ID + ":";
    private static final String TRUSTED_WEB_ORIGIN = "http://localhost:5173";
    private static final String SEED_PASS = "dummy-admin-pass-96";
    private static final String CHAT_SECRET = "dummy-chat-key-v1-12345678";
    private static final String CHAT_SECRET_V3 = "dummy-chat-key-v3-00004321";
    private static final String EMBED_SECRET = "dummy-embed-key-1-12345678";
    private static final String EMBED_SECRET_V2 = "dummy-embed-key-2-12345678";
    private static final String EMBED_SECRET_V3 = "dummy-embed-key-3-12345678";
    private static final String MASTER_KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String EMBEDDING_VECTOR = "0.1,".repeat(127) + "0.1";

    static final AtomicBoolean FAIL_AUDIT_INSERT = new AtomicBoolean(false);
    static final AtomicBoolean FAIL_OUTBOX_INSERT = new AtomicBoolean(false);
    static final AtomicBoolean FAIL_REPLAY_AUDIT = new AtomicBoolean(false);

    private static HttpServer aiServer;
    private static String aiBaseUrl;
    private static String aiAltBaseUrl;
    private static final AtomicInteger CHAT_HITS = new AtomicInteger();
    private static final AtomicInteger EMBEDDING_HITS = new AtomicInteger();
    private static volatile CountDownLatch slowChatArrived;
    private static volatile CountDownLatch slowChatRelease;

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private DynamicAiModelRegistry registry;

    @Autowired
    private AiCallExecutor callExecutor;

    @Autowired
    private AuditLogService auditLogService;

    private static long adminA;
    private static long adminB;
    private static long dualTeacherId;
    private static String adminAToken;
    private static String adminBToken;
    private static String dualToken;
    private static HttpClient http;

    @TestConfiguration
    static class AiAuditFaultProxyConfig {
        @Bean
        static BeanPostProcessor aiAuditFaultPostProcessor() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                    if (bean instanceof SysAuditMapper realMapper) {
                        return Proxy.newProxyInstance(
                                SysAuditMapper.class.getClassLoader(),
                                new Class<?>[]{SysAuditMapper.class},
                                (proxy, method, args) -> {
                                    if (FAIL_AUDIT_INSERT.get() && "insertAuditLogIgnoreDuplicate".equals(method.getName())) {
                                        throw new DataAccessResourceFailureException("simulated direct audit failure");
                                    }
                                    if (FAIL_REPLAY_AUDIT.get() && "insertAuditLogIgnoreDuplicate".equals(method.getName())) {
                                        throw new DataAccessResourceFailureException("simulated outbox replay failure");
                                    }
                                    if (FAIL_OUTBOX_INSERT.get() && "insertOutbox".equals(method.getName())) {
                                        throw new DataAccessResourceFailureException("simulated outbox insert failure");
                                    }
                                    try {
                                        return method.invoke(realMapper, args);
                                    } catch (java.lang.reflect.InvocationTargetException ex) {
                                        throw ex.getCause();
                                    }
                                });
                    }
                    return bean;
                }
            };
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) throws Exception {
        startAiServer();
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
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
        registry.add("learnloop.ai.security.master-keys", () -> "v1:" + MASTER_KEY);
        registry.add("learnloop.ai.security.active-key-version", () -> "v1");
        registry.add("learnloop.ai.outbound.approved-targets[0]", () -> aiBaseUrl);
        registry.add("learnloop.ai.outbound.approved-targets[1]", () -> aiAltBaseUrl);
        registry.add("learnloop.ai.outbound.allow-local-targets", () -> "true");
        registry.add("learnloop.ai.registry.drain-timeout", () -> "PT1S");
    }

    private static void startAiServer() throws IOException {
        if (aiServer != null) {
            return;
        }
        aiServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        aiServer.setExecutor(Executors.newCachedThreadPool());
        aiServer.createContext("/v1/chat/completions", exchange -> handleChat(exchange));
        aiServer.createContext("/v1-alt/chat/completions", exchange -> handleChat(exchange));
        aiServer.createContext("/v1/embeddings", exchange -> handleEmbedding(exchange));
        aiServer.start();
        int aiPort = aiServer.getAddress().getPort();
        aiBaseUrl = "http://127.0.0.1:" + aiPort + "/v1";
        aiAltBaseUrl = "http://127.0.0.1:" + aiPort + "/v1-alt";
    }

    private static void handleChat(HttpExchange exchange) throws IOException {
        try {
            CHAT_HITS.incrementAndGet();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (body.contains("slow-disable-e2e")) {
                CountDownLatch arrived = slowChatArrived;
                CountDownLatch release = slowChatRelease;
                if (arrived != null) {
                    arrived.countDown();
                }
                if (release != null) {
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
            String model = extractModel(body);
            String response = """
                    {"id":"chatcmpl-it","object":"chat.completion","created":123,
                     "model":"%s-obs",
                     "choices":[{"index":0,"message":{"role":"assistant","content":"local-pong"},"finish_reason":"stop"}],
                     "usage":{"prompt_tokens":4,"completion_tokens":2,"total_tokens":6}}
                    """.formatted(model);
            respond(exchange, 200, response);
        } catch (IOException ignored) {
            // client disconnected
        }
    }

    private static void handleEmbedding(HttpExchange exchange) throws IOException {
        try {
            EMBEDDING_HITS.incrementAndGet();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String model = extractModel(body);
            String response = """
                    {"object":"list","data":[{"object":"embedding","index":0,"embedding":[%s]}],
                     "model":"%s-obs","usage":{"prompt_tokens":3,"total_tokens":3}}
                    """.formatted(EMBEDDING_VECTOR, model);
            respond(exchange, 200, response);
        } catch (IOException ignored) {
            // client disconnected
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String extractModel(String body) {
        int idx = body.indexOf("\"model\"");
        if (idx < 0) {
            return "unknown";
        }
        int start = body.indexOf('"', body.indexOf(':', idx) + 1) + 1;
        int end = body.indexOf('"', start);
        return start > 0 && end > start ? body.substring(start, end) : "unknown";
    }

    @AfterAll
    static void tearDown() {
        FAIL_AUDIT_INSERT.set(false);
        FAIL_OUTBOX_INSERT.set(false);
        FAIL_REPLAY_AUDIT.set(false);
        TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
        if (aiServer != null) {
            aiServer.stop(0);
        }
    }

    private void bootstrapUsers() throws Exception {
        if (http != null) {
            return;
        }
        http = HttpClient.newHttpClient();
        adminA = seedUser("ai_admin_a", "独立管理员甲", "admin", new String[]{"admin"});
        adminB = seedUser("ai_admin_b", "独立管理员乙", "admin", new String[]{"admin"});
        dualTeacherId = seedUser("ai_dual_teacher", "兼管教师", "teacher", new String[]{"teacher", "admin"});
        adminAToken = loginAuthenticated("ai_admin_a");
        adminBToken = loginAuthenticated("ai_admin_b");
        dualToken = loginAuthenticated("ai_dual_teacher");
    }

    @Test
    @Order(1)
    void emptyStatePermissionIsolationAndChatLifecycle() throws Exception {
        bootstrapUsers();

        JsonNode emptyList = okData(send("GET", "/api/web/system/ai-models", adminAToken, null, null));
        assertFalse(emptyList.path("globalDisabled").asBoolean());
        assertEquals(1, emptyList.path("globalVersion").asInt());
        assertEquals(0, emptyList.path("items").size());

        // H08: 独立管理员身份没有课程数据能力
        HttpResponse<String> courseAccess = send("GET", "/api/web/courses?pageNo=1&pageSize=10", adminAToken, null, null);
        assertEquals(403, courseAccess.statusCode(), courseAccess.body());

        // H09: 兼管教师直访全部 AI 端点均 403
        List<String[]> endpoints = List.of(
                new String[]{"GET", "/api/web/system/ai-models", null},
                new String[]{"POST", "/api/web/system/ai-models", "{}"},
                new String[]{"GET", "/api/web/system/ai-models/1", null},
                new String[]{"GET", "/api/web/system/ai-models/1/versions", null},
                new String[]{"PATCH", "/api/web/system/ai-models/1", "{}"},
                new String[]{"POST", "/api/web/system/ai-models/1/versions", "{}"},
                new String[]{"POST", "/api/web/system/ai-models/1/versions/1/test", "{}"},
                new String[]{"POST", "/api/web/system/ai-models/1/versions/1/activate", "{}"},
                new String[]{"DELETE", "/api/web/system/ai-models/1?expectedConfigVersion=1", null},
                new String[]{"POST", "/api/web/system/ai-models/1/disable", "{}"},
                new String[]{"POST", "/api/web/system/ai-models/emergency-disable", "{}"},
                new String[]{"POST", "/api/web/system/ai-models/emergency-restore", "{}"}
        );
        for (String[] ep : endpoints) {
            HttpResponse<String> res = send(ep[0], ep[1], dualToken, ep[2], "Idem-Dual-403");
            assertEquals(403, res.statusCode(), ep[0] + " " + ep[1] + " -> " + res.body());
        }

        // 创建 Chat 配置（REPLACE 凭据）
        String createBody = """
                {"modelType":"CHAT","name":"主对话模型","remark":"本地替身","provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"chat-model","credentialAction":"REPLACE",
                 "apiKey":"%s","timeoutMs":5000,"maxRetries":0,"temperature":0.2,
                 "maxOutputTokens":128,"contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(aiBaseUrl, CHAT_SECRET);
        HttpResponse<String> createRes = send("POST", "/api/web/system/ai-models", adminAToken, createBody, null);
        JsonNode created = okData(createRes);
        long configId = Long.parseLong(created.path("id").asText());
        assertEquals("CHAT", created.path("modelType").asText());
        assertEquals(1, created.path("version").asInt());
        JsonNode draft = created.path("draftVersion");
        assertEquals(1, draft.path("versionNo").asInt());
        assertEquals("DRAFT", draft.path("status").asText());
        assertEquals("NOT_TESTED", draft.path("testStatus").asText());
        assertTrue(draft.path("credentialPresent").asBoolean());
        assertEquals("****5678", draft.path("credentialMask").asText());
        assertFalse(createRes.body().contains(CHAT_SECRET), "response must not contain plaintext key");
        assertFalse(createRes.body().contains("credentialCiphertext"));

        // 数据库仅存密文、nonce、密钥版本与掩码
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            MapRow row = queryRow(stmt,
                    "SELECT credential_ciphertext, credential_nonce, credential_key_version, credential_mask, credential_present "
                            + "FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 1");
            assertNotNull(row.str("credential_ciphertext"));
            assertFalse(row.str("credential_ciphertext").contains(CHAT_SECRET));
            assertEquals(12, Base64.getDecoder().decode(row.str("credential_nonce")).length);
            assertEquals("v1", row.str("credential_key_version"));
            assertEquals("****5678", row.str("credential_mask"));
            assertTrue(row.bool("credential_present"));
        }

        // 参数校验失败路径
        expectCode(send("POST", "/api/web/system/ai-models", adminAToken,
                createBody.replace("\"name\":\"主对话模型\",", "\"name\":\"主对话模型\",\"unknownField\":1,"), null),
                200, 400);
        expectCode(send("POST", "/api/web/system/ai-models", adminAToken,
                createBody.replace("\"contextWindow\":8192,", "\"dimensions\":3,"), null), 200, 400);
        expectCode(send("POST", "/api/web/system/ai-models", adminAToken,
                createBody.replace("\"credentialAction\":\"REPLACE\"", "\"credentialAction\":\"KEEP\""), null), 200, 400);
        expectCode(send("POST", "/api/web/system/ai-models", adminAToken,
                createBody.replace(aiBaseUrl, "http://127.0.0.1:" + (port + 1) + "/v1"), null), 200, 300303);

        // 详情与列表仅返回掩码
        HttpResponse<String> detailRes = send("GET", "/api/web/system/ai-models/" + configId, adminAToken, null, null);
        assertFalse(detailRes.body().contains(CHAT_SECRET));
        assertEquals("主对话模型", okData(detailRes).path("name").asText());
        JsonNode list = okData(send("GET", "/api/web/system/ai-models?modelType=CHAT", adminAToken, null, null));
        assertEquals(1, list.path("items").size());
        assertEquals(0, okData(send("GET", "/api/web/system/ai-models?modelType=EMBEDDING", adminAToken, null, null))
                .path("items").size());

        // 仅允许修改 name/remark，乐观锁
        JsonNode patched = okData(send("PATCH", "/api/web/system/ai-models/" + configId, adminAToken,
                "{\"expectedConfigVersion\":1,\"name\":\"主对话模型-改\"}", null));
        assertEquals("主对话模型-改", patched.path("name").asText());
        assertEquals(2, patched.path("version").asInt());
        expectCode(send("PATCH", "/api/web/system/ai-models/" + configId, adminAToken,
                "{\"expectedConfigVersion\":1,\"name\":\"过期修改\"}", null), 200, 300901);
        expectCode(send("PATCH", "/api/web/system/ai-models/" + configId, adminAToken,
                "{\"expectedConfigVersion\":2,\"unknownField\":true}", null), 200, 400);

        // 连通性测试强制 Idempotency-Key
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/test", adminAToken, "{}", null),
                200, 400);
        int hitsBefore = CHAT_HITS.get();
        HttpResponse<String> testRes = send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/test",
                adminAToken, "{}", "idem-chat-v1");
        JsonNode testData = okData(testRes);
        assertEquals("PASSED", testData.path("testStatus").asText());
        assertEquals("chat-model-obs", testData.path("observedModel").asText());
        assertEquals(0, testData.path("retryCount").asInt());
        assertEquals(200, testData.path("httpStatus").asInt());
        String traceId = testData.path("traceId").asText();
        assertFalse(traceId.isBlank());
        assertFalse(testRes.body().contains("LearnLoop connectivity probe"));
        assertFalse(testRes.body().contains(CHAT_SECRET));
        assertEquals(hitsBefore + 1, CHAT_HITS.get());

        // 调用明细与审计脱敏
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            MapRow invocation = queryRow(stmt,
                    "SELECT purpose, model_type, config_id, config_version_id, trace_id, success, http_status, retry_count, "
                            + "input_tokens, output_tokens, total_tokens, task_ref FROM ai_invocation_log WHERE trace_id = '" + traceId + "'");
            assertEquals("ADMIN_CONNECTIVITY_TEST", invocation.str("purpose"));
            assertEquals("CHAT", invocation.str("model_type"));
            assertEquals(configId, invocation.longVal("config_id"));
            assertTrue(invocation.bool("success"));
            assertEquals(200, invocation.intVal("http_status"));
            assertEquals(0, invocation.intVal("retry_count"));
            assertEquals(4, invocation.intVal("input_tokens"));
            assertEquals(2, invocation.intVal("output_tokens"));
            assertEquals(6, invocation.intVal("total_tokens"));
            assertEquals("connectivity-probe", invocation.str("task_ref"));

            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type LIKE 'AI_MODEL_%' "
                            + "AND (detail::text LIKE '%" + CHAT_SECRET + "%' OR detail::text LIKE '%connectivity probe%' OR detail::text LIKE '%local-pong%')"));
            assertEquals(0, queryInt(stmt,
                    "SELECT COUNT(*) FROM ai_invocation_log WHERE trace_id = '" + traceId + "' "
                            + "AND (task_ref LIKE '%connectivity probe%' OR trace_id LIKE '%local-pong%')"));
        }

        // 同键同参重放：不重复外呼、不新增调用明细
        HttpResponse<String> replayRes = send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/test",
                adminAToken, "{}", "idem-chat-v1");
        JsonNode replayData = okData(replayRes);
        assertEquals(traceId, replayData.path("traceId").asText());
        assertEquals(hitsBefore + 1, CHAT_HITS.get());
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM ai_invocation_log WHERE config_id = " + configId));
        }

        // 同键异参冲突（模拟请求指纹不一致）与处理中冲突
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("UPDATE ai_idempotency_record SET request_hash = 'tampered-hash' "
                    + "WHERE operation = 'AI_MODEL_CONNECTIVITY_TEST' AND scope_key = '" + configId + ":1' AND idem_key = 'idem-chat-v1'");
        }
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/test", adminAToken, "{}", "idem-chat-v1"),
                200, 300902);
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO ai_idempotency_record (actor_user_id, operation, scope_key, idem_key, request_hash, state, created_at, updated_at, expires_at) "
                            + "VALUES (?, 'AI_MODEL_CONNECTIVITY_TEST', ?, 'idem-busy', ?, 'IN_PROGRESS', ?, ?, ?)")) {
                ps.setLong(1, adminA);
                ps.setString(2, configId + ":1");
                ps.setString(3, sha256Hex("AI_MODEL_CONNECTIVITY_TEST\u001F" + configId + "\u001F" + 1));
                ps.setObject(4, now);
                ps.setObject(5, now);
                ps.setObject(6, now.plusHours(24));
                ps.executeUpdate();
            }
        }
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/test", adminAToken, "{}", "idem-busy"),
                200, 300903);

        // 新版本同目标 KEEP 复制密文；改目标 KEEP 须重新授权
        String createV2 = """
                {"expectedConfigVersion":2,"provider":"OPENAI_COMPATIBLE","baseUrl":"%s","modelName":"chat-model",
                 "credentialAction":"KEEP","timeoutMs":5000,"maxRetries":0,"temperature":0.3,
                 "maxOutputTokens":128,"contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(aiBaseUrl);
        JsonNode v2 = okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions", adminAToken, createV2, null));
        assertEquals(3, v2.path("version").asInt());
        assertEquals(2, v2.path("draftVersion").path("versionNo").asInt());
        assertEquals("NOT_TESTED", v2.path("draftVersion").path("testStatus").asText());
        assertEquals("****5678", v2.path("draftVersion").path("credentialMask").asText());
        assertEquals("****5678", v2.path("draftVersion").path("credentialMask").asText());

        String changeTargetKeep = """
                {"expectedConfigVersion":3,"provider":"OPENAI_COMPATIBLE","baseUrl":"%s","modelName":"chat-model",
                 "credentialAction":"KEEP","timeoutMs":5000,"maxRetries":0,"temperature":0.2,
                 "maxOutputTokens":128,"contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(aiAltBaseUrl);
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions", adminAToken, changeTargetKeep, null),
                200, 300304);

        String createV3 = """
                {"expectedConfigVersion":3,"provider":"OPENAI_COMPATIBLE","baseUrl":"%s","modelName":"chat-model",
                 "credentialAction":"REPLACE","apiKey":"%s","timeoutMs":5000,"maxRetries":0,"temperature":0.2,
                 "maxOutputTokens":128,"contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(aiAltBaseUrl, CHAT_SECRET_V3);
        HttpResponse<String> v3Res = send("POST", "/api/web/system/ai-models/" + configId + "/versions", adminAToken, createV3, null);
        JsonNode v3 = okData(v3Res);
        assertFalse(v3Res.body().contains(CHAT_SECRET_V3));
        assertEquals(4, v3.path("version").asInt());
        assertEquals(3, v3.path("draftVersion").path("versionNo").asInt());
        assertEquals("****4321", v3.path("draftVersion").path("credentialMask").asText());
        assertEquals("NOT_TESTED", v3.path("draftVersion").path("testStatus").asText());

        // 编辑产生新草稿后旧测试不沿用：v3 未测试不可启用，旧 v1 已 DISCARDED 不可启用
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/3/activate", adminAToken,
                "{\"expectedConfigVersion\":4,\"confirmed\":true}", null), 200, 300308);
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/activate", adminAToken,
                "{\"expectedConfigVersion\":4,\"confirmed\":true}", null), 200, 300904);

        // 测试 v3 后启用
        JsonNode v3Test = okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/3/test", adminAToken, "{}", "idem-chat-v3"));
        assertEquals("PASSED", v3Test.path("testStatus").asText());
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/3/activate", adminAToken,
                "{\"expectedConfigVersion\":4,\"confirmed\":true}", null), 200, 0);
        JsonNode activated = okData(send("GET", "/api/web/system/ai-models/" + configId, adminAToken, null, null));
        assertEquals(5, activated.path("version").asInt());
        assertEquals(3, activated.path("activeVersion").path("versionNo").asInt());
        assertEquals("ACTIVE", activated.path("activeVersion").path("status").asText());
        assertEquals("PASSED", activated.path("activeVersion").path("testStatus").asText());

        // 旧值启用/重复启用冲突
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/3/activate", adminAToken,
                "{\"expectedConfigVersion\":4,\"confirmed\":true}", null), 200, 300901);
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/3/activate", adminAToken,
                "{\"expectedConfigVersion\":5,\"confirmed\":true}", null), 200, 300904);

        // 单模型紧急停用
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/disable", adminAToken,
                "{\"expectedConfigVersion\":5}", null), 200, 0);
        JsonNode disabled = okData(send("GET", "/api/web/system/ai-models/" + configId, adminAToken, null, null));
        assertEquals(6, disabled.path("version").asInt());
        assertTrue(disabled.path("activeVersion").isMissingNode() || disabled.path("activeVersion").isNull());
        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/disable", adminAToken,
                "{\"expectedConfigVersion\":6}", null), 200, 300904);
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt,
                    "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AI_MODEL_DISABLED' AND detail->>'configId' = '" + configId + "'"));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_outbox WHERE event_type = 'AI_MODEL_DISABLED'"));
            assertEquals("SUPERSEDED", queryString(stmt, "SELECT status FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 3"));
        }

        // 非生效配置可软删除，删除后详情 404 业务码 300301
        okData(send("DELETE", "/api/web/system/ai-models/" + configId + "?expectedConfigVersion=6", adminAToken, null, null));
        expectCode(send("GET", "/api/web/system/ai-models/" + configId, adminAToken, null, null), 200, 300301);

        // H09: 兼管教师审计查询看不到 AI 事件
        HttpResponse<String> auditRes = send("GET", "/api/web/system/audit-logs?pageNo=1&pageSize=100", dualToken, null, null);
        assertEquals(200, auditRes.statusCode(), auditRes.body());
        JsonNode auditPage = JSON.readTree(auditRes.body());
        assertEquals(0, auditPage.path("code").asInt(), auditRes.body());
        for (JsonNode item : auditPage.path("data").path("list")) {
            assertFalse(item.path("eventType").asText().startsWith("AI_MODEL_"), item.toString());
        }
        // 独立管理员可以查询到 AI 审计事件
        JsonNode adminAudit = okData(send("GET", "/api/web/system/audit-logs?pageNo=1&pageSize=100", adminAToken, null, null));
        int aiAuditEvents = 0;
        for (JsonNode item : adminAudit.path("list")) {
            if (item.path("eventType").asText().startsWith("AI_MODEL_")) {
                aiAuditEvents++;
            }
        }
        assertTrue(aiAuditEvents >= 4, "expected AI audit events visible for independent admin");
    }

    @Test
    @Order(2)
    void embeddingSpaceIsolationAndSwitchConfirmationGate() throws Exception {
        bootstrapUsers();
        String createBody = """
                {"modelType":"EMBEDDING","name":"向量模型","provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"embed-a","credentialAction":"REPLACE","apiKey":"%s",
                 "timeoutMs":5000,"maxRetries":0,"dimensions":128,"maxInputLength":512,
                 "maxBatchSize":16,"outputDimensionsEnabled":false,"inputProcessingVersion":"v1"}
                """.formatted(aiBaseUrl, EMBED_SECRET);
        // E02 保存校验与 E06/V027 一致：拒绝 <128 或 >4096 维，以及 <200 的 maxInputLength。
        HttpResponse<String> invalidLowDims = send("POST", "/api/web/system/ai-models", adminAToken,
                createBody.replace("\"dimensions\":128", "\"dimensions\":127"), null);
        expectCode(invalidLowDims, 200, 400);
        assertTrue(JSON.readTree(invalidLowDims.body()).path("msg").asText().contains("dimensions"));
        HttpResponse<String> invalidHighDims = send("POST", "/api/web/system/ai-models", adminAToken,
                createBody.replace("\"dimensions\":128", "\"dimensions\":4097"), null);
        expectCode(invalidHighDims, 200, 400);
        assertTrue(JSON.readTree(invalidHighDims.body()).path("msg").asText().contains("dimensions"));
        HttpResponse<String> invalidShortInput = send("POST", "/api/web/system/ai-models", adminAToken,
                createBody.replace("\"maxInputLength\":512", "\"maxInputLength\":199"), null);
        expectCode(invalidShortInput, 200, 400);
        assertTrue(JSON.readTree(invalidShortInput.body()).path("msg").asText().contains("maxInputLength"));
        HttpResponse<String> createRes = send("POST", "/api/web/system/ai-models", adminAToken, createBody, null);
        JsonNode created = okData(createRes);
        assertFalse(createRes.body().contains(EMBED_SECRET));
        long configId = Long.parseLong(created.path("id").asText());
        assertEquals("****5678", created.path("draftVersion").path("credentialMask").asText());

        JsonNode testA = okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/test",
                adminAToken, "{}", "idem-emb-a"));
        assertEquals("PASSED", testA.path("testStatus").asText());
        assertEquals(128, testA.path("observedDimensions").asInt());
        assertEquals("embed-a-obs", testA.path("observedModel").asText());

        okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/activate", adminAToken,
                "{\"expectedConfigVersion\":1,\"confirmed\":true}", null));
        long spaceA;
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space"));
            spaceA = queryLong(stmt, "SELECT id FROM ai_embedding_space WHERE space_key IS NOT NULL");
            assertEquals(128, queryInt(stmt, "SELECT dimensions FROM ai_embedding_space WHERE id = " + spaceA));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space WHERE retired_at IS NOT NULL"));
        }

        // 同维度不同模型 -> 语义键不同，未显式确认空间切换时拒绝且原状态完全保留（确认切换由 AiEmbeddingSwitchPostgresTest 覆盖）
        String v2Body = """
                {"expectedConfigVersion":2,"provider":"OPENAI_COMPATIBLE","baseUrl":"%s","modelName":"embed-b",
                 "credentialAction":"REPLACE","apiKey":"%s","timeoutMs":5000,"maxRetries":0,"dimensions":128,
                 "maxInputLength":512,"maxBatchSize":16,"outputDimensionsEnabled":false,"inputProcessingVersion":"v1"}
                """.formatted(aiBaseUrl, EMBED_SECRET_V2);
        JsonNode v2 = okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions", adminAToken, v2Body, null));
        assertEquals(3, v2.path("version").asInt());
        assertEquals(2, v2.path("draftVersion").path("versionNo").asInt());
        JsonNode v2Test = okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/2/test",
                adminAToken, "{}", "idem-emb-b"));
        assertEquals("PASSED", v2Test.path("testStatus").asText());
        assertEquals("embed-b-obs", v2Test.path("observedModel").asText());

        expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/versions/2/activate", adminAToken,
                "{\"expectedConfigVersion\":3,\"confirmed\":true}", null), 200, 300202);
        JsonNode unchanged = okData(send("GET", "/api/web/system/ai-models/" + configId, adminAToken, null, null));
        assertEquals(3, unchanged.path("version").asInt());
        assertEquals(1, unchanged.path("activeVersion").path("versionNo").asInt());
        assertEquals(2, unchanged.path("draftVersion").path("versionNo").asInt());
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space"));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space WHERE retired_at IS NOT NULL"));
            assertEquals("ACTIVE", queryString(stmt, "SELECT status FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 1"));
            assertEquals("DRAFT", queryString(stmt, "SELECT status FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 2"));
        }

        // 仅更换密钥但语义键未变（同模型/维度/输入处理版本）可复用同一空间直接启用
        String v3Body = """
                {"expectedConfigVersion":3,"provider":"OPENAI_COMPATIBLE","baseUrl":"%s","modelName":"embed-a",
                 "credentialAction":"REPLACE","apiKey":"%s","timeoutMs":5000,"maxRetries":0,"dimensions":128,
                 "maxInputLength":512,"maxBatchSize":16,"outputDimensionsEnabled":false,"inputProcessingVersion":"v1"}
                """.formatted(aiBaseUrl, EMBED_SECRET_V3);
        JsonNode v3 = okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions", adminAToken, v3Body, null));
        assertEquals(4, v3.path("version").asInt());
        assertEquals(3, v3.path("draftVersion").path("versionNo").asInt());
        JsonNode v3Test = okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/3/test",
                adminAToken, "{}", "idem-emb-a-again"));
        assertEquals("PASSED", v3Test.path("testStatus").asText());
        okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/3/activate", adminAToken,
                "{\"expectedConfigVersion\":4,\"confirmed\":true}", null));
        JsonNode active = okData(send("GET", "/api/web/system/ai-models/" + configId, adminAToken, null, null));
        assertEquals(3, active.path("activeVersion").path("versionNo").asInt());
        assertEquals(String.valueOf(spaceA), active.path("activeVersion").path("embeddingSpaceId").asText());
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space"));
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM ai_embedding_space WHERE retired_at IS NOT NULL"));
            assertEquals("SUPERSEDED", queryString(stmt, "SELECT status FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 1"));
        }

        // 生效中的配置禁止删除
        expectCode(send("DELETE", "/api/web/system/ai-models/" + configId + "?expectedConfigVersion=5", adminAToken, null, null),
                200, 300904);
    }

    @Test
    @Order(3)
    void concurrentActivationAllowsOnlyOneWinnerAndPreservesWinner() throws Exception {
        bootstrapUsers();
        String createBody = """
                {"modelType":"CHAT","name":"并发对话模型","provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"chat-model","credentialAction":"REPLACE","apiKey":"%s",
                 "timeoutMs":5000,"maxRetries":0,"temperature":0.2,"maxOutputTokens":128,
                 "contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(aiBaseUrl, CHAT_SECRET);
        long configId = Long.parseLong(okData(send("POST", "/api/web/system/ai-models", adminAToken, createBody, null))
                .path("id").asText());
        okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/test", adminAToken, "{}", "idem-concurrent"));

        String activateBody = "{\"expectedConfigVersion\":1,\"confirmed\":true}";
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<HttpResponse<String>> f1 = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/activate", adminAToken, activateBody, null);
            });
            Future<HttpResponse<String>> f2 = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/activate", adminBToken, activateBody, null);
            });
            HttpResponse<String> r1 = f1.get(10, TimeUnit.SECONDS);
            HttpResponse<String> r2 = f2.get(10, TimeUnit.SECONDS);
            int c1 = JSON.readTree(r1.body()).path("code").asInt();
            int c2 = JSON.readTree(r2.body()).path("code").asInt();
            List<Integer> codes = new ArrayList<>(List.of(c1, c2));
            assertTrue(codes.contains(0), "one activation must succeed: " + r1.body() + " / " + r2.body());
            assertEquals(1, codes.stream().filter(c -> c == 0).count(), "only one activation may succeed");
            int loser = c1 == 0 ? c2 : c1;
            assertTrue(loser == 300901 || loser == 300904, "loser should conflict, got " + loser);
        } finally {
            pool.shutdownNow();
        }
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            MapRow cfg = queryRow(stmt, "SELECT version, active_version_id FROM ai_model_config WHERE id = " + configId);
            assertEquals(2, cfg.intVal("version"));
            long versionId = queryLong(stmt, "SELECT id FROM ai_model_config_version WHERE config_id = " + configId + " AND version_no = 1");
            assertEquals(versionId, cfg.longVal("active_version_id"));
            assertEquals("ACTIVE", queryString(stmt, "SELECT status FROM ai_model_config_version WHERE id = " + versionId));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM ai_model_config_version WHERE config_id = " + configId + " AND status = 'ACTIVE'"));
        }
    }

    @Test
    @Order(4)
    void globalEmergencyDisableBlocksConnectivityAndRestoreNeedsConfirmation() throws Exception {
        bootstrapUsers();
        long chatConfigId;
        int chatConfigVersion;
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            chatConfigId = queryLong(stmt, "SELECT id FROM ai_model_config WHERE name = '并发对话模型' AND deleted = FALSE");
            chatConfigVersion = queryInt(stmt, "SELECT version FROM ai_model_config WHERE id = " + chatConfigId);
        }
        JsonNode disabled = okData(send("POST", "/api/web/system/ai-models/emergency-disable", adminAToken, "{}", null));
        assertTrue(disabled.path("globalDisabled").asBoolean());
        int globalVersion = disabled.path("globalVersion").asInt();
        assertEquals(String.valueOf(adminA), disabled.path("disabledBy").asText());
        try {
            registry.acquire(cn.learnloop.system.ai.domain.enums.AiModelType.CHAT);
            throw new AssertionError("acquire must fail while globally disabled");
        } catch (AiLeaseUnavailableException ex) {
            assertEquals(AiFailureCategory.MODEL_UNAVAILABLE, ex.getCategory());
        }
        // 停用期间连通性测试不可用且不产生外呼/幂等记录
        String draftBody = """
                {"expectedConfigVersion":%d,"provider":"OPENAI_COMPATIBLE","baseUrl":"%s","modelName":"chat-model",
                 "credentialAction":"KEEP","timeoutMs":5000,"maxRetries":0,"temperature":0.2,
                 "maxOutputTokens":128,"contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(chatConfigVersion, aiBaseUrl);
        okData(send("POST", "/api/web/system/ai-models/" + chatConfigId + "/versions", adminAToken, draftBody, null));
        int hitsBefore = CHAT_HITS.get();
        expectCode(send("POST", "/api/web/system/ai-models/" + chatConfigId + "/versions/2/test", adminAToken, "{}", "idem-blocked"),
                200, 300307);
        assertEquals(hitsBefore, CHAT_HITS.get());
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM ai_idempotency_record WHERE idem_key = 'idem-blocked'"));
        }
        // 幂等重复全局停用
        JsonNode disabledAgain = okData(send("POST", "/api/web/system/ai-models/emergency-disable", adminAToken, "{}", null));
        assertTrue(disabledAgain.path("globalDisabled").asBoolean());
        assertEquals(globalVersion, disabledAgain.path("globalVersion").asInt());
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AI_MODEL_EMERGENCY_DISABLED'"));
        }
        // 恢复必须显式确认并校验版本
        expectCode(send("POST", "/api/web/system/ai-models/emergency-restore", adminAToken,
                "{\"expectedGlobalVersion\":" + globalVersion + "}", null), 200, 400);
        expectCode(send("POST", "/api/web/system/ai-models/emergency-restore", adminAToken,
                "{\"expectedGlobalVersion\":1,\"confirmed\":true}", null), 200, 300901);
        JsonNode restored = okData(send("POST", "/api/web/system/ai-models/emergency-restore", adminAToken,
                "{\"expectedGlobalVersion\":" + globalVersion + ",\"confirmed\":true}", null));
        assertFalse(restored.path("globalDisabled").asBoolean());
        assertEquals(globalVersion + 1, restored.path("globalVersion").asInt());
        // 恢复后此前被拒的同键测试可用
        JsonNode testData = okData(send("POST", "/api/web/system/ai-models/" + chatConfigId + "/versions/2/test",
                adminAToken, "{}", "idem-blocked"));
        assertEquals("PASSED", testData.path("testStatus").asText());
        int invocationCountAfterPass;
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            invocationCountAfterPass = queryInt(stmt,
                    "SELECT COUNT(*) FROM ai_invocation_log WHERE config_id = " + chatConfigId);
        }

        // 已 PASSED 后再次全局停用：同键重放必须被拒绝为 300307，且不新增外呼与调用明细
        JsonNode disabledForReplay = okData(send("POST", "/api/web/system/ai-models/emergency-disable", adminAToken, "{}", null));
        assertTrue(disabledForReplay.path("globalDisabled").asBoolean());
        int secondGlobalVersion = disabledForReplay.path("globalVersion").asInt();
        int hitsBeforeReplay = CHAT_HITS.get();
        expectCode(send("POST", "/api/web/system/ai-models/" + chatConfigId + "/versions/2/test",
                adminAToken, "{}", "idem-blocked"), 200, 300307);
        assertEquals(hitsBeforeReplay, CHAT_HITS.get());
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals(invocationCountAfterPass, queryInt(stmt,
                    "SELECT COUNT(*) FROM ai_invocation_log WHERE config_id = " + chatConfigId));
        }
        JsonNode restoredFinal = okData(send("POST", "/api/web/system/ai-models/emergency-restore", adminAToken,
                "{\"expectedGlobalVersion\":" + secondGlobalVersion + ",\"confirmed\":true}", null));
        assertFalse(restoredFinal.path("globalDisabled").asBoolean());
    }

    @Test
    @Order(5)
    void auditAndOutboxFailureInjectionRollsBackNormalChangesAndKeepsDeactivationEffective() throws Exception {
        bootstrapUsers();
        FAIL_AUDIT_INSERT.set(false);
        FAIL_OUTBOX_INSERT.set(false);
        FAIL_REPLAY_AUDIT.set(false);
        try {
            String createBody = """
                    {"modelType":"CHAT","name":"审计故障模型","provider":"OPENAI_COMPATIBLE",
                     "baseUrl":"%s","modelName":"chat-model","credentialAction":"REPLACE","apiKey":"%s",
                     "timeoutMs":5000,"maxRetries":0,"temperature":0.2,"maxOutputTokens":128,
                     "contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                    """.formatted(aiBaseUrl, CHAT_SECRET);
            long configId = Long.parseLong(okData(send("POST", "/api/web/system/ai-models", adminAToken, createBody, null))
                    .path("id").asText());

            // 普通变更审计失败 -> 整事务回滚
            FAIL_AUDIT_INSERT.set(true);
            HttpResponse<String> failedPatch = send("PATCH", "/api/web/system/ai-models/" + configId, adminAToken,
                    "{\"expectedConfigVersion\":1,\"name\":\"不应生效\"}", null);
            FAIL_AUDIT_INSERT.set(false);
            assertEquals(503, failedPatch.statusCode(), failedPatch.body());
            try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
                assertEquals("审计故障模型", queryString(stmt, "SELECT name FROM ai_model_config WHERE id = " + configId));
                assertEquals(1, queryInt(stmt, "SELECT version FROM ai_model_config WHERE id = " + configId));
            }

            // 越权拒绝在审计失败时仍保持 403（recordIndependent 吞掉审计故障，不阻断拒绝）
            FAIL_AUDIT_INSERT.set(true);
            HttpResponse<String> denied = send("GET", "/api/web/system/ai-models", dualToken, null, null);
            FAIL_AUDIT_INSERT.set(false);
            assertEquals(403, denied.statusCode(), denied.body());

            // 全局紧急停用 outbox 入队失败 -> 回滚，不误报成功且未生效
            FAIL_OUTBOX_INSERT.set(true);
            HttpResponse<String> failedDisable = send("POST", "/api/web/system/ai-models/emergency-disable", adminAToken, "{}", null);
            FAIL_OUTBOX_INSERT.set(false);
            assertEquals(503, failedDisable.statusCode(), failedDisable.body());
            try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM ai_runtime_control WHERE global_disabled = TRUE"));
            }

            // 全局停用正常生效；恢复时审计失败 -> 回滚保持停用
            JsonNode disableData = okData(send("POST", "/api/web/system/ai-models/emergency-disable", adminAToken, "{}", null));
            int globalVersion = disableData.path("globalVersion").asInt();
            FAIL_AUDIT_INSERT.set(true);
            HttpResponse<String> failedRestore = send("POST", "/api/web/system/ai-models/emergency-restore", adminAToken,
                    "{\"expectedGlobalVersion\":" + globalVersion + ",\"confirmed\":true}", null);
            FAIL_AUDIT_INSERT.set(false);
            assertEquals(503, failedRestore.statusCode(), failedRestore.body());
            try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM ai_runtime_control WHERE global_disabled = TRUE"));
                assertEquals(globalVersion, queryInt(stmt, "SELECT version FROM ai_runtime_control WHERE id = 1"));
            }
            JsonNode restored = okData(send("POST", "/api/web/system/ai-models/emergency-restore", adminAToken,
                    "{\"expectedGlobalVersion\":" + globalVersion + ",\"confirmed\":true}", null));
            assertFalse(restored.path("globalDisabled").asBoolean());

            // 单模型停用：提交后审计补偿失败不回滚停用，outbox 保留待重试
            long activeConfigId;
            int activeConfigVersion;
            try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
                activeConfigId = queryLong(stmt, "SELECT id FROM ai_model_config WHERE name = '并发对话模型' AND deleted = FALSE");
                activeConfigVersion = queryInt(stmt, "SELECT version FROM ai_model_config WHERE id = " + activeConfigId);
            }
            FAIL_REPLAY_AUDIT.set(true);
            HttpResponse<String> disableRes = send("POST", "/api/web/system/ai-models/" + activeConfigId + "/disable", adminAToken,
                    "{\"expectedConfigVersion\":" + activeConfigVersion + "}", null);
            FAIL_REPLAY_AUDIT.set(false);
            okData(disableRes);
            try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM ai_model_config WHERE id = " + activeConfigId + " AND active_version_id IS NOT NULL"));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_outbox WHERE event_type = 'AI_MODEL_DISABLED'"));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AI_MODEL_DISABLED' AND detail->>'configId' = '" + activeConfigId + "'"));
            }
            // 恢复后手动补偿成功（将退避时间拨到过去模拟到期），outbox 清空
            try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("UPDATE sys_audit_outbox SET next_retry_at = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '1 second'");
            }
            assertEquals(1, auditLogService.flushOutboxBatch(50));
            try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_outbox WHERE event_type = 'AI_MODEL_DISABLED'"));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'AI_MODEL_DISABLED' AND detail->>'configId' = '" + activeConfigId + "'"));
            }
        } finally {
            FAIL_AUDIT_INSERT.set(false);
            FAIL_OUTBOX_INSERT.set(false);
            FAIL_REPLAY_AUDIT.set(false);
        }
    }

    @Test
    @Order(6)
    void singleModelDisableEndpointCancelsInFlightCallAndRecordsCancellation() throws Exception {
        bootstrapUsers();
        String createBody = """
                {"modelType":"CHAT","name":"停用取消端到端模型","provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"chat-model","credentialAction":"REPLACE","apiKey":"%s",
                 "timeoutMs":5000,"maxRetries":0,"temperature":0.2,"maxOutputTokens":128,
                 "contextWindow":8192,"streamEnabled":false,"reasoningCompat":"NONE"}
                """.formatted(aiBaseUrl, CHAT_SECRET);
        JsonNode created = okData(send("POST", "/api/web/system/ai-models", adminAToken, createBody, null));
        long configId = Long.parseLong(created.path("id").asText());
        JsonNode testData = okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/test",
                adminAToken, "{}", "idem-disable-e2e"));
        assertEquals("PASSED", testData.path("testStatus").asText());
        okData(send("POST", "/api/web/system/ai-models/" + configId + "/versions/1/activate", adminAToken,
                "{\"expectedConfigVersion\":1,\"confirmed\":true}", null));
        long activeVersionId;
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            activeVersionId = queryLong(stmt,
                    "SELECT active_version_id FROM ai_model_config WHERE id = " + configId);
        }

        slowChatArrived = new CountDownLatch(1);
        slowChatRelease = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<AiCallResult<String>> future = pool.submit(() -> callExecutor.execute(
                    AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "disable-e2e", null,
                    () -> registry.acquire(AiModelType.CHAT),
                    lease -> callChat(lease, "slow-disable-e2e")));
            assertTrue(slowChatArrived.await(5, TimeUnit.SECONDS), "in-flight call did not reach model stub");
            assertEquals(1, registry.cachedInstanceCount());

            // 过期版本停用失败不得取消在途调用
            expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/disable", adminAToken,
                    "{\"expectedConfigVersion\":1}", null), 200, 300901);
            assertFalse(future.isDone());
            assertEquals(1, registry.cachedInstanceCount());

            // 经 Web 端点停用：事务提交后撤销注册表并取消在途，迟到响应不得交付
            expectCode(send("POST", "/api/web/system/ai-models/" + configId + "/disable", adminAToken,
                    "{\"expectedConfigVersion\":2}", null), 200, 0);
            assertEquals(0, registry.cachedInstanceCount());
            AiCallResult<String> result = future.get(5, TimeUnit.SECONDS);
            assertFalse(result.success());
            assertEquals(AiFailureCategory.CANCELLED, result.failureCategory());
            assertNull(result.value());
            assertEquals(configId, result.configId());
            assertEquals(activeVersionId, result.configVersionId());

            try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
                assertEquals(1, queryInt(stmt,
                        "SELECT COUNT(*) FROM ai_invocation_log WHERE trace_id = '" + result.traceId()
                                + "' AND config_id = " + configId
                                + " AND config_version_id = " + activeVersionId
                                + " AND success = FALSE AND failure_category = 'CANCELLED'"));
                assertEquals(0, queryInt(stmt,
                        "SELECT COUNT(*) FROM ai_model_config WHERE id = " + configId + " AND active_version_id IS NOT NULL"));
            }
        } finally {
            CountDownLatch release = slowChatRelease;
            if (release != null) {
                release.countDown();
            }
            slowChatArrived = null;
            slowChatRelease = null;
            pool.shutdownNow();
        }
    }

    // ==================== 测试辅助 ====================

    private static AiCallOutput<String> callChat(ModelLease lease, String text) {
        ChatResponse response = lease.chatModel().call(new Prompt(text));
        String out = response.getResult() != null && response.getResult().getOutput() != null
                ? response.getResult().getOutput().getText() : null;
        Usage usage = response.getMetadata() != null ? response.getMetadata().getUsage() : null;
        Integer input = usage == null ? null : usage.getPromptTokens();
        Integer output = usage == null ? null : usage.getCompletionTokens();
        Integer total = usage == null ? null : usage.getTotalTokens();
        return new AiCallOutput<>(out, input, output, total);
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(dbUrl, dbUser, dbPassword);
    }

    private long seedUser(String username, String realName, String userType, String[] roles) throws Exception {
        String hash = passwordEncoder.encode(SEED_PASS);
        try (Connection conn = jdbc()) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password) "
                            + "VALUES (?, ?, ?, ?, 'ENABLED', false) RETURNING id")) {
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

    private String loginAuthenticated(String username) throws Exception {
        String body = "{\"username\":\"" + username + "\",\"password\":\"" + SEED_PASS + "\"}";
        HttpResponse<String> res = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/web/auth/login"))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Origin", TRUSTED_WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode(), res.body());
        JsonNode root = JSON.readTree(res.body());
        assertEquals(0, root.path("code").asInt(), res.body());
        assertEquals("AUTHENTICATED", root.path("data").path("loginState").asText(), res.body());
        String token = root.path("data").path("accessToken").asText();
        assertFalse(token.isBlank());
        return token;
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
        JsonNode root = JSON.readTree(response.body());
        assertEquals(businessCode, root.path("code").asInt(), response.body());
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

    private static MapRow queryRow(Statement stmt, String sql) throws Exception {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next());
            java.util.Map<String, Object> values = new java.util.HashMap<>();
            int count = rs.getMetaData().getColumnCount();
            for (int i = 1; i <= count; i++) {
                values.put(rs.getMetaData().getColumnLabel(i), rs.getObject(i));
            }
            return new MapRow(values);
        }
    }

    private record MapRow(java.util.Map<String, Object> values) {
        String str(String column) {
            Object v = values.get(column);
            return v == null ? null : String.valueOf(v);
        }

        int intVal(String column) {
            return ((Number) values.get(column)).intValue();
        }

        long longVal(String column) {
            return ((Number) values.get(column)).longValue();
        }

        boolean bool(String column) {
            return Boolean.TRUE.equals(values.get(column));
        }
    }

    private static String sha256Hex(String value) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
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
