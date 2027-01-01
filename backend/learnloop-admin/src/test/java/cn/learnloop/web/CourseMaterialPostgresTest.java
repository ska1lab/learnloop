package cn.learnloop.web;

import cn.learnloop.system.ai.material.maintenance.MaterialMaintenanceResult;
import cn.learnloop.system.ai.material.maintenance.MaterialMaintenanceService;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.web.support.TestRedisClientFactory;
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
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M3-E03 课程资料私有原件、授权查阅、隐藏内容确认、替换候选、回收站恢复与维护清理端到端集成测试。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseMaterialPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m3_mat_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m3mat:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "MatTest-2026!";
    private static final Path STORAGE_DIR = createStorageDir();

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MaterialMaintenanceService materialMaintenanceService;

    @Autowired
    private AuditLogService auditLogService;

    private final HttpClient http = HttpClient.newHttpClient();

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

        Path markerFile = STORAGE_DIR.resolve("marker.txt");
        Files.writeString(markerFile, "ok", StandardCharsets.UTF_8);

        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.demo.enabled", () -> "false");
        registry.add("learnloop.material.storage-dir", () -> STORAGE_DIR.toString());
        registry.add("learnloop.material.maintenance.enabled", () -> "false");
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
        // E03 测试只验证任务登记为 PENDING；E06 调度器由索引集成测试显式关闭后手动驱动。
        registry.add("learnloop.indexing.enabled", () -> "false");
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
        if (dbUrl != null && dbUser != null && dbPassword != null) {
            String adminUrl = replaceDatabase(dbUrl, "postgres");
            try (Connection conn = DriverManager.getConnection(adminUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '"
                        + TEMP_DB + "' AND pid <> pg_backend_pid()");
                stmt.executeUpdate("DROP DATABASE IF EXISTS \"" + TEMP_DB + "\"");
            } catch (Exception ignored) {
                // best-effort cleanup
            }
        }
    }

    @BeforeEach
    void cleanTables() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    TRUNCATE TABLE
                        course_material_knowledge_point,
                        course_material_access_log,
                        rag_index_job,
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
        }
        RedissonClient redisson = TestRedisClientFactory.create();
        try {
            redisson.getKeys().deleteByPattern(REDIS_PREFIX + "*");
        } finally {
            redisson.shutdown();
        }
    }

    @Test
    void teacherUploadEditVisibilityAndStudentAuthorizedReadWithRange() throws Exception {
        seedUser("mat_t1", "资料教师", "teacher", "teacher");
        long studentId = seedUser("20269001", "资料学生", "student", "student");
        seedUser("20269002", "非成员学生", "student", "student");

        String teacherToken = login("/api/web/auth/login", WEB_ORIGIN, "mat_t1");
        String studentToken = login("/api/mobile/auth/login", MOBILE_ORIGIN, "20269001");
        String outsiderToken = login("/api/mobile/auth/login", MOBILE_ORIGIN, "20269002");

        long courseId = createCourse(teacherToken, "操作系统", "软件2班");
        insertStudentMember(courseId, studentId);
        long pointId = createPoint(teacherToken, courseId, "进程调度");

        byte[] pdf = ("%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n")
                .getBytes(StandardCharsets.ISO_8859_1);
        Map<String, String> uploadFields = new LinkedHashMap<>();
        uploadFields.put("name", "第一章 课件");
        uploadFields.put("description", "课堂讲义");
        uploadFields.put("category", "COURSEWARE");
        uploadFields.put("knowledgePointIds", String.valueOf(pointId));

        HttpResponse<byte[]> uploadResp = multipart(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials", uploadFields,
                new FilePart("讲义.pdf", "application/pdf", pdf), Map.of("Idempotency-Key", "up-1"));
        assertOk(uploadResp);
        String materialId = json(uploadResp).get("data").get("materialId").asText();
        String versionId = json(uploadResp).get("data").get("versionId").asText();

        // Idempotent replay returns the same ids; different payload conflicts.
        HttpResponse<byte[]> replay = multipart(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials", uploadFields,
                new FilePart("讲义.pdf", "application/pdf", pdf), Map.of("Idempotency-Key", "up-1"));
        assertOk(replay);
        assertEquals(materialId, json(replay).get("data").get("materialId").asText());
        assertEquals(versionId, json(replay).get("data").get("versionId").asText());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM course_material"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM course_material_file"));

        Map<String, String> changedFields = new LinkedHashMap<>(uploadFields);
        changedFields.put("name", "改名冲突");
        HttpResponse<byte[]> conflict = multipart(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials", changedFields,
                new FilePart("讲义.pdf", "application/pdf", pdf), Map.of("Idempotency-Key", "up-1"));
        assertEquals(300902, json(conflict).get("code").asInt());

        HttpResponse<byte[]> duplicate = multipart(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials", uploadFields,
                new FilePart("讲义副本.pdf", "application/pdf", pdf), Map.of("Idempotency-Key", "up-2"));
        assertEquals(300103, json(duplicate).get("code").asInt());

        HttpResponse<byte[]> missingKey = multipart(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials", uploadFields,
                new FilePart("讲义.pdf", "application/pdf", pdf), Map.of());
        assertEquals(300903, json(missingKey).get("code").asInt());

        HttpResponse<byte[]> unsupported = multipart(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials", uploadFields,
                new FilePart("程序.exe", "application/octet-stream", new byte[]{1, 2, 3}),
                Map.of("Idempotency-Key", "up-3"));
        assertEquals(300005, json(unsupported).get("code").asInt());

        String keyword = URLEncoder.encode("第一章", StandardCharsets.UTF_8);
        JsonNode list = getJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials?view=all&keyword=" + keyword);
        assertEquals(0, list.get("code").asInt());
        assertEquals(1, list.get("data").get("total").asInt());
        JsonNode item = list.get("data").get("list").get(0);
        assertEquals(materialId, item.get("id").asText());
        assertEquals("TEACHER_ONLY", item.get("visibility").asText());
        assertEquals("PENDING", item.get("currentVersion").get("indexStatus").asText());
        assertEquals("CLEAR", item.get("currentVersion").get("hiddenContentStatus").asText());
        assertFalse(item.get("currentVersion").get("hiddenConfirmed").asBoolean());

        JsonNode quota = getJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials/quota");
        assertEquals(0, quota.get("code").asInt());
        assertEquals(pdf.length, quota.get("data").get("usedBytes").asInt());
        assertTrue(quota.get("data").get("quotaBytes").asLong() > pdf.length);
        assertEquals(quota.get("data").get("quotaBytes").asLong() - pdf.length,
                quota.get("data").get("remainingBytes").asLong());

        JsonNode detail = getJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials/" + materialId);
        assertEquals(0, detail.get("code").asInt());
        assertEquals(1, detail.get("data").get("version").asInt());
        assertEquals(1, detail.get("data").get("versions").size());
        assertEquals(versionId, detail.get("data").get("versions").get(0).get("id").asText());
        assertEquals(String.valueOf(pointId), detail.get("data").get("knowledgePoints").get(0).get("id").asText());

        HttpResponse<byte[]> updated = patchJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials/" + materialId,
                "{\"expectedVersion\":1,\"name\":\"第一章 修订\",\"description\":\"新说明\",\"knowledgePointIds\":[]}");
        assertOk(updated);
        assertEquals(2, json(updated).get("data").get("version").asInt());
        assertEquals(0, json(updated).get("data").get("knowledgePoints").size());

        HttpResponse<byte[]> stale = patchJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials/" + materialId,
                "{\"expectedVersion\":1,\"name\":\"过期版本\"}");
        assertEquals(300901, json(stale).get("code").asInt());

        assertOk(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/open", "{\"version\":1}", null));

        JsonNode hiddenList = getJson(studentToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/materials");
        assertEquals(0, hiddenList.get("data").get("total").asInt());
        HttpResponse<byte[]> hiddenDetailResp = send(studentToken, MOBILE_ORIGIN, "GET",
                "/api/mobile/courses/" + courseId + "/materials/" + materialId, null, Map.of());
        assertEquals(403, hiddenDetailResp.statusCode());

        HttpResponse<byte[]> granted = patchJson(teacherToken, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials/" + materialId,
                "{\"expectedVersion\":2,\"visibility\":\"ALL_COURSE\"}");
        assertOk(granted);
        assertEquals(3, json(granted).get("data").get("version").asInt());
        assertEquals("ALL_COURSE", json(granted).get("data").get("visibility").asText());

        JsonNode visibleList = getJson(studentToken, MOBILE_ORIGIN, "/api/mobile/courses/" + courseId + "/materials");
        assertEquals(1, visibleList.get("data").get("total").asInt());
        assertEquals(materialId, visibleList.get("data").get("list").get(0).get("id").asText());

        JsonNode studentDetail = getJson(studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/materials/" + materialId);
        assertEquals(versionId, studentDetail.get("data").get("currentVersionId").asText());
        assertEquals("讲义.pdf", studentDetail.get("data").get("originalFileName").asText());

        String downloadPath = "/api/mobile/courses/" + courseId + "/materials/" + materialId
                + "/versions/" + versionId + "/original";
        HttpResponse<byte[]> full = getBytes(studentToken, MOBILE_ORIGIN, downloadPath, null);
        assertEquals(200, full.statusCode());
        assertArrayEquals(pdf, full.body());
        assertTrue(full.headers().firstValue("Content-Type").orElse("").startsWith("application/pdf"));
        assertEquals("no-store, private", full.headers().firstValue("Cache-Control").orElse(""));
        assertEquals("bytes", full.headers().firstValue("Accept-Ranges").orElse(""));
        assertEquals("nosniff", full.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertTrue(full.headers().firstValue("Content-Disposition").orElse("").startsWith("attachment;"));
        assertEquals(String.valueOf(pdf.length), full.headers().firstValue("Content-Length").orElse(""));

        HttpResponse<byte[]> partial = getBytes(studentToken, MOBILE_ORIGIN, downloadPath, "bytes=0-4");
        assertEquals(206, partial.statusCode());
        assertArrayEquals("%PDF-".getBytes(StandardCharsets.ISO_8859_1), partial.body());
        assertEquals("bytes 0-4/" + pdf.length, partial.headers().firstValue("Content-Range").orElse(""));
        assertEquals("5", partial.headers().firstValue("Content-Length").orElse(""));

        HttpResponse<byte[]> unsatisfiable = getBytes(studentToken, MOBILE_ORIGIN, downloadPath,
                "bytes=999999-");
        assertEquals(416, unsatisfiable.statusCode());
        assertEquals("bytes */" + pdf.length, unsatisfiable.headers().firstValue("Content-Range").orElse(""));
        assertEquals(300110, json(unsatisfiable).get("code").asInt());

        assertEquals(2, queryInt("SELECT COUNT(*) FROM course_material_access_log WHERE material_id = "
                + materialId + " AND actor_role = 'STUDENT' AND access_type = 'DOWNLOAD'"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM course_material_access_log WHERE material_id = "
                + materialId + " AND range_start IS NULL AND range_end IS NULL"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM course_material_access_log WHERE material_id = "
                + materialId + " AND range_start = 0 AND range_end = 4"));

        assertEquals(403, send(outsiderToken, MOBILE_ORIGIN, "GET",
                "/api/mobile/courses/" + courseId + "/materials", null, Map.of()).statusCode());
        assertEquals(403, send(outsiderToken, MOBILE_ORIGIN, "GET",
                "/api/mobile/courses/" + courseId + "/materials/" + materialId, null, Map.of()).statusCode());
        assertEquals(403, getBytes(outsiderToken, MOBILE_ORIGIN, downloadPath, null).statusCode());
        assertTrue(countAudit("COURSE_ACCESS_DENIED") >= 3);

        assertEquals(1, countAudit("MATERIAL_UPLOADED"));
        assertEquals(1, countAudit("MATERIAL_UPDATED"));
        assertEquals(1, countAudit("MATERIAL_VISIBILITY_GRANTED"));
    }

    @Test
    void hiddenPptxConfirmationReplacementCandidateDeleteRestoreRecheckAndPurge() throws Exception {
        seedUser("mat_t2", "隐藏检测教师", "teacher", "teacher");
        String token = login("/api/web/auth/login", WEB_ORIGIN, "mat_t2");
        long courseId = createCourse(token, "信息安全", "网安1班");
        String base = "/api/web/courses/" + courseId + "/materials";

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "含隐藏页课件");
        fields.put("category", "COURSEWARE");
        HttpResponse<byte[]> uploadResp = multipart(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials", fields,
                new FilePart("hidden.pptx",
                        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                        hiddenPptx()), Map.of("Idempotency-Key", "hid-up-1"));
        assertOk(uploadResp);
        String materialId = json(uploadResp).get("data").get("materialId").asText();
        String version1 = json(uploadResp).get("data").get("versionId").asText();

        JsonNode detail = getJson(token, WEB_ORIGIN, base + "/" + materialId);
        assertEquals("HIDDEN_DETECTED", detail.get("data").get("versions").get(0).get("hiddenContentStatus").asText());
        assertFalse(detail.get("data").get("versions").get(0).get("hiddenConfirmed").asBoolean());
        assertEquals("TEACHER_ONLY", detail.get("data").get("visibility").asText());

        HttpResponse<byte[]> blockedRaise = patchJson(token, WEB_ORIGIN, base + "/" + materialId,
                "{\"expectedVersion\":1,\"visibility\":\"ALL_COURSE\"}");
        assertEquals(300008, json(blockedRaise).get("code").asInt());

        HttpResponse<byte[]> confirmed = postJson(token, WEB_ORIGIN,
                base + "/" + materialId + "/versions/" + version1 + "/confirm-hidden-content", null, null);
        assertOk(confirmed);
        assertTrue(json(confirmed).get("data").get("versions").get(0).get("hiddenConfirmed").asBoolean());
        assertOk(postJson(token, WEB_ORIGIN,
                base + "/" + materialId + "/versions/" + version1 + "/confirm-hidden-content", null, null));

        HttpResponse<byte[]> raised = patchJson(token, WEB_ORIGIN, base + "/" + materialId,
                "{\"expectedVersion\":1,\"visibility\":\"ALL_COURSE\"}");
        assertOk(raised);
        assertEquals(2, json(raised).get("data").get("version").asInt());

        byte[] replacementContent = "clean replacement text\n".getBytes(StandardCharsets.UTF_8);
        Map<String, String> replaceFields = new LinkedHashMap<>();
        replaceFields.put("expectedVersion", "2");
        HttpResponse<byte[]> replaceResp = multipart(token, WEB_ORIGIN, base + "/" + materialId + "/replace",
                replaceFields, new FilePart("notes.txt", "text/plain", replacementContent),
                Map.of("Idempotency-Key", "rep-1"));
        assertOk(replaceResp);
        String candidateId = json(replaceResp).get("data").get("versionId").asText();
        assertNotEquals(version1, candidateId);

        JsonNode afterReplace = getJson(token, WEB_ORIGIN, base + "/" + materialId);
        assertEquals(2, afterReplace.get("data").get("versions").size());
        assertEquals(version1, afterReplace.get("data").get("currentVersionId").asText());
        JsonNode candidate = findVersion(afterReplace.get("data").get("versions"), candidateId);
        assertEquals("CANDIDATE", candidate.get("state").asText());
        assertEquals("CLEAR", candidate.get("hiddenContentStatus").asText());
        assertEquals("PENDING", candidate.get("indexStatus").asText());

        HttpResponse<byte[]> replaceReplay = multipart(token, WEB_ORIGIN, base + "/" + materialId + "/replace",
                replaceFields, new FilePart("notes.txt", "text/plain", replacementContent),
                Map.of("Idempotency-Key", "rep-1"));
        assertOk(replaceReplay);
        assertEquals(candidateId, json(replaceReplay).get("data").get("versionId").asText());
        assertEquals(2, queryInt("SELECT COUNT(*) FROM course_material_version WHERE material_id = " + materialId));

        HttpResponse<byte[]> secondCandidate = multipart(token, WEB_ORIGIN, base + "/" + materialId + "/replace",
                replaceFields, new FilePart("notes2.txt", "text/plain", "second text\n".getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", "rep-2"));
        assertEquals(300104, json(secondCandidate).get("code").asInt());

        HttpResponse<byte[]> deleted = deleteJson(token, WEB_ORIGIN,
                base + "/" + materialId + "?expectedVersion=2");
        assertOk(deleted);
        assertTrue(json(deleted).get("data").get("deleted").asBoolean());
        assertEquals("INVALIDATED", queryString("SELECT state FROM course_material_version WHERE id = " + candidateId));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM rag_index_job WHERE material_id = " + materialId
                + " AND status IN ('PENDING','BLOCKED','RUNNING','RETRY_WAIT')"));

        JsonNode trash = getJson(token, WEB_ORIGIN, base + "?view=trash");
        assertEquals(1, trash.get("data").get("total").asInt());
        assertEquals(materialId, trash.get("data").get("list").get(0).get("id").asText());
        JsonNode activeList = getJson(token, WEB_ORIGIN, base + "?view=all");
        assertEquals(0, activeList.get("data").get("total").asInt());

        HttpResponse<byte[]> deletedDownload = getBytes(token, WEB_ORIGIN,
                base + "/" + materialId + "/versions/" + version1 + "/original", null);
        assertEquals(300105, json(deletedDownload).get("code").asInt());

        HttpResponse<byte[]> restored = postJson(token, WEB_ORIGIN, base + "/" + materialId + "/restore", null, null);
        assertOk(restored);
        assertFalse(json(restored).get("data").get("deleted").asBoolean());
        assertEquals("TEACHER_ONLY", json(restored).get("data").get("visibility").asText());
        JsonNode restoredVersion = findVersion(json(restored).get("data").get("versions"), version1);
        assertEquals("HIDDEN_DETECTED", restoredVersion.get("hiddenContentStatus").asText());
        assertFalse(restoredVersion.get("hiddenConfirmed").asBoolean());
        assertEquals("PENDING", restoredVersion.get("indexStatus").asText());

        int restoredMaterialVersion = json(restored).get("data").get("version").asInt();
        HttpResponse<byte[]> raiseAfterRestore = patchJson(token, WEB_ORIGIN, base + "/" + materialId,
                "{\"expectedVersion\":" + restoredMaterialVersion + ",\"visibility\":\"ALL_COURSE\"}");
        assertEquals(300008, json(raiseAfterRestore).get("code").asInt());

        HttpResponse<byte[]> deleteAgain = deleteJson(token, WEB_ORIGIN,
                base + "/" + materialId + "?expectedVersion=" + restoredMaterialVersion);
        assertOk(deleteAgain);

        List<String> storageKeys = queryStrings("SELECT DISTINCT f.storage_key FROM course_material_file f "
                + "JOIN course_material_version v ON v.file_id = f.id "
                + "WHERE v.material_id = " + materialId + " ORDER BY f.storage_key");
        assertEquals(2, storageKeys.size());
        for (String key : storageKeys) {
            Path objectPath = objectPath(key);
            assertTrue(Files.isRegularFile(objectPath), "expected physical object before purge: " + key);
        }

        exec("UPDATE course_material SET deleted_at = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '31 days' "
                + "WHERE id = " + materialId);
        MaterialMaintenanceResult result = materialMaintenanceService.runOnce();
        assertTrue(result.materialsPurged() >= 1);
        assertTrue(result.filesPurged() >= 2);
        assertEquals(1, queryInt("SELECT COUNT(*) FROM course_material WHERE id = " + materialId
                + " AND purged_at IS NOT NULL"));
        assertEquals(2, queryInt("SELECT COUNT(*) FROM course_material_version WHERE material_id = " + materialId
                + " AND state = 'PURGED'"));
        assertEquals(2, queryInt("SELECT COUNT(DISTINCT f.id) FROM course_material_file f "
                + "JOIN course_material_version v ON v.file_id = f.id "
                + "WHERE v.material_id = " + materialId + " AND f.purged_at IS NOT NULL"));
        assertEquals(0, queryInt("SELECT used_bytes FROM course_material_quota WHERE course_id = " + courseId));
        for (String key : storageKeys) {
            assertFalse(Files.exists(objectPath(key)), "expected physical object purged: " + key);
        }
        assertEquals(1, countAudit("MATERIAL_PURGED"));
        assertEquals(1, countAudit("MATERIAL_RESTORED"));

        HttpResponse<byte[]> restorePurged = postJson(token, WEB_ORIGIN, base + "/" + materialId + "/restore", null, null);
        assertEquals(300108, json(restorePurged).get("code").asInt());
        HttpResponse<byte[]> downloadPurged = getBytes(token, WEB_ORIGIN,
                base + "/" + materialId + "/versions/" + version1 + "/original", null);
        assertEquals(300108, json(downloadPurged).get("code").asInt());

        // Orphan object and stale staging cleanup also run in the same maintenance pass.
        Path stagingDir = STORAGE_DIR.resolve("staging");
        Files.createDirectories(stagingDir);
        Path staleStaging = stagingDir.resolve("stage-orphan.part");
        Files.writeString(staleStaging, "stale", StandardCharsets.UTF_8);
        Instant oldTime = Instant.now().minus(2, ChronoUnit.DAYS);
        Files.setLastModifiedTime(staleStaging, FileTime.from(oldTime));
        Path orphanDir = STORAGE_DIR.resolve("objects").resolve("ab");
        Files.createDirectories(orphanDir);
        String orphanKey = "ab000000-0000-4000-8000-000000000001";
        Path orphanObject = orphanDir.resolve(orphanKey);
        Files.writeString(orphanObject, "orphan", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(orphanObject, FileTime.from(oldTime));

        MaterialMaintenanceResult cleanup = materialMaintenanceService.runOnce();
        assertTrue(cleanup.orphanFilesDeleted() >= 1);
        assertTrue(cleanup.stagingFilesDeleted() >= 1);
        assertFalse(Files.exists(orphanObject));
        assertFalse(Files.exists(staleStaging));
    }

    @Test
    void knowledgePointReferenceCourseDeleteAndArchiveCandidateHooks() throws Exception {
        seedUser("mat_t3", "保护校验教师", "teacher", "teacher");
        String token = login("/api/web/auth/login", WEB_ORIGIN, "mat_t3");
        long courseId = createCourse(token, "计算机网络", "计科1班");
        long pointId = createPoint(token, courseId, "TCP 拥塞控制");

        String base = "/api/web/courses/" + courseId + "/materials";
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "拥塞控制讲义");
        fields.put("category", "HANDOUT");
        fields.put("knowledgePointIds", String.valueOf(pointId));
        HttpResponse<byte[]> uploadResp = multipart(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/materials", fields,
                new FilePart("tcp.txt", "text/plain", "tcp congestion control\n".getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", "kp-up-1"));
        assertOk(uploadResp);
        String materialId = json(uploadResp).get("data").get("materialId").asText();

        HttpResponse<byte[]> deletePoint = deleteJson(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/knowledge-points/" + pointId + "?version=1");
        assertEquals(200303, json(deletePoint).get("code").asInt());
        assertEquals(1, queryInt("SELECT COUNT(*) FROM knowledge_point WHERE id = " + pointId));

        HttpResponse<byte[]> deleteCourse = deleteJson(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "?version=1");
        assertEquals(200003, json(deleteCourse).get("code").asInt());
        assertEquals(0, queryInt("SELECT COUNT(*) FROM course WHERE id = " + courseId + " AND deleted = TRUE"));

        // Open then start a candidate replacement; archiving must invalidate the candidate and cancel its job.
        assertOk(postJson(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/open", "{\"version\":1}", null));
        Map<String, String> replaceFields = new LinkedHashMap<>();
        replaceFields.put("expectedVersion", "1");
        HttpResponse<byte[]> replaceResp = multipart(token, WEB_ORIGIN, base + "/" + materialId + "/replace",
                replaceFields,
                new FilePart("tcp-v2.txt", "text/plain", "tcp v2 content\n".getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", "kp-rep-1"));
        assertOk(replaceResp);
        String candidateId = json(replaceResp).get("data").get("versionId").asText();
        assertEquals("CANDIDATE", queryString("SELECT state FROM course_material_version WHERE id = " + candidateId));

        // Opening the course bumps its lifecycle version from 1 to 2.
        assertOk(postJson(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/archive", "{\"version\":2}", null));
        assertEquals("INVALIDATED", queryString("SELECT state FROM course_material_version WHERE id = " + candidateId));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM rag_index_job WHERE version_id = " + candidateId
                + " AND status IN ('PENDING','BLOCKED','RUNNING','RETRY_WAIT')"));
        assertEquals("CANCELLED", queryString("SELECT status FROM rag_index_job WHERE version_id = " + candidateId
                + " ORDER BY id LIMIT 1"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM course_material_version WHERE material_id = " + materialId
                + " AND state = 'CURRENT'"));
    }

    @Test
    void quotaFailureCompensationCrossCourseTeacherAndArchiveRestoreGuard() throws Exception {
        seedUser("mat_t4", "配额教师", "teacher", "teacher");
        seedUser("mat_t5", "他课教师", "teacher", "teacher");
        String token = login("/api/web/auth/login", WEB_ORIGIN, "mat_t4");
        String otherTeacherToken = login("/api/web/auth/login", WEB_ORIGIN, "mat_t5");
        long courseId = createCourse(token, "编译原理", "计科2班");
        String base = "/api/web/courses/" + courseId + "/materials";

        // A very small quota makes the first upload fail before any physical object is committed.
        exec("INSERT INTO course_material_quota (course_id, quota_bytes, used_bytes, version, creator, create_time, "
                + "updater, update_time) VALUES (" + courseId + ", 5, 0, 1, 'test', "
                + "(CURRENT_TIMESTAMP AT TIME ZONE 'UTC'), 'test', (CURRENT_TIMESTAMP AT TIME ZONE 'UTC'))");
        byte[] pdf = ("%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n")
                .getBytes(StandardCharsets.ISO_8859_1);
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "词法分析讲义");
        fields.put("category", "HANDOUT");
        long objectsBefore = countRegularFiles(STORAGE_DIR.resolve("objects"));

        HttpResponse<byte[]> overQuota = multipart(token, WEB_ORIGIN, base, fields,
                new FilePart("lexer.pdf", "application/pdf", pdf), Map.of("Idempotency-Key", "quota-fail-1"));
        assertEquals(300102, json(overQuota).get("code").asInt());
        assertEquals(0, queryInt("SELECT COUNT(*) FROM course_material"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM course_material_file"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM rag_index_job"));
        assertEquals(0, queryInt("SELECT used_bytes FROM course_material_quota WHERE course_id = " + courseId));
        assertEquals(objectsBefore, countRegularFiles(STORAGE_DIR.resolve("objects")),
                "quota failure must not leave a committed physical object");

        exec("UPDATE course_material_quota SET quota_bytes = 1000000, version = version + 1 WHERE course_id = " + courseId);
        HttpResponse<byte[]> uploaded = multipart(token, WEB_ORIGIN, base, fields,
                new FilePart("lexer.pdf", "application/pdf", pdf), Map.of("Idempotency-Key", "quota-ok-1"));
        assertOk(uploaded);
        String materialId = json(uploaded).get("data").get("materialId").asText();
        String versionId = json(uploaded).get("data").get("versionId").asText();
        assertEquals(pdf.length, queryInt("SELECT used_bytes FROM course_material_quota WHERE course_id = " + courseId));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM rag_index_job WHERE material_id = " + materialId
                + " AND version_id = " + versionId + " AND job_kind = 'INITIAL_INDEX' AND status = 'PENDING'"));
        assertEquals("PENDING", queryString("SELECT index_status FROM course_material_version WHERE id = " + versionId));

        // A teacher of another course must not read, modify or download this course's material.
        String detailPath = base + "/" + materialId;
        String downloadPath = detailPath + "/versions/" + versionId + "/original";
        assertEquals(403, send(otherTeacherToken, WEB_ORIGIN, "GET", detailPath, null, Map.of()).statusCode());
        assertEquals(403, getBytes(otherTeacherToken, WEB_ORIGIN, downloadPath, null).statusCode());
        assertEquals(403, patchJson(otherTeacherToken, WEB_ORIGIN, detailPath,
                "{\"expectedVersion\":1,\"name\":\"越权改名\"}").statusCode());
        assertEquals(3, countAudit("COURSE_ACCESS_DENIED"));
        assertEquals("词法分析讲义", queryString("SELECT name FROM course_material WHERE id = " + materialId));

        // Archived courses are read-only: restoring a trashed material must be rejected after archiving.
        assertOk(deleteJson(token, WEB_ORIGIN, detailPath + "?expectedVersion=1"));
        assertOk(postJson(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/open", "{\"version\":1}", null));
        assertOk(postJson(token, WEB_ORIGIN, "/api/web/courses/" + courseId + "/archive", "{\"version\":2}", null));
        HttpResponse<byte[]> restoreArchived = postJson(token, WEB_ORIGIN, detailPath + "/restore", null, null);
        assertEquals(200002, json(restoreArchived).get("code").asInt());
        assertTrue(queryString("SELECT deleted::text FROM course_material WHERE id = " + materialId).equals("true"));
    }

    @Test
    void postCommitIndexJobFailureRollsBackAndDeletesCommittedPhysicalFile() throws Exception {
        seedUser("mat_t6", "补偿教师", "teacher", "teacher");
        String token = login("/api/web/auth/login", WEB_ORIGIN, "mat_t6");
        long courseId = createCourse(token, "数据库系统", "计科3班");
        String base = "/api/web/courses/" + courseId + "/materials";
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "事务补偿讲义");
        fields.put("category", "HANDOUT");
        byte[] content = "compensation path content\n".getBytes(StandardCharsets.UTF_8);
        long objectsBefore = countRegularFiles(STORAGE_DIR.resolve("objects"));

        // The physical object is committed before the DB rows; fail the rag_index_job insert after commit.
        exec("""
                CREATE OR REPLACE FUNCTION fail_material_index_job() RETURNS trigger AS $$
                BEGIN
                    IF NEW.course_id = %d THEN
                        RAISE EXCEPTION 'injected index job failure';
                    END IF;
                    RETURN NEW;
                END;
                $$ LANGUAGE plpgsql
                """.formatted(courseId));
        exec("CREATE TRIGGER trg_fail_material_index_job BEFORE INSERT ON rag_index_job "
                + "FOR EACH ROW EXECUTE FUNCTION fail_material_index_job()");
        try {
            HttpResponse<byte[]> failed = multipart(token, WEB_ORIGIN, base, fields,
                    new FilePart("comp.txt", "text/plain", content), Map.of("Idempotency-Key", "comp-fail-1"));
            assertEquals(503, failed.statusCode());
            assertEquals(503, json(failed).get("code").asInt());
            assertEquals(0, queryInt("SELECT COUNT(*) FROM course_material"));
            assertEquals(0, queryInt("SELECT COUNT(*) FROM course_material_file"));
            assertEquals(0, queryInt("SELECT COUNT(*) FROM course_material_version"));
            assertEquals(0, queryInt("SELECT COUNT(*) FROM rag_index_job"));
            assertEquals(0, queryInt("SELECT COUNT(*) FROM course_material_idempotency"));
            assertEquals(0, queryInt("SELECT COUNT(*) FROM course_material_quota"));
            assertEquals(objectsBefore, countRegularFiles(STORAGE_DIR.resolve("objects")),
                    "rolled-back upload must delete the physical object committed before the DB failure");
            assertEquals(0, countRegularFiles(STORAGE_DIR.resolve("staging")));
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_fail_material_index_job ON rag_index_job");
            exec("DROP FUNCTION IF EXISTS fail_material_index_job()");
        }

        // The failed transaction left no idempotency record, so the same key replays cleanly after recovery.
        HttpResponse<byte[]> retried = multipart(token, WEB_ORIGIN, base, fields,
                new FilePart("comp.txt", "text/plain", content), Map.of("Idempotency-Key", "comp-fail-1"));
        assertOk(retried);
        assertEquals(1, queryInt("SELECT COUNT(*) FROM course_material"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM course_material_file"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM course_material_version"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM rag_index_job"));
        assertEquals(content.length, queryInt("SELECT used_bytes FROM course_material_quota WHERE course_id = " + courseId));
        assertEquals(objectsBefore + 1, countRegularFiles(STORAGE_DIR.resolve("objects")));
    }

    @Test
    void indeterminatePptxCannotBeConfirmedOrOpenedAndStaysHiddenFromStudents() throws Exception {
        seedUser("mat_t7", "不确定检测教师", "teacher", "teacher");
        long studentId = seedUser("20269001", "不确定检测学生", "student", "student");
        String teacherToken = login("/api/web/auth/login", WEB_ORIGIN, "mat_t7");
        String studentToken = login("/api/mobile/auth/login", MOBILE_ORIGIN, "20269001");
        long courseId = createCourse(teacherToken, "离散数学", "软件1班");
        insertStudentMember(courseId, studentId);
        String base = "/api/web/courses/" + courseId + "/materials";
        assertOk(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/open", "{\"version\":1}", null));

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "异常关系课件");
        fields.put("category", "COURSEWARE");
        HttpResponse<byte[]> uploadResp = multipart(teacherToken, WEB_ORIGIN, base, fields,
                new FilePart("indeterminate.pptx",
                        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                        indeterminatePptx()), Map.of("Idempotency-Key", "ind-up-1"));
        assertOk(uploadResp);
        String materialId = json(uploadResp).get("data").get("materialId").asText();
        String versionId = json(uploadResp).get("data").get("versionId").asText();

        JsonNode detail = getJson(teacherToken, WEB_ORIGIN, base + "/" + materialId);
        JsonNode version = detail.get("data").get("versions").get(0);
        assertEquals("INDETERMINATE", version.get("hiddenContentStatus").asText());
        assertFalse(version.get("hiddenConfirmed").asBoolean());
        assertEquals("TEACHER_ONLY", detail.get("data").get("visibility").asText());

        HttpResponse<byte[]> confirm = postJson(teacherToken, WEB_ORIGIN,
                base + "/" + materialId + "/versions/" + versionId + "/confirm-hidden-content", null, null);
        assertEquals(300010, json(confirm).get("code").asInt());
        assertEquals(0, queryInt("SELECT COUNT(*) FROM course_material_version WHERE id = " + versionId
                + " AND (hidden_confirmed_by IS NOT NULL OR hidden_confirmed_at IS NOT NULL)"));

        HttpResponse<byte[]> elevate = patchJson(teacherToken, WEB_ORIGIN, base + "/" + materialId,
                "{\"expectedVersion\":1,\"visibility\":\"ALL_COURSE\"}");
        assertEquals(300009, json(elevate).get("code").asInt());
        assertEquals("TEACHER_ONLY", queryString("SELECT visibility FROM course_material WHERE id = " + materialId));

        JsonNode studentList = getJson(studentToken, MOBILE_ORIGIN,
                "/api/mobile/courses/" + courseId + "/materials");
        assertEquals(0, studentList.get("data").get("total").asInt());
        String mobileDetail = "/api/mobile/courses/" + courseId + "/materials/" + materialId;
        assertEquals(403, send(studentToken, MOBILE_ORIGIN, "GET", mobileDetail, null, Map.of()).statusCode());
        assertEquals(403, getBytes(studentToken, MOBILE_ORIGIN,
                mobileDetail + "/versions/" + versionId + "/original", null).statusCode());
    }

    @Test
    void materialAuditFailuresRollBackMetadataAndKeepRevocationOutboxCompensation() throws Exception {
        long teacherId = seedUser("mat_t8", "审计教师", "teacher", "teacher");
        long studentId = seedUser("20269008", "审计学生", "student", "student");
        seedUser("20269009", "越权学生", "student", "student");
        String teacherToken = login("/api/web/auth/login", WEB_ORIGIN, "mat_t8");
        String studentToken = login("/api/mobile/auth/login", MOBILE_ORIGIN, "20269008");
        String outsiderToken = login("/api/mobile/auth/login", MOBILE_ORIGIN, "20269009");
        long courseId = createCourse(teacherToken, "审计事务课程", "软件3班");
        insertStudentMember(courseId, studentId);
        assertOk(postJson(teacherToken, WEB_ORIGIN, "/api/web/courses/" + courseId + "/open",
                "{\"version\":1}", null));
        String base = "/api/web/courses/" + courseId + "/materials";
        String mobileBase = "/api/mobile/courses/" + courseId;

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "审计回滚讲义");
        fields.put("category", "HANDOUT");
        HttpResponse<byte[]> uploaded = multipart(teacherToken, WEB_ORIGIN, base, fields,
                new FilePart("audit.txt", "text/plain", "audit rollback content\n".getBytes(StandardCharsets.UTF_8)),
                Map.of("Idempotency-Key", "audit-up-1"));
        assertOk(uploaded);
        String materialId = json(uploaded).get("data").get("materialId").asText();
        String detailPath = base + "/" + materialId;
        assertOk(patchJson(teacherToken, WEB_ORIGIN, detailPath,
                "{\"expectedVersion\":1,\"visibility\":\"ALL_COURSE\"}"));
        assertEquals(1, countAudit("MATERIAL_VISIBILITY_GRANTED"));
        JsonNode visible = getJson(studentToken, MOBILE_ORIGIN, mobileBase + "/materials/" + materialId);
        assertFalse(visible.get("data").get("currentVersionId").isNull());

        // H29: audit-log insert failure rolls back metadata edit (recordInCurrentTx) -> 503, no partial write.
        exec("CREATE OR REPLACE FUNCTION fail_material_audit() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION 'injected material audit failure'; END; $$ LANGUAGE plpgsql");
        exec("CREATE TRIGGER trg_fail_material_audit BEFORE INSERT ON sys_audit_log "
                + "FOR EACH ROW EXECUTE FUNCTION fail_material_audit()");
        try {
            // Unauthorized denial remains 403 even when the independent denial audit insert fails.
            assertEquals(403, send(outsiderToken, MOBILE_ORIGIN, "GET",
                    mobileBase + "/materials/" + materialId, null, Map.of()).statusCode());
            assertEquals(0, countAudit("COURSE_ACCESS_DENIED"));

            HttpResponse<byte[]> failedMeta = patchJson(teacherToken, WEB_ORIGIN, detailPath,
                    "{\"expectedVersion\":2,\"name\":\"审计失败改名\"}");
            assertEquals(503, failedMeta.statusCode());
            assertEquals(503, json(failedMeta).get("code").asInt());
            assertEquals("审计回滚讲义", queryString("SELECT name FROM course_material WHERE id = " + materialId));
            assertEquals(2, queryInt("SELECT version FROM course_material WHERE id = " + materialId));
            assertEquals(0, countAudit("MATERIAL_UPDATED"));

            // Revocation commits with outbox row when only the post-commit audit write fails.
            HttpResponse<byte[]> revoked = patchJson(teacherToken, WEB_ORIGIN, detailPath,
                    "{\"expectedVersion\":2,\"visibility\":\"TEACHER_ONLY\"}");
            assertOk(revoked);
            assertEquals("TEACHER_ONLY", queryString("SELECT visibility FROM course_material WHERE id = " + materialId));
            assertEquals(3, queryInt("SELECT version FROM course_material WHERE id = " + materialId));
            assertEquals(1, queryInt("SELECT COUNT(*) FROM sys_audit_outbox "
                    + "WHERE event_type = 'MATERIAL_VISIBILITY_REVOKED' AND retry_count >= 1"));
            assertEquals(0, countAudit("MATERIAL_VISIBILITY_REVOKED"));
            assertEquals(403, send(studentToken, MOBILE_ORIGIN, "GET",
                    mobileBase + "/materials/" + materialId, null, Map.of()).statusCode());
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_fail_material_audit ON sys_audit_log");
            exec("DROP FUNCTION IF EXISTS fail_material_audit()");
        }
        // Recovery: outbox retry writes the audit event once and clears the compensation row.
        exec("UPDATE sys_audit_outbox SET next_retry_at = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '1 second' "
                + "WHERE event_type = 'MATERIAL_VISIBILITY_REVOKED'");
        assertEquals(1, auditLogService.flushOutboxBatch(10));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM sys_audit_outbox WHERE event_type = 'MATERIAL_VISIBILITY_REVOKED'"));
        assertEquals(1, countAudit("MATERIAL_VISIBILITY_REVOKED"));
        assertEquals(1, queryInt("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'MATERIAL_VISIBILITY_REVOKED' "
                + "AND detail->>'scope' = 'MATERIAL:" + materialId + "' AND actor_user_id = " + teacherId));
        assertEquals(0, auditLogService.flushOutboxBatch(10));
        assertEquals(1, countAudit("MATERIAL_VISIBILITY_REVOKED"));

        assertOk(patchJson(teacherToken, WEB_ORIGIN, detailPath,
                "{\"expectedVersion\":3,\"visibility\":\"ALL_COURSE\"}"));
        assertEquals(4, queryInt("SELECT version FROM course_material WHERE id = " + materialId));
        getJson(studentToken, MOBILE_ORIGIN, mobileBase + "/materials/" + materialId);

        // H29: outbox enqueue failure rolls back revocation and delete atomically (never silent success).
        exec("CREATE OR REPLACE FUNCTION fail_material_outbox() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION 'injected material outbox failure'; END; $$ LANGUAGE plpgsql");
        exec("CREATE TRIGGER trg_fail_material_outbox BEFORE INSERT ON sys_audit_outbox "
                + "FOR EACH ROW EXECUTE FUNCTION fail_material_outbox()");
        try {
            HttpResponse<byte[]> failedRevoke = patchJson(teacherToken, WEB_ORIGIN, detailPath,
                    "{\"expectedVersion\":4,\"visibility\":\"TEACHER_ONLY\"}");
            assertEquals(503, failedRevoke.statusCode());
            assertEquals(503, json(failedRevoke).get("code").asInt());
            assertEquals("ALL_COURSE", queryString("SELECT visibility FROM course_material WHERE id = " + materialId));
            assertEquals(4, queryInt("SELECT version FROM course_material WHERE id = " + materialId));
            assertEquals(1, countAudit("MATERIAL_VISIBILITY_REVOKED"));
            assertEquals(0, queryInt("SELECT COUNT(*) FROM sys_audit_outbox"));

            HttpResponse<byte[]> failedDelete = deleteJson(teacherToken, WEB_ORIGIN,
                    detailPath + "?expectedVersion=4");
            assertEquals(503, failedDelete.statusCode());
            assertEquals(503, json(failedDelete).get("code").asInt());
            assertEquals("false", queryString("SELECT deleted::text FROM course_material WHERE id = " + materialId));
            assertEquals(0, countAudit("MATERIAL_DELETED"));
            getJson(studentToken, MOBILE_ORIGIN, mobileBase + "/materials/" + materialId);
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_fail_material_outbox ON sys_audit_outbox");
            exec("DROP FUNCTION IF EXISTS fail_material_outbox()");
        }

        // Delete still commits with outbox compensation when only audit-log insert fails, then replays.
        exec("CREATE OR REPLACE FUNCTION fail_material_audit() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION 'injected material audit failure'; END; $$ LANGUAGE plpgsql");
        exec("CREATE TRIGGER trg_fail_material_audit BEFORE INSERT ON sys_audit_log "
                + "FOR EACH ROW EXECUTE FUNCTION fail_material_audit()");
        try {
            HttpResponse<byte[]> deleted = deleteJson(teacherToken, WEB_ORIGIN, detailPath + "?expectedVersion=4");
            assertOk(deleted);
            assertEquals("true", queryString("SELECT deleted::text FROM course_material WHERE id = " + materialId));
            assertEquals(1, queryInt("SELECT COUNT(*) FROM sys_audit_outbox "
                    + "WHERE event_type = 'MATERIAL_DELETED' AND retry_count >= 1"));
            assertEquals(0, countAudit("MATERIAL_DELETED"));
            assertEquals(403, send(studentToken, MOBILE_ORIGIN, "GET",
                    mobileBase + "/materials/" + materialId, null, Map.of()).statusCode());
        } finally {
            exec("DROP TRIGGER IF EXISTS trg_fail_material_audit ON sys_audit_log");
            exec("DROP FUNCTION IF EXISTS fail_material_audit()");
        }
        exec("UPDATE sys_audit_outbox SET next_retry_at = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - INTERVAL '1 second' "
                + "WHERE event_type = 'MATERIAL_DELETED'");
        assertEquals(1, auditLogService.flushOutboxBatch(10));
        assertEquals(1, countAudit("MATERIAL_DELETED"));
        assertEquals(0, queryInt("SELECT COUNT(*) FROM sys_audit_outbox"));
    }

    private long countRegularFiles(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        try (var paths = Files.walk(dir)) {
            return paths.filter(Files::isRegularFile).count();
        }
    }

    private Path objectPath(String storageKey) {
        return STORAGE_DIR.resolve("objects").resolve(storageKey.substring(0, 2)).resolve(storageKey);
    }

    private static JsonNode findVersion(JsonNode versions, String versionId) {
        for (JsonNode version : versions) {
            if (versionId.equals(version.get("id").asText())) {
                return version;
            }
        }
        throw new AssertionError("version not found: " + versionId);
    }

    private static byte[] hiddenPptx() throws IOException {
        String pNs = "http://schemas.openxmlformats.org/presentationml/2006/main";
        String rNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("[Content_Types].xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>");
        entries.put("ppt/presentation.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<p:presentation xmlns:p=\"" + pNs + "\" xmlns:r=\"" + rNs + "\">"
                        + "<p:sldIdLst><p:sldId id=\"256\" r:id=\"rId1\"/></p:sldIdLst></p:presentation>");
        entries.put("ppt/_rels/presentation.xml.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" "
                        + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\" "
                        + "Target=\"slides/slide1.xml\"/></Relationships>");
        entries.put("ppt/slides/slide1.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<p:sld xmlns:p=\"" + pNs + "\" show=\"0\"><p:cSld/></p:sld>");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static byte[] indeterminatePptx() throws IOException {
        String pNs = "http://schemas.openxmlformats.org/presentationml/2006/main";
        String rNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("[Content_Types].xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>");
        entries.put("ppt/presentation.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<p:presentation xmlns:p=\"" + pNs + "\" xmlns:r=\"" + rNs + "\">"
                        + "<p:sldIdLst><p:sldId id=\"256\" r:id=\"rId1\"/></p:sldIdLst></p:presentation>");
        // Missing ppt/_rels/presentation.xml.rels leaves the slide relationship unresolvable.
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static Path createStorageDir() {
        try {
            return Files.createTempDirectory("learnloop-material-it-");
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private long seedUser(String username, String realName, String userType, String roleCode) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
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

    private void insertStudentMember(long courseId, long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                     VALUES (?, ?, 'STUDENT', 'ACTIVE', 'STUDENT_SINGLE_ADD')
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.executeUpdate();
        }
    }

    private String login(String path, String origin, String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", PASS));
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + path))
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode json = objectMapper.readTree(resp.body());
        assertEquals(0, json.get("code").asInt(), resp.body());
        return json.get("data").get("accessToken").asText();
    }

    private long createCourse(String token, String name, String className) throws Exception {
        HttpResponse<byte[]> resp = postJson(token, WEB_ORIGIN, "/api/web/courses", """
                {
                  "name": "%s",
                  "className": "%s",
                  "academicYear": 2026,
                  "term": "FIRST"
                }
                """.formatted(name, className), null);
        assertOk(resp);
        return json(resp).get("data").get("id").asLong();
    }

    private long createPoint(String token, long courseId, String name) throws Exception {
        HttpResponse<byte[]> resp = postJson(token, WEB_ORIGIN,
                "/api/web/courses/" + courseId + "/knowledge-points", """
                        {
                          "nodeType": "POINT",
                          "name": "%s",
                          "description": "教学点",
                          "learningObjective": "理解核心概念",
                          "difficulty": "BASIC",
                          "estimatedMinutes": 20,
                          "isKeyPoint": true
                        }
                        """.formatted(name), "kp-" + UUID.randomUUID());
        assertOk(resp);
        return json(resp).get("data").get("id").asLong();
    }

    private JsonNode getJson(String token, String origin, String path) throws Exception {
        HttpResponse<byte[]> resp = send(token, origin, "GET", path, null, Map.of());
        assertEquals(200, resp.statusCode(), path);
        return objectMapper.readTree(resp.body());
    }

    private HttpResponse<byte[]> postJson(String token, String origin, String path, String body, String idempotencyKey)
            throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", MediaType.APPLICATION_JSON_VALUE);
        if (idempotencyKey != null) {
            headers.put("Idempotency-Key", idempotencyKey);
        }
        return send(token, origin, "POST", path, body == null ? "" : body, headers);
    }

    private HttpResponse<byte[]> patchJson(String token, String origin, String path, String body) throws Exception {
        return send(token, origin, "PATCH", path, body,
                Map.of("Content-Type", MediaType.APPLICATION_JSON_VALUE));
    }

    private HttpResponse<byte[]> deleteJson(String token, String origin, String path) throws Exception {
        return send(token, origin, "DELETE", path, null, Map.of());
    }

    private HttpResponse<byte[]> getBytes(String token, String origin, String path, String rangeHeader)
            throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        if (rangeHeader != null) {
            headers.put("Range", rangeHeader);
        }
        return send(token, origin, "GET", path, null, headers);
    }

    private HttpResponse<byte[]> send(String token, String origin, String method, String path, String body,
                                      Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + path))
                .header("Origin", origin)
                .header("Authorization", "Bearer " + token)
                .header("X-LearnLoop-Request", "1");
        headers.forEach(builder::header);
        if ("GET".equals(method) || "DELETE".equals(method)) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.method(method, HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> multipart(String token, String origin, String path, Map<String, String> fields,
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
                .uri(URI.create(baseUrl() + path))
                .header("Origin", origin)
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

    private JsonNode json(HttpResponse<byte[]> response) {
        return objectMapper.readTree(response.body());
    }

    private void assertOk(HttpResponse<byte[]> response) {
        String body = new String(response.body(), StandardCharsets.UTF_8);
        assertEquals(200, response.statusCode(), body);
        assertEquals(0, json(response).get("code").asInt(), body);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + port;
    }

    private void exec(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(sql);
        }
    }

    private int queryInt(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private String queryString(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private List<String> queryStrings(String sql) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            java.util.ArrayList<String> values = new java.util.ArrayList<>();
            while (rs.next()) {
                values.add(rs.getString(1));
            }
            return values;
        }
    }

    private int countAudit(String eventType) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = ?")) {
            ps.setString(1, eventType);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private record FilePart(String fileName, String contentType, byte[] bytes) {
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
