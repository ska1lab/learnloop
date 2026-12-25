package cn.learnloop.web;

import cn.learnloop.system.course.service.bootstrap.CourseDemoDataBootstrapService;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.bootstrap.DemoDataBootstrapService;
import cn.learnloop.system.system.service.bootstrap.DemoDataProperties;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RedissonClient;
import org.springframework.aop.framework.Advised;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.1 T04 课程邀请码端到端集成测试（覆盖 A04、B07–B08、G06–G07、G10）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(CourseInvitationPostgresTest.TestSupportConfig.class)
class CourseInvitationPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m2_inv_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m2inv:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "Aa1!" + UUID.randomUUID();

    private static final AtomicReference<Instant> CURRENT_INSTANT =
            new AtomicReference<>(Instant.parse("2026-09-10T08:00:00Z"));
    private static final AtomicBoolean SIMULATE_REDIS_DOWN = new AtomicBoolean(false);
    private static final AtomicBoolean FAIL_INVITATION_AUDIT = new AtomicBoolean(false);
    private static final AtomicBoolean FAIL_INVITATION_OUTBOX = new AtomicBoolean(false);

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
    private AuditLogService auditLogService;

    @Autowired
    private DemoDataProperties demoDataProperties;

    @Autowired
    private DemoDataBootstrapService demoDataBootstrapService;

    @Autowired
    private CourseDemoDataBootstrapService courseDemoDataBootstrapService;

    private final HttpClient http = HttpClient.newHttpClient();

    @TestConfiguration
    static class TestSupportConfig {

        @Bean
        @Primary
        Clock mutableUtcClock() {
            return new MutableClock(CURRENT_INSTANT, ZoneOffset.UTC);
        }

        @Bean
        static BeanPostProcessor invitationFaultPostProcessor() {
            return new InvitationFaultPostProcessor();
        }
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> ref;
        private final ZoneId zone;

        MutableClock(AtomicReference<Instant> ref, ZoneId zone) {
            this.ref = ref;
            this.zone = zone;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(ref, zone);
        }

        @Override
        public Instant instant() {
            return ref.get();
        }
    }

    static class InvitationFaultPostProcessor implements BeanPostProcessor, Ordered {
        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
            if (bean instanceof RedissonClient realClient) {
                return Proxy.newProxyInstance(
                        RedissonClient.class.getClassLoader(),
                        new Class<?>[]{RedissonClient.class},
                        (proxy, method, args) -> {
                            if (SIMULATE_REDIS_DOWN.get() && !"shutdown".equals(method.getName())) {
                                throw new RuntimeException("Simulated Redis outage for invitation test");
                            }
                            return method.invoke(realClient, args);
                        }
                );
            }
            if (bean instanceof AuditLogService && bean instanceof Advised advised) {
                advised.addAdvice(0, (MethodInterceptor) invocation -> {
                    String name = invocation.getMethod().getName();
                    Object[] args = invocation.getArguments();
                    if ("recordInCurrentTx".equals(name)
                            && FAIL_INVITATION_AUDIT.get()
                            && args.length > 0
                            && args[0] instanceof AuditEventType type
                            && (type == AuditEventType.COURSE_INVITATION_OPENED
                            || type == AuditEventType.COURSE_STUDENT_JOINED_BY_CODE)) {
                        throw new RuntimeException("Simulated invitation audit failure");
                    }
                    if ("enqueueOutboxInCurrentTx".equals(name)
                            && FAIL_INVITATION_OUTBOX.get()
                            && args.length > 0
                            && args[0] instanceof AuditEventType type
                            && (type == AuditEventType.COURSE_INVITATION_RESET
                            || type == AuditEventType.COURSE_INVITATION_CLOSED)) {
                        throw new RuntimeException("Simulated invitation outbox failure");
                    }
                    return invocation.proceed();
                });
                return bean;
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
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        String secret = UUID.randomUUID().toString();
        registry.add("learnloop.course.invitation.verifier-secret", () -> secret);
    }

    @BeforeEach
    void resetState() {
        CURRENT_INSTANT.set(Instant.parse("2026-09-10T08:00:00Z"));
        SIMULATE_REDIS_DOWN.set(false);
        FAIL_INVITATION_AUDIT.set(false);
        FAIL_INVITATION_OUTBOX.set(false);
        clearInvitationRateLimitKeys();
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
    @ExtendWith(OutputCaptureExtension.class)
    void fullInvitationLifecycleRejoinRemovedBlockExpiryArchiveAndNoLeak(CapturedOutput output) throws Exception {
        seedUser("inv_t1", "张老师", "teacher", "teacher", "ENABLED");
        long t2 = seedUser("inv_t2", "李协教", "teacher", "teacher", "ENABLED");
        long s1 = seedUser("004001", "学生甲", "student", "student", "ENABLED");
        seedUser("004002", "禁用生", "student", "student", "DISABLED");

        String t1Token = login("/api/web/auth/login", WEB_ORIGIN, "inv_t1");
        String t2Token = login("/api/web/auth/login", WEB_ORIGIN, "inv_t2");
        String s1Token = login("/api/mobile/auth/login", MOBILE_ORIGIN, "004001");

        long courseId = createCourse(t1Token, "计算机网络", "网工1班");
        int v = 1;

        // Preparing course cannot open invitation
        HttpResponse<String> prepOpen = sendJson("POST", "/api/web/courses/" + courseId + "/invitation/open",
                t1Token, WEB_ORIGIN, "{}");
        assertEquals(200002, body(prepOpen).path("code").asInt());

        // Open course and add collaborator
        HttpResponse<String> openCourseResp = sendJson("POST", "/api/web/courses/" + courseId + "/open",
                t1Token, WEB_ORIGIN, "{\"version\":" + v + "}");
        assertEquals(0, body(openCourseResp).path("code").asInt());
        sendJson("POST", "/api/web/courses/" + courseId + "/members",
                t1Token, WEB_ORIGIN, "{\"memberRole\":\"TEACHER\",\"userId\":\"" + t2 + "\",\"username\":\"inv_t2\"}");

        // Initially CLOSED with no code
        HttpResponse<String> initGet = sendGet("/api/web/courses/" + courseId + "/invitation", t1Token, WEB_ORIGIN);
        assertEquals("no-store", initGet.headers().firstValue(HttpHeaders.CACHE_CONTROL).orElse(""));
        assertEquals("CLOSED", body(initGet).path("data").path("state").asText());
        assertFalse(body(initGet).path("data").has("code"));

        // Invalid validity rejected
        HttpResponse<String> badTtl = sendJson("POST", "/api/web/courses/" + courseId + "/invitation/open",
                t1Token, WEB_ORIGIN, "{\"validForSeconds\":3600}");
        assertEquals(400, body(badTtl).path("code").asInt());

        // Collaborator opens invitation with default 7 days
        HttpResponse<String> openResp = sendJson("POST", "/api/web/courses/" + courseId + "/invitation/open",
                t2Token, WEB_ORIGIN, "{}");
        assertEquals(200, openResp.statusCode());
        assertEquals("no-store", openResp.headers().firstValue(HttpHeaders.CACHE_CONTROL).orElse(""));
        JsonNode openData = body(openResp).path("data");
        String code1 = openData.path("code").asText();
        String verifier1 = querySingleString("SELECT code_verifier FROM course_invitation WHERE course_id = ?", courseId);
        assertTrue(verifier1.matches("[0-9a-f]{64}"));
        int invVer = openData.path("version").asInt();
        assertEquals(8, code1.length());
        assertEquals("OPEN", openData.path("state").asText());
        assertTrue(openData.path("codeHint").asText().contains("****"));
        assertEquals("2026-09-17T08:00:00Z", openData.path("expiresAt").asText());

        // Query afterwards only shows mask, never plaintext code
        HttpResponse<String> getAfterOpen = sendGet("/api/web/courses/" + courseId + "/invitation", t1Token, WEB_ORIGIN);
        assertEquals("OPEN", body(getAfterOpen).path("data").path("state").asText());
        assertFalse(body(getAfterOpen).path("data").has("code"));
        assertFalse(getAfterOpen.body().contains(code1));

        // Teacher cannot call student preview
        HttpResponse<String> teacherPreview = sendJson("POST", "/api/mobile/course-invitations/preview",
                t1Token, MOBILE_ORIGIN, "{\"code\":\"" + code1 + "\"}");
        assertEquals(403, teacherPreview.statusCode());

        // Student previews using lowercase code -> returns strictly 5 fields, grants NO course access
        assertEquals(400, body(sendJson("POST", "/api/mobile/course-invitations/preview",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code1 + "\",\"courseId\":7,\"unknownFields\":false}"))
                .path("code").asInt());
        HttpResponse<String> previewResp = sendJson("POST", "/api/mobile/course-invitations/preview",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code1.toLowerCase(Locale.ROOT) + "\"}");
        assertEquals(200, previewResp.statusCode());
        assertEquals("no-store", previewResp.headers().firstValue(HttpHeaders.CACHE_CONTROL).orElse(""));
        JsonNode pData = body(previewResp).path("data");
        Set<String> fieldNames = new HashSet<>();
        pData.propertyNames().forEach(fieldNames::add);
        assertEquals(Set.of("courseName", "className", "academicYear", "term", "ownerName"), fieldNames);
        assertEquals("计算机网络", pData.path("courseName").asText());
        assertEquals("网工1班", pData.path("className").asText());

        HttpResponse<String> beforeJoinDetail = sendGet("/api/mobile/courses/" + courseId, s1Token, MOBILE_ORIGIN);
        assertEquals(403, beforeJoinDetail.statusCode());

        // Join succeeds and grants access
        HttpResponse<String> joinResp = sendJson("POST", "/api/mobile/course-invitations/join",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code1.toLowerCase(Locale.ROOT) + "\"}");
        assertEquals(0, body(joinResp).path("code").asInt());
        assertEquals(String.valueOf(courseId), body(joinResp).path("data").path("courseId").asText());
        assertEquals(200, sendGet("/api/mobile/courses/" + courseId, s1Token, MOBILE_ORIGIN).statusCode());

        // Duplicate join returns 200101
        HttpResponse<String> dupJoin = sendJson("POST", "/api/mobile/course-invitations/join",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code1 + "\"}");
        assertEquals(200101, body(dupJoin).path("code").asInt());

        // B08: Self-leave then rejoin with valid code succeeds and records before_status = LEFT
        assertEquals(0, body(sendJson("POST", "/api/mobile/courses/" + courseId + "/leave",
                s1Token, MOBILE_ORIGIN, null)).path("code").asInt());
        assertEquals(403, sendGet("/api/mobile/courses/" + courseId, s1Token, MOBILE_ORIGIN).statusCode());
        HttpResponse<String> rejoinResp = sendJson("POST", "/api/mobile/course-invitations/join",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code1 + "\"}");
        assertEquals(0, body(rejoinResp).path("code").asInt());
        assertEquals(200, sendGet("/api/mobile/courses/" + courseId, s1Token, MOBILE_ORIGIN).statusCode());
        assertEquals("LEFT", querySingleString(
                "SELECT before_status FROM course_member_event WHERE course_id = ? AND user_id = ? ORDER BY id DESC LIMIT 1",
                courseId, s1));

        // B08: Teacher removes student -> code preview and join rejected (200102)
        HttpResponse<String> removeResp = sendDelete(
                "/api/web/courses/" + courseId + "/members/" + s1, t2Token, WEB_ORIGIN);
        assertEquals(0, body(removeResp).path("code").asInt());
        assertEquals(200102, body(sendJson("POST", "/api/mobile/course-invitations/preview",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code1 + "\"}")).path("code").asInt());
        assertEquals(200102, body(sendJson("POST", "/api/mobile/course-invitations/join",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code1 + "\"}")).path("code").asInt());

        // Reset invalidates code1 immediately and issues code2 (24h)
        HttpResponse<String> resetResp = sendJson("POST", "/api/web/courses/" + courseId + "/invitation/reset",
                t1Token, WEB_ORIGIN, "{\"version\":" + invVer + ",\"validForSeconds\":86400}");
        JsonNode resetData = body(resetResp).path("data");
        String code2 = resetData.path("code").asText();
        String verifier2 = querySingleString("SELECT code_verifier FROM course_invitation WHERE course_id = ?", courseId);
        assertTrue(verifier2.matches("[0-9a-f]{64}"));
        invVer = resetData.path("version").asInt();
        assertNotEquals(code1, code2);
        assertEquals("2026-09-11T08:00:00Z", resetData.path("expiresAt").asText());
        assertEquals(200201, body(sendJson("POST", "/api/mobile/course-invitations/preview",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code1 + "\"}")).path("code").asInt());

        // Expiry boundary: at exact expiresAt, code2 is invalid and GET shows EXPIRED
        CURRENT_INSTANT.set(Instant.parse("2026-09-11T08:00:00Z"));
        assertEquals(200201, body(sendJson("POST", "/api/mobile/course-invitations/preview",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code2 + "\"}")).path("code").asInt());
        assertEquals("EXPIRED", body(sendGet("/api/web/courses/" + courseId + "/invitation", t1Token, WEB_ORIGIN))
                .path("data").path("state").asText());

        // Reopen with 30 days (code3), then archive -> immediately CLOSED and code3 invalidated
        HttpResponse<String> reopenResp = sendJson("POST", "/api/web/courses/" + courseId + "/invitation/open",
                t1Token, WEB_ORIGIN, "{\"version\":" + invVer + ",\"validForSeconds\":2592000}");
        JsonNode reopenData = body(reopenResp).path("data");
        String code3 = reopenData.path("code").asText();
        String verifier3 = querySingleString("SELECT code_verifier FROM course_invitation WHERE course_id = ?", courseId);
        assertTrue(verifier3.matches("[0-9a-f]{64}"));
        assertEquals("2026-10-11T08:00:00Z", reopenData.path("expiresAt").asText());

        int courseVer = body(sendGet("/api/web/courses/" + courseId, t1Token, WEB_ORIGIN)).path("data").path("version").asInt();
        FAIL_INVITATION_OUTBOX.set(true);
        try {
            HttpResponse<String> failed = sendJson("POST", "/api/web/courses/" + courseId + "/archive",
                    t1Token, WEB_ORIGIN, "{\"version\":" + courseVer + "}");
            assertNotEquals(0, body(failed).path("code").asInt(), "Archive must roll back if revocation cannot be queued");
        } finally {
            FAIL_INVITATION_OUTBOX.set(false);
        }
        assertEquals("OPEN", body(sendGet("/api/web/courses/" + courseId + "/invitation", t1Token, WEB_ORIGIN))
                .path("data").path("state").asText());
        HttpResponse<String> archiveResp = sendJson("POST", "/api/web/courses/" + courseId + "/archive",
                t1Token, WEB_ORIGIN, "{\"version\":" + courseVer + "}");
        assertEquals(0, body(archiveResp).path("code").asInt());
        assertEquals("CLOSED", body(sendGet("/api/web/courses/" + courseId + "/invitation", t1Token, WEB_ORIGIN))
                .path("data").path("state").asText());
        assertEquals(200201, body(sendJson("POST", "/api/mobile/course-invitations/preview",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code3 + "\"}")).path("code").asInt());

        // Restore course: old code3 must NOT resurrect
        int archivedVer = body(archiveResp).path("data").path("version").asInt();
        HttpResponse<String> restoreResp = sendJson("POST", "/api/web/courses/" + courseId + "/restore",
                t1Token, WEB_ORIGIN, "{\"version\":" + archivedVer + "}");
        assertEquals(0, body(restoreResp).path("code").asInt());
        assertEquals("CLOSED", body(sendGet("/api/web/courses/" + courseId + "/invitation", t1Token, WEB_ORIGIN))
                .path("data").path("state").asText());
        assertEquals(200201, body(sendJson("POST", "/api/mobile/course-invitations/preview",
                s1Token, MOBILE_ORIGIN, "{\"code\":\"" + code3 + "\"}")).path("code").asInt());

        // G06/D07: verify NO plaintext code or verifier leaked in sys_audit_log or course_member_event
        auditLogService.flushOutboxBatch(20);
        assertZeroSecretLeak(List.of(code1, code2, code3, verifier1, verifier2, verifier3), output.getAll());
    }

    @Test
    void sharedRateLimitBudgetsAndRedisOutageFailClosed() throws Exception {
        seedUser("rl_t1", "限流教师", "teacher", "teacher", "ENABLED");
        String tToken = login("/api/web/auth/login", WEB_ORIGIN, "rl_t1");
        long courseId = createCourse(tToken, "操作系统", "计科1班");
        sendJson("POST", "/api/web/courses/" + courseId + "/open", tToken, WEB_ORIGIN, "{\"version\":1}");
        String validCode = body(sendJson("POST", "/api/web/courses/" + courseId + "/invitation/open",
                tToken, WEB_ORIGIN, "{}")).path("data").path("code").asText();

        // Account budget: 10 allowed failures (return 200201), 11th returns 429
        seedUser("rl_s0", "学生零", "student", "student", "ENABLED");
        String s0Token = login("/api/mobile/auth/login", MOBILE_ORIGIN, "rl_s0");
        for (int i = 1; i <= 10; i++) {
            String path = (i % 2 == 0) ? "/api/mobile/course-invitations/join" : "/api/mobile/course-invitations/preview";
            String invalidCode = i == 1 ? "X".repeat(33) : "ZZZZ2222";
            HttpResponse<String> r = sendJson("POST", path, s0Token, MOBILE_ORIGIN, "{\"code\":\"" + invalidCode + "\"}");
            assertEquals(200, r.statusCode());
            assertEquals(200201, body(r).path("code").asInt(), "Expected 200201 at account fail #" + i);
        }
        HttpResponse<String> eleventh = sendJson("POST", "/api/mobile/course-invitations/preview",
                s0Token, MOBILE_ORIGIN, "{\"code\":\"" + validCode + "\"}");
        assertEquals(429, eleventh.statusCode());
        RedissonClient redis = TestRedisClientFactory.create();
        try {
            for (String scope : List.of("acct", "ip")) {
                int count = 0;
                for (String key : redis.getKeys().getKeysByPattern(REDIS_PREFIX + "rl:course:invite:" + scope + ":*")) {
                    long ttl = redis.getKeys().remainTimeToLive(key);
                    assertTrue(ttl > 540_000 && ttl <= 600_000, scope + " budget must expire in 10 minutes");
                    count++;
                }
                assertEquals(1, count);
            }
        } finally {
            redis.shutdown();
        }

        // IP budget: reset keys and exhaust 60 allowed failures across 7 students on same IP (127.0.0.1); 61st hits 429
        clearInvitationRateLimitKeys();
        int totalFails = 0;
        for (int u = 1; u <= 7; u++) {
            String uname = "rl_ip_s" + u;
            seedUser(uname, "IP生" + u, "student", "student", "ENABLED");
            String token = login("/api/mobile/auth/login", MOBILE_ORIGIN, uname);
            int attempts = (u <= 6) ? 9 : 6;
            for (int a = 1; a <= attempts; a++) {
                totalFails++;
                HttpResponse<String> r = sendJson("POST", "/api/mobile/course-invitations/preview",
                        token, MOBILE_ORIGIN, "{\"code\":\"YYYY3333\"}");
                assertEquals(200201, body(r).path("code").asInt(), "Expected 200201 at IP fail #" + totalFails);
            }
        }
        assertEquals(60, totalFails);
        seedUser("rl_ip_s8", "IP生八", "student", "student", "ENABLED");
        String s8Token = login("/api/mobile/auth/login", MOBILE_ORIGIN, "rl_ip_s8");
        assertEquals(429, sendJson("POST", "/api/mobile/course-invitations/preview",
                s8Token, MOBILE_ORIGIN, "{\"code\":\"" + validCode + "\"}").statusCode());

        // Redis outage: preview & join return 503, while enrolled student course list STILL works
        clearInvitationRateLimitKeys();
        seedUser("rl_ok_s", "已入课生", "student", "student", "ENABLED");
        String okToken = login("/api/mobile/auth/login", MOBILE_ORIGIN, "rl_ok_s");
        assertEquals(0, body(sendJson("POST", "/api/mobile/course-invitations/join",
                okToken, MOBILE_ORIGIN, "{\"code\":\"" + validCode + "\"}")).path("code").asInt());

        SIMULATE_REDIS_DOWN.set(true);
        try {
            assertEquals(503, sendJson("POST", "/api/mobile/course-invitations/preview",
                    s8Token, MOBILE_ORIGIN, "{\"code\":\"" + validCode + "\"}").statusCode());
            assertEquals(503, sendJson("POST", "/api/mobile/course-invitations/join",
                    s8Token, MOBILE_ORIGIN, "{\"code\":\"" + validCode + "\"}").statusCode());
            HttpResponse<String> enrolledList = sendGet("/api/mobile/courses?pageNo=1&pageSize=10", okToken, MOBILE_ORIGIN);
            assertEquals(200, enrolledList.statusCode());
            assertEquals(1, body(enrolledList).path("data").path("total").asInt());
        } finally {
            SIMULATE_REDIS_DOWN.set(false);
        }
    }

    @ParameterizedTest
    @CsvSource({"reset,true", "reset,false", "close,true", "close,false", "archive,true", "archive,false"})
    void concurrentRevocationAndJoinRemainConsistent(String action, boolean joinFirst) throws Exception {
        String suffix = action + (joinFirst ? "_j" : "_r");
        long teacher = seedUser("cc_t1_" + suffix, "并发师", "teacher", "teacher", "ENABLED");
        long student = seedUser("cc_s1_" + suffix, "并发学生", "student", "student", "ENABLED");
        String tToken = login("/api/web/auth/login", WEB_ORIGIN, "cc_t1_" + suffix);
        String sToken = login("/api/mobile/auth/login", MOBILE_ORIGIN, "cc_s1_" + suffix);

        long courseId = createCourse(tToken, "编译原理", "1班");
        sendJson("POST", "/api/web/courses/" + courseId + "/open", tToken, WEB_ORIGIN, "{\"version\":1}");
        JsonNode openData = body(sendJson("POST", "/api/web/courses/" + courseId + "/invitation/open",
                tToken, WEB_ORIGIN, "{}")).path("data");
        String oldCode = openData.path("code").asText();
        int ver = openData.path("version").asInt();

        String path = "/api/web/courses/" + courseId;
        String payload = "{\"code\":\"" + oldCode + "\"}";
        assertEquals(0, body(sendJson("POST", "/api/mobile/course-invitations/preview",
                sToken, MOBILE_ORIGIN, payload)).path("code").asInt());
        Callable<HttpResponse<String>> revoke = () -> switch (action) {
            case "close" -> sendDelete(path + "/invitation?version=" + ver, tToken, WEB_ORIGIN);
            case "archive" -> sendJson("POST", path + "/archive", tToken, WEB_ORIGIN, "{\"version\":2}");
            case "reset" -> sendJson("POST", path + "/invitation/reset", tToken, WEB_ORIGIN,
                    "{\"version\":" + ver + "}");
            default -> throw new IllegalArgumentException(action);
        };
        Callable<HttpResponse<String>> join = () -> sendJson("POST", "/api/mobile/course-invitations/join",
                sToken, MOBILE_ORIGIN, payload);

        // 先让后提交者停在首个用户行锁，再放行另一请求。加入被阻塞时已完成候选码查询。
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
             Connection gate = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement lock = gate.prepareStatement("SELECT pg_backend_pid() FROM sys_user WHERE id = ? FOR UPDATE")) {
            gate.setAutoCommit(false);
            lock.setLong(1, joinFirst ? teacher : student);
            int gatePid;
            try (ResultSet row = lock.executeQuery()) {
                assertTrue(row.next());
                gatePid = row.getInt(1);
            }
            Future<HttpResponse<String>> late = pool.submit(joinFirst ? revoke : join);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (queryLong("SELECT COUNT(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))", gatePid) == 0) {
                assertFalse(late.isDone(), "请求未等待用户行锁");
                assertTrue(System.nanoTime() < deadline, "等待用户行锁超时");
                Thread.sleep(10);
            }
            HttpResponse<String> early = (joinFirst ? join : revoke).call();
            gate.commit();
            assertEquals(0, body(early).path("code").asInt());
            assertEquals(joinFirst ? 0 : 200201, body(late.get(15, TimeUnit.SECONDS)).path("code").asInt());
            long activeCount = queryLong("SELECT COUNT(*) FROM course_member WHERE course_id = ? AND member_role = 'STUDENT' AND member_status = 'ACTIVE'", courseId);
            assertEquals(joinFirst ? 1L : 0L, activeCount);

            // 先提交的加入可以成功，收权提交后的旧码一律不可用。
            assertEquals(200201, body(sendJson("POST", "/api/mobile/course-invitations/join",
                    sToken, MOBILE_ORIGIN, payload)).path("code").asInt());
            assertEquals(200201, body(sendJson("POST", "/api/mobile/course-invitations/preview",
                    sToken, MOBILE_ORIGIN, "{\"code\":\"" + oldCode + "\"}")).path("code").asInt());
        }
    }

    @Test
    void deniedInvitationPermissionRecordsCourseAudit() throws Exception {
        long adminId = seedUser("inv_admin", "管理员", "admin", "admin", "ENABLED");
        String token = login("/api/web/auth/login", WEB_ORIGIN, "inv_admin");
        assertEquals(403, sendGet("/api/web/courses/1/invitation", token, WEB_ORIGIN).statusCode());
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_ACCESS_DENIED' "
                + "AND actor_user_id = ? AND reason_code = 'PERMISSION_DENIED'", adminId));
    }

    @Test
    void auditFailureRollsBackOpenAndOutboxProtectsCloseAndReset() throws Exception {
        seedUser("au_t1", "审计师", "teacher", "teacher", "ENABLED");
        seedUser("au_s1", "审计生", "student", "student", "ENABLED");
        String tToken = login("/api/web/auth/login", WEB_ORIGIN, "au_t1");
        String sToken = login("/api/mobile/auth/login", MOBILE_ORIGIN, "au_s1");

        long courseId = createCourse(tToken, "软件工程", "1班");
        sendJson("POST", "/api/web/courses/" + courseId + "/open", tToken, WEB_ORIGIN, "{\"version\":1}");

        assertEquals(200901, body(sendJson("POST", "/api/web/courses/" + courseId + "/invitation/open",
                tToken, WEB_ORIGIN, "{\"version\":1}")).path("code").asInt());

        // Open audit failure rolls back completely
        FAIL_INVITATION_AUDIT.set(true);
        try {
            HttpResponse<String> r = sendJson("POST", "/api/web/courses/" + courseId + "/invitation/open",
                    tToken, WEB_ORIGIN, "{}");
            assertNotEquals(0, body(r).path("code").asInt());
        } finally {
            FAIL_INVITATION_AUDIT.set(false);
        }
        assertEquals(0L, queryLong("SELECT COUNT(*) FROM course_invitation WHERE course_id = ?", courseId));

        // Normal open succeeds
        JsonNode openData = body(sendJson("POST", "/api/web/courses/" + courseId + "/invitation/open",
                tToken, WEB_ORIGIN, "{}")).path("data");
        String code = openData.path("code").asText();
        int ver = openData.path("version").asInt();

        // Join audit failure rolls back member row
        FAIL_INVITATION_AUDIT.set(true);
        try {
            HttpResponse<String> r = sendJson("POST", "/api/mobile/course-invitations/join",
                    sToken, MOBILE_ORIGIN, "{\"code\":\"" + code + "\"}");
            assertNotEquals(0, body(r).path("code").asInt());
        } finally {
            FAIL_INVITATION_AUDIT.set(false);
        }
        assertEquals(0L, queryLong("SELECT COUNT(*) FROM course_member WHERE course_id = ? AND member_role = 'STUDENT'", courseId));

        // Reset outbox failure rolls back cleanly -> old code stays valid
        FAIL_INVITATION_OUTBOX.set(true);
        try {
            HttpResponse<String> r = sendJson("POST", "/api/web/courses/" + courseId + "/invitation/reset",
                    tToken, WEB_ORIGIN, "{\"version\":" + ver + "}");
            assertNotEquals(0, body(r).path("code").asInt());
        } finally {
            FAIL_INVITATION_OUTBOX.set(false);
        }
        assertEquals(0, body(sendJson("POST", "/api/mobile/course-invitations/preview",
                sToken, MOBILE_ORIGIN, "{\"code\":\"" + code + "\"}")).path("code").asInt());

        FAIL_INVITATION_OUTBOX.set(true);
        try {
            HttpResponse<String> failed = sendDelete("/api/web/courses/" + courseId + "/invitation?version=" + ver,
                    tToken, WEB_ORIGIN);
            assertNotEquals(0, body(failed).path("code").asInt());
        } finally {
            FAIL_INVITATION_OUTBOX.set(false);
        }
        assertEquals(0, body(sendJson("POST", "/api/mobile/course-invitations/preview",
                sToken, MOBILE_ORIGIN, "{\"code\":\"" + code + "\"}")).path("code").asInt());

        // Close succeeds with outbox and flushes idempotently
        HttpResponse<String> closeResp = sendDelete("/api/web/courses/" + courseId + "/invitation?version=" + ver,
                tToken, WEB_ORIGIN);
        assertEquals(0, body(closeResp).path("code").asInt());
        assertEquals(200901, body(sendJson("POST", "/api/web/courses/" + courseId + "/invitation/reset",
                tToken, WEB_ORIGIN, "{\"version\":" + ver + "}")).path("code").asInt());
        assertEquals(200201, body(sendJson("POST", "/api/mobile/course-invitations/join",
                sToken, MOBILE_ORIGIN, "{\"code\":\"" + code + "\"}")).path("code").asInt());
        auditLogService.flushOutboxBatch(20);
        auditLogService.flushOutboxBatch(20);
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_INVITATION_CLOSED' AND detail->>'courseId' = ?",
                String.valueOf(courseId)));
    }

    @Test
    void demoUsersAndCoursesBootstrapIsIdempotent() throws Exception {
        demoDataProperties.setEnabled(true);
        demoDataProperties.setPassword(PASS);

        int u1 = demoDataBootstrapService.seedDemoUsers();
        int u2 = demoDataBootstrapService.seedDemoUsers();
        int c1 = courseDemoDataBootstrapService.seedDemoCourses();
        int c2 = courseDemoDataBootstrapService.seedDemoCourses();

        assertEquals(10, u1);
        assertEquals(0, u2);
        assertEquals(4, c1);
        assertEquals(0, c2);

        long c1Id = queryLong("SELECT id FROM course WHERE course_no = 'LL-DEMO-C1'");
        long t3Id = queryLong("SELECT id FROM sys_user WHERE lower(username) = 't10003'");
        long t4Id = queryLong("SELECT id FROM sys_user WHERE lower(username) = 't10004'");
        long nonMemberId = queryLong("SELECT id FROM sys_user WHERE username = '2023001004'");
        assertEquals(0L, queryLong("SELECT COUNT(*) FROM course_member WHERE course_id = ? AND user_id = ?", c1Id, t3Id));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM course_member WHERE course_id = ? AND user_id = ? AND member_role = 'TEACHER'", c1Id, t4Id));
        assertEquals(0L, queryLong("SELECT COUNT(*) FROM course_member WHERE user_id = ?", nonMemberId));
        assertEquals("ARCHIVED", querySingleString("SELECT status FROM course WHERE course_no = 'LL-DEMO-C4'"));
    }

    private void assertZeroSecretLeak(List<String> secrets, String applicationLog) throws Exception {
        List<String> details = new ArrayList<>();
        details.add(applicationLog);
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT detail::text FROM sys_audit_log UNION ALL SELECT payload::text FROM sys_audit_outbox")) {
            while (rs.next()) {
                details.add(rs.getString(1));
            }
        }
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COALESCE(reason, '') FROM course_member_event")) {
            while (rs.next()) {
                details.add(rs.getString(1));
            }
        }
        for (String line : details) {
            for (String code : secrets) {
                assertFalse(line.contains(code), "Invitation secret leaked in log, audit or event!");
            }
            assertFalse(line.contains("codeVerifier"), "Verifier key leaked in audit/event!");
            assertFalse(line.contains("code_verifier"), "Verifier column leaked in audit/event!");
        }
    }

    private long createCourse(String token, String name, String className) throws Exception {
        String payload = """
                {"name":"%s","className":"%s","academicYear":2026,"term":"FIRST"}
                """.formatted(name, className);
        HttpResponse<String> resp = sendJson("POST", "/api/web/courses", token, WEB_ORIGIN, payload);
        assertEquals(0, body(resp).path("code").asInt());
        return Long.parseLong(body(resp).path("data").path("id").asText());
    }

    private long seedUser(String username, String realName, String userType, String roleCode, String status) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            long userId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user (username, password_hash, real_name, user_type, college, status, must_change_password, credential_version)
                    VALUES (?, ?, ?, ?, '计算机学院', ?, FALSE, 1)
                    RETURNING id
                    """)) {
                ps.setString(1, username);
                ps.setString(2, passwordEncoder.encode(PASS));
                ps.setString(3, realName);
                ps.setString(4, userType);
                ps.setString(5, status);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    userId = rs.getLong(1);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user_role (user_id, role_id)
                    SELECT ?, id FROM sys_role WHERE role_code = ?
                    """)) {
                ps.setLong(1, userId);
                ps.setString(2, roleCode);
                ps.executeUpdate();
            }
            return userId;
        }
    }

    private String login(String path, String origin, String username) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", origin)
                .header("X-LearnLoop-Request", "1")
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + username + "\",\"password\":\"" + PASS + "\"}"))
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode());
        return body(resp).path("data").path("accessToken").asText();
    }

    private HttpResponse<String> sendGet(String path, String token, String origin) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", origin)
                .GET();
        if (token != null) {
            b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendDelete(String path, String token, String origin) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", origin)
                .DELETE();
        if (token != null) {
            b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendJson(String method, String path, String token, String origin, String json) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Origin", origin);
        if (token != null) {
            b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (json != null) {
            b.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
            b.method(method, HttpRequest.BodyPublishers.ofString(json));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode body(HttpResponse<String> resp) {
        return objectMapper.readTree(resp.body());
    }

    private String querySingleString(String sql, Object... args) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    private long queryLong(String sql, Object... args) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private void clearInvitationRateLimitKeys() {
        try {
            RedissonClient client = TestRedisClientFactory.create();
            try {
                client.getKeys().deleteByPattern(REDIS_PREFIX + "rl:course:invite:*");
            } finally {
                client.shutdown();
            }
        } catch (Exception ignored) {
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
}
