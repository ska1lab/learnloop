package cn.learnloop.web;

import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RKeys;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.1 课程生命周期、幂等、PATCH 三态语义、筛选分页与工作台汇总集成测试（覆盖 A01–A05）。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(CourseLifecyclePostgresTest.FixedClockConfig.class)
class CourseLifecyclePostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_m2_life_" + TEST_ID;
    private static final String REDIS_PREFIX = "learnloop:it:m2life:" + TEST_ID + ":";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String MOBILE_ORIGIN = "http://localhost:9000";
    private static final String PASS = "CoursePass-2026!";

    /** 2026-09-01 00:30:00 Asia/Shanghai == 2026-08-31T16:30:00Z */
    private static final Instant FIXED_INSTANT = Instant.parse("2026-08-31T16:30:00Z");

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
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock testClock() {
            return new Clock() {
                @Override
                public ZoneId getZone() {
                    return ZoneOffset.UTC;
                }

                @Override
                public Clock withZone(ZoneId zone) {
                    return Clock.fixed(FIXED_INSTANT, zone);
                }

                @Override
                public Instant instant() {
                    return FIXED_INSTANT;
                }
            };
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
    }

    @BeforeEach
    void resetRedis() {
        clearScopedRedis();
    }

    @AfterAll
    static void tearDownRedis() {
        clearScopedRedis();
    }

    @Test
    void a01CreateCourseForTeacherAndDualRoleTeacherAndRejectStudentAndAdmin() throws Exception {
        long teacherId = seedUser("lc_t1", "张老师", "teacher", "teacher");
        long dualRoleId = seedUser("lc_t_dual", "李兼任", "teacher", "teacher", "admin");
        seedUser("lc_admin", "王管理", "admin", "admin");
        seedUser("lc_stu", "赵学生", "student", "student");

        String teacherToken = webLogin("lc_t1");
        String dualToken = webLogin("lc_t_dual");
        String adminToken = webLogin("lc_admin");
        String studentToken = mobileLogin("lc_stu");

        // 普通教师建课
        HttpResponse<String> r1 = postJson("/api/web/courses", teacherToken, null, """
                {
                  "name": "数据结构",
                  "className": "计科2301",
                  "academicYear": 2026,
                  "term": "FIRST",
                  "description": "核心课程",
                  "objective": "掌握线性表与树图",
                  "startDate": "2026-09-01",
                  "endDate": "2027-01-15"
                }
                """);
        assertEquals(200, r1.statusCode(), r1.body());
        JsonNode d1 = expectCode(r1, 0).path("data");
        long courseId = Long.parseLong(d1.path("id").asString());
        assertTrue(d1.path("courseNo").asString().matches("^LL-2026[2-9A-HJ-KM-NP-Z]{6}$"));
        assertEquals("PREPARING", d1.path("status").asString());
        assertEquals("preset-emerald", d1.path("coverKey").asString());
        assertEquals(1, d1.path("version").asInt());
        assertEquals("OWNER", d1.path("myCourseRole").asString());
        assertEquals(String.valueOf(teacherId), d1.path("owner").path("userId").asString());
        assertEquals(1, d1.path("teacherCount").asInt());
        assertEquals(0, d1.path("studentCount").asInt());
        assertEquals("2026-09-01", d1.path("startDate").asString());
        assertEquals("2027-01-15", d1.path("endDate").asString());
        assertTrue(d1.path("createTime").asString().endsWith("Z"));
        assertTrue(d1.path("updateTime").asString().endsWith("Z"));
        assertEquals("READY_TO_OPEN", d1.path("dateReminder").asString());
        assertEquals(1, d1.path("lifecycleHistory").size());
        assertEquals("CREATE", d1.path("lifecycleHistory").get(0).path("action").asString());

        // DB 原子性校验
        assertEquals(1, countMember(courseId, teacherId, "TEACHER", "ACTIVE", "COURSE_CREATE"));
        assertEquals(1, countMemberEvent(courseId, teacherId, "COURSE_OWNER_INIT"));
        assertEquals(1, countAuditByCourse(courseId, "COURSE_CREATED"));

        // 兼任管理员的教师允许建课
        HttpResponse<String> rDual = postJson("/api/web/courses", dualToken, null, """
                {
                  "name": "操作系统",
                  "className": "软件2301",
                  "academicYear": 2026,
                  "term": "FIRST"
                }
                """);
        JsonNode dDual = expectCode(rDual, 0).path("data");
        assertEquals(String.valueOf(dualRoleId), dDual.path("owner").path("userId").asString());
        assertEquals("PREPARING", dDual.path("status").asString());

        // 独立管理员与学生被拒绝 403
        HttpResponse<String> rAdmin = postJson("/api/web/courses", adminToken, null, """
                {"name":"管理课","className":"管理1班","academicYear":2026,"term":"FIRST"}
                """);
        assertEquals(403, rAdmin.statusCode(), rAdmin.body());

        HttpResponse<String> rStu = postJson("/api/web/courses", studentToken, null, """
                {"name":"学生课","className":"学生1班","academicYear":2026,"term":"FIRST"}
                """);
        assertEquals(403, rStu.statusCode(), rStu.body());
    }

    @Test
    void a02DuplicateOfferingAndIdempotencyKeySemantics() throws Exception {
        seedUser("lc_dup1", "教师甲", "teacher", "teacher");
        seedUser("lc_dup2", "教师乙", "teacher", "teacher");
        String t1 = webLogin("lc_dup1");
        String t2 = webLogin("lc_dup2");

        // 非法 Idempotency-Key（含空格 / 超长 / 空串）-> 400
        expectCode(postJson("/api/web/courses", t1, "bad key", """
                {"name":"Algorithms","className":"CS-01","academicYear":2026,"term":"FIRST"}
                """), 400);
        expectCode(postJson("/api/web/courses", t1, "", """
                {"name":"Algorithms","className":"CS-01","academicYear":2026,"term":"FIRST"}
                """), 400);
        expectCode(postJson("/api/web/courses", t1, "a".repeat(129), """
                {"name":"Algorithms","className":"CS-01","academicYear":2026,"term":"FIRST"}
                """), 400);

        // 首次带 Idempotency-Key 创建
        HttpResponse<String> first = postJson("/api/web/courses", t1, "idem-key-001", """
                {"name":"Algorithms","className":"CS-01","academicYear":2026,"term":"FIRST"}
                """);
        JsonNode created = expectCode(first, 0).path("data");
        long courseId = Long.parseLong(created.path("id").asString());

        // 同 key + 同载荷（含首尾空白等价归一化）-> 重放原课程，不新增记录与审计
        HttpResponse<String> replay = postJson("/api/web/courses", t1, "idem-key-001", """
                {"name":"  Algorithms  ","className":" CS-01 ","academicYear":2026,"term":"FIRST","coverKey":"preset-emerald"}
                """);
        JsonNode replayed = expectCode(replay, 0).path("data");
        assertEquals(created.path("id").asString(), replayed.path("id").asString());
        assertEquals(created.path("courseNo").asString(), replayed.path("courseNo").asString());
        assertEquals(1, countAuditByCourse(courseId, "COURSE_CREATED"));

        // 同 key + 不同载荷 -> 200902
        expectCode(postJson("/api/web/courses", t1, "idem-key-001", """
                {"name":"Algorithms","className":"CS-02","academicYear":2026,"term":"FIRST"}
                """), 200902);

        // 不同 key，但同教师同学年学期同名同班（大小写与首尾空白归一化）-> 200001
        expectCode(postJson("/api/web/courses", t1, null, """
                {"name":"  algorithms ","className":" cs-01 ","academicYear":2026,"term":"FIRST"}
                """), 200001);

        // 不同学期 / 不同班级 / 不同教师均允许
        expectCode(postJson("/api/web/courses", t1, null, """
                {"name":"Algorithms","className":"CS-01","academicYear":2026,"term":"SECOND"}
                """), 0);
        expectCode(postJson("/api/web/courses", t1, null, """
                {"name":"Algorithms","className":"CS-02","academicYear":2026,"term":"FIRST"}
                """), 0);
        expectCode(postJson("/api/web/courses", t2, null, """
                {"name":"Algorithms","className":"CS-01","academicYear":2026,"term":"FIRST"}
                """), 0);

        // 开启并归档原课程后，再次创建同名同班 -> 200004
        JsonNode opened = expectCode(postJson("/api/web/courses/" + courseId + "/open", t1, null, "{\"version\":1}"), 0).path("data");
        expectCode(postJson("/api/web/courses/" + courseId + "/archive", t1, null, "{\"version\":" + opened.path("version").asInt() + "}"), 0);
        expectCode(postJson("/api/web/courses", t1, null, """
                {"name":"algorithms","className":"cs-01","academicYear":2026,"term":"FIRST"}
                """), 200004);
    }

    @Test
    void a03A04LifecycleDateReminderArchiveReadOnlyAndRestoreHistory() throws Exception {
        seedUser("lc_life", "生命老师", "teacher", "teacher");
        String token = webLogin("lc_life");

        // 固定时钟在北京 2026-09-01；startDate=2026-09-01 -> READY_TO_OPEN（但状态仍是 PREPARING）
        JsonNode created = expectCode(postJson("/api/web/courses", token, null, """
                {
                  "name": "编译原理",
                  "className": "计科2303",
                  "academicYear": 2026,
                  "term": "FIRST",
                  "description": "原简介",
                  "objective": "原目标",
                  "coverKey": "preset-ocean",
                  "startDate": "2026-08-01",
                  "endDate": "2026-08-31"
                }
                """), 0).path("data");
        long courseId = Long.parseLong(created.path("id").asString());
        assertEquals("PREPARING", created.path("status").asString());
        assertEquals("READY_TO_OPEN", created.path("dateReminder").asString());

        // 不可直接从 PREPARING 归档或恢复 -> 200002
        expectCode(postJson("/api/web/courses/" + courseId + "/archive", token, null, "{\"version\":1}"), 200002);
        expectCode(postJson("/api/web/courses/" + courseId + "/restore", token, null, "{\"version\":1}"), 200002);

        // 开启 PREPARING -> ONGOING；endDate=2026-08-31 早于北京今天 2026-09-01 -> PAST_END_DATE
        JsonNode opened = expectCode(postJson("/api/web/courses/" + courseId + "/open", token, null, "{\"version\":1}"), 0).path("data");
        assertEquals("ONGOING", opened.path("status").asString());
        assertEquals(2, opened.path("version").asInt());
        assertEquals("PAST_END_DATE", opened.path("dateReminder").asString());
        assertTrue(opened.path("openedAt").asString().endsWith("Z"));
        String openedAt = opened.path("openedAt").asString();

        // 不可重复开启（当前版本 v2 -> 200002；过期版本 v1 -> 200901）
        expectCode(postJson("/api/web/courses/" + courseId + "/open", token, null, "{\"version\":2}"), 200002);
        expectCode(postJson("/api/web/courses/" + courseId + "/open", token, null, "{\"version\":1}"), 200901);

        // 归档 ONGOING -> ARCHIVED
        JsonNode archived = expectCode(postJson("/api/web/courses/" + courseId + "/archive", token, null, "{\"version\":2}"), 0).path("data");
        assertEquals("ARCHIVED", archived.path("status").asString());
        assertEquals(3, archived.path("version").asInt());
        assertTrue(archived.path("archivedAt").asString().endsWith("Z"));
        assertTrue(archived.path("dateReminder").isNull());

        // 归档后 PATCH 只读 -> 200002
        expectCode(patchJson("/api/web/courses/" + courseId, token, """
                {"version":3,"description":"不能改"}
                """), 200002);

        // 恢复 ARCHIVED -> ONGOING，保留 openedAt 和历史，并清空 archivedAt
        JsonNode restored = expectCode(postJson("/api/web/courses/" + courseId + "/restore", token, null, "{\"version\":3}"), 0).path("data");
        assertEquals("ONGOING", restored.path("status").asString());
        assertEquals(4, restored.path("version").asInt());
        assertEquals(openedAt, restored.path("openedAt").asString());
        assertTrue(restored.path("archivedAt").isNull());
        assertEquals(4, restored.path("lifecycleHistory").size());
        assertEquals("CREATE", restored.path("lifecycleHistory").get(0).path("action").asString());
        assertEquals("OPEN", restored.path("lifecycleHistory").get(1).path("action").asString());
        assertEquals("ARCHIVE", restored.path("lifecycleHistory").get(2).path("action").asString());
        assertEquals("RESTORE", restored.path("lifecycleHistory").get(3).path("action").asString());
        assertEquals(1, countAuditByCourse(courseId, "COURSE_OPENED"));
        assertEquals(1, countAuditByCourse(courseId, "COURSE_ARCHIVED"));
        assertEquals(1, countAuditByCourse(courseId, "COURSE_RESTORED"));
    }

    @Test
    void a05DeleteRulesAndOfferingSlotRelease() throws Exception {
        seedUser("lc_del_owner", "删除老师", "teacher", "teacher");
        long otherStuId = seedUser("lc_del_stu", "退课学生", "student", "student");
        seedUser("lc_del_admin", "独立管理", "admin", "admin");
        String ownerToken = webLogin("lc_del_owner");
        String adminToken = webLogin("lc_del_admin");

        // 空白筹备课可逻辑删除，删除后释放同名同班槽位；幂等重放不返回误导性可执行动作
        JsonNode cEmpty = expectCode(postJson("/api/web/courses", ownerToken, "idem-del-001", """
                {"name":"可删课程","className":"1班","academicYear":2026,"term":"FIRST"}
                """), 0).path("data");
        long emptyId = Long.parseLong(cEmpty.path("id").asString());

        // 独立管理员拒绝 403
        assertEquals(403, deleteReq("/api/web/courses/" + emptyId + "?version=1", adminToken).statusCode());

        // 版本不匹配 -> 200901
        expectCode(deleteReq("/api/web/courses/" + emptyId + "?version=9", ownerToken), 200901);

        // 正常逻辑删除
        JsonNode deleted = expectCode(deleteReq("/api/web/courses/" + emptyId + "?version=1", ownerToken), 0);
        assertTrue(deleted.path("data").isNull());
        assertEquals(1, countAuditByCourse(emptyId, "COURSE_DELETED"));
        assertTrue(isCourseDeletedInDb(emptyId));

        // 重放已删除课程的幂等键 -> 返回原 ID，但 allowedActions 全部为 false
        JsonNode deletedReplay = expectCode(postJson("/api/web/courses", ownerToken, "idem-del-001", """
                {"name":"可删课程","className":"1班","academicYear":2026,"term":"FIRST"}
                """), 0).path("data");
        assertEquals(String.valueOf(emptyId), deletedReplay.path("id").asString());
        assertFalse(deletedReplay.path("allowedActions").path("edit").asBoolean());
        assertFalse(deletedReplay.path("allowedActions").path("open").asBoolean());
        assertFalse(deletedReplay.path("allowedActions").path("delete").asBoolean());

        // 槽位已释放，可再次创建同名同班
        expectCode(postJson("/api/web/courses", ownerToken, null, """
                {"name":"可删课程","className":"1班","academicYear":2026,"term":"FIRST"}
                """), 0);

        // 存在历史成员（即便状态为 LEFT）-> 200003
        JsonNode cWithMember = expectCode(postJson("/api/web/courses", ownerToken, null, """
                {"name":"有成员课","className":"1班","academicYear":2026,"term":"FIRST"}
                """), 0).path("data");
        long withMemberId = Long.parseLong(cWithMember.path("id").asString());
        insertCourseMember(withMemberId, otherStuId, "STUDENT", "LEFT", "STUDENT_SINGLE_ADD");
        expectCode(deleteReq("/api/web/courses/" + withMemberId + "?version=1", ownerToken), 200003);

        // ONGOING 状态不可删除 -> 200002
        JsonNode cOngoing = expectCode(postJson("/api/web/courses", ownerToken, null, """
                {"name":"进行中课","className":"1班","academicYear":2026,"term":"FIRST"}
                """), 0).path("data");
        long ongoingId = Long.parseLong(cOngoing.path("id").asString());
        expectCode(postJson("/api/web/courses/" + ongoingId + "/open", ownerToken, null, "{\"version\":1}"), 0);
        expectCode(deleteReq("/api/web/courses/" + ongoingId + "?version=2", ownerToken), 200002);
    }

    @Test
    void patchThreeStateSemanticsOptimisticLockFiltersAndOverview() throws Exception {
        long ownerId = seedUser("lc_q_owner", "查询老师", "teacher", "teacher");
        long otherId = seedUser("lc_q_other", "协作主讲", "teacher", "teacher");
        String ownerToken = webLogin("lc_q_owner");
        String otherToken = webLogin("lc_q_other");

        JsonNode c1 = expectCode(postJson("/api/web/courses", ownerToken, null, """
                {
                  "name": "机器学习 100%_实战",
                  "className": "AI2301",
                  "academicYear": 2026,
                  "term": "FIRST",
                  "description": "保留简介",
                  "objective": "保留目标",
                  "coverKey": "preset-indigo",
                  "startDate": "2026-09-01",
                  "endDate": "2026-12-31"
                }
                """), 0).path("data");
        long c1Id = Long.parseLong(c1.path("id").asString());

        // PATCH 省略保持，显式 null 清空可选字段
        JsonNode patched = expectCode(patchJson("/api/web/courses/" + c1Id, ownerToken, """
                {
                  "version": 1,
                  "description": null,
                  "coverKey": null,
                  "endDate": null
                }
                """), 0).path("data");
        assertEquals(2, patched.path("version").asInt());
        assertEquals("机器学习 100%_实战", patched.path("name").asString());
        assertEquals("保留目标", patched.path("objective").asString());
        assertTrue(patched.path("description").isNull());
        assertEquals("preset-emerald", patched.path("coverKey").asString());
        assertEquals("2026-09-01", patched.path("startDate").asString());
        assertTrue(patched.path("endDate").isNull());
        // 常规 UPDATE 不追加到 lifecycle_history
        assertEquals(1, patched.path("lifecycleHistory").size());
        assertEquals("CREATE", patched.path("lifecycleHistory").get(0).path("action").asString());

        // 无实质变更的 no-op PATCH 不递增 version
        JsonNode noop = expectCode(patchJson("/api/web/courses/" + c1Id, ownerToken, """
                {"version":2,"objective":"保留目标"}
                """), 0).path("data");
        assertEquals(2, noop.path("version").asInt());

        // 显式 null 在必填字段 -> 400
        expectCode(patchJson("/api/web/courses/" + c1Id, ownerToken, "{\"version\":2,\"name\":null}"), 400);
        // 禁止字段及内部字段名 -> 400
        expectCode(patchJson("/api/web/courses/" + c1Id, ownerToken, "{\"version\":2,\"courseNo\":\"LL-HACK\"}"), 400);
        expectCode(patchJson("/api/web/courses/" + c1Id, ownerToken, "{\"version\":2,\"status\":\"ONGOING\"}"), 400);
        expectCode(patchJson("/api/web/courses/" + c1Id, ownerToken, "{\"version\":2,\"ownerUserId\":\"" + otherId + "\"}"), 400);
        expectCode(patchJson("/api/web/courses/" + c1Id, ownerToken, "{\"version\":2,\"unknownFields\":[\"x\"]}"), 400);
        expectCode(patchJson("/api/web/courses/" + c1Id, ownerToken, "{\"version\":2,\"namePresent\":true}"), 400);
        // 乐观锁版本冲突 -> 200901
        expectCode(patchJson("/api/web/courses/" + c1Id, ownerToken, "{\"version\":1,\"objective\":\"过期覆盖\"}"), 200901);
        // 合并日期非法 -> 400（已有 startDate=2026-09-01）
        expectCode(patchJson("/api/web/courses/" + c1Id, ownerToken, "{\"version\":2,\"endDate\":\"2026-08-01\"}"), 400);

        // 添加另一门课：other 为负责人，owner 为协作教师；以及一门进行中课程验证排序
        JsonNode cCollab = expectCode(postJson("/api/web/courses", otherToken, null, """
                {"name":"计算机网络","className":"NET2301","academicYear":2026,"term":"SECOND"}
                """), 0).path("data");
        long cCollabId = Long.parseLong(cCollab.path("id").asString());
        insertCourseMember(cCollabId, ownerId, "TEACHER", "ACTIVE", "TEACHER_ADD");

        JsonNode cOngoing = expectCode(postJson("/api/web/courses", ownerToken, null, """
                {"name":"数据库系统","className":"DB2301","academicYear":2025,"term":"FIRST"}
                """), 0).path("data");
        long cOngoingId = Long.parseLong(cOngoing.path("id").asString());
        expectCode(postJson("/api/web/courses/" + cOngoingId + "/open", ownerToken, null, "{\"version\":1}"), 0);

        // keyword 字面量转义 % 和 _
        String encoded = URLEncoder.encode("100%_", StandardCharsets.UTF_8);
        JsonNode kwPage = expectCode(getReq("/api/web/courses?pageNo=1&pageSize=10&keyword=" + encoded, ownerToken), 0).path("data");
        assertEquals(1, kwPage.path("total").asInt());
        assertEquals(String.valueOf(c1Id), kwPage.path("list").get(0).path("id").asString());

        // courseRole=COLLABORATOR 过滤
        JsonNode collabPage = expectCode(getReq("/api/web/courses?pageNo=1&pageSize=10&courseRole=COLLABORATOR", ownerToken), 0).path("data");
        assertEquals(1, collabPage.path("total").asInt());
        assertEquals("COLLABORATOR", collabPage.path("list").get(0).path("myCourseRole").asString());
        assertFalse(collabPage.path("list").get(0).path("allowedActions").path("edit").asBoolean());

        // 排序：ONGOING 在 PREPARING 之前
        JsonNode allPage = expectCode(getReq("/api/web/courses?pageNo=1&pageSize=10", ownerToken), 0).path("data");
        assertEquals(3, allPage.path("total").asInt());
        assertEquals("ONGOING", allPage.path("list").get(0).path("status").asString());

        // teaching-overview 真实汇总与 capabilities（无草稿/近期截止任务；c1 开课日期在 7 天窗口内）
        JsonNode overview = expectCode(getReq("/api/web/teaching-overview", ownerToken), 0).path("data");
        assertEquals(1, overview.path("ongoingCourseCount").asInt());
        assertEquals(2, overview.path("preparingCourseCount").asInt());
        assertEquals(0, overview.path("archivedCourseCount").asInt());
        assertEquals(0, overview.path("pendingDraftTaskCount").asInt());
        assertEquals(0, overview.path("upcomingDueTaskCount").asInt());
        assertEquals(1, overview.path("upcomingArrangements").size());
        JsonNode arrangement = overview.path("upcomingArrangements").get(0);
        assertEquals("COURSE_START", arrangement.path("type").asString());
        assertEquals(String.valueOf(c1Id), arrangement.path("courseId").asString());
        assertEquals("2026-09-01", arrangement.path("date").asString());
        assertTrue(overview.path("capabilities").path("tasksReady").asBoolean());
        assertFalse(overview.path("capabilities").path("analyticsReady").asBoolean());
        assertEquals(3, overview.path("recentCourses").size());
        assertEquals("ONGOING", overview.path("recentCourses").get(0).path("status").asString());
    }

    // ========== helpers ==========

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

    private HttpResponse<String> postJson(String path, String token, String idempotencyKey, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE);
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        return http.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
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

    private String mobileLogin(String username) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/mobile/auth/login"))
                .header("Origin", MOBILE_ORIGIN)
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

    private int countMember(long courseId, long userId, String role, String status, String joinSource) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM course_member WHERE course_id=? AND user_id=? AND member_role=? AND member_status=? AND join_source=?")) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.setString(3, role);
            ps.setString(4, status);
            ps.setString(5, joinSource);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int countMemberEvent(long courseId, long userId, String eventType) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM course_member_event WHERE course_id=? AND user_id=? AND event_type=?")) {
            ps.setLong(1, courseId);
            ps.setLong(2, userId);
            ps.setString(3, eventType);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int countAuditByCourse(long courseId, String eventType) throws Exception {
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

    private boolean isCourseDeletedInDb(long courseId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("SELECT deleted FROM course WHERE id = ?")) {
            ps.setLong(1, courseId);
            try (ResultSet rs = ps.executeQuery()) {
                assertNotNull(rs);
                rs.next();
                return rs.getBoolean(1);
            }
        }
    }

    private static void clearScopedRedis() {
        try {
            RedissonClient client = TestRedisClientFactory.create();
            try {
                RKeys keys = client.getKeys();
                keys.deleteByPattern(REDIS_PREFIX + "*");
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
        if (queryIdx > 0) {
            return jdbcUrl.substring(0, lastSlash + 1) + dbName + jdbcUrl.substring(queryIdx);
        }
        return jdbcUrl.substring(0, lastSlash + 1) + dbName;
    }
}
