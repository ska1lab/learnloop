package cn.learnloop.web;

import cn.learnloop.system.ai.retrieval.domain.vo.RetrievedChunk;
import cn.learnloop.system.ai.retrieval.mapper.RetrievalMapper;
import cn.learnloop.web.support.TestRedisClientFactory;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M5.5A J03 检索排序与授权隔离 PostgreSQL 集成测试（Issue #176）。
 * 校验 searchTopK 的精确距离排序、embedding id 稳定的并列次序、引用字段投影，
 * 以及 RBAC 成员资格、资料可见性与跨课程隔离；同时约束余弦距离表达式只计算一次。
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RetrievalOrderingPostgresTest {

    private static final String TEST_ID = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private static final String TEMP_DB = "learnloop_176_tmp_ord_" + TEST_ID;
    private static final String REDIS_PREFIX = "ll:176:test:ord:" + TEST_ID + ":";
    private static final String MASTER_KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final int DIMENSIONS = 128;
    private static final String QUERY_VECTOR = vectorLiteral(1.0, 0.0);
    private static final String ORTHOGONAL_VECTOR = vectorLiteral(0.0, 1.0);
    private static final String OPPOSITE_VECTOR = vectorLiteral(-1.0, 0.0);

    private static String dbUrl;
    private static String dbUser;
    private static String dbPassword;
    private static long sequence;
    private static boolean seeded;

    private static long teacherId;
    private static long studentId;
    private static long removedStudentId;
    private static long disabledStudentId;
    private static long nonMemberStudentId;
    private static long teacher2Id;
    private static long student2Id;
    private static long course1;
    private static long course2;
    private static long spaceId;
    private static long publicMaterialId;
    private static long publicVersionId;
    private static long publicChunkSetId;
    private static long publicChunkT1;
    private static long publicChunkT2;
    private static long publicChunkT3;
    private static long publicChunkT4;
    private static long teacherOnlyMaterialId;
    private static long teacherOnlyChunkId;
    private static long hiddenPendingChunkId;
    private static long course2ChunkId;

    @Autowired
    private RetrievalMapper retrievalMapper;

    @Autowired
    private SqlSessionFactory sqlSessionFactory;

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
                stmt.executeUpdate("DROP DATABASE IF EXISTS \"" + TEMP_DB + "\" WITH (FORCE)");
            } catch (Exception ignored) {
                // best effort cleanup
            }
        }));
        registry.add("spring.datasource.url", () -> dbUrl);
        registry.add("spring.datasource.username", () -> dbUser);
        registry.add("spring.datasource.password", () -> dbPassword);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "4");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.demo.enabled", () -> "false");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
        registry.add("learnloop.audit.outbox-enabled", () -> "false");
        registry.add("learnloop.indexing.enabled", () -> "false");
        registry.add("learnloop.qa.enabled", () -> "false");
        registry.add("learnloop.qa.maintenance.enabled", () -> "false");
        registry.add("learnloop.material.maintenance.enabled", () -> "false");
        registry.add("learnloop.ai.retention.enabled", () -> "false");
        registry.add("learnloop.ai.security.master-keys", () -> "v1:" + MASTER_KEY);
        registry.add("learnloop.ai.security.active-key-version", () -> "v1");
    }

    @BeforeEach
    void ensureFixtureSeeded() throws Exception {
        if (seeded) {
            return;
        }
        seedFixture();
        seeded = true;
    }

    private static void seedFixture() throws Exception {
        teacherId = insertUser("ord_teacher_" + TEST_ID, "teacher");
        studentId = insertUser("ord_student_" + TEST_ID, "student");
        removedStudentId = insertUser("ord_removed_" + TEST_ID, "student");
        disabledStudentId = insertUser("ord_disabled_" + TEST_ID, "student");
        nonMemberStudentId = insertUser("ord_nonmember_" + TEST_ID, "student");
        teacher2Id = insertUser("ord_teacher2_" + TEST_ID, "teacher");
        student2Id = insertUser("ord_student2_" + TEST_ID, "student");
        exec("UPDATE sys_user SET status = 'DISABLED' WHERE id = ?", disabledStudentId);

        course1 = insertCourse(teacherId, "ORD-C1-" + TEST_ID, "ONGOING");
        addMember(course1, studentId, "STUDENT", "ACTIVE");
        addMember(course1, removedStudentId, "STUDENT", "REMOVED");
        addMember(course1, disabledStudentId, "STUDENT", "ACTIVE");
        course2 = insertCourse(teacher2Id, "ORD-C2-" + TEST_ID, "ONGOING");
        addMember(course2, student2Id, "STUDENT", "ACTIVE");

        long modelVersionId = insertDummyEmbeddingModelVersion();
        spaceId = insertEmbeddingSpace(modelVersionId);

        publicMaterialId = insertMaterial(course1, "公开讲义-" + TEST_ID, "ALL_COURSE");
        publicVersionId = insertMaterialVersion(course1, publicMaterialId, "CLEAR");
        publicChunkSetId = insertChunkSet(course1, publicMaterialId, publicVersionId, 4);
        publicChunkT1 = insertChunk(course1, publicMaterialId, publicVersionId, publicChunkSetId,
                0, 0, "公开片段-0", "第1页 / 第1段", "{\"page\":1}");
        publicChunkT2 = insertChunk(course1, publicMaterialId, publicVersionId, publicChunkSetId,
                1, 1, "公开片段-1", "第1页 / 第2段", "{\"page\":2}");
        publicChunkT3 = insertChunk(course1, publicMaterialId, publicVersionId, publicChunkSetId,
                2, 2, "公开片段-2", "第1页 / 第3段", "{\"page\":3}");
        publicChunkT4 = insertChunk(course1, publicMaterialId, publicVersionId, publicChunkSetId,
                3, 3, "公开片段-3", "第1页 / 第4段", "{\"page\":4}");
        // 嵌入写入顺序刻意与 chunk id 顺序不同，校验并列时按 embedding.id 升序稳定排序。
        insertEmbedding(course1, publicMaterialId, publicVersionId, publicChunkSetId, publicChunkT1, QUERY_VECTOR);
        insertEmbedding(course1, publicMaterialId, publicVersionId, publicChunkSetId, publicChunkT4, ORTHOGONAL_VECTOR);
        insertEmbedding(course1, publicMaterialId, publicVersionId, publicChunkSetId, publicChunkT2, ORTHOGONAL_VECTOR);
        insertEmbedding(course1, publicMaterialId, publicVersionId, publicChunkSetId, publicChunkT3, OPPOSITE_VECTOR);

        teacherOnlyMaterialId = insertMaterial(course1, "教师专用-" + TEST_ID, "TEACHER_ONLY");
        long teacherOnlyVersionId = insertMaterialVersion(course1, teacherOnlyMaterialId, "CLEAR");
        long teacherOnlyChunkSetId = insertChunkSet(course1, teacherOnlyMaterialId, teacherOnlyVersionId, 1);
        teacherOnlyChunkId = insertChunk(course1, teacherOnlyMaterialId, teacherOnlyVersionId, teacherOnlyChunkSetId,
                0, 0, "教师专用片段", "第1页", "{\"page\":1}");
        insertEmbedding(course1, teacherOnlyMaterialId, teacherOnlyVersionId, teacherOnlyChunkSetId,
                teacherOnlyChunkId, vectorLiteral(0.0, 0.0, 1.0));

        long hiddenMaterialId = insertMaterial(course1, "待确认隐藏-" + TEST_ID, "ALL_COURSE");
        long hiddenVersionId = insertMaterialVersion(course1, hiddenMaterialId, "HIDDEN_DETECTED");
        long hiddenChunkSetId = insertChunkSet(course1, hiddenMaterialId, hiddenVersionId, 1);
        hiddenPendingChunkId = insertChunk(course1, hiddenMaterialId, hiddenVersionId, hiddenChunkSetId,
                0, 0, "待确认隐藏片段", "第1页", "{\"page\":1}");
        insertEmbedding(course1, hiddenMaterialId, hiddenVersionId, hiddenChunkSetId,
                hiddenPendingChunkId, OPPOSITE_VECTOR);

        long course2MaterialId = insertMaterial(course2, "跨课程资料-" + TEST_ID, "ALL_COURSE");
        long course2VersionId = insertMaterialVersion(course2, course2MaterialId, "CLEAR");
        long course2ChunkSetId = insertChunkSet(course2, course2MaterialId, course2VersionId, 1);
        course2ChunkId = insertChunk(course2, course2MaterialId, course2VersionId, course2ChunkSetId,
                0, 0, "课程二片段", "第1页", "{\"page\":1}");
        insertEmbedding(course2, course2MaterialId, course2VersionId, course2ChunkSetId,
                course2ChunkId, QUERY_VECTOR);
    }

    @AfterAll
    static void tearDown() {
        try {
            TestRedisClientFactory.clearPrefix(REDIS_PREFIX);
        } catch (Exception ignored) {
            // best effort cleanup
        }
    }

    @Test
    void searchTopKOrdersByExactDistanceThenEmbeddingIdAndProjectsCitationFields() {
        List<RetrievedChunk> rows = search(course1, studentId, "STUDENT", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 10);

        assertEquals(List.of(publicChunkT1, publicChunkT4, publicChunkT2, publicChunkT3), chunkIds(rows));
        assertEquals(1.0, rows.get(0).getSimilarity(), 1e-9);
        assertEquals(0.0, rows.get(1).getSimilarity(), 1e-9);
        assertEquals(0.0, rows.get(2).getSimilarity(), 1e-9);
        assertEquals(-1.0, rows.get(3).getSimilarity(), 1e-9);

        RetrievedChunk first = rows.get(0);
        assertEquals(course1, first.getCourseId());
        assertEquals(publicMaterialId, first.getMaterialId());
        assertEquals(publicVersionId, first.getVersionId());
        assertEquals(publicChunkSetId, first.getChunkSetId());
        assertEquals(spaceId, first.getSpaceId());
        assertEquals("公开讲义-" + TEST_ID, first.getMaterialName());
        assertEquals(1, first.getVersionNo());
        assertEquals(0, first.getChunkIndex());
        assertEquals(0, first.getUnitIndex());
        assertEquals("第1页 / 第1段", first.getDisplayLocation());
        assertEquals("{\"page\": 1}", first.getLocation());
        assertEquals("公开片段-0", first.getContent());
        assertNotNull(first.getSimilarity());

        // T4 排在 T2 之前证明并列按 embedding.id 升序；两者都以 chunk_index 区分。
        RetrievedChunk tieFirst = rows.get(1);
        assertEquals(3, tieFirst.getChunkIndex());
        assertEquals(3, tieFirst.getUnitIndex());
        assertEquals("第1页 / 第4段", tieFirst.getDisplayLocation());
        assertEquals("{\"page\": 4}", tieFirst.getLocation());
        assertEquals("公开片段-3", tieFirst.getContent());

        RetrievedChunk last = rows.get(3);
        assertEquals(2, last.getChunkIndex());
        assertEquals(2, last.getUnitIndex());
        assertEquals("第1页 / 第3段", last.getDisplayLocation());
        assertEquals("{\"page\": 3}", last.getLocation());
        assertEquals("公开片段-2", last.getContent());

        assertEquals(List.of(publicChunkT1, publicChunkT4, publicChunkT2),
                chunkIds(search(course1, studentId, "STUDENT", "ALL_COURSE", null,
                        spaceId, DIMENSIONS, QUERY_VECTOR, 3)));
        assertEquals(List.of(publicChunkT1),
                chunkIds(search(course1, studentId, "STUDENT", "ALL_COURSE", null,
                        spaceId, DIMENSIONS, QUERY_VECTOR, 1)));
    }

    @Test
    void searchTopKEvaluatesVectorDistanceOnceInNarrowTopKProjection() {
        Map<String, Object> params = new HashMap<>();
        params.put("courseId", course1);
        params.put("actorUserId", studentId);
        params.put("memberRole", "STUDENT");
        params.put("audienceRole", "STUDENT");
        params.put("scopeType", "ALL_COURSE");
        params.put("materialIds", null);
        params.put("knowledgePointId", null);
        params.put("spaceId", spaceId);
        params.put("dimensions", DIMENSIONS);
        params.put("vectorLiteral", QUERY_VECTOR);
        params.put("limit", 12);
        BoundSql boundSql = sqlSessionFactory.getConfiguration()
                .getMappedStatement("cn.learnloop.system.ai.retrieval.mapper.RetrievalMapper.searchTopK")
                .getBoundSql(params);
        String sql = boundSql.getSql();
        assertEquals(1, countOccurrences(sql, "<=>"),
                "searchTopK 应只计算一次余弦距离表达式，避免重复 detoast 向量列");
    }

    @Test
    void searchTopKPreservesMembershipVisibilityAndCrossCourseIsolation() {
        // 学生仅见公开且 CLEAR 的资料，且课程 1 查询不会混入课程 2 的更近向量
        List<RetrievedChunk> studentRows = search(course1, studentId, "STUDENT", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 20);
        assertEquals(List.of(publicChunkT1, publicChunkT4, publicChunkT2, publicChunkT3),
                chunkIds(studentRows));
        assertTrue(studentRows.stream().allMatch(row -> row.getCourseId() == course1));
        assertFalse(chunkIds(studentRows).contains(teacherOnlyChunkId));
        assertFalse(chunkIds(studentRows).contains(hiddenPendingChunkId));
        assertFalse(chunkIds(studentRows).contains(course2ChunkId));

        // 教师可见 TEACHER_ONLY 与未确认隐藏资料，但仍仅限本课程
        List<RetrievedChunk> teacherRows = search(course1, teacherId, "TEACHER", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 20);
        assertEquals(6, teacherRows.size());
        assertTrue(chunkIds(teacherRows).containsAll(
                List.of(publicChunkT1, publicChunkT2, publicChunkT3, publicChunkT4,
                        teacherOnlyChunkId, hiddenPendingChunkId)));
        assertTrue(teacherRows.stream().allMatch(row -> row.getCourseId() == course1));
        for (int i = 1; i < teacherRows.size(); i++) {
            assertTrue(teacherRows.get(i - 1).getSimilarity() >= teacherRows.get(i).getSimilarity() - 1e-9);
        }

        // 撤销成员、禁用用户、非成员与角色不匹配均不得检索
        assertTrue(search(course1, removedStudentId, "STUDENT", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 12).isEmpty());
        assertTrue(search(course1, disabledStudentId, "STUDENT", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 12).isEmpty());
        assertTrue(search(course1, nonMemberStudentId, "STUDENT", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 12).isEmpty());
        assertTrue(search(course1, studentId, "TEACHER", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 12).isEmpty());
        assertTrue(search(course1, teacher2Id, "TEACHER", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 12).isEmpty());

        // 跨课程互不可见：课程 2 学生仅见课程 2 切片
        List<RetrievedChunk> course2StudentRows = search(course2, student2Id, "STUDENT", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 12);
        assertEquals(List.of(course2ChunkId), chunkIds(course2StudentRows));
        assertTrue(course2StudentRows.stream().allMatch(row -> row.getCourseId() == course2));
        assertTrue(search(course2, studentId, "STUDENT", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 12).isEmpty());
        assertTrue(search(course1, student2Id, "STUDENT", "ALL_COURSE", null,
                spaceId, DIMENSIONS, QUERY_VECTOR, 12).isEmpty());

        // 空间/维度与资料范围过滤
        assertTrue(search(course1, studentId, "STUDENT", "ALL_COURSE", null,
                spaceId + 100000, DIMENSIONS, QUERY_VECTOR, 12).isEmpty());
        assertTrue(search(course1, studentId, "STUDENT", "ALL_COURSE", null,
                spaceId, DIMENSIONS + 1, QUERY_VECTOR, 12).isEmpty());
        assertTrue(search(course1, studentId, "STUDENT", "MATERIALS", List.of(teacherOnlyMaterialId),
                spaceId, DIMENSIONS, QUERY_VECTOR, 12).isEmpty());
        assertTrue(search(course1, studentId, "STUDENT", "MATERIALS", List.of(),
                spaceId, DIMENSIONS, QUERY_VECTOR, 12).isEmpty());
        assertEquals(List.of(publicChunkT1, publicChunkT4, publicChunkT2, publicChunkT3),
                chunkIds(search(course1, studentId, "STUDENT", "MATERIALS", List.of(publicMaterialId),
                        spaceId, DIMENSIONS, QUERY_VECTOR, 12)));
        assertEquals(List.of(teacherOnlyChunkId),
                chunkIds(search(course1, teacherId, "TEACHER", "MATERIALS", List.of(teacherOnlyMaterialId),
                        spaceId, DIMENSIONS, QUERY_VECTOR, 12)));
    }

    private List<RetrievedChunk> search(long courseId, long actorUserId, String role, String scopeType,
                                        List<Long> materialIds, long querySpaceId, int dimensions,
                                        String vectorLiteral, int limit) {
        return retrievalMapper.searchTopK(courseId, actorUserId, role, role, scopeType, materialIds,
                null, querySpaceId, dimensions, vectorLiteral, limit);
    }

    private static List<Long> chunkIds(List<RetrievedChunk> rows) {
        return rows.stream().map(RetrievedChunk::getChunkId).toList();
    }

    private static int countOccurrences(String text, String token) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(token, index)) >= 0) {
            count++;
            index += token.length();
        }
        return count;
    }

    private static long insertUser(String username, String userType) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                     VALUES (?, 'test-password-hash', ?, ?, 'ENABLED', FALSE) RETURNING id
                     """)) {
            ps.setString(1, username);
            ps.setString(2, username);
            ps.setString(3, userType);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertCourse(long ownerId, String courseNo, String courseStatus) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            conn.setAutoCommit(false);
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("SET CONSTRAINTS fk_course_owner_member DEFERRED");
            }
            long courseId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id,
                                        status, lifecycle_history)
                    VALUES (?, ?, '检索测试班', 2026, 'FIRST', ?, ?, '[]'::jsonb) RETURNING id
                    """)) {
                ps.setString(1, courseNo);
                ps.setString(2, "检索测试课程-" + courseNo);
                ps.setLong(3, ownerId);
                ps.setString(4, courseStatus);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    courseId = rs.getLong(1);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                    VALUES (?, ?, 'TEACHER', 'ACTIVE', 'COURSE_CREATE')
                    """)) {
                ps.setLong(1, courseId);
                ps.setLong(2, ownerId);
                ps.executeUpdate();
            }
            conn.commit();
            conn.setAutoCommit(true);
            return courseId;
        }
    }

    private static void addMember(long courseId, long userId, String role, String status) throws Exception {
        exec("""
                INSERT INTO course_member (course_id, user_id, member_role, member_status, ended_at, join_source)
                VALUES (?, ?, ?, ?, CASE WHEN ? = 'ACTIVE' THEN NULL ELSE CURRENT_TIMESTAMP AT TIME ZONE 'UTC' END,
                        'STUDENT_SINGLE_ADD')
                """, courseId, userId, role, status, status);
    }

    private static long insertDummyEmbeddingModelVersion() throws Exception {
        long configId;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO ai_model_config (model_type, name, remark)
                     VALUES ('EMBEDDING', ?, 'test') RETURNING id
                     """)) {
            ps.setString(1, "检索测试向量模型-" + TEST_ID);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                configId = rs.getLong(1);
            }
        }
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO ai_model_config_version (
                         config_id, model_type, version_no, status, provider, base_url, model_name,
                         credential_present, timeout_ms, max_retries,
                         dimensions, max_input_length, max_batch_size, output_dimensions_enabled,
                         input_processing_version, test_status
                     ) VALUES (?, 'EMBEDDING', 1, 'DRAFT', 'OPENAI_COMPATIBLE', 'https://example.com/v1',
                         'ord-embed', FALSE, 30000, 1, ?, 2000, 16, FALSE, 'v1', 'NOT_TESTED') RETURNING id
                     """)) {
            ps.setLong(1, configId);
            ps.setInt(2, DIMENSIONS);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertEmbeddingSpace(long sourceVersionId) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO ai_embedding_space (
                         space_key, provider, model_name, observed_model_revision, dimensions,
                         input_processing_version, created_from_version_id
                     ) VALUES (?, 'OPENAI_COMPATIBLE', 'ord-embed', 'r1', ?, 'v1', ?) RETURNING id
                     """)) {
            ps.setString(1, "ord-space-" + TEST_ID);
            ps.setInt(2, DIMENSIONS);
            ps.setLong(3, sourceVersionId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertMaterial(long courseId, String name, String visibility) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_material (course_id, name, category, visibility)
                     VALUES (?, ?, 'HANDOUT', ?) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setString(2, name);
            ps.setString(3, visibility);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertMaterialVersion(long courseId, long materialId, String hiddenStatus) throws Exception {
        long fileId;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_material_file (course_id, storage_key, file_format, size_bytes, sha256)
                     VALUES (?, ?, 'TXT', 128, ?) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setString(2, "ord/" + UUID.randomUUID() + ".txt");
            ps.setString(3, sha256Token());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                fileId = rs.getLong(1);
            }
        }
        long versionId;
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO course_material_version (
                         course_id, material_id, file_id, version_no, original_file_name,
                         state, index_status, hidden_content_status
                     ) VALUES (?, ?, ?, 1, 'ord.txt', 'CURRENT', 'READY', ?) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, materialId);
            ps.setLong(3, fileId);
            ps.setString(4, hiddenStatus);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                versionId = rs.getLong(1);
            }
        }
        exec("UPDATE course_material SET current_version_id = ? WHERE id = ?", versionId, materialId);
        return versionId;
    }

    private static long insertChunkSet(long courseId, long materialId, long versionId, int totalChunks)
            throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO rag_chunk_set (
                         course_id, material_id, version_id, source_file_sha256, parser_version,
                         chunking_profile, embedding_input_version, total_chunks, coverage, warnings,
                         office_signals, preview, active
                     ) VALUES (?, ?, ?, ?, 'p1', 'c1', 'v1', ?, '{}'::jsonb, '{}'::jsonb, '{}'::jsonb,
                         '{}'::jsonb, TRUE) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, materialId);
            ps.setLong(3, versionId);
            ps.setString(4, sha256Token());
            ps.setInt(5, totalChunks);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertChunk(long courseId, long materialId, long versionId, long chunkSetId,
                                    int chunkIndex, int unitIndex, String content,
                                    String displayLocation, String locationJson) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO rag_document_chunk (
                         course_id, material_id, version_id, chunk_set_id, chunk_index, unit_index,
                         content, start_offset, end_offset, display_location, location
                     ) VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?::jsonb) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, materialId);
            ps.setLong(3, versionId);
            ps.setLong(4, chunkSetId);
            ps.setInt(5, chunkIndex);
            ps.setInt(6, unitIndex);
            ps.setString(7, content);
            ps.setInt(8, content.length());
            ps.setString(9, displayLocation);
            ps.setString(10, locationJson);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertEmbedding(long courseId, long materialId, long versionId, long chunkSetId,
                                        long chunkId, String vector) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO rag_chunk_embedding (
                         course_id, material_id, version_id, chunk_set_id, chunk_id,
                         space_id, dimensions, embedding
                     ) VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS vector)) RETURNING id
                     """)) {
            ps.setLong(1, courseId);
            ps.setLong(2, materialId);
            ps.setLong(3, versionId);
            ps.setLong(4, chunkSetId);
            ps.setLong(5, chunkId);
            ps.setLong(6, spaceId);
            ps.setInt(7, DIMENSIONS);
            ps.setString(8, vector);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static void exec(String sql, Object... args) throws Exception {
        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            ps.executeUpdate();
        }
    }

    private static String vectorLiteral(double... values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < DIMENSIONS; i++) {
            if (i > 0) {
                sb.append(',');
            }
            double value = i < values.length ? values[i] : 0.0;
            sb.append(String.format(Locale.ROOT, "%.6f", value));
        }
        return sb.append(']').toString();
    }

    private static String sha256Token() {
        sequence++;
        return String.format(Locale.ROOT, "%064d", sequence);
    }

    private static String envOrDefault(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val;
    }

    private static String replaceDatabase(String jdbcUrl, String dbName) {
        int lastSlash = jdbcUrl.lastIndexOf('/');
        int queryIdx = jdbcUrl.indexOf('?', lastSlash);
        String suffix = queryIdx >= 0 ? jdbcUrl.substring(queryIdx) : "";
        String prefix = queryIdx >= 0 ? jdbcUrl.substring(0, queryIdx) : jdbcUrl;
        return prefix.substring(0, lastSlash + 1) + dbName + suffix;
    }
}
