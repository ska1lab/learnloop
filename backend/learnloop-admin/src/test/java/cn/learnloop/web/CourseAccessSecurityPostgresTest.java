package cn.learnloop.web;

import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RedissonClient;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.1 双重权限隔离、小连接池无死锁、审计失败回滚与依赖故障 503 集成测试（覆盖 G02、G07）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(CourseAccessSecurityPostgresTest.FaultInjectionConfig.class)
class CourseAccessSecurityPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m2_sec_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m2sec:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String PASS = "SecPass-2026!";

    private static final AtomicBoolean FAIL_COURSE_AUDIT = new AtomicBoolean(false);
    private static final AtomicBoolean FAIL_COURSE_DB = new AtomicBoolean(false);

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

    @TestConfiguration
    static class FaultInjectionConfig {
        @Bean
        static BeanPostProcessor courseFaultPostProcessor() {
            return new CourseFaultPostProcessor();
        }
    }

    static class CourseFaultPostProcessor implements BeanPostProcessor, Ordered {
        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            if (bean instanceof AuditLogService && bean instanceof Advised advised) {
                advised.addAdvice(0, (MethodInterceptor) invocation -> {
                    Object[] args = invocation.getArguments();
                    if ("recordInCurrentTx".equals(invocation.getMethod().getName())
                            && FAIL_COURSE_AUDIT.get()
                            && args.length > 0
                            && args[0] instanceof AuditEventType eventType
                            && eventType.name().startsWith("COURSE_")) {
                        throw new RuntimeException("Simulated course audit failure");
                    }
                    return invocation.proceed();
                });
                return bean;
            }
            if (bean instanceof CourseMapper) {
                ProxyFactory pf = new ProxyFactory(bean);
                pf.addAdvice((MethodInterceptor) invocation -> {
                    String name = invocation.getMethod().getName();
                    if (FAIL_COURSE_DB.get()
                            && ("selectActiveById".equals(name) || "selectActiveByIdForUpdate".equals(name))) {
                        throw new QueryTimeoutException("Simulated PG timeout in CourseAccessService");
                    }
                    return invocation.proceed();
                });
                return pf.getProxy();
            }
            return bean;
        }

        @Override
        public int getOrder() {
            return Ordered.LOWEST_PRECEDENCE;
        }
    }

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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
        registry.add("spring.datasource.hikari.connection-timeout", () -> "3000");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
    }

    @BeforeEach
    void resetFlags() {
        FAIL_COURSE_AUDIT.set(false);
        FAIL_COURSE_DB.set(false);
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
    void g02CrossCourseCollaboratorAdminAndDualRoleBoundaries() throws Exception {
        long t1Id = seedUser("sec_t1", "教师一", "teacher", "teacher");
        long t2Id = seedUser("sec_t2", "教师二", "teacher", "teacher");
        long collabId = seedUser("sec_collab", "协作老师", "teacher", "teacher");
        long dualId = seedUser("sec_dual", "兼任教师", "teacher", "teacher", "admin");
        seedUser("sec_admin", "独立管理", "admin", "admin");
        // 即使错误给独立管理员授予了课程权限，也必须被 user_type 校验拦截
        grantPermissionToRole("admin", "course:course:query");
        grantPermissionToRole("admin", "course:course:create");
        grantPermissionToRole("admin", "course:course:list");

        String t1Token = webLogin("sec_t1");
        String t2Token = webLogin("sec_t2");
        String collabToken = webLogin("sec_collab");
        String dualToken = webLogin("sec_dual");
        String adminToken = webLogin("sec_admin");

        long c1Id = createCourse(t1Token, "安全课程一", "S1");
        long c2Id = createCourse(t2Token, "安全课程二", "S2");
        long cDualId = createCourse(dualToken, "兼任自建课", "D1");
        insertCourseMember(c1Id, collabId, "TEACHER", "ACTIVE", "TEACHER_ADD");

        // 1) 非成员教师访问 C2 -> 403 + COURSE_ACCESS_DENIED，会话仍有效
        assertEquals(403, getReq("/api/web/courses/" + c2Id, t1Token).statusCode());
        assertTrue(countAccessDenied(t1Id, c2Id) >= 1);
        assertEquals(200, getReq("/api/web/auth/me", t1Token).statusCode());

        // 2) 协作教师可读 C1，但不可编辑/开启/归档/恢复/删除 -> 403 + COURSE_ACCESS_DENIED
        expectCode(getReq("/api/web/courses/" + c1Id, collabToken), 0);
        int deniedBefore = countAccessDenied(collabId, c1Id);
        assertEquals(403, patchJson("/api/web/courses/" + c1Id, collabToken, "{\"version\":1,\"objective\":\"篡改\"}").statusCode());
        assertEquals(403, postJson("/api/web/courses/" + c1Id + "/open", collabToken, "{\"version\":1}").statusCode());
        assertEquals(403, postJson("/api/web/courses/" + c1Id + "/archive", collabToken, "{\"version\":1}").statusCode());
        assertEquals(403, postJson("/api/web/courses/" + c1Id + "/restore", collabToken, "{\"version\":1}").statusCode());
        assertEquals(403, deleteReq("/api/web/courses/" + c1Id + "?version=1", collabToken).statusCode());
        assertEquals(deniedBefore + 5, countAccessDenied(collabId, c1Id));

        // 3) 独立管理员即使意外获得权限仍被拦截 403
        assertEquals(403, getReq("/api/web/courses/" + c1Id, adminToken).statusCode());
        assertEquals(403, postJson("/api/web/courses", adminToken,
                "{\"name\":\"越权课\",\"className\":\"X1\",\"academicYear\":2026,\"term\":\"FIRST\"}").statusCode());
        assertEquals(403, getReq("/api/web/courses?pageNo=1&pageSize=10", adminToken).statusCode());

        // 4) 列表与总数不泄露他人课程
        JsonNode t1List = expectCode(getReq("/api/web/courses?pageNo=1&pageSize=10", t1Token), 0).path("data");
        assertEquals(1, t1List.path("total").asInt());
        assertEquals(String.valueOf(c1Id), t1List.path("list").get(0).path("id").asString());

        // 5) 兼任管理员的教师可管理本人课程，但 /api/web/system/audit-logs 仍不返回 COURSE_* 事件
        expectCode(getReq("/api/web/courses/" + cDualId, dualToken), 0);
        JsonNode auditPage = expectCode(getReq("/api/web/system/audit-logs?pageNo=1&pageSize=50", dualToken), 0).path("data");
        for (JsonNode item : auditPage.path("list")) {
            assertFalse(item.path("eventType").asString().startsWith("COURSE_"),
                    "Dual-role teacher audit list must not expose course events: " + item);
        }
        assertEquals(1, countCourseAudit(cDualId, "COURSE_CREATED"));
        assertTrue(dualId > 0);
    }

    @Test
    void g07AuditFailureRollsBackLifecycleAndTinyPoolNeverDeadlocksOnConcurrent403() throws Exception {
        long ownerId = seedUser("sec_rb_owner", "回滚老师", "teacher", "teacher");
        long attackerId = seedUser("sec_rb_atk", "越权老师", "teacher", "teacher");
        String ownerToken = webLogin("sec_rb_owner");
        String attackerToken = webLogin("sec_rb_atk");

        // 1) 创建课程时审计失败 -> 全量回滚（无 course / course_member / course_member_event 残留）
        FAIL_COURSE_AUDIT.set(true);
        HttpResponse<String> failCreate = postJson("/api/web/courses", ownerToken,
                "{\"name\":\"回滚测试课\",\"className\":\"R1\",\"academicYear\":2026,\"term\":\"FIRST\"}");
        assertFalse(failCreate.statusCode() == 200 && failCreate.body().contains("\"code\":0"), failCreate.body());
        assertEquals(0, countCoursesByName("回滚测试课"));
        assertEquals(0, countMembersByUser(ownerId));

        // 恢复审计正常创建
        FAIL_COURSE_AUDIT.set(false);
        long cId = createCourse(ownerToken, "回滚测试课", "R1");

        // 2) 开启课程时审计失败 -> 状态仍为 PREPARING，版本仍为 1
        FAIL_COURSE_AUDIT.set(true);
        HttpResponse<String> failOpen = postJson("/api/web/courses/" + cId + "/open", ownerToken, "{\"version\":1}");
        assertFalse(failOpen.statusCode() == 200 && failOpen.body().contains("\"code\":0"), failOpen.body());
        FAIL_COURSE_AUDIT.set(false);
        assertEquals("PREPARING", queryCourseStatus(cId));
        assertEquals(1, queryCourseVersion(cId));

        // 3) 正常开启后，归档时审计失败 -> 状态仍为 ONGOING，版本仍为 2
        expectCode(postJson("/api/web/courses/" + cId + "/open", ownerToken, "{\"version\":1}"), 0);
        FAIL_COURSE_AUDIT.set(true);
        HttpResponse<String> failArchive = postJson("/api/web/courses/" + cId + "/archive", ownerToken, "{\"version\":2}");
        assertFalse(failArchive.statusCode() == 200 && failArchive.body().contains("\"code\":0"), failArchive.body());
        FAIL_COURSE_AUDIT.set(false);
        assertEquals("ONGOING", queryCourseStatus(cId));
        assertEquals(2, queryCourseVersion(cId));

        // 4) hikari.maximum-pool-size=2 下并发 6 个写接口 403 -> 无连接池死锁，且均记录 COURSE_ACCESS_DENIED
        int concurrency = 6;
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        List<HttpResponse<String>> responses = new ArrayList<>();
        long startNanos = System.nanoTime();
        try {
            CyclicBarrier barrier = new CyclicBarrier(concurrency);
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (int i = 0; i < concurrency; i++) {
                futures.add(pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return patchJson("/api/web/courses/" + cId, attackerToken, "{\"version\":2,\"objective\":\"并发越权\"}");
                }));
            }
            for (Future<HttpResponse<String>> f : futures) {
                responses.add(f.get(10, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        assertTrue(elapsedMs < 5000, "Concurrent 403 took too long (possible REQUIRES_NEW deadlock): " + elapsedMs + "ms");
        for (HttpResponse<String> resp : responses) {
            assertEquals(403, resp.statusCode(), resp.body());
        }
        assertEquals(concurrency, countAccessDenied(attackerId, cId));
    }

    @Test
    void dataAccessFailureReturns503FailClosed() throws Exception {
        seedUser("sec_503", "故障老师", "teacher", "teacher");
        String token = webLogin("sec_503");
        long cId = createCourse(token, "故障演练课", "F1");

        FAIL_COURSE_DB.set(true);
        try {
            HttpResponse<String> getResp = getReq("/api/web/courses/" + cId, token);
            assertEquals(503, getResp.statusCode(), getResp.body());
            assertTrue(getResp.body().contains("\"code\":503"), getResp.body());

            HttpResponse<String> patchResp = patchJson("/api/web/courses/" + cId, token, "{\"version\":1,\"objective\":\"x\"}");
            assertEquals(503, patchResp.statusCode(), patchResp.body());
            assertTrue(patchResp.body().contains("\"code\":503"), patchResp.body());
        } finally {
            FAIL_COURSE_DB.set(false);
        }
    }

    // ========== helpers ==========

    private long createCourse(String token, String name, String className) throws Exception {
        JsonNode data = expectCode(postJson("/api/web/courses", token,
                "{\"name\":\"" + name + "\",\"className\":\"" + className + "\",\"academicYear\":2026,\"term\":\"FIRST\"}"), 0).path("data");
        return Long.parseLong(data.path("id").asString());
    }

    private JsonNode expectCode(HttpResponse<String> resp, int expectedCode) {
        assertEquals(200, resp.statusCode(), "Expected HTTP 200, got " + resp.statusCode() + ": " + resp.body());
        JsonNode node = objectMapper.readTree(resp.body());
        assertEquals(expectedCode, node.path("code").asInt(), resp.body());
        return node;
    }

    private HttpResponse<String> getReq(String path, String token) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> deleteReq(String path, String token) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .DELETE()
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postJson(String path, String token, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> patchJson(String path, String token, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private String webLogin(String username) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/web/auth/login"))
                .header("Origin", WEB_ORIGIN)
                .header("X-LearnLoop-Request", "1")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        return expectCode(resp, 0).path("data").path("accessToken").asString();
    }

    private long seedUser(String username, String realName, String userType, String... roleCodes) throws Exception {
        String hash = passwordEncoder.encode(PASS);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password, credential_version, creator, updater, deleted) "
                            + "VALUES (?, ?, ?, ?, 'ENABLED', FALSE, 1, 'test', 'test', FALSE) RETURNING id")) {
                ps.setString(1, username);
                ps.setString(2, hash);
                ps.setString(3, realName);
                ps.setString(4, userType);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    userId = rs.getLong(1);
                }
            }
            for (String roleCode : roleCodes) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO sys_user_role (user_id, role_id) SELECT ?, id FROM sys_role WHERE role_code = ?")) {
                    ps.setLong(1, userId);
                    ps.setString(2, roleCode);
                    ps.executeUpdate();
                }
            }
            return userId;
        }
    }

    private void grantPermissionToRole(String roleCode, String permCode) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO sys_role_permission (role_id, permission_id) "
                             + "SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.permission_code = ? "
                             + "WHERE r.role_code = ? ON CONFLICT DO NOTHING")) {
            ps.setString(1, permCode);
            ps.setString(2, roleCode);
            ps.executeUpdate();
        }
    }

    private void insertCourseMember(long courseId, long userId, String role, String status, String joinSource) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO course_member (course_id, user_id, member_role, member_status, joined_at, join_source) "
                             + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.setString(3, role);
            ps.setString(4, status);
            ps.setTimestamp(5, Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC)));
            ps.setString(6, joinSource);
            ps.executeUpdate();
        }
    }

    private int countAccessDenied(long actorUserId, long courseId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_ACCESS_DENIED' AND actor_user_id = ? AND detail ->> 'courseId' = ?")) {
            ps.setLong(1, actorUserId);
            ps.setString(2, String.valueOf(courseId));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int countCourseAudit(long courseId, String eventType) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = ? AND detail ->> 'courseId' = ?")) {
            ps.setString(1, eventType);
            ps.setString(2, String.valueOf(courseId));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int countCoursesByName(String name) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM course WHERE name = ?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int countMembersByUser(long userId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM course_member WHERE user_id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private String queryCourseStatus(long courseId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT status FROM course WHERE id = ?")) {
            ps.setLong(1, courseId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    private int queryCourseVersion(long courseId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT version FROM course WHERE id = ?")) {
            ps.setLong(1, courseId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static String envOrDefault(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val;
    }

    private static String replaceDatabase(String jdbcUrl, String dbName) {
        int lastSlash = jdbcUrl.lastIndexOf('/');
        int queryIdx = jdbcUrl.indexOf('?', lastSlash);
        if (queryIdx > 0) {
            return jdbcUrl.substring(0, lastSlash + 1) + dbName + jdbcUrl.substring(queryIdx);
        }
        return jdbcUrl.substring(0, lastSlash + 1) + dbName;
    }
}
