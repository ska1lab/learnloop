package cn.learnloop.web;

import cn.learnloop.web.support.TestRedisClientFactory;
import org.dhatim.fastexcel.Workbook;
import org.junit.jupiter.api.AfterAll;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.2 T06 知识点 Excel 模板、绑定预览、原子导入、审计回滚、5 MiB/500 行边界与 M1 2 MiB 回归集成测试
 * （覆盖 C05、G02、G08）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseKnowledgeImportPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m22_kpimp_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m22kpimp:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "KpImpPass-2026!";
    private static final List<String> HEADERS =
            List.of("一级章节", "二级章节", "知识点名称", "难度", "预计时长", "教学重点");

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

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
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try (Connection conn = DriverManager.getConnection(adminUrl, dbUser, dbPassword);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '"
                        + TEMP_DB + "' AND pid <> pg_backend_pid()");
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
        registry.add("learnloop.demo.enabled", () -> "false");
    }

    @AfterAll
    static void tearDownRedis() {
        try {
            RedissonClient client = TestRedisClientFactory.create();
            try {
                client.getKeys().deleteByPattern(REDIS_PREFIX + "*");
            } finally {
                client.shutdown();
            }
        } catch (Exception ignored) {
        }
    }

    @Test
    void c05AndG02AndG08FullKnowledgeImportWorkflowWithAuditRollbackAndM1LimitRegression() throws Exception {
        long ownerId = seedUser("kpimp_owner", "导入主讲", "teacher", "ENABLED", "teacher");
        long collabId = seedUser("kpimp_collab", "导入协作", "teacher", "ENABLED", "teacher");
        seedUser("kpimp_outsider", "外课老师", "teacher", "ENABLED", "teacher");
        seedUser("kpimp_admin", "独立管理", "admin", "ENABLED", "admin");
        seedUser("kpimp_student", "测试学生", "student", "ENABLED", "student");

        String ownerToken = loginWeb("kpimp_owner");
        String collabToken = loginWeb("kpimp_collab");
        String outsiderToken = loginWeb("kpimp_outsider");
        String adminToken = loginWeb("kpimp_admin");

        long c1 = createCourse(ownerToken, "数据库原理", "软件1班");
        insertCourseMember(c1, collabId, "TEACHER", "ACTIVE");
        long cArchived = createCourse(ownerToken, "数据结构", "历史班");
        openCourse(ownerToken, cArchived);
        archiveCourse(ownerToken, cArchived);

        // Seed existing nodes in C1: ch1 -> existing active point + existing archived point
        long ch1 = createKnowledgeNode(ownerToken, c1, "CHAPTER", null, "第一章", null, null, false);
        long existingActive = createKnowledgeNode(ownerToken, c1, "POINT", ch1, "关系模型", "BASIC", 20, false);
        long existingArchived = createKnowledgeNode(ownerToken, c1, "POINT", ch1, "已停用旧点", "INTERMEDIATE", 45, true);
        archiveKnowledgeNode(ownerToken, c1, existingArchived, 1);

        // 1) Template download returns valid xlsx with no-store
        HttpResponse<byte[]> tplResp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + c1 + "/knowledge-points/import-template")))
                .header("Authorization", "Bearer " + ownerToken)
                .GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, tplResp.statusCode());
        assertTrue(tplResp.body().length > 0);
        assertTrue(tplResp.headers().firstValue("Cache-Control").orElse("").contains("no-store"));

        // 2) Security checks (G02): outsider / admin return 403 + COURSE_ACCESS_DENIED; archived course rejects preview/confirm (200002)
        byte[] validSimple = buildWorkbook(List.<Object[]>of(
                new Object[]{"第二章", "", "事务基础", "基础", 30, "是"}
        ));
        assertEquals(403, postMultipartRaw("/api/web/courses/" + c1 + "/knowledge-points/import-preview",
                outsiderToken, "kp.xlsx", validSimple, Map.of()).statusCode());
        assertEquals(403, postMultipartRaw("/api/web/courses/" + c1 + "/knowledge-points/import-preview",
                adminToken, "kp.xlsx", validSimple, Map.of()).statusCode());
        assertTrue(countAuditEvents("COURSE_ACCESS_DENIED") >= 2);

        JsonNode archivedPreview = postMultipartJson("/api/web/courses/" + cArchived + "/knowledge-points/import-preview",
                ownerToken, "kp.xlsx", validSimple, Map.of());
        assertEquals(200002, archivedPreview.get("code").asInt());

        // 3) Conflict batch: preview does NOT write; confirm refuses with zero writes (including missing chapter)
        int initialCount = countKnowledgeRows(c1);
        byte[] conflictBytes = buildWorkbook(List.<Object[]>of(
                new Object[]{"新章节不应该写入", "", "有效知识点", "基础", 20, "否"},
                new Object[]{"", "孤立二级章", "冲突知识点", "基础", 20, "否"}
        ));
        JsonNode conflictPreview = postMultipartJson("/api/web/courses/" + c1 + "/knowledge-points/import-preview",
                ownerToken, "conflict.xlsx", conflictBytes, Map.of());
        assertEquals(0, conflictPreview.get("code").asInt());
        assertFalse(conflictPreview.get("data").get("canCommit").asBoolean());
        assertEquals(1, conflictPreview.get("data").get("errorCount").asInt());
        assertEquals(initialCount, countKnowledgeRows(c1));

        JsonNode conflictConfirm = postMultipartJson("/api/web/courses/" + c1 + "/knowledge-points/import",
                ownerToken, "conflict.xlsx", conflictBytes,
                Map.of("previewVersion", conflictPreview.get("data").get("previewVersion").asText()));
        assertEquals(200302, conflictConfirm.get("code").asInt());
        assertEquals(initialCount, countKnowledgeRows(c1));
        assertEquals(0, countAuditEvents("COURSE_KNOWLEDGE_IMPORTED"));

        // 4) Valid preview bound to actor + course + file + catalogVersion
        byte[] goodBytes = buildWorkbook(List.<Object[]>of(
                new Object[]{"第一章", "", "关系模型", "挑战", 99, "是"},      // skip ACTIVE (do not overwrite)
                new Object[]{"第一章", "", "已停用旧点", "基础", 10, "否"},     // skip ARCHIVED (do not reactivate)
                new Object[]{"第一章", "SQL 入门", "SELECT 查询", "基础", 30, "是"},
                new Object[]{"第二章", "", "事务基础", "进阶", 45, "否"},
                new Object[]{"", "", "课程导论", "", "", ""}
        ));
        JsonNode preview1 = postMultipartJson("/api/web/courses/" + c1 + "/knowledge-points/import-preview",
                ownerToken, "good.xlsx", goodBytes, Map.of());
        assertEquals(0, preview1.get("code").asInt());
        assertTrue(preview1.get("data").get("canCommit").asBoolean());
        assertEquals(2, preview1.get("data").get("newChapterCount").asInt());
        assertEquals(3, preview1.get("data").get("newPointCount").asInt());
        assertEquals(2, preview1.get("data").get("skipCount").asInt());
        String pv1 = preview1.get("data").get("previewVersion").asText();
        assertEquals(initialCount, countKnowledgeRows(c1));

        // 4a) Different actor using same previewVersion -> 200803
        JsonNode wrongActor = postMultipartJson("/api/web/courses/" + c1 + "/knowledge-points/import",
                collabToken, "good.xlsx", goodBytes, Map.of("previewVersion", pv1));
        assertEquals(200803, wrongActor.get("code").asInt());

        // 4b) Different file using same previewVersion -> 200803
        JsonNode wrongFile = postMultipartJson("/api/web/courses/" + c1 + "/knowledge-points/import",
                ownerToken, "good.xlsx", validSimple, Map.of("previewVersion", pv1));
        assertEquals(200803, wrongFile.get("code").asInt());

        // 4c) Directory modified after preview -> 200803 and zero writes
        createKnowledgeNode(ownerToken, c1, "POINT", null, "并发插入节点", "BASIC", 10, false);
        JsonNode staleCatalog = postMultipartJson("/api/web/courses/" + c1 + "/knowledge-points/import",
                ownerToken, "good.xlsx", goodBytes, Map.of("previewVersion", pv1));
        assertEquals(200803, staleCatalog.get("code").asInt());
        assertEquals(initialCount + 1, countKnowledgeRows(c1));

        // 5) Re-preview after catalog change, simulate audit failure -> whole batch rolls back
        JsonNode preview2 = postMultipartJson("/api/web/courses/" + c1 + "/knowledge-points/import-preview",
                ownerToken, "good.xlsx", goodBytes, Map.of());
        String pv2 = preview2.get("data").get("previewVersion").asText();
        installFailingAuditTrigger();
        try {
            HttpResponse<String> failResp = postMultipartRaw("/api/web/courses/" + c1 + "/knowledge-points/import",
                    ownerToken, "good.xlsx", goodBytes, Map.of("previewVersion", pv2));
            assertEquals(503, failResp.statusCode());
        } finally {
            dropFailingAuditTrigger();
        }
        assertEquals(initialCount + 1, countKnowledgeRows(c1));

        // 6) Confirm succeeds atomically; existing active/archived rows untouched; audit has summary only (no names/content)
        JsonNode okImport = postMultipartJson("/api/web/courses/" + c1 + "/knowledge-points/import",
                ownerToken, "good.xlsx", goodBytes, Map.of("previewVersion", pv2));
        assertEquals(0, okImport.get("code").asInt());
        assertEquals(2, okImport.get("data").get("createdChapterCount").asInt());
        assertEquals(3, okImport.get("data").get("createdPointCount").asInt());
        assertEquals(2, okImport.get("data").get("skippedCount").asInt());
        assertEquals(initialCount + 1 + 5, countKnowledgeRows(c1));

        // Verify skipped existing nodes were NOT overwritten or reactivated
        assertEquals("BASIC:20:false:ACTIVE", queryNodeSnapshot(existingActive));
        assertEquals("INTERMEDIATE:45:true:ARCHIVED", queryNodeSnapshot(existingArchived));

        assertEquals(1, countAuditEvents("COURSE_KNOWLEDGE_IMPORTED"));
        String auditDetail = queryLatestAuditDetail("COURSE_KNOWLEDGE_IMPORTED");
        assertTrue(auditDetail.contains("createdChapterCount"));
        assertTrue(auditDetail.contains("createdPointCount"));
        assertFalse(auditDetail.contains("SELECT 查询"));
        assertFalse(auditDetail.contains("事务基础"));

        // 6b) Re-importing the exact same file is an all-skip no-op and writes NO extra empty batch audit row
        JsonNode noopPreview = postMultipartJson("/api/web/courses/" + c1 + "/knowledge-points/import-preview",
                ownerToken, "good.xlsx", goodBytes, Map.of());
        assertEquals(0, noopPreview.get("code").asInt());
        assertEquals(0, noopPreview.get("data").get("newChapterCount").asInt());
        assertEquals(0, noopPreview.get("data").get("newPointCount").asInt());
        JsonNode noopConfirm = postMultipartJson("/api/web/courses/" + c1 + "/knowledge-points/import",
                ownerToken, "good.xlsx", goodBytes,
                Map.of("previewVersion", noopPreview.get("data").get("previewVersion").asText()));
        assertEquals(0, noopConfirm.get("code").asInt());
        assertEquals(0, noopConfirm.get("data").get("createdChapterCount").asInt());
        assertEquals(0, noopConfirm.get("data").get("createdPointCount").asInt());
        assertEquals(1, countAuditEvents("COURSE_KNOWLEDGE_IMPORTED"));

        // 7) G08: 500 rows accepted, 501 rows rejected (200801), ~2.5 MiB padded valid xlsx accepted, >5 MiB and >6 MiB rejected (200801)
        long cBoundary = createCourse(ownerToken, "边界验证课", "1班");
        byte[] rows500 = buildWorkbook(generateRows(500));
        JsonNode p500 = postMultipartJson("/api/web/courses/" + cBoundary + "/knowledge-points/import-preview",
                ownerToken, "500.xlsx", rows500, Map.of());
        assertEquals(0, p500.get("code").asInt());
        assertEquals(500, p500.get("data").get("newPointCount").asInt());

        byte[] rows501 = buildWorkbook(generateRows(501));
        JsonNode p501 = postMultipartJson("/api/web/courses/" + cBoundary + "/knowledge-points/import-preview",
                ownerToken, "501.xlsx", rows501, Map.of());
        assertEquals(200801, p501.get("code").asInt());

        // Exact 5 MiB (5 * 1024 * 1024 bytes) valid workbook passes HTTP upload
        byte[] validExact5MiB = padWorkbookStoredEntryExact(validSimple, 5 * 1024 * 1024);
        assertEquals(5 * 1024 * 1024, validExact5MiB.length);
        JsonNode pLarge = postMultipartJson("/api/web/courses/" + cBoundary + "/knowledge-points/import-preview",
                ownerToken, "exact5mib.xlsx", validExact5MiB, Map.of());
        assertEquals(0, pLarge.get("code").asInt());
        assertTrue(pLarge.get("data").get("canCommit").asBoolean());

        // Verify multipart temp files (>1 MiB threshold) were not leaked inside Tomcat temp dirs
        java.nio.file.Path tmpRoot = java.nio.file.Path.of(System.getProperty("java.io.tmpdir"));
        long leaked = 0;
        try (var dirs = java.nio.file.Files.list(tmpRoot)) {
            for (var dir : dirs.filter(p -> p.getFileName() != null
                    && p.getFileName().toString().startsWith("tomcat")
                    && java.nio.file.Files.isDirectory(p)).toList()) {
                try (var stream = java.nio.file.Files.walk(dir, 4)) {
                    leaked += stream
                            .filter(p -> {
                                String n = p.getFileName() == null ? "" : p.getFileName().toString();
                                return n.startsWith("upload_") && n.endsWith(".tmp");
                            })
                            .count();
                } catch (java.io.IOException ignored) {
                }
            }
        }
        assertEquals(0, leaked, "expected zero leaked multipart upload temp files");

        byte[] over5MiB = new byte[5 * 1024 * 1024 + 1024];
        JsonNode pOver5 = postMultipartJson("/api/web/courses/" + cBoundary + "/knowledge-points/import-preview",
                ownerToken, "over5.xlsx", over5MiB, Map.of());
        assertEquals(200801, pOver5.get("code").asInt());

        byte[] over6MiB = new byte[6 * 1024 * 1024 + 200_000];
        JsonNode pOver6 = postMultipartJson("/api/web/courses/" + cBoundary + "/knowledge-points/import-preview",
                ownerToken, "over6.xlsx", over6MiB, Map.of());
        assertEquals(200801, pOver6.get("code").asInt());

        // 8) M1 2 MiB regression: user import & avatar upload still reject >2 MiB with code 400
        byte[] over2MiB = new byte[2 * 1024 * 1024 + 4096];
        JsonNode m1UserImport = postMultipartJson("/api/web/system/users/import",
                adminToken, "users.xlsx", over2MiB, Map.of());
        assertEquals(400, m1UserImport.get("code").asInt());

        JsonNode m1Avatar = postMultipartJson("/api/web/profile/avatar",
                ownerToken, "avatar.png", over2MiB, Map.of());
        assertEquals(400, m1Avatar.get("code").asInt());
    }

    private static List<Object[]> generateRows(int count) {
        List<Object[]> rows = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            rows.add(new Object[]{"章" + ((i - 1) / 50 + 1), "", "点" + i, "基础", 15, "否"});
        }
        return rows;
    }

    private static byte[] buildWorkbook(List<Object[]> rows) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            try (Workbook book = new Workbook(out, "LearnLoop", "1.0")) {
                var sheet = book.newWorksheet("知识点导入");
                for (int i = 0; i < HEADERS.size(); i++) {
                    sheet.value(0, i, HEADERS.get(i));
                }
                for (int r = 0; r < rows.size(); r++) {
                    Object[] row = rows.get(r);
                    for (int c = 0; c < row.length; c++) {
                        Object val = row[c];
                        if (val instanceof Number n) {
                            sheet.value(r + 1, c, n);
                        } else if (val != null) {
                            sheet.value(r + 1, c, val.toString());
                        }
                    }
                }
            }
            return out.toByteArray();
        }
    }

    private static byte[] padWorkbookStoredEntryExact(byte[] originalXlsx, int exactTotalBytes) throws Exception {
        byte[] base = padWorkbookStoredEntry(originalXlsx, 0);
        int needed = exactTotalBytes - base.length;
        if (needed < 0) {
            throw new IllegalArgumentException("Workbook already larger than target: " + base.length);
        }
        return padWorkbookStoredEntry(originalXlsx, needed);
    }

    private static byte[] padWorkbookStoredEntry(byte[] originalXlsx, int padBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipFile zip = ZipFile.builder().setByteArray(originalXlsx).get();
             ZipOutputStream zos = new ZipOutputStream(out)) {
            var entries = zip.getEntries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                try (var is = zip.getInputStream(entry)) {
                    byte[] content = is.readAllBytes();
                    ZipEntry copy = new ZipEntry(entry.getName());
                    zos.putNextEntry(copy);
                    zos.write(content);
                    zos.closeEntry();
                }
            }
            byte[] pad = new byte[Math.max(0, padBytes)];
            java.util.Arrays.fill(pad, (byte) ' ');
            // Stored uncompressed entry safely increases raw ZIP size without triggering zip-bomb limits
            ZipEntry padEntry = new ZipEntry("docProps/padding.txt");
            padEntry.setMethod(ZipEntry.STORED);
            padEntry.setSize(pad.length);
            padEntry.setCompressedSize(pad.length);
            java.util.zip.CRC32 crc = new java.util.zip.CRC32();
            crc.update(pad);
            padEntry.setCrc(crc.getValue());
            zos.putNextEntry(padEntry);
            zos.write(pad);
            zos.closeEntry();
        }
        return out.toByteArray();
    }

    private long createCourse(String token, String name, String className) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "name", name,
                "className", className,
                "academicYear", 2026,
                "term", "FIRST"
        ));
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        JsonNode json = objectMapper.readTree(resp.body());
        assertEquals(0, json.get("code").asInt(), resp.body());
        return Long.parseLong(json.get("data").get("id").asText());
    }

    private void openCourse(String token, long courseId) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/open")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"version\":1}")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(resp.body()).get("code").asInt(), resp.body());
    }

    private void archiveCourse(String token, long courseId) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/archive")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"version\":2}")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(resp.body()).get("code").asInt(), resp.body());
    }

    private long createKnowledgeNode(String token,
                                     long courseId,
                                     String nodeType,
                                     Long parentId,
                                     String name,
                                     String difficulty,
                                     Integer minutes,
                                     boolean isKeyPoint) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("nodeType", nodeType);
        if (parentId != null) {
            payload.put("parentId", String.valueOf(parentId));
        }
        payload.put("name", name);
        if ("POINT".equals(nodeType)) {
            if (difficulty != null) payload.put("difficulty", difficulty);
            if (minutes != null) payload.put("estimatedMinutes", minutes);
            payload.put("isKeyPoint", isKeyPoint);
        }
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/knowledge-points")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode json = objectMapper.readTree(resp.body());
        assertEquals(0, json.get("code").asInt(), resp.body());
        return Long.parseLong(json.get("data").get("id").asText());
    }

    private void archiveKnowledgeNode(String token, long courseId, long pointId, int version) throws Exception {
        String body = "{\"version\":" + version + ",\"status\":\"ARCHIVED\"}";
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/knowledge-points/" + pointId + "/status")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(resp.body()).get("code").asInt(), resp.body());
    }

    private JsonNode postMultipartJson(String path,
                                       String token,
                                       String filename,
                                       byte[] fileBytes,
                                       Map<String, String> fields) throws Exception {
        HttpResponse<String> resp = postMultipartRaw(path, token, filename, fileBytes, fields);
        return objectMapper.readTree(resp.body());
    }

    private HttpResponse<String> postMultipartRaw(String path,
                                                  String token,
                                                  String filename,
                                                  byte[] fileBytes,
                                                  Map<String, String> fields) throws Exception {
        String boundary = "----LearnLoopBoundary" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Disposition: form-data; name=\"" + entry.getKey() + "\"\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.write((entry.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
        }
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write("Content-Type: application/octet-stream\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        out.write(fileBytes);
        out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        return http.send(HttpRequest.newBuilder()
                .uri(URI.create(url(path)))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private String loginWeb(String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", PASS));
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/auth/login")))
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        JsonNode json = objectMapper.readTree(resp.body());
        assertEquals(0, json.get("code").asInt(), resp.body());
        return json.get("data").get("accessToken").asText();
    }

    private long seedUser(String username, String realName, String userType, String status, String roleCode) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long uid;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                    VALUES (?, ?, ?, ?, ?, FALSE)
                    RETURNING id
                    """)) {
                ps.setString(1, username);
                ps.setString(2, passwordEncoder.encode(PASS));
                ps.setString(3, realName);
                ps.setString(4, userType);
                ps.setString(5, status);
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

    private void insertCourseMember(long courseId, long userId, String role, String status) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                     VALUES (?, ?, ?, ?, 'TEACHER_ADD')
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.setString(3, role);
            ps.setString(4, status);
            ps.executeUpdate();
        }
    }

    private int countKnowledgeRows(long courseId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM knowledge_point WHERE course_id = ? AND deleted = FALSE")) {
            ps.setLong(1, courseId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private String queryNodeSnapshot(long id) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT difficulty, estimated_minutes, is_key_point, status FROM knowledge_point WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString(1) + ":" + rs.getInt(2) + ":" + rs.getBoolean(3) + ":" + rs.getString(4);
            }
        }
    }

    private int countAuditEvents(String eventType) throws Exception {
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

    private String queryLatestAuditDetail(String eventType) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT detail::text FROM sys_audit_log WHERE event_type = ? ORDER BY id DESC LIMIT 1")) {
            ps.setString(1, eventType);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    private void installFailingAuditTrigger() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.execute("""
                    CREATE OR REPLACE FUNCTION fail_kp_import_audit() RETURNS trigger AS $$
                    BEGIN
                        IF NEW.event_type = 'COURSE_KNOWLEDGE_IMPORTED' THEN
                            RAISE EXCEPTION 'simulated audit failure';
                        END IF;
                        RETURN NEW;
                    END;
                    $$ LANGUAGE plpgsql;
                    """);
            stmt.execute("""
                    CREATE TRIGGER trg_fail_kp_import_audit
                    BEFORE INSERT ON sys_audit_log
                    FOR EACH ROW EXECUTE FUNCTION fail_kp_import_audit();
                    """);
        }
    }

    private void dropFailingAuditTrigger() throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TRIGGER IF EXISTS trg_fail_kp_import_audit ON sys_audit_log");
            stmt.execute("DROP FUNCTION IF EXISTS fail_kp_import_audit()");
        }
    }

    private String url(String path) {
        return "http://127.0.0.1:" + port + path;
    }

    private static String envOrDefault(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val;
    }

    private static String replaceDatabase(String jdbcUrl, String dbName) {
        int lastSlash = jdbcUrl.lastIndexOf('/');
        int q = jdbcUrl.indexOf('?', lastSlash);
        String prefix = jdbcUrl.substring(0, lastSlash + 1);
        String suffix = q >= 0 ? jdbcUrl.substring(q) : "";
        return prefix + dbName + suffix;
    }
}
