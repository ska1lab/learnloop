package cn.learnloop.web;

import cn.learnloop.system.ai.indexing.config.IndexingProperties;
import cn.learnloop.system.ai.indexing.service.IndexCourseStateService;
import cn.learnloop.system.ai.indexing.service.IndexJobClaimService;
import cn.learnloop.system.ai.indexing.service.IndexJobRunner;
import cn.learnloop.system.ai.material.maintenance.MaterialMaintenanceService;
import cn.learnloop.web.support.TestRedisClientFactory;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M3-E06 索引执行、pgvector 写入、候选版本原子切换与向量空间切换重建集成测试。
 * 使用临时 PostgreSQL（含 pgvector）、本地受控 HTTP 嵌入替身，并关闭定时调度后手动驱动认领与执行。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RagIndexPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m3_idx_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m3idx:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "IdxTest-2026!";
    private static final int DIMENSIONS = 128;
    private static final String SECRET_X = "{{SECRET_idxkeyx1a}}";
    private static final String SECRET_Y = "{{SECRET_idxkeyy2b}}";
    private static final String MASTER_KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path STORAGE_DIR = createStorageDir();
    private static final AtomicInteger EMBEDDING_HITS = new AtomicInteger();
    private static final AtomicBoolean FAIL_EMBEDDING = new AtomicBoolean(false);

    private static HttpServer embeddingServer;
    private static String embeddingBaseUrl;
    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private IndexJobClaimService claimService;

    @Autowired
    private IndexJobRunner runner;

    @Autowired
    private IndexCourseStateService courseStateService;

    @Autowired
    private IndexingProperties indexingProperties;

    @Autowired
    private MaterialMaintenanceService materialMaintenanceService;

    private final HttpClient http = HttpClient.newHttpClient();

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
        runtime().addShutdownHook(new Thread(() -> {
            try (Connection conn = DriverManager.getConnection(adminUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '"
                        + TEMP_DB + "' AND pid <> pg_backend_pid()");
                stmt.executeUpdate("DROP DATABASE IF EXISTS \"" + TEMP_DB + "\"");
            } catch (Exception ignored) {
                // best-effort cleanup
            }
        }));

        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "6");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.demo.enabled", () -> "false");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
        registry.add("learnloop.material.storage-dir", () -> STORAGE_DIR.toString());
        registry.add("learnloop.material.maintenance.enabled", () -> "false");
        // 索引调度器显式关闭，由测试手动驱动认领与执行。
        registry.add("learnloop.indexing.enabled", () -> "false");
        registry.add("learnloop.ai.security.master-keys", () -> "v1:" + MASTER_KEY);
        registry.add("learnloop.ai.security.active-key-version", () -> "v1");
        registry.add("learnloop.ai.outbound.approved-targets[0]", () -> embeddingBaseUrl);
        registry.add("learnloop.ai.outbound.allow-local-targets", () -> "true");
        registry.add("learnloop.ai.registry.drain-timeout", () -> "PT1S");
    }

    private static Runtime runtime() {
        return Runtime.getRuntime();
    }

    private static void startEmbeddingServer() throws IOException {
        if (embeddingServer != null) {
            return;
        }
        embeddingServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        embeddingServer.setExecutor(Executors.newCachedThreadPool());
        embeddingServer.createContext("/v1/embeddings", RagIndexPostgresTest::handleEmbedding);
        embeddingServer.start();
        int embedPort = embeddingServer.getAddress().getPort();
        embeddingBaseUrl = "http://127.0.0.1:" + embedPort + "/v1";
    }

    private static void handleEmbedding(HttpExchange exchange) throws IOException {
        try {
            EMBEDDING_HITS.incrementAndGet();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (FAIL_EMBEDDING.get()) {
                byte[] error = "{\"error\":{\"message\":\"invalid request\",\"type\":\"invalid_request_error\"}}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(400, error.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(error);
                }
                return;
            }
            int idx = body.indexOf("\"model\"");
            String model = "unknown";
            if (idx >= 0) {
                int start = body.indexOf('"', body.indexOf(':', idx) + 1) + 1;
                int end = body.indexOf('"', start);
                if (start > 0 && end > start) {
                    model = body.substring(start, end);
                }
            }
            JsonNode inputNode = JSON.readTree(body).path("input");
            int inputCount = inputNode.isArray() ? Math.max(1, inputNode.size()) : 1;
            String vector = IntStream.range(0, DIMENSIONS)
                    .mapToObj(i -> "0.01")
                    .collect(Collectors.joining(","));
            String data = IntStream.range(0, inputCount)
                    .mapToObj(i -> "{\"object\":\"embedding\",\"index\":" + i + ",\"embedding\":[" + vector + "]}")
                    .collect(Collectors.joining(","));
            String response = """
                    {"object":"list","data":[%s],
                     "model":"%s-obs","usage":{"prompt_tokens":%d,"total_tokens":%d}}
                    """.formatted(data, model, inputCount * 4, inputCount * 4);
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
        try {
            RedissonClient redisson = TestRedisClientFactory.create();
            try {
                redisson.getKeys().deleteByPattern(REDIS_PREFIX + "*");
            } finally {
                redisson.shutdown();
            }
        } catch (Exception ignored) {
            // best-effort cleanup
        }
        try (var paths = Files.walk(STORAGE_DIR)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best-effort cleanup
                }
            });
        } catch (Exception ignored) {
            // best-effort cleanup
        }
        if (embeddingServer != null) {
            embeddingServer.stop(0);
        }
    }

    @BeforeEach
    void cleanTables() throws Exception {
        EMBEDDING_HITS.set(0);
        FAIL_EMBEDDING.set(false);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    TRUNCATE TABLE
                        rag_chunk_embedding,
                        rag_document_chunk,
                        rag_chunk_set,
                        rag_course_rebuild_target,
                        rag_course_index_state,
                        rag_index_job,
                        course_material_knowledge_point,
                        course_material_access_log,
                        course_material_idempotency,
                        course_material_quota,
                        course_material_version,
                        course_material_file,
                        course_material,
                        knowledge_point_prerequisite,
                        knowledge_point,
                        course_invitation,
                        course_member_event,
                        course_member,
                        course,
                        ai_invocation_log,
                        ai_idempotency_record,
                        ai_model_config_version,
                        ai_model_config,
                        ai_embedding_space,
                        ai_runtime_control,
                        sys_audit_outbox,
                        sys_audit_log,
                        sys_session_token,
                        sys_session,
                        sys_user_role,
                        sys_student_profile,
                        sys_teacher_profile,
                        sys_user
                    RESTART IDENTITY CASCADE
                    """);
            stmt.executeUpdate("""
                    INSERT INTO ai_runtime_control (id, global_disabled, version, updated_at)
                    VALUES (1, FALSE, 1, CURRENT_TIMESTAMP AT TIME ZONE 'UTC')
                    """);
        }
        RedissonClient redisson = TestRedisClientFactory.create();
        try {
            redisson.getKeys().deleteByPattern(REDIS_PREFIX + "*");
        } finally {
            redisson.shutdown();
        }
    }

    @Test
    void indexesMaterialIntoPgvectorSwitchesReplacementAtomicallyAndServesOverviewAndPreview() throws Exception {
        seedUser("idx_admin_1", "索引管理员", "admin", "admin");
        seedUser("idx_teacher_1", "索引教师", "teacher", "teacher");
        String adminToken = login("idx_admin_1");
        String teacherToken = login("idx_teacher_1");
        long courseId = createCourse(teacherToken, "索引测试课程", "软工1班");
        long spaceA = configureEmbeddingModel(adminToken, "idx-model-1", "embed-a", SECRET_X, 1);
        assertEquals(1, queryInt("SELECT COUNT(*) FROM ai_embedding_space"));
        assertEquals(DIMENSIONS, queryInt("SELECT dimensions FROM ai_embedding_space WHERE id = " + spaceA));

        // 1. 上传初始资料并手动执行索引任务。
        String base = "/api/web/courses/" + courseId + "/materials";
        byte[] original = "索引测试讲义\n第一章 向量检索基础\n本段用于验证课程资料索引执行与向量写入。\n"
                .getBytes(StandardCharsets.UTF_8);
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "索引测试资料");
        fields.put("category", "COURSEWARE");
        HttpResponse<byte[]> upload = multipart(teacherToken, base, fields,
                new FilePart("notes.txt", "text/plain", original), Map.of("Idempotency-Key", "idx-up-1"));
        assertOk(upload);
        String materialId = json(upload).path("data").path("materialId").asText();
        String version1 = json(upload).path("data").path("versionId").asText();
        assertEquals("PENDING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + version1));

        List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed.size());
        // 同一活动任务不能被并发重复认领。
        assertEquals(0, claimService.claimAvailable("other-worker", 1).size());
        assertEquals("INDEXING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + version1));
        assertEquals("SUCCEEDED", runner.run(claimed.get(0).job(), claimed.get(0).leaseToken()));
        assertTrue(EMBEDDING_HITS.get() >= 1);

        long job1 = queryLong("SELECT id FROM rag_index_job WHERE version_id = " + version1);
        assertEquals("SUCCEEDED", queryString("SELECT status FROM rag_index_job WHERE id = " + job1));
        assertEquals("PUBLISH", queryString("SELECT stage FROM rag_index_job WHERE id = " + job1));
        assertEquals(spaceA, queryLong("SELECT vector_space_id FROM rag_index_job WHERE id = " + job1));
        int chunks = queryInt("SELECT COUNT(*) FROM rag_document_chunk WHERE version_id = " + version1);
        assertTrue(chunks >= 1);
        assertEquals(chunks, queryInt("SELECT total_chunks FROM rag_index_job WHERE id = " + job1));
        assertEquals(chunks, queryInt("SELECT completed_chunks FROM rag_index_job WHERE id = " + job1));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM rag_chunk_set WHERE version_id = " + version1
                + " AND active = TRUE"));
        assertEquals(chunks, queryInt("SELECT COUNT(*) FROM rag_chunk_embedding WHERE version_id = " + version1
                + " AND space_id = " + spaceA + " AND dimensions = " + DIMENSIONS));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM rag_chunk_embedding WHERE version_id = " + version1
                + " AND vector_dims(embedding) <> " + DIMENSIONS));
        // V027 数据库约束与 E02 参数校验范围一致：拒绝 128–4096 之外维度及维度列/向量长度不一致。
        long chunkId = queryLong("SELECT id FROM rag_document_chunk WHERE version_id = " + version1
                + " ORDER BY id LIMIT 1");
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertThrows(SQLException.class, () -> stmt.executeUpdate(
                    "UPDATE rag_chunk_embedding SET dimensions = 127 WHERE chunk_id = " + chunkId
                            + " AND space_id = " + spaceA));
            assertThrows(SQLException.class, () -> stmt.executeUpdate(
                    "UPDATE rag_chunk_embedding SET dimensions = 4097 WHERE chunk_id = " + chunkId
                            + " AND space_id = " + spaceA));
            assertThrows(SQLException.class, () -> stmt.executeUpdate(
                    "UPDATE rag_chunk_embedding SET embedding = CAST('[0.1,0.2,0.3]' AS vector) WHERE chunk_id = "
                            + chunkId + " AND space_id = " + spaceA));
        }
        assertEquals("READY", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + version1));
        assertEquals("CURRENT", queryString("SELECT state FROM course_material_version WHERE id = " + version1));

        // 2. 教师进度与预览接口：脱敏进度、no-store 与结构化预览。
        HttpResponse<byte[]> overviewResp = send(teacherToken, "GET",
                "/api/web/courses/" + courseId + "/rag-index", null, Map.of());
        assertOk(overviewResp);
        assertTrue(overviewResp.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        JsonNode overview = json(overviewResp).path("data");
        assertEquals("READY", overview.path("state").asText());
        JsonNode versionNode = null;
        for (JsonNode item : overview.path("versions")) {
            if (version1.equals(item.path("versionId").asText())) {
                versionNode = item;
            }
        }
        assertNotNull(versionNode);
        assertEquals("READY", versionNode.path("indexStatus").asText());
        assertEquals("SUCCEEDED", versionNode.path("jobStatus").asText());
        assertEquals(chunks, versionNode.path("completedChunks").asInt());
        assertTrue(versionNode.path("activeJob").isBoolean());
        assertFalse(versionNode.path("activeJob").asBoolean());

        HttpResponse<byte[]> previewResp = send(teacherToken, "GET",
                "/api/web/courses/" + courseId + "/rag-index/materials/" + materialId
                        + "/versions/" + version1 + "/preview", null, Map.of());
        assertOk(previewResp);
        String previewBody = new String(previewResp.body(), StandardCharsets.UTF_8);
        assertTrue(previewBody.contains("第一章 向量检索基础"));
        assertFalse(previewBody.contains("Traceback"));
        assertTrue(previewResp.headers().firstValue("Cache-Control").orElse("").contains("no-store"));

        // 3. 替换上传生成候选版本，索引后原子切换并保留旧版本历史内容。
        long oldChunkSet = queryLong("SELECT chunk_set_id FROM rag_index_job WHERE id = " + job1);
        byte[] replacement = "替换后的讲义\n第二章 混合检索与重排\n候选版本发布测试。\n"
                .getBytes(StandardCharsets.UTF_8);
        Map<String, String> replaceFields = new LinkedHashMap<>();
        replaceFields.put("expectedVersion", "1");
        HttpResponse<byte[]> replaceResp = multipart(teacherToken, base + "/" + materialId + "/replace",
                replaceFields, new FilePart("notes-v2.txt", "text/plain", replacement),
                Map.of("Idempotency-Key", "idx-rep-1"));
        assertOk(replaceResp);
        String version2 = json(replaceResp).path("data").path("versionId").asText();
        assertNotEquals(version1, version2);
        assertEquals("CANDIDATE", queryString("SELECT state FROM course_material_version WHERE id = " + version2));

        List<IndexJobClaimService.ClaimedJob> claimed2 = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed2.size());
        assertEquals("SUCCEEDED", runner.run(claimed2.get(0).job(), claimed2.get(0).leaseToken()));

        assertEquals("HISTORY", queryString("SELECT state FROM course_material_version WHERE id = " + version1));
        assertEquals("CURRENT", queryString("SELECT state FROM course_material_version WHERE id = " + version2));
        assertEquals(version2, queryString("SELECT current_version_id::text FROM course_material WHERE id = " + materialId));
        assertEquals("READY", queryString("SELECT index_status FROM course_material_version WHERE id = " + version2));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM rag_chunk_set WHERE id = " + oldChunkSet + " AND active = TRUE"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM rag_chunk_set WHERE version_id = " + version2 + " AND active = TRUE"));
        assertEquals(chunks, queryInt("SELECT COUNT(*) FROM rag_document_chunk WHERE version_id = " + version1));
        assertEquals(chunks, queryInt("SELECT COUNT(*) FROM rag_chunk_embedding WHERE version_id = " + version1));
        // 陈旧租约重放不会再次发布或写入重复向量。
        assertEquals("STALE", runner.run(claimed.get(0).job(), claimed.get(0).leaseToken()));
        assertEquals(chunks, queryInt("SELECT COUNT(*) FROM rag_chunk_embedding WHERE version_id = " + version1));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM rag_chunk_set WHERE version_id = " + version2
                + " AND active = TRUE"));
    }

    @Test
    void spaceSwitchPausesCourseCreatesTargetAndManualRebuildResumesReady() throws Exception {
        seedUser("idx_admin_2", "索引管理员二", "admin", "admin");
        seedUser("idx_teacher_2", "索引教师二", "teacher", "teacher");
        String adminToken = login("idx_admin_2");
        String teacherToken = login("idx_teacher_2");
        long courseId = createCourse(teacherToken, "空间切换课程", "软工2班");
        long configId = queryActiveEmbeddingConfigId(configureEmbeddingModel(
                adminToken, "idx-model-2", "embed-a", SECRET_X, 1));
        long spaceA = queryLong("SELECT id FROM ai_embedding_space WHERE retired_at IS NULL");

        String base = "/api/web/courses/" + courseId + "/materials";
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "空间切换资料");
        fields.put("category", "COURSEWARE");
        HttpResponse<byte[]> upload = multipart(teacherToken, base, fields,
                new FilePart("switch.txt", "text/plain",
                        "空间切换测试内容\n用于验证向量空间切换后的暂停与重建恢复。\n"
                                .getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", "space-up-1"));
        assertOk(upload);
        String materialId = json(upload).path("data").path("materialId").asText();
        String versionId = json(upload).path("data").path("versionId").asText();
        List<IndexJobClaimService.ClaimedJob> first = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, first.size());
        assertEquals("SUCCEEDED", runner.run(first.get(0).job(), first.get(0).leaseToken()));
        assertEquals("READY", queryString("SELECT index_status FROM course_material_version WHERE id = " + versionId));

        // 新语义向量模型版本：激活时触发真实空间切换适配，不自动入队重建。
        String v2Body = """
                {"expectedConfigVersion":2,"provider":"OPENAI_COMPATIBLE","baseUrl":"%s","modelName":"embed-b",
                 "credentialAction":"REPLACE","apiKey":"%s","timeoutMs":5000,"maxRetries":0,"dimensions":%d,
                 "maxInputLength":512,"maxBatchSize":16,"outputDimensionsEnabled":false,"inputProcessingVersion":"v1"}
                """.formatted(embeddingBaseUrl, SECRET_Y, DIMENSIONS);
        okData(send(adminToken, "POST", "/api/web/system/ai-models/" + configId + "/versions", v2Body, Map.of()));
        okData(send(adminToken, "POST", "/api/web/system/ai-models/" + configId + "/versions/2/test",
                "{}", Map.of("Idempotency-Key", "space-test-v2")));
        long newSpaceId;
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            JsonNode activated = okData(send(adminToken, "POST",
                    "/api/web/system/ai-models/" + configId + "/versions/2/activate",
                    "{\"expectedConfigVersion\":3,\"confirmed\":true,\"confirmSpaceChange\":true}", Map.of()));
            assertTrue(activated.path("version").asInt() >= 4);
            newSpaceId = queryLong(stmt, "SELECT id FROM ai_embedding_space WHERE id <> " + spaceA);
        }
        assertNotEquals(spaceA, newSpaceId);
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals(newSpaceId, queryLong(
                "SELECT required_space_id FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM rag_course_rebuild_target WHERE course_id = " + courseId
                + " AND space_id = " + newSpaceId + " AND version_id = " + versionId + " AND state = 'PENDING'"));
        assertEquals("PENDING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + versionId));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM rag_index_job WHERE version_id = " + versionId
                + " AND status IN ('PENDING','BLOCKED','RUNNING','RETRY_WAIT')"));

        HttpResponse<byte[]> pausedOverview = send(teacherToken, "GET",
                "/api/web/courses/" + courseId + "/rag-index", null, Map.of());
        assertOk(pausedOverview);
        assertEquals("REBUILD_REQUIRED", json(pausedOverview).path("data").path("state").asText());
        assertEquals(newSpaceId, json(pausedOverview).path("data").path("requiredSpaceId").asLong());

        // 教师显式重建：幂等重放返回同一任务。
        String rebuildPath = "/api/web/courses/" + courseId + "/rag-index/rebuild";
        String rebuildBody = "{\"scope\":\"MATERIAL\",\"materialId\":" + materialId + "}";
        HttpResponse<byte[]> rebuildResp = send(teacherToken, "POST", rebuildPath, rebuildBody,
                Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE, "Idempotency-Key", "space-rebuild-1"));
        assertOk(rebuildResp);
        JsonNode rebuildData = json(rebuildResp).path("data");
        assertEquals("REBUILD_REQUIRED", rebuildData.path("state").asText());
        assertEquals(1, rebuildData.path("jobIds").size());
        String rebuildJobId = rebuildData.path("jobIds").get(0).asText();
        HttpResponse<byte[]> replay = send(teacherToken, "POST", rebuildPath, rebuildBody,
                Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE, "Idempotency-Key", "space-rebuild-1"));
        assertOk(replay);
        assertEquals(rebuildJobId, json(replay).path("data").path("jobIds").get(0).asText());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM rag_index_job WHERE job_kind = 'REBUILD'"));

        List<IndexJobClaimService.ClaimedJob> rebuildClaim = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, rebuildClaim.size());
        assertEquals("SUCCEEDED", runner.run(rebuildClaim.get(0).job(), rebuildClaim.get(0).leaseToken()));

        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals("READY", queryString("SELECT state FROM rag_course_rebuild_target WHERE course_id = "
                + courseId + " AND space_id = " + newSpaceId + " AND version_id = " + versionId));
        assertEquals("READY", queryString("SELECT index_status FROM course_material_version WHERE id = " + versionId));
        assertTrue(queryInt("SELECT COUNT(*) FROM rag_document_chunk WHERE version_id = " + versionId) >= 1);
        assertEquals("SUCCEEDED", queryString("SELECT status FROM rag_index_job WHERE id = " + rebuildJobId));
        assertTrue(queryInt("SELECT COUNT(*) FROM rag_chunk_embedding WHERE version_id = " + versionId
                + " AND space_id = " + newSpaceId) >= 1);
        // 旧空间向量保留但新空间写入独立，active chunk set 仅一个。
        assertTrue(queryInt("SELECT COUNT(*) FROM rag_chunk_embedding WHERE version_id = " + versionId
                + " AND space_id = " + spaceA) >= 1);
        assertEquals(1, queryInt("SELECT COUNT(*) FROM rag_chunk_set WHERE version_id = " + versionId
                + " AND active = TRUE"));
    }

    @Test
    void blockedWaitDoesNotConsumeExecutionBudgetAndTransitionsVersionStatus() throws Exception {
        seedUser("idx_admin_budget", "预算管理员", "admin", "admin");
        seedUser("idx_teacher_budget", "预算教师", "teacher", "teacher");
        String adminToken = login("idx_admin_budget");
        String teacherToken = login("idx_teacher_budget");
        long courseId = createCourse(teacherToken, "阻塞预算课程", "软工预算班");
        UploadedMaterial uploaded = uploadTextMaterial(teacherToken, courseId, "阻塞预算资料",
                "budget.txt", "阻塞等待不计入执行预算。\n第二段内容用于解析。\n", "budget-up-1");
        Duration originalBudget = indexingProperties.getBudget();
        indexingProperties.setBudget(Duration.ofSeconds(2));
        try {
            // 未配置模型：首次认领后进入 BLOCKED，执行起点必须清空，版本状态回到 PENDING。
            List<IndexJobClaimService.ClaimedJob> firstClaim = claimService.claimAvailable("it-worker", 1);
            assertEquals(1, firstClaim.size());
            assertEquals("INDEXING", queryString(
                    "SELECT index_status FROM course_material_version WHERE id = " + uploaded.versionId()));
            long jobId = firstClaim.get(0).job().getId();
            assertEquals("BLOCKED", runner.run(firstClaim.get(0).job(), firstClaim.get(0).leaseToken()));
            assertEquals("BLOCKED", queryString("SELECT status FROM rag_index_job WHERE id = " + jobId));
            assertEquals("MODEL_UNAVAILABLE", queryString(
                    "SELECT last_failure_code FROM rag_index_job WHERE id = " + jobId));
            assertNull(queryString("SELECT started_at FROM rag_index_job WHERE id = " + jobId));
            assertEquals("PENDING", queryString(
                    "SELECT index_status FROM course_material_version WHERE id = " + uploaded.versionId()));

            // 阻塞等待超过原执行预算后再恢复模型；新一次认领应重新计算预算并成功发布。
            Thread.sleep(2100L);
            try (Connection conn = jdbc();
                 PreparedStatement ps = conn.prepareStatement(
                         "UPDATE rag_index_job SET next_attempt_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC' "
                                 + "- INTERVAL '1 second' WHERE id = ?")) {
                ps.setLong(1, jobId);
                assertEquals(1, ps.executeUpdate());
            }
            configureEmbeddingModel(adminToken, "idx-model-budget", "embed-budget", SECRET_X, 1);
            List<IndexJobClaimService.ClaimedJob> secondClaim = claimService.claimAvailable("it-worker", 1);
            assertEquals(1, secondClaim.size());
            assertEquals(jobId, secondClaim.get(0).job().getId().longValue());
            assertEquals("SUCCEEDED", runner.run(secondClaim.get(0).job(), secondClaim.get(0).leaseToken()));
            assertNotNull(queryString("SELECT started_at FROM rag_index_job WHERE id = " + jobId));
            assertEquals("READY", queryString(
                    "SELECT index_status FROM course_material_version WHERE id = " + uploaded.versionId()));
        } finally {
            indexingProperties.setBudget(originalBudget);
        }
    }

    @Test
    void expiredLeaseReclaimPreservesAttemptStartAndRestoresVersionPending() throws Exception {
        seedUser("idx_admin_reclaim", "回收管理员", "admin", "admin");
        seedUser("idx_teacher_reclaim", "回收教师", "teacher", "teacher");
        String adminToken = login("idx_admin_reclaim");
        String teacherToken = login("idx_teacher_reclaim");
        long courseId = createCourse(teacherToken, "租约回收课程", "软工回收班");
        configureEmbeddingModel(adminToken, "idx-model-reclaim", "embed-reclaim", SECRET_X, 1);
        UploadedMaterial uploaded = uploadTextMaterial(teacherToken, courseId, "租约回收资料",
                "reclaim.txt", "租约过期回收测试内容。\n", "reclaim-up-1");
        List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed.size());
        long jobId = claimed.get(0).job().getId();
        assertEquals("INDEXING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + uploaded.versionId()));
        String startedAtBeforeReclaim = queryString("SELECT started_at FROM rag_index_job WHERE id = " + jobId);
        assertNotNull(startedAtBeforeReclaim);
        try (Connection conn = jdbc();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE rag_index_job SET lease_expires_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC' "
                             + "- INTERVAL '1 minute' WHERE id = ?")) {
            ps.setLong(1, jobId);
            assertEquals(1, ps.executeUpdate());
        }

        assertEquals(1, claimService.reclaimExpired());

        assertEquals("PENDING", queryString("SELECT status FROM rag_index_job WHERE id = " + jobId));
        assertEquals("LEASE_EXPIRED", queryString(
                "SELECT last_failure_code FROM rag_index_job WHERE id = " + jobId));
        assertEquals(startedAtBeforeReclaim, queryString("SELECT started_at FROM rag_index_job WHERE id = " + jobId));
        assertNull(queryString("SELECT lease_token FROM rag_index_job WHERE id = " + jobId));
        assertEquals("PENDING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + uploaded.versionId()));

        List<IndexJobClaimService.ClaimedJob> reclaimed = claimService.claimAvailable("it-worker-2", 1);
        assertEquals(1, reclaimed.size());
        assertEquals(jobId, reclaimed.get(0).job().getId().longValue());
        assertNotEquals(claimed.get(0).leaseToken(), reclaimed.get(0).leaseToken());
        // 旧执行者持有的租约令牌在回收后不能继续执行或发布。
        assertEquals("STALE", runner.run(claimed.get(0).job(), claimed.get(0).leaseToken()));
        assertEquals("RUNNING", queryString("SELECT status FROM rag_index_job WHERE id = " + jobId));
        assertEquals("INDEXING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + uploaded.versionId()));
        assertEquals("SUCCEEDED", runner.run(reclaimed.get(0).job(), reclaimed.get(0).leaseToken()));
        assertEquals("READY", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + uploaded.versionId()));
    }

    @Test
    void repeatedLeaseExpiryCannotResetCumulativeExecutionBudget() throws Exception {
        seedUser("idx_admin_reclaim_budget", "回收预算管理员", "admin", "admin");
        seedUser("idx_teacher_reclaim_budget", "回收预算教师", "teacher", "teacher");
        String adminToken = login("idx_admin_reclaim_budget");
        String teacherToken = login("idx_teacher_reclaim_budget");
        long courseId = createCourse(teacherToken, "回收预算课程", "软工回收预算班");
        configureEmbeddingModel(adminToken, "idx-model-reclaim-budget", "embed-reclaim-budget", SECRET_X, 1);
        UploadedMaterial uploaded = uploadTextMaterial(teacherToken, courseId, "回收预算资料",
                "reclaim-budget.txt", "重复租约过期不能重置累计执行预算。\n", "reclaim-budget-up-1");
        Duration originalBudget = indexingProperties.getBudget();
        indexingProperties.setBudget(Duration.ofSeconds(5));
        try {
            List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker-budget", 1);
            assertEquals(1, claimed.size());
            long jobId = claimed.get(0).job().getId();
            // 模拟毒任务长期占用租约直至过期：累计起点早于预算窗口。
            try (Connection conn = jdbc();
                 PreparedStatement ps = conn.prepareStatement(
                         "UPDATE rag_index_job SET started_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC' "
                                 + "- INTERVAL '10 minutes', lease_expires_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC' "
                                 + "- INTERVAL '1 minute' WHERE id = ?")) {
                ps.setLong(1, jobId);
                assertEquals(1, ps.executeUpdate());
            }

            assertEquals(1, claimService.reclaimExpired());
            assertEquals("PENDING", queryString("SELECT status FROM rag_index_job WHERE id = " + jobId));
            assertNotNull(queryString("SELECT started_at FROM rag_index_job WHERE id = " + jobId));
            assertEquals("PENDING", queryString(
                    "SELECT index_status FROM course_material_version WHERE id = " + uploaded.versionId()));

            List<IndexJobClaimService.ClaimedJob> reclaimed = claimService.claimAvailable("it-worker-budget-2", 1);
            assertEquals(1, reclaimed.size());
            assertEquals(jobId, reclaimed.get(0).job().getId().longValue());
            // 回收后重新认领仍沿用原累计执行起点，超预算必须终态失败，不能无限获得新预算。
            assertEquals("FAILED", runner.run(reclaimed.get(0).job(), reclaimed.get(0).leaseToken()));
            assertEquals("FAILED", queryString("SELECT status FROM rag_index_job WHERE id = " + jobId));
            assertEquals("INDEX_BUDGET_EXCEEDED", queryString(
                    "SELECT last_failure_code FROM rag_index_job WHERE id = " + jobId));
            assertNotNull(queryString("SELECT finished_at FROM rag_index_job WHERE id = " + jobId));
            assertEquals("FAILED", queryString(
                    "SELECT index_status FROM course_material_version WHERE id = " + uploaded.versionId()));
        } finally {
            indexingProperties.setBudget(originalBudget);
        }
    }

    @Test
    void teacherCancelInvalidatesCandidateVersionAndAllowsNewReplacement() throws Exception {
        seedUser("idx_admin_cancel", "取消管理员", "admin", "admin");
        seedUser("idx_teacher_cancel", "取消教师", "teacher", "teacher");
        String adminToken = login("idx_admin_cancel");
        String teacherToken = login("idx_teacher_cancel");
        long courseId = createCourse(teacherToken, "取消候选课程", "软工取消班");
        configureEmbeddingModel(adminToken, "idx-model-cancel", "embed-cancel", SECRET_X, 1);
        UploadedMaterial initial = uploadTextMaterial(teacherToken, courseId, "取消候选资料",
                "cancel-v1.txt", "初始版本内容。\n", "cancel-up-1");
        indexNextJob();

        String base = "/api/web/courses/" + courseId + "/materials/" + initial.materialId();
        Map<String, String> replaceFields = new LinkedHashMap<>();
        replaceFields.put("expectedVersion", "1");
        HttpResponse<byte[]> firstReplace = multipart(teacherToken, base + "/replace", replaceFields,
                new FilePart("cancel-v2.txt", "text/plain", "候选版本内容。\n".getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", "cancel-replace-1"));
        assertOk(firstReplace);
        String cancelledCandidate = json(firstReplace).path("data").path("versionId").asText();
        long candidateJobId = queryLong("SELECT id FROM rag_index_job WHERE version_id = " + cancelledCandidate);

        List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed.size());
        assertEquals(candidateJobId, claimed.get(0).job().getId().longValue());
        assertEquals("INDEXING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + cancelledCandidate));

        HttpResponse<byte[]> cancelResp = send(teacherToken, "POST",
                "/api/web/courses/" + courseId + "/rag-index/jobs/" + candidateJobId + "/cancel",
                null, Map.of());
        assertOk(cancelResp);
        assertEquals("CANCELLED", json(cancelResp).path("data").path("status").asText());
        assertEquals("CANCELLED", queryString("SELECT status FROM rag_index_job WHERE id = " + candidateJobId));
        assertEquals("TEACHER_CANCELLED", queryString(
                "SELECT last_failure_code FROM rag_index_job WHERE id = " + candidateJobId));
        assertEquals("INVALIDATED", queryString(
                "SELECT state FROM course_material_version WHERE id = " + cancelledCandidate));
        assertEquals("PENDING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + cancelledCandidate));
        HttpResponse<byte[]> retryCancelled = send(teacherToken, "POST",
                "/api/web/courses/" + courseId + "/rag-index/jobs/" + candidateJobId + "/retry",
                null, Map.of());
        assertEquals(200, retryCancelled.statusCode());
        assertEquals(300205, json(retryCancelled).path("code").asInt());

        int materialVersion = queryInt("SELECT version FROM course_material WHERE id = " + initial.materialId());
        Map<String, String> secondFields = new LinkedHashMap<>();
        secondFields.put("expectedVersion", String.valueOf(materialVersion));
        HttpResponse<byte[]> secondReplace = multipart(teacherToken, base + "/replace", secondFields,
                new FilePart("cancel-v3.txt", "text/plain", "取消后重新上传的候选内容。\n"
                        .getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", "cancel-replace-2"));
        assertOk(secondReplace);
        String newCandidate = json(secondReplace).path("data").path("versionId").asText();
        assertNotEquals(cancelledCandidate, newCandidate);
        assertEquals("CANDIDATE", queryString(
                "SELECT state FROM course_material_version WHERE id = " + newCandidate));
        assertEquals("PENDING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + newCandidate));
    }

    @Test
    void spaceSwitchCancelledCandidateJobCanBeRetriedAndPublished() throws Exception {
        seedUser("idx_admin_switch_retry", "切换重试管理员", "admin", "admin");
        seedUser("idx_teacher_switch_retry", "切换重试教师", "teacher", "teacher");
        String adminToken = login("idx_admin_switch_retry");
        String teacherToken = login("idx_teacher_switch_retry");
        long courseId = createCourse(teacherToken, "切换重试课程", "软工切换重试班");
        long configId = configureEmbeddingModel(adminToken, "idx-model-switch-retry", "embed-va", SECRET_X, 1);
        long spaceA = queryLong("SELECT id FROM ai_embedding_space WHERE retired_at IS NULL");
        UploadedMaterial initial = uploadTextMaterial(teacherToken, courseId, "切换重试资料",
                "switch-retry-v1.txt", "初始版本用于切换前索引。\n", "switch-retry-up-1");
        indexNextJob();
        String initialVersion = initial.versionId();

        Map<String, String> replaceFields = new LinkedHashMap<>();
        replaceFields.put("expectedVersion", "1");
        HttpResponse<byte[]> replaceResp = multipart(teacherToken,
                "/api/web/courses/" + courseId + "/materials/" + initial.materialId() + "/replace",
                replaceFields,
                new FilePart("switch-retry-v2.txt", "text/plain", "候选版本在旧空间执行中。\n"
                        .getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", "switch-retry-replace-1"));
        assertOk(replaceResp);
        String candidateVersion = json(replaceResp).path("data").path("versionId").asText();
        long candidateJobId = queryLong("SELECT id FROM rag_index_job WHERE version_id = " + candidateVersion);

        List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed.size());
        assertEquals(candidateJobId, claimed.get(0).job().getId().longValue());
        assertEquals("INDEXING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + candidateVersion));
        try (Connection conn = jdbc();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE rag_index_job SET vector_space_id = ? WHERE id = ?")) {
            ps.setLong(1, spaceA);
            ps.setLong(2, candidateJobId);
            assertEquals(1, ps.executeUpdate());
        }

        activateNewEmbeddingVersion(adminToken, configId, 2, 2, "embed-vb", SECRET_Y, true,
                "switch-retry-test-v2");
        long spaceB = queryLong("SELECT id FROM ai_embedding_space WHERE retired_at IS NULL");
        assertNotEquals(spaceA, spaceB);
        assertEquals("CANCELLED", queryString("SELECT status FROM rag_index_job WHERE id = " + candidateJobId));
        assertEquals("VECTOR_SPACE_SWITCHED", queryString(
                "SELECT last_failure_code FROM rag_index_job WHERE id = " + candidateJobId));
        assertEquals("CANDIDATE", queryString(
                "SELECT state FROM course_material_version WHERE id = " + candidateVersion));
        assertEquals("PENDING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + candidateVersion));
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));

        HttpResponse<byte[]> retryResp = send(teacherToken, "POST",
                "/api/web/courses/" + courseId + "/rag-index/jobs/" + candidateJobId + "/retry",
                null, Map.of());
        assertOk(retryResp);
        String retriedJobId = json(retryResp).path("data").path("jobId").asText();
        assertNotEquals(String.valueOf(candidateJobId), retriedJobId);
        assertEquals("PENDING", queryString("SELECT status FROM rag_index_job WHERE id = " + retriedJobId));
        assertEquals(spaceB, queryLong("SELECT vector_space_id FROM rag_index_job WHERE id = " + retriedJobId));
        assertEquals(candidateVersion, queryString(
                "SELECT version_id::text FROM rag_index_job WHERE id = " + retriedJobId));

        List<IndexJobClaimService.ClaimedJob> retriedClaim = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, retriedClaim.size());
        assertEquals(Long.parseLong(retriedJobId), retriedClaim.get(0).job().getId().longValue());
        assertEquals("SUCCEEDED", runner.run(retriedClaim.get(0).job(), retriedClaim.get(0).leaseToken()));
        assertEquals("CURRENT", queryString(
                "SELECT state FROM course_material_version WHERE id = " + candidateVersion));
        assertEquals("READY", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + candidateVersion));
        assertEquals("HISTORY", queryString(
                "SELECT state FROM course_material_version WHERE id = " + initialVersion));
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM rag_course_rebuild_target WHERE course_id = " + courseId));
    }

    @Test
    void repeatedSpaceSwitchResetsRecycledTargetBeforeResuming() throws Exception {
        seedUser("idx_admin_repeat", "重复切换管理员", "admin", "admin");
        seedUser("idx_teacher_repeat", "重复切换教师", "teacher", "teacher");
        String adminToken = login("idx_admin_repeat");
        String teacherToken = login("idx_teacher_repeat");
        long courseId = createCourse(teacherToken, "重复切换课程", "软工重复切换班");
        long configId = configureEmbeddingModel(adminToken, "idx-model-repeat", "embed-ra", SECRET_X, 1);
        long spaceA = queryLong("SELECT id FROM ai_embedding_space WHERE retired_at IS NULL");
        UploadedMaterial material = uploadTextMaterial(teacherToken, courseId, "重复切换资料",
                "repeat.txt", "重复切换空间 A 到 B 再回到 A 再回到 B。\n", "repeat-up-1");
        indexNextJob();

        int configVersion = activateNewEmbeddingVersion(adminToken, configId, 2, 2,
                "embed-rb", SECRET_Y, true, "repeat-test-v2");
        long spaceB = queryLong("SELECT id FROM ai_embedding_space WHERE retired_at IS NULL");
        assertNotEquals(spaceA, spaceB);
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals(spaceB, queryLong(
                "SELECT required_space_id FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals("PENDING", queryString(
                "SELECT state FROM rag_course_rebuild_target WHERE course_id = " + courseId
                        + " AND space_id = " + spaceB + " AND version_id = " + material.versionId()));
        assertEquals("PENDING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + material.versionId()));
        rebuildMaterialAndRun(teacherToken, courseId, material.materialId(), "repeat-rebuild-b1");
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_rebuild_target WHERE course_id = " + courseId
                        + " AND space_id = " + spaceB + " AND version_id = " + material.versionId()));

        configVersion = activateNewEmbeddingVersion(adminToken, configId, 3, configVersion,
                "embed-ra", SECRET_X, true, "repeat-test-v3");
        assertEquals(spaceA, queryLong("SELECT id FROM ai_embedding_space WHERE retired_at IS NULL"));
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals(spaceA, queryLong(
                "SELECT required_space_id FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals("PENDING", queryString(
                "SELECT state FROM rag_course_rebuild_target WHERE course_id = " + courseId
                        + " AND space_id = " + spaceA + " AND version_id = " + material.versionId()));
        rebuildMaterialAndRun(teacherToken, courseId, material.materialId(), "repeat-rebuild-a2");
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));

        activateNewEmbeddingVersion(adminToken, configId, 4, configVersion,
                "embed-rb", SECRET_Y, true, "repeat-test-v4");
        assertEquals(spaceB, queryLong("SELECT id FROM ai_embedding_space WHERE retired_at IS NULL"));
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals(spaceB, queryLong(
                "SELECT required_space_id FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals("PENDING", queryString(
                "SELECT state FROM rag_course_rebuild_target WHERE course_id = " + courseId
                        + " AND space_id = " + spaceB + " AND version_id = " + material.versionId()));
        assertEquals("PENDING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + material.versionId()));

        rebuildMaterialAndRun(teacherToken, courseId, material.materialId(), "repeat-rebuild-b3");
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_rebuild_target WHERE course_id = " + courseId
                        + " AND space_id = " + spaceB + " AND version_id = " + material.versionId()));
        assertEquals("READY", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + material.versionId()));
    }

    @Test
    void deletingMaterialOnPausedCourseResolvesWhenNoEffectiveTargetsRemain() throws Exception {
        seedUser("idx_admin_delete", "删除管理员", "admin", "admin");
        seedUser("idx_teacher_delete", "删除教师", "teacher", "teacher");
        String adminToken = login("idx_admin_delete");
        String teacherToken = login("idx_teacher_delete");
        long courseId = createCourse(teacherToken, "删除恢复课程", "软工删除恢复班");
        long configId = configureEmbeddingModel(adminToken, "idx-model-delete", "embed-da", SECRET_X, 1);
        UploadedMaterial first = uploadTextMaterial(teacherToken, courseId, "删除目标一",
                "delete-one.txt", "第一份资料用于目标删除。\n", "delete-up-1");
        indexNextJob();
        UploadedMaterial second = uploadTextMaterial(teacherToken, courseId, "保留目标二",
                "delete-two.txt", "第二份资料待重建。\n", "delete-up-2");
        indexNextJob();

        activateNewEmbeddingVersion(adminToken, configId, 2, 2, "embed-db", SECRET_Y, true,
                "delete-test-v2");
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals(2, queryInt(
                "SELECT COUNT(*) FROM rag_course_rebuild_target WHERE course_id = " + courseId
                        + " AND state = 'PENDING'"));

        int materialVersion = queryInt("SELECT version FROM course_material WHERE id = " + first.materialId());
        assertOk(send(teacherToken, "DELETE",
                "/api/web/courses/" + courseId + "/materials/" + first.materialId()
                        + "?expectedVersion=" + materialVersion,
                null, Map.of()));
        courseStateService.reconcileCourseStates();
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));

        rebuildMaterialAndRun(teacherToken, courseId, second.materialId(), "delete-rebuild-remaining");
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_rebuild_target WHERE course_id = " + courseId
                        + " AND version_id = " + second.versionId()));
    }

    @Test
    void pausedCourseWithOnlyDeletedPendingTargetReconcilesToReady() throws Exception {
        seedUser("idx_admin_delete_only", "仅删除管理员", "admin", "admin");
        seedUser("idx_teacher_delete_only", "仅删除教师", "teacher", "teacher");
        String adminToken = login("idx_admin_delete_only");
        String teacherToken = login("idx_teacher_delete_only");
        long courseId = createCourse(teacherToken, "仅删除目标课程", "软工仅删除班");
        long configId = configureEmbeddingModel(adminToken, "idx-model-delete-only", "embed-ea", SECRET_X, 1);
        UploadedMaterial material = uploadTextMaterial(teacherToken, courseId, "唯一资料",
                "only.txt", "唯一资料在空间切换后被删除。\n", "only-delete-up-1");
        indexNextJob();
        activateNewEmbeddingVersion(adminToken, configId, 2, 2, "embed-eb", SECRET_Y, true,
                "only-delete-test-v2");
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM rag_course_rebuild_target WHERE course_id = " + courseId
                + " AND state = 'PENDING' AND version_id = " + material.versionId()));

        int materialVersion = queryInt("SELECT version FROM course_material WHERE id = " + material.materialId());
        assertOk(send(teacherToken, "DELETE",
                "/api/web/courses/" + courseId + "/materials/" + material.materialId()
                        + "?expectedVersion=" + materialVersion,
                null, Map.of()));

        courseStateService.reconcileCourseStates();
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertNull(queryString(
                "SELECT required_space_id FROM rag_course_index_state WHERE course_id = " + courseId));
    }

    @Test
    void globalEmergencyDisableBlocksJobUntilRecovery() throws Exception {
        seedUser("idx_admin_emg", "停用管理员", "admin", "admin");
        seedUser("idx_teacher_emg", "停用教师", "teacher", "teacher");
        String adminToken = login("idx_admin_emg");
        String teacherToken = login("idx_teacher_emg");
        long courseId = createCourse(teacherToken, "紧急停用课程", "软工停用班");
        configureEmbeddingModel(adminToken, "idx-model-emg", "embed-emg", SECRET_X, 1);
        UploadedMaterial material = uploadTextMaterial(teacherToken, courseId, "紧急停用资料",
                "emergency.txt", "全局停用后阻塞，恢复后继续索引。\n", "emg-up-1");
        List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed.size());
        long jobId = claimed.get(0).job().getId();

        executeUpdate("UPDATE ai_runtime_control SET global_disabled = TRUE, disabled_by = (SELECT id FROM sys_user WHERE username = 'idx_admin_emg'), disabled_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC', version = version + 1, updated_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC' WHERE id = 1");
        assertEquals("BLOCKED", runner.run(claimed.get(0).job(), claimed.get(0).leaseToken()));
        assertEquals("BLOCKED", queryString("SELECT status FROM rag_index_job WHERE id = " + jobId));
        assertEquals("MODEL_UNAVAILABLE", queryString(
                "SELECT last_failure_code FROM rag_index_job WHERE id = " + jobId));
        assertNull(queryString("SELECT started_at FROM rag_index_job WHERE id = " + jobId));
        assertEquals("PENDING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + material.versionId()));

        executeUpdate("UPDATE ai_runtime_control SET global_disabled = FALSE, disabled_by = NULL, disabled_at = NULL, version = version + 1, updated_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC' WHERE id = 1");
        executeUpdate("UPDATE rag_index_job SET next_attempt_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC' "
                + "- INTERVAL '1 second' WHERE id = " + jobId);
        List<IndexJobClaimService.ClaimedJob> recovered = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, recovered.size());
        assertEquals(jobId, recovered.get(0).job().getId().longValue());
        assertEquals("SUCCEEDED", runner.run(recovered.get(0).job(), recovered.get(0).leaseToken()));
        assertEquals("CURRENT", queryString(
                "SELECT state FROM course_material_version WHERE id = " + material.versionId()));
        assertEquals("READY", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + material.versionId()));
    }

    @Test
    void partialTargetFailureCanBeExcludedToResumePausedCourse() throws Exception {
        seedUser("idx_admin_partial", "部分失败管理员", "admin", "admin");
        seedUser("idx_teacher_partial", "部分失败教师", "teacher", "teacher");
        String adminToken = login("idx_admin_partial");
        String teacherToken = login("idx_teacher_partial");
        long courseId = createCourse(teacherToken, "部分失败课程", "软工部分失败班");
        long configId = configureEmbeddingModel(adminToken, "idx-model-partial", "embed-pa", SECRET_X, 1);
        UploadedMaterial first = uploadTextMaterial(teacherToken, courseId, "失败目标一",
                "partial-one.txt", "第一份资料在重建时嵌入失败。\n", "partial-up-1");
        indexNextJob();
        UploadedMaterial second = uploadTextMaterial(teacherToken, courseId, "成功目标二",
                "partial-two.txt", "第二份资料可正常重建。\n", "partial-up-2");
        indexNextJob();

        activateNewEmbeddingVersion(adminToken, configId, 2, 2, "embed-pb", SECRET_Y, true,
                "partial-test-v2");
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals(2, queryInt("SELECT COUNT(*) FROM rag_course_rebuild_target WHERE course_id = "
                + courseId + " AND state = 'PENDING'"));

        FAIL_EMBEDDING.set(true);
        String rebuildPath = "/api/web/courses/" + courseId + "/rag-index/rebuild";
        String firstBody = "{\"scope\":\"MATERIAL\",\"materialId\":" + first.materialId() + "}";
        HttpResponse<byte[]> firstRebuild = send(teacherToken, "POST", rebuildPath, firstBody,
                Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE,
                        "Idempotency-Key", "partial-rebuild-first"));
        assertOk(firstRebuild);
        String failedJobId = json(firstRebuild).path("data").path("jobIds").get(0).asText();
        List<IndexJobClaimService.ClaimedJob> failedClaim = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, failedClaim.size());
        assertEquals(failedJobId, String.valueOf(failedClaim.get(0).job().getId()));
        assertEquals("FAILED", runner.run(failedClaim.get(0).job(), failedClaim.get(0).leaseToken()));
        FAIL_EMBEDDING.set(false);
        assertEquals("FAILED", queryString("SELECT status FROM rag_index_job WHERE id = " + failedJobId));
        assertEquals("INVALID_REQUEST", queryString(
                "SELECT last_failure_code FROM rag_index_job WHERE id = " + failedJobId));
        assertEquals("FAILED", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + first.versionId()));
        assertEquals("FAILED", queryString("SELECT state FROM rag_course_rebuild_target WHERE course_id = "
                + courseId + " AND version_id = " + first.versionId()));
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));

        long failedTargetId = queryLong("SELECT id FROM rag_course_rebuild_target WHERE course_id = "
                + courseId + " AND version_id = " + first.versionId());
        HttpResponse<byte[]> excludeResp = send(teacherToken, "POST",
                "/api/web/courses/" + courseId + "/rag-index/rebuild/targets/" + failedTargetId + "/exclude",
                null, Map.of());
        assertOk(excludeResp);
        assertEquals("EXCLUDED", json(excludeResp).path("data").path("targetState").asText());
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));

        rebuildMaterialAndRun(teacherToken, courseId, second.materialId(), "partial-rebuild-second");
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals("EXCLUDED", queryString("SELECT state FROM rag_course_rebuild_target WHERE course_id = "
                + courseId + " AND version_id = " + first.versionId()));
        assertEquals("READY", queryString("SELECT state FROM rag_course_rebuild_target WHERE course_id = "
                + courseId + " AND version_id = " + second.versionId()));
    }

    @Test
    void pendingHiddenContentCandidateBlocksUntilTeacherConfirmation() throws Exception {
        seedUser("idx_admin_hidden", "隐藏候选管理员", "admin", "admin");
        seedUser("idx_teacher_hidden", "隐藏候选教师", "teacher", "teacher");
        String adminToken = login("idx_admin_hidden");
        String teacherToken = login("idx_teacher_hidden");
        long courseId = createCourse(teacherToken, "隐藏候选课程", "软工隐藏班");
        configureEmbeddingModel(adminToken, "idx-model-hidden", "embed-hidden", SECRET_X, 1);
        UploadedMaterial host = uploadTextMaterial(teacherToken, courseId, "隐藏候选宿主",
                "host.txt", "可见宿主资料内容。\n", "hidden-host-up");
        indexNextJob();
        String materialBase = "/api/web/courses/" + courseId + "/materials/" + host.materialId();
        HttpResponse<byte[]> raise = send(teacherToken, "PATCH", materialBase,
                "{\"expectedVersion\":1,\"visibility\":\"ALL_COURSE\"}",
                Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE));
        assertOk(raise);
        assertEquals("ALL_COURSE", queryString(
                "SELECT visibility FROM course_material WHERE id = " + host.materialId()));

        int materialVersion = queryInt("SELECT version FROM course_material WHERE id = " + host.materialId());
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("expectedVersion", String.valueOf(materialVersion));
        HttpResponse<byte[]> replaceResp = multipart(teacherToken, materialBase + "/replace", fields,
                new FilePart("hidden-candidate.pptx",
                        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                        hiddenPptxWithVisibleSlide()),
                Map.of("Idempotency-Key", "hidden-candidate-replace"));
        assertOk(replaceResp);
        String candidateVersion = json(replaceResp).path("data").path("versionId").asText();
        long candidateJobId = queryLong("SELECT id FROM rag_index_job WHERE version_id = " + candidateVersion);
        assertEquals("CANDIDATE", queryString(
                "SELECT state FROM course_material_version WHERE id = " + candidateVersion));
        assertEquals("HIDDEN_DETECTED", queryString(
                "SELECT hidden_content_status FROM course_material_version WHERE id = " + candidateVersion));

        List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed.size());
        assertEquals(candidateJobId, claimed.get(0).job().getId().longValue());
        assertEquals("BLOCKED", runner.run(claimed.get(0).job(), claimed.get(0).leaseToken()));
        assertEquals("BLOCKED", queryString("SELECT status FROM rag_index_job WHERE id = " + candidateJobId));
        assertEquals("HIDDEN_CONTENT_UNCONFIRMED", queryString(
                "SELECT last_failure_code FROM rag_index_job WHERE id = " + candidateJobId));
        assertEquals("CANDIDATE", queryString(
                "SELECT state FROM course_material_version WHERE id = " + candidateVersion));
        assertEquals("PENDING", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + candidateVersion));
        assertEquals(host.versionId(), queryString(
                "SELECT current_version_id::text FROM course_material WHERE id = " + host.materialId()));

        assertOk(send(teacherToken, "POST",
                materialBase + "/versions/" + candidateVersion + "/confirm-hidden-content", null, Map.of()));
        executeUpdate("UPDATE rag_index_job SET next_attempt_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC' "
                + "- INTERVAL '1 second' WHERE id = " + candidateJobId);
        List<IndexJobClaimService.ClaimedJob> resumed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, resumed.size());
        assertEquals(candidateJobId, resumed.get(0).job().getId().longValue());
        assertEquals("SUCCEEDED", runner.run(resumed.get(0).job(), resumed.get(0).leaseToken()));
        assertEquals("CURRENT", queryString(
                "SELECT state FROM course_material_version WHERE id = " + candidateVersion));
        assertEquals("READY", queryString(
                "SELECT index_status FROM course_material_version WHERE id = " + candidateVersion));
        assertEquals("HISTORY", queryString(
                "SELECT state FROM course_material_version WHERE id = " + host.versionId()));
    }

    @Test
    void materialDeleteCancellationClearsLeaseMetadataAndWritesFinishedAt() throws Exception {
        seedUser("idx_teacher_lease", "删除租约教师", "teacher", "teacher");
        String teacherToken = login("idx_teacher_lease");
        long courseId = createCourse(teacherToken, "删除租约课程", "软工删除租约班");
        UploadedMaterial material = uploadTextMaterial(teacherToken, courseId, "删除租约资料",
                "lease-delete.txt", "删除资料时清理任务租约字段。\n", "lease-delete-up");
        List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed.size());
        long jobId = claimed.get(0).job().getId();
        assertNotNull(queryString("SELECT lease_token FROM rag_index_job WHERE id = " + jobId));

        int materialVersion = queryInt("SELECT version FROM course_material WHERE id = " + material.materialId());
        assertOk(send(teacherToken, "DELETE",
                "/api/web/courses/" + courseId + "/materials/" + material.materialId()
                        + "?expectedVersion=" + materialVersion,
                null, Map.of()));

        assertEquals("CANCELLED", queryString("SELECT status FROM rag_index_job WHERE id = " + jobId));
        assertEquals("MATERIAL_DELETED", queryString(
                "SELECT last_failure_code FROM rag_index_job WHERE id = " + jobId));
        assertNotNull(queryString("SELECT finished_at FROM rag_index_job WHERE id = " + jobId));
        assertNull(queryString("SELECT lease_owner FROM rag_index_job WHERE id = " + jobId));
        assertNull(queryString("SELECT lease_token FROM rag_index_job WHERE id = " + jobId));
        assertNull(queryString("SELECT lease_expires_at FROM rag_index_job WHERE id = " + jobId));
        assertNull(queryString("SELECT next_attempt_at FROM rag_index_job WHERE id = " + jobId));
    }

    @Test
    void archiveCourseCancelsCandidateJobClearingLeaseAndInvalidatesCandidate() throws Exception {
        seedUser("idx_admin_archive", "归档管理员", "admin", "admin");
        seedUser("idx_teacher_archive", "归档教师", "teacher", "teacher");
        String adminToken = login("idx_admin_archive");
        String teacherToken = login("idx_teacher_archive");
        long courseId = createCourse(teacherToken, "归档候选课程", "软工归档班");
        configureEmbeddingModel(adminToken, "idx-model-archive", "embed-archive", SECRET_X, 1);
        UploadedMaterial initial = uploadTextMaterial(teacherToken, courseId, "归档候选资料",
                "archive-v1.txt", "初始版本内容。\n", "archive-up-1");
        indexNextJob();

        Map<String, String> replaceFields = new LinkedHashMap<>();
        replaceFields.put("expectedVersion", "1");
        HttpResponse<byte[]> replaceResp = multipart(teacherToken,
                "/api/web/courses/" + courseId + "/materials/" + initial.materialId() + "/replace",
                replaceFields,
                new FilePart("archive-v2.txt", "text/plain",
                        "归档时仍在处理中的候选内容。\n".getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", "archive-replace-1"));
        assertOk(replaceResp);
        String candidateVersion = json(replaceResp).path("data").path("versionId").asText();
        long candidateJobId = queryLong("SELECT id FROM rag_index_job WHERE version_id = " + candidateVersion);
        List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed.size());
        assertEquals(candidateJobId, claimed.get(0).job().getId().longValue());
        assertNotNull(queryString("SELECT lease_token FROM rag_index_job WHERE id = " + candidateJobId));

        executeUpdate("UPDATE course SET status = 'ONGOING', opened_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC' "
                + "WHERE id = " + courseId);
        int courseVersion = queryInt("SELECT version FROM course WHERE id = " + courseId);
        assertOk(send(teacherToken, "POST", "/api/web/courses/" + courseId + "/archive",
                "{\"version\":" + courseVersion + "}",
                Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE)));

        assertEquals("CANCELLED", queryString("SELECT status FROM rag_index_job WHERE id = " + candidateJobId));
        assertEquals("COURSE_ARCHIVED", queryString(
                "SELECT last_failure_code FROM rag_index_job WHERE id = " + candidateJobId));
        assertNotNull(queryString("SELECT finished_at FROM rag_index_job WHERE id = " + candidateJobId));
        assertNull(queryString("SELECT lease_owner FROM rag_index_job WHERE id = " + candidateJobId));
        assertNull(queryString("SELECT lease_token FROM rag_index_job WHERE id = " + candidateJobId));
        assertNull(queryString("SELECT lease_expires_at FROM rag_index_job WHERE id = " + candidateJobId));
        assertNull(queryString("SELECT next_attempt_at FROM rag_index_job WHERE id = " + candidateJobId));
        assertEquals("INVALIDATED", queryString(
                "SELECT state FROM course_material_version WHERE id = " + candidateVersion));
    }

    @Test
    void purgeHookDeletesTargetsChunksAndResumesPausedCourse() throws Exception {
        seedUser("idx_admin_purge", "清理管理员", "admin", "admin");
        seedUser("idx_teacher_purge", "清理教师", "teacher", "teacher");
        String adminToken = login("idx_admin_purge");
        String teacherToken = login("idx_teacher_purge");
        long courseId = createCourse(teacherToken, "清理恢复课程", "软工清理班");
        long configId = configureEmbeddingModel(adminToken, "idx-model-purge", "embed-pg", SECRET_X, 1);
        UploadedMaterial material = uploadTextMaterial(teacherToken, courseId, "待清理资料",
                "purge.txt", "资料清理后删除目标与分段向量。\n", "purge-up-1");
        indexNextJob();
        activateNewEmbeddingVersion(adminToken, configId, 2, 2, "embed-ph", SECRET_Y, true,
                "purge-test-v2");
        assertEquals("REBUILD_REQUIRED", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM rag_course_rebuild_target WHERE course_id = "
                + courseId + " AND state = 'PENDING'"));

        int materialVersion = queryInt("SELECT version FROM course_material WHERE id = " + material.materialId());
        assertOk(send(teacherToken, "DELETE",
                "/api/web/courses/" + courseId + "/materials/" + material.materialId()
                        + "?expectedVersion=" + materialVersion,
                null, Map.of()));
        executeUpdate("UPDATE course_material SET deleted_at = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') "
                + "- INTERVAL '31 days' WHERE id = " + material.materialId());
        assertTrue(materialMaintenanceService.runOnce().materialsPurged() >= 1);
        assertEquals(1, queryInt("SELECT COUNT(*) FROM course_material WHERE id = " + material.materialId()
                + " AND purged_at IS NOT NULL"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM rag_course_rebuild_target WHERE course_id = " + courseId));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM rag_chunk_set WHERE version_id = " + material.versionId()));
        assertEquals("READY", queryString(
                "SELECT state FROM rag_course_index_state WHERE course_id = " + courseId));
        assertNull(queryString(
                "SELECT required_space_id FROM rag_course_index_state WHERE course_id = " + courseId));
    }

    @Test
    void ragIndexEndpointsEnforcePermissionsCourseMembershipAndCrossCourseOwnership() throws Exception {
        seedUser("idx_rbac_admin", "权限管理员", "admin", "admin");
        seedUser("idx_rbac_teacher_1", "权限教师一", "teacher", "teacher");
        seedUser("idx_rbac_teacher_2", "权限教师二", "teacher", "teacher");
        String adminToken = login("idx_rbac_admin");
        String teacher1Token = login("idx_rbac_teacher_1");
        String teacher2Token = login("idx_rbac_teacher_2");
        long course1 = createCourse(teacher1Token, "权限课程一", "软工权限一班");
        long course2 = createCourse(teacher2Token, "权限课程二", "软工权限二班");

        // 无 course:rag:list 权限的管理员被真实安全过滤链拒绝。
        HttpResponse<byte[]> adminOverview = send(adminToken, "GET",
                "/api/web/courses/" + course1 + "/rag-index", null, Map.of());
        assertEquals(403, adminOverview.statusCode());
        HttpResponse<byte[]> outsiderOverview = send(teacher2Token, "GET",
                "/api/web/courses/" + course1 + "/rag-index", null, Map.of());
        assertEquals(403, outsiderOverview.statusCode());
        assertOk(send(teacher1Token, "GET", "/api/web/courses/" + course1 + "/rag-index", null, Map.of()));

        UploadedMaterial material = uploadTextMaterial(teacher1Token, course1, "权限测试资料",
                "rbac.txt", "权限测试内容。\n", "rbac-up-1");
        long jobId = queryLong("SELECT id FROM rag_index_job WHERE version_id = " + material.versionId());
        HttpResponse<byte[]> nonMemberRebuild = send(teacher2Token, "POST",
                "/api/web/courses/" + course1 + "/rag-index/rebuild", "{\"scope\":\"COURSE\"}",
                Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE,
                        "Idempotency-Key", "rbac-rebuild"));
        assertEquals(403, nonMemberRebuild.statusCode());
        HttpResponse<byte[]> crossCourseRetry = send(teacher2Token, "POST",
                "/api/web/courses/" + course2 + "/rag-index/jobs/" + jobId + "/retry", null, Map.of());
        assertEquals(403, crossCourseRetry.statusCode());
    }

    private record UploadedMaterial(String materialId, String versionId) {
    }

    private UploadedMaterial uploadTextMaterial(String token, long courseId, String name,
                                                String fileName, String content,
                                                String idempotencyKey) throws Exception {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", name);
        fields.put("category", "COURSEWARE");
        HttpResponse<byte[]> upload = multipart(token, "/api/web/courses/" + courseId + "/materials",
                fields, new FilePart(fileName, "text/plain", content.getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", idempotencyKey));
        assertOk(upload);
        JsonNode data = json(upload).path("data");
        return new UploadedMaterial(data.path("materialId").asText(), data.path("versionId").asText());
    }

    private void indexNextJob() {
        List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed.size());
        assertEquals("SUCCEEDED", runner.run(claimed.get(0).job(), claimed.get(0).leaseToken()));
    }

    private String rebuildMaterialAndRun(String token, long courseId, String materialId,
                                         String idempotencyKey) throws Exception {
        String path = "/api/web/courses/" + courseId + "/rag-index/rebuild";
        String body = "{\"scope\":\"MATERIAL\",\"materialId\":" + materialId + "}";
        HttpResponse<byte[]> resp = send(token, "POST", path, body,
                Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE,
                        "Idempotency-Key", idempotencyKey));
        assertOk(resp);
        String jobId = json(resp).path("data").path("jobIds").get(0).asText();
        List<IndexJobClaimService.ClaimedJob> claimed = claimService.claimAvailable("it-worker", 1);
        assertEquals(1, claimed.size());
        assertEquals(jobId, String.valueOf(claimed.get(0).job().getId()));
        assertEquals("SUCCEEDED", runner.run(claimed.get(0).job(), claimed.get(0).leaseToken()));
        return jobId;
    }

    private int activateNewEmbeddingVersion(String adminToken, long configId, int versionNo,
                                            int expectedConfigVersion, String modelName,
                                            String apiKey, boolean confirmSpaceChange,
                                            String idempotencyKey) throws Exception {
        String body = """
                {"expectedConfigVersion":%d,"provider":"OPENAI_COMPATIBLE","baseUrl":"%s","modelName":"%s",
                 "credentialAction":"REPLACE","apiKey":"%s","timeoutMs":5000,"maxRetries":0,"dimensions":%d,
                 "maxInputLength":512,"maxBatchSize":16,"outputDimensionsEnabled":false,"inputProcessingVersion":"v1"}
                """.formatted(expectedConfigVersion, embeddingBaseUrl, modelName, apiKey, DIMENSIONS);
        okData(send(adminToken, "POST", "/api/web/system/ai-models/" + configId + "/versions",
                body, Map.of()));
        okData(send(adminToken, "POST",
                "/api/web/system/ai-models/" + configId + "/versions/" + versionNo + "/test",
                "{}", Map.of("Idempotency-Key", idempotencyKey)));
        String activateBody = "{\"expectedConfigVersion\":" + (expectedConfigVersion + 1)
                + ",\"confirmed\":true,\"confirmSpaceChange\":" + confirmSpaceChange + "}";
        JsonNode activated = okData(send(adminToken, "POST",
                "/api/web/system/ai-models/" + configId + "/versions/" + versionNo + "/activate",
                activateBody, Map.of()));
        assertTrue(activated.path("version").asInt() >= expectedConfigVersion + 2);
        return expectedConfigVersion + 2;
    }

    private long configureEmbeddingModel(String adminToken, String name, String modelName,
                                         String apiKey, int expectedConfigVersion) throws Exception {
        String createBody = """
                {"modelType":"EMBEDDING","name":"%s","provider":"OPENAI_COMPATIBLE",
                 "baseUrl":"%s","modelName":"%s","credentialAction":"REPLACE","apiKey":"%s",
                 "timeoutMs":5000,"maxRetries":0,"dimensions":%d,"maxInputLength":512,
                 "maxBatchSize":16,"outputDimensionsEnabled":false,"inputProcessingVersion":"v1"}
                """.formatted(name, embeddingBaseUrl, modelName, apiKey, DIMENSIONS);
        JsonNode created = okData(send(adminToken, "POST", "/api/web/system/ai-models", createBody, Map.of()));
        long configId = Long.parseLong(created.path("id").asText());
        okData(send(adminToken, "POST", "/api/web/system/ai-models/" + configId + "/versions/1/test",
                "{}", Map.of("Idempotency-Key", name + "-test-v1")));
        okData(send(adminToken, "POST", "/api/web/system/ai-models/" + configId + "/versions/1/activate",
                "{\"expectedConfigVersion\":" + expectedConfigVersion + ",\"confirmed\":true}", Map.of()));
        return configId;
    }

    private long queryActiveEmbeddingConfigId(long configId) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            assertEquals("ACTIVE", queryString(stmt, "SELECT status FROM ai_model_config_version WHERE config_id = "
                    + configId + " AND version_no = 1"));
            assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM ai_model_config_version WHERE status = 'ACTIVE' "
                    + "AND config_id = " + configId));
        }
        return configId;
    }

    private long seedUser(String username, String realName, String userType, String roleCode) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = jdbc()) {
            long uid;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                    VALUES (?, ?, ?, ?, 'ENABLED', FALSE)
                    RETURNING id
                    """)) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
                ps.setString(4, userType);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    uid = rs.getLong(1);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user_role (user_id, role_id)
                    SELECT ?, id FROM sys_role WHERE role_code = ?
                    """)) {
                ps.setLong(1, uid);
                ps.setString(2, roleCode);
                ps.executeUpdate();
            }
            return uid;
        }
    }

    private String login(String username) throws Exception {
        return loginAt("/api/web/auth/login", WEB_ORIGIN, username);
    }

    private String loginAt(String path, String origin, String username) throws Exception {
        String body = JSON.writeValueAsString(Map.of("username", username, "password", PASS));
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<byte[]> resp = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        assertOk(resp);
        String token = json(resp).path("data").path("accessToken").asText();
        assertFalse(token.isBlank());
        return token;
    }

    private long createCourse(String token, String name, String className) throws Exception {
        HttpResponse<byte[]> resp = send(token, "POST", "/api/web/courses", """
                {
                  "name": "%s",
                  "className": "%s",
                  "academicYear": 2026,
                  "term": "FIRST"
                }
                """.formatted(name, className), Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE));
        assertOk(resp);
        return json(resp).path("data").path("id").asLong();
    }

    private JsonNode okData(HttpResponse<byte[]> response) {
        assertOk(response);
        return json(response).path("data");
    }

    private HttpResponse<byte[]> send(String token, String method, String path, String body,
                                      Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        headers.forEach(builder::header);
        if ("GET".equals(method) || "DELETE".equals(method)) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            boolean hasContentType = headers.keySet().stream().anyMatch(k -> "Content-Type".equalsIgnoreCase(k));
            if (!hasContentType) {
                builder.header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            }
            builder.method(method, HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> multipart(String token, String path, Map<String, String> fields,
                                           FilePart file, Map<String, String> headers) throws Exception {
        String boundary = "----learnloop" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (Map.Entry<String, String> field : fields.entrySet()) {
            writeUtf8(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\""
                    + field.getKey() + "\"\r\n\r\n" + field.getValue() + "\r\n");
        }
        writeUtf8(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + file.fileName() + "\"\r\nContent-Type: " + file.contentType() + "\r\n\r\n");
        body.write(file.bytes());
        writeUtf8(body, "\r\n--" + boundary + "--\r\n");
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", WEB_ORIGIN)
                .header("Authorization", "Bearer " + token)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        headers.forEach(builder::header);
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static void writeUtf8(ByteArrayOutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] hiddenPptxWithVisibleSlide() throws IOException {
        try (XMLSlideShow ppt = new XMLSlideShow();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ppt.createSlide().createTextBox()
                    .setText("可见幻灯片正文，用于确认隐藏内容前仍可解析和嵌入。");
            var hidden = ppt.createSlide();
            hidden.createTextBox().setText("隐藏页机密内容");
            hidden.setHidden(true);
            ppt.write(out);
            return out.toByteArray();
        }
    }

    private int executeUpdate(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement()) {
            return stmt.executeUpdate(sql);
        }
    }

    private JsonNode json(HttpResponse<byte[]> response) {
        return JSON.readTree(response.body());
    }

    private void assertOk(HttpResponse<byte[]> response) {
        String body = new String(response.body(), StandardCharsets.UTF_8);
        assertEquals(200, response.statusCode(), body);
        assertEquals(0, json(response).path("code").asInt(), body);
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(dbUrl, dbUser, dbPassword);
    }

    private static int queryInt(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next(), sql);
            return rs.getInt(1);
        }
    }

    private static long queryLong(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next(), sql);
            return rs.getLong(1);
        }
    }

    private static String queryString(String sql) throws Exception {
        try (Connection conn = jdbc(); Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next(), sql);
            return rs.getString(1);
        }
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

    private static Path createStorageDir() {
        try {
            return Files.createTempDirectory("learnloop-index-it-");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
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

    private record FilePart(String fileName, String contentType, byte[] bytes) {
    }
}
