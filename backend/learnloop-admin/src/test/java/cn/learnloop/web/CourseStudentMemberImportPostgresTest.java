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
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.1 T03 学生成员导入 5 MiB/1000 行真实 HTTP 上传边界与 M1 2 MiB 回归集成测试（覆盖 B05–B06、G08）。
 * <p>并行阶段仅编译，不执行；主会话串行接入 WebCourseMemberController 后配合 DB_PASSWORD 运行。</p>
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourseStudentMemberImportPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m2_stuimp_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m2stuimp:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "StuImpPass-2026!";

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
    void g08RealHttpImportSupports5MiBAnd1000RowsWhileKeepingM1TwoMiBLimit() throws Exception {
        seedUser("imp_teacher", "导入老师", "teacher", "ENABLED", "teacher");
        seedUser("imp_admin", "导入管理", "admin", "ENABLED", "admin");
        long s1 = seedUser("001001", "前导零学生", "student", "ENABLED", "student");
        seedUser("001002", "禁用学生", "student", "DISABLED", "student");
        long sRemoved = seedUser("001003", "已移除学生", "student", "ENABLED", "student");

        String teacherToken = loginWeb("imp_teacher");
        String adminToken = loginWeb("imp_admin");
        long courseId = createCourse(teacherToken, "数据库原理", "软件1班");

        // Pre-seed one REMOVED student to verify import skips and never auto-restores
        insertCourseMember(courseId, sRemoved, "STUDENT", "REMOVED");

        // 1) Template download returns valid xlsx
        HttpResponse<byte[]> tplResp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/members/import-template")))
                .header("Authorization", "Bearer " + teacherToken)
                .GET()
                .build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, tplResp.statusCode());
        assertTrue(tplResp.body().length > 0);

        // 2) Mixed import preserves leading zeros and classifies duplicate / already-active / removed / disabled / missing
        byte[] mixed = buildWorkbook(List.of(
                new String[]{"001001", "前导零学生"},
                new String[]{"001001", "前导零学生"},
                new String[]{"001003", "已移除学生"},
                new String[]{"001002", "禁用学生"},
                new String[]{"009999", "不存在"}
        ));
        JsonNode mixedRes = uploadFile("/api/web/courses/" + courseId + "/members/import", teacherToken, "students.xlsx", mixed);
        assertEquals(0, mixedRes.get("code").asInt());
        JsonNode data = mixedRes.get("data");
        assertEquals(5, data.get("total").asInt());
        assertEquals(1, data.get("successCount").asInt());
        assertEquals(2, data.get("skippedCount").asInt());
        assertEquals(2, data.get("failedCount").asInt());
        assertTrue(data.get("rows").toString().contains("DUPLICATE_IN_FILE"));
        assertTrue(data.get("rows").toString().contains("PREVIOUSLY_REMOVED"));

        // Re-import verifies ALREADY_ACTIVE and idempotency (zero duplicate member rows)
        JsonNode reimportRes = uploadFile("/api/web/courses/" + courseId + "/members/import", teacherToken, "reimport.xlsx",
                buildWorkbook(List.<String[]>of(new String[]{"001001", "前导零学生"})));
        assertEquals(0, reimportRes.get("code").asInt());
        assertEquals(1, reimportRes.get("data").get("skippedCount").asInt());
        assertTrue(reimportRes.get("data").get("rows").toString().contains("ALREADY_ACTIVE"));
        assertEquals("ACTIVE", queryMemberStatus(courseId, s1));
        assertEquals("REMOVED", queryMemberStatus(courseId, sRemoved));

        // 3) Valid upload between 2 MiB and 5 MiB succeeds over real HTTP (proving raised 6MB/8MB servlet cap)
        byte[] validBetween2And5MiB = padWorkbookToAtLeastBytes(
                buildWorkbook(List.<String[]>of(new String[]{"001001", "前导零学生"})),
                2 * 1024 * 1024 + 512 * 1024
        );
        assertTrue(validBetween2And5MiB.length > 2 * 1024 * 1024);
        assertTrue(validBetween2And5MiB.length <= 5 * 1024 * 1024);
        JsonNode midSizeRes = uploadFile("/api/web/courses/" + courseId + "/members/import",
                teacherToken, "midsize.xlsx", validBetween2And5MiB);
        assertEquals(0, midSizeRes.get("code").asInt());
        assertEquals(1, midSizeRes.get("data").get("total").asInt());

        // 4) Exact 1000 rows accepted; 1001 rows rejected with 200801
        List<String[]> rows1000 = new java.util.ArrayList<>(1000);
        for (int i = 1; i <= 1000; i++) {
            rows1000.add(new String[]{String.format("%06d", i), "S" + i});
        }
        JsonNode exact1000Res = uploadFile("/api/web/courses/" + courseId + "/members/import",
                teacherToken, "exact1000.xlsx", buildWorkbook(rows1000));
        assertEquals(0, exact1000Res.get("code").asInt());
        assertEquals(1000, exact1000Res.get("data").get("total").asInt());

        List<String[]> rows1001 = new java.util.ArrayList<>(rows1000);
        rows1001.add(new String[]{"001001", "溢出学生"});
        JsonNode overRowsRes = uploadFile("/api/web/courses/" + courseId + "/members/import",
                teacherToken, "over1000.xlsx", buildWorkbook(rows1001));
        assertEquals(200801, overRowsRes.get("code").asInt());

        // 5) > 5 MiB (service layer) and > 6 MiB (Servlet MaxUploadSizeExceededException) both return 200801
        byte[] over5MiB = new byte[5 * 1024 * 1024 + 4096];
        JsonNode over5Res = uploadFile("/api/web/courses/" + courseId + "/members/import",
                teacherToken, "over5m.xlsx", over5MiB);
        assertEquals(200801, over5Res.get("code").asInt());

        byte[] over6MiB = new byte[6 * 1024 * 1024 + 65536];
        JsonNode over6Res = uploadFile("/api/web/courses/" + courseId + "/members/import",
                teacherToken, "over6m.xlsx", over6MiB);
        assertEquals(200801, over6Res.get("code").asInt());

        // 6) M1 regression: 2.1 MiB rejected by M1 user import & avatar endpoints
        byte[] over2MiB = new byte[2 * 1024 * 1024 + 65536];
        JsonNode m1ImportRes = uploadFile("/api/web/system/users/import", adminToken, "users.xlsx", over2MiB);
        assertEquals(400, m1ImportRes.get("code").asInt());
        assertTrue(m1ImportRes.get("msg").asString().contains("2 MB"));

        JsonNode m1AvatarRes = uploadFile("/api/web/profile/avatar", teacherToken, "avatar.png", over2MiB);
        assertEquals(400, m1AvatarRes.get("code").asInt());
        assertTrue(m1AvatarRes.get("msg").asString().contains("2 MB"));

        String mobileStudentToken = loginMobile("001001");
        JsonNode m1MobileAvatarRes = uploadFile("/api/mobile/profile/avatar", mobileStudentToken, "avatar.png", over2MiB);
        assertEquals(400, m1MobileAvatarRes.get("code").asInt());
        assertTrue(m1MobileAvatarRes.get("msg").asString().contains("2 MB"));
    }

    @Test
    void b05b08b09SingleAddRenameRestoreAndDisabledRemovalViaRealHttp() throws Exception {
        seedUser("stu_http_t", "成员老师", "teacher", "ENABLED", "teacher");
        long sLead = seedUser("005001", "前导零甲", "student", "ENABLED", "student");
        long sDisKeep = seedUser("005002", "禁用保留", "student", "ENABLED", "student");
        long sDisRem = seedUser("005003", "禁用移除", "student", "ENABLED", "student");

        String teacherToken = loginWeb("stu_http_t");
        long courseId = createCourse(teacherToken, "操作系统", "计科2班");
        openCourse(teacherToken, courseId, 1);

        // B05: exact lookup + single add with leading zero
        JsonNode lookupRes = postJson("/api/web/courses/" + courseId + "/members/lookup", teacherToken,
                "{\"username\":\"005001\",\"memberRole\":\"STUDENT\"}");
        assertEquals(0, lookupRes.get("code").asInt());
        assertEquals("005001", lookupRes.get("data").get("username").asString());
        assertEquals(String.valueOf(sLead), lookupRes.get("data").get("userId").asString());

        JsonNode addRes = postJson("/api/web/courses/" + courseId + "/members", teacherToken,
                "{\"userId\":\"" + sLead + "\",\"username\":\"005001\",\"memberRole\":\"STUDENT\",\"confirmRestore\":false}");
        assertEquals(0, addRes.get("code").asInt());

        // Rename username & class -> internal user_id preserves ACTIVE membership
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("UPDATE sys_user SET username = '005001X' WHERE id = ?")) {
            ps.setLong(1, sLead);
            ps.executeUpdate();
        }
        JsonNode listAfterRename = getJson("/api/web/courses/" + courseId + "/members?memberRole=STUDENT&pageNo=1&pageSize=20", teacherToken);
        assertEquals(0, listAfterRename.get("code").asInt());
        assertEquals(1, listAfterRename.get("data").get("total").asInt());
        assertEquals("005001X", listAfterRename.get("data").get("list").get(0).get("username").asString());

        // B08: remove student -> confirmRestore=false rejected 200102 -> confirmRestore=true restores
        HttpResponse<String> delResp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/members/" + sLead)))
                .header("Authorization", "Bearer " + teacherToken)
                .DELETE()
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(delResp.body()).get("code").asInt());
        assertEquals("REMOVED", queryMemberStatus(courseId, sLead));

        JsonNode restoreRejected = postJson("/api/web/courses/" + courseId + "/members", teacherToken,
                "{\"userId\":\"" + sLead + "\",\"username\":\"005001X\",\"memberRole\":\"STUDENT\",\"confirmRestore\":false}");
        assertEquals(200102, restoreRejected.get("code").asInt());

        JsonNode restoreOk = postJson("/api/web/courses/" + courseId + "/members", teacherToken,
                "{\"userId\":\"" + sLead + "\",\"username\":\"005001X\",\"memberRole\":\"STUDENT\",\"confirmRestore\":true}");
        assertEquals(0, restoreOk.get("code").asInt());
        assertEquals("ACTIVE", queryMemberStatus(courseId, sLead));

        // B09: disable two enrolled students, remove one while disabled, re-enable both -> only non-removed retains access
        insertCourseMember(courseId, sDisKeep, "STUDENT", "ACTIVE");
        insertCourseMember(courseId, sDisRem, "STUDENT", "ACTIVE");
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("UPDATE sys_user SET status = 'DISABLED' WHERE id IN (?, ?)")) {
            ps.setLong(1, sDisKeep);
            ps.setLong(2, sDisRem);
            ps.executeUpdate();
        }
        HttpResponse<String> delDisabledResp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/members/" + sDisRem)))
                .header("Authorization", "Bearer " + teacherToken)
                .DELETE()
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(delDisabledResp.body()).get("code").asInt());

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("UPDATE sys_user SET status = 'ENABLED' WHERE id IN (?, ?)")) {
            ps.setLong(1, sDisKeep);
            ps.setLong(2, sDisRem);
            ps.executeUpdate();
        }
        String keepToken = loginMobile("005002");
        String remToken = loginMobile("005003");
        HttpResponse<String> keepDetail = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/mobile/courses/" + courseId)))
                .header("Authorization", "Bearer " + keepToken)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, keepDetail.statusCode());
        HttpResponse<String> remDetail = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/mobile/courses/" + courseId)))
                .header("Authorization", "Bearer " + remToken)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(403, remDetail.statusCode());

        // Member events endpoint returns clean business history (no IP/sessionId)
        JsonNode eventsRes = getJson("/api/web/courses/" + courseId + "/member-events?pageNo=1&pageSize=20", teacherToken);
        assertEquals(0, eventsRes.get("code").asInt());
        assertTrue(eventsRes.get("data").get("total").asInt() >= 3);
        String eventsJson = eventsRes.get("data").toString();
        assertTrue(eventsJson.contains("STUDENT_RESTORED"));
        assertTrue(!eventsJson.contains("ipAddress"));
        assertTrue(!eventsJson.contains("sessionId"));

        // B01 combined (#72 + #73): owner adds collaborator via unified endpoint; collaborator manages students but cannot remove owner
        long collabId = seedUser("stu_http_collab", "协作老师", "teacher", "ENABLED", "teacher");
        long sCollab = seedUser("005009", "协作管学生", "student", "ENABLED", "student");
        JsonNode addCollab = postJson("/api/web/courses/" + courseId + "/members", teacherToken,
                "{\"userId\":\"" + collabId + "\",\"username\":\"stu_http_collab\",\"memberRole\":\"TEACHER\"}");
        assertEquals(0, addCollab.get("code").asInt());

        String collabToken = loginWeb("stu_http_collab");
        JsonNode collabAddStu = postJson("/api/web/courses/" + courseId + "/members", collabToken,
                "{\"userId\":\"" + sCollab + "\",\"username\":\"005009\",\"memberRole\":\"STUDENT\",\"confirmRestore\":false}");
        assertEquals(0, collabAddStu.get("code").asInt());

        HttpResponse<String> collabRemoveStu = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/members/" + sCollab)))
                .header("Authorization", "Bearer " + collabToken)
                .DELETE().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(0, objectMapper.readTree(collabRemoveStu.body()).get("code").asInt());

        // Collaborator trying to remove owner via unified DELETE must be 403
        long ownerId = Long.parseLong(getJson("/api/web/courses/" + courseId, teacherToken).get("data").get("owner").get("userId").asString());
        HttpResponse<String> collabRemoveOwner = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses/" + courseId + "/members/" + ownerId)))
                .header("Authorization", "Bearer " + collabToken)
                .DELETE().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(403, collabRemoveOwner.statusCode());
    }

    private void openCourse(String token, long courseId, int version) throws Exception {
        JsonNode node = postJson("/api/web/courses/" + courseId + "/open", token, "{\"version\":" + version + "}");
        assertEquals(0, node.get("code").asInt());
    }

    private JsonNode getJson(String path, String token) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url(path)))
                .header("Authorization", "Bearer " + token)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        return objectMapper.readTree(resp.body());
    }

    private JsonNode postJson(String path, String token, String json) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url(path)))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build(), HttpResponse.BodyHandlers.ofString());
        return objectMapper.readTree(resp.body());
    }

    private String loginMobile(String username) throws Exception {
        String json = """
                {"username":"%s","password":"%s"}
                """.formatted(username, PASS);
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/mobile/auth/login")))
                .header("Origin", "http://localhost:9000")
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode node = objectMapper.readTree(resp.body());
        assertEquals(0, node.get("code").asInt());
        return node.get("data").get("accessToken").asString();
    }

    private void insertCourseMember(long courseId, long userId, String role, String status) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                     VALUES (?, ?, ?, ?, 'STUDENT_SINGLE_ADD')
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.setString(3, role);
            ps.setString(4, status);
            ps.executeUpdate();
        }
    }

    private String queryMemberStatus(long courseId, long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT member_status FROM course_member WHERE course_id = ? AND user_id = ?")) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static byte[] padWorkbookToAtLeastBytes(byte[] baseXlsx, int targetMinBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var zin = org.apache.commons.compress.archivers.zip.ZipFile.builder().setByteArray(baseXlsx).get();
             var zout = new org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream(out)) {
            var entries = zin.getEntries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                var copy = new org.apache.commons.compress.archivers.zip.ZipArchiveEntry(entry.getName());
                zout.putArchiveEntry(copy);
                try (var is = zin.getInputStream(entry)) {
                    is.transferTo(zout);
                }
                zout.closeArchiveEntry();
            }
            int deficit = Math.max(1024, targetMinBytes - out.size() + 4096);
            var padEntry = new org.apache.commons.compress.archivers.zip.ZipArchiveEntry("docProps/padding.xml");
            padEntry.setMethod(java.util.zip.ZipEntry.STORED);
            byte[] padBytes = ("<pad>" + "A".repeat(deficit) + "</pad>").getBytes(StandardCharsets.UTF_8);
            padEntry.setSize(padBytes.length);
            var crc = new java.util.zip.CRC32();
            crc.update(padBytes);
            padEntry.setCrc(crc.getValue());
            zout.putArchiveEntry(padEntry);
            zout.write(padBytes);
            zout.closeArchiveEntry();
        }
        return out.toByteArray();
    }

    private JsonNode uploadFile(String path, String token, String filename, byte[] content) throws Exception {
        String boundary = "----LearnLoopBoundary" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n").getBytes(StandardCharsets.UTF_8));
        body.write("Content-Type: application/octet-stream\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url(path)))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build(), HttpResponse.BodyHandlers.ofString());
        return objectMapper.readTree(resp.body());
    }

    private long createCourse(String token, String name, String className) throws Exception {
        String json = """
                {"name":"%s","className":"%s","academicYear":2026,"term":"FIRST"}
                """.formatted(name, className);
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/courses")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode node = objectMapper.readTree(resp.body());
        assertEquals(0, node.get("code").asInt());
        return Long.parseLong(node.get("data").get("id").asString());
    }

    private String loginWeb(String username) throws Exception {
        String json = """
                {"username":"%s","password":"%s"}
                """.formatted(username, PASS);
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                .uri(URI.create(url("/api/web/auth/login")))
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode node = objectMapper.readTree(resp.body());
        assertEquals(0, node.get("code").asInt());
        return node.get("data").get("accessToken").asString();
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

    private static byte[] buildWorkbook(List<String[]> data) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Workbook book = new Workbook(out, "LearnLoop", "1.0")) {
            var sheet = book.newWorksheet("学生入课");
            sheet.value(0, 0, "学号");
            sheet.value(0, 1, "姓名");
            for (int i = 0; i < data.size(); i++) {
                sheet.value(i + 1, 0, data.get(i)[0]);
                sheet.value(i + 1, 1, data.get(i)[1]);
            }
        }
        return out.toByteArray();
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
        int queryIdx = jdbcUrl.indexOf('?', lastSlash);
        String suffix = queryIdx >= 0 ? jdbcUrl.substring(queryIdx) : "";
        return jdbcUrl.substring(0, lastSlash + 1) + dbName + suffix;
    }
}
