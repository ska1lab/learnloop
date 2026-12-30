package cn.learnloop.web;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 PostgreSQL 迁移与约束集成测试（含 M1 基线、M2.1 V007–V012、M2.2 V013–V015、M2.3 V016–V022 与 M3 V023–V028 升级/约束验证）。
 * <p>每次创建临时隔离数据库并在测试结束时清理，不污染共享开发库。</p>
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
class FlywayMigrationPostgresTest {

    private static final String DEFAULT_ADMIN_URL = "jdbc:postgresql://127.0.0.1:5434/postgres";

    private static final Set<String> EXPECTED_M1_ADMIN_PERMISSIONS = Set.of(
            "system:user:list", "system:user:query", "system:user:create", "system:user:update",
            "system:user:change-status", "system:user:reset-password", "system:user:assign-role",
            "system:user:import", "system:session:list", "system:session:revoke",
            "system:audit:list", "system:audit:query",
            "system:course-handover:list", "system:course-handover:transfer"
    );

    private static final Set<String> EXPECTED_M2_TEACHER_PERMISSIONS = Set.of(
            "course:course:list", "course:course:overview", "course:course:create",
            "course:course:query", "course:course:update", "course:course:open",
            "course:course:archive", "course:course:restore", "course:course:delete",
            "course:member:list", "course:member:history", "course:member:lookup",
            "course:member:add", "course:member:remove", "course:member:leave",
            "course:member:import", "course:course:transfer",
            "course:invitation:query", "course:invitation:open",
            "course:invitation:reset", "course:invitation:close",
            "course:knowledge:list", "course:knowledge:query", "course:knowledge:create",
            "course:knowledge:update", "course:knowledge:move", "course:knowledge:prerequisite",
            "course:knowledge:status", "course:knowledge:delete", "course:knowledge:import",
            "course:task:list", "course:task:create", "course:task:query",
            "course:task:update", "course:task:publish", "course:task:delete",
            "course:task:withdraw", "course:task:progress",
            "course:analytics:query", "course:analytics:export",
            "course:material:list", "course:material:query", "course:material:upload",
            "course:material:update", "course:material:replace", "course:material:delete",
            "course:material:restore", "course:material:download",
            "course:rag:list", "course:rag:rebuild", "course:rag:retry",
            "course:rag:cancel", "course:rag:exclude",
            "course:rag:test",
            "course:qa:ask", "course:qa:list", "course:qa:query",
            "course:qa:update", "course:qa:delete", "course:qa:cancel",
            "course:qa:feedback", "course:qa:quality",
            "course:agent:task:generate",
            "course:task:grade", "course:agent:feedback:generate",
            "course:agent:summary:generate", "course:agent:setting:manage"
    );

    private static final Set<String> EXPECTED_M3_AI_ADMIN_PERMISSIONS = Set.of(
            "system:ai-model:list", "system:ai-model:query", "system:ai-model:create",
            "system:ai-model:update", "system:ai-model:delete", "system:ai-model:test",
            "system:ai-model:activate", "system:ai-model:disable",
            "system:ai-model:emergency-disable", "system:ai-model:emergency-restore",
            "system:ai-monitoring:query", "system:ai-monitoring:rebuild"
    );

    private static final Set<String> EXPECTED_M2_STUDENT_PERMISSIONS = Set.of(
            "course:course:list", "course:course:query", "course:member:leave",
            "course:invitation:preview", "course:invitation:join",
            "course:knowledge:list", "course:knowledge:query",
            "course:task:list", "course:task:query", "course:task:todo",
            "course:task:view", "course:task:complete", "course:task:history",
            "course:analytics:me",
            "course:material:list", "course:material:query", "course:material:download",
            "course:qa:ask", "course:qa:list", "course:qa:query",
            "course:qa:update", "course:qa:delete", "course:qa:cancel",
            "course:qa:feedback", "course:task:submit", "course:record:manage", "course:agent:record:generate",
            "course:plan:manage", "course:agent:plan:generate"
    );

    private static Set<String> expectedAdminPermissions() {
        Set<String> all = new HashSet<>(EXPECTED_M1_ADMIN_PERMISSIONS);
        all.addAll(EXPECTED_M3_AI_ADMIN_PERMISSIONS);
        return all;
    }

    @Test
    void emptyDatabaseMigrationIsIdempotentAndEnforcesConstraints() throws Exception {
        String dbUrl = envOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:5434/learnloop");
        String user = envOrDefault("DB_USERNAME", "learnloop");
        String password = System.getenv("DB_PASSWORD");

        String adminUrl = replaceDatabase(dbUrl, "postgres");
        String tempDb = "learnloop_m2_t01_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String tempUrl = replaceDatabase(dbUrl, tempDb);

        createDatabase(adminUrl, user, password, tempDb);
        try {
            Flyway flyway = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load();

            MigrateResult first = flyway.migrate();
            assertEquals(40, first.migrationsExecuted);

            MigrateResult second = flyway.migrate();
            assertEquals(0, second.migrationsExecuted);

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                Set<String> tables = queryStrings(stmt,
                        "SELECT tablename FROM pg_tables WHERE schemaname = 'public'");
                assertTrue(tables.containsAll(Set.of(
                        "sys_user", "sys_student_profile", "sys_teacher_profile",
                        "sys_role", "sys_permission", "sys_user_role", "sys_role_permission",
                        "sys_session", "sys_session_token", "sys_audit_log", "sys_audit_outbox",
                        "course", "course_member", "course_member_event", "course_invitation",
                        "knowledge_point", "knowledge_point_prerequisite",
                        "course_task", "course_task_knowledge_point", "course_task_assignment",
                        "course_task_progress", "course_task_event", "course_task_progress_event"
                )));
                assertTrue(tables.containsAll(Set.of(
                        "course_analytics_snapshot", "course_analytics_snapshot_detail",
                        "course_material", "course_material_file", "course_material_version",
                        "course_material_knowledge_point", "course_material_quota",
                        "course_material_idempotency", "course_material_access_log", "rag_index_job",
                        "rag_chunk_set", "rag_document_chunk", "rag_chunk_embedding",
                        "rag_course_index_state", "rag_course_rebuild_target",
                        "rag_conversation", "rag_conversation_material", "rag_qa_turn",
                        "rag_qa_evidence", "rag_qa_citation", "rag_qa_turn_history",
                        "rag_qa_feedback"
                )));
                assertTrue(tables.containsAll(Set.of(
                        "ai_model_config", "ai_model_config_version", "ai_embedding_space",
                        "ai_runtime_control", "ai_invocation_log", "ai_idempotency_record"
                )));
                assertTrue(tables.containsAll(Set.of("study_plan", "study_plan_item", "agent_draft", "study_plan_share")));
                assertTrue(queryStrings(stmt,
                        "SELECT indexname FROM pg_indexes WHERE schemaname='public'")
                        .containsAll(Set.of("uk_study_plan_active", "uk_plan_pending_draft")));
                assertEquals(1, queryInt(stmt,
                        "SELECT COUNT(*) FROM ai_runtime_control WHERE id = 1 AND global_disabled = FALSE AND version = 1"));

                // P3-01: verify chk_rag_qa_feedback_reason strictly rejects UNHELPFUL + NULL
                verifyFeedbackReasonConstraints(tempUrl, user, password);

                assertEquals(3, queryInt(stmt, "SELECT COUNT(*) FROM sys_role"));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_permission WHERE permission_code LIKE '%*%'"));

                Set<String> adminPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'admin'");
                assertEquals(expectedAdminPermissions(), adminPerms);
                assertEquals(0, adminPerms.stream().filter(c -> c.startsWith("course:")).count());

                Set<String> teacherPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'teacher'");
                assertEquals(EXPECTED_M2_TEACHER_PERMISSIONS, teacherPerms);
                assertEquals(0, teacherPerms.stream().filter(c -> c.startsWith("system:")).count());

                Set<String> studentPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'student'");
                assertEquals(EXPECTED_M2_STUDENT_PERMISSIONS, studentPerms);

                // Insert user with leading zeros
                stmt.executeUpdate("""
                        INSERT INTO sys_user (username, password_hash, real_name, user_type, status)
                        VALUES ('00AbC', '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '测试学生', 'student', 'ENABLED')
                        """);
                long userId = queryLong(stmt, "SELECT id FROM sys_user WHERE username = '00AbC'");

                stmt.executeUpdate("""
                        INSERT INTO sys_user (username, password_hash, real_name, user_type, status)
                        VALUES ('T00999', '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '测试教师', 'teacher', 'ENABLED')
                        """);
                long teacherId = queryLong(stmt, "SELECT id FROM sys_user WHERE username = 'T00999'");

                // Normalized case-insensitive + trimmed duplicate must fail
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO sys_user (username, password_hash, real_name, user_type, status)
                        VALUES ('  00abc  ', '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '重复', 'student', 'ENABLED')
                        """));

                // Invalid user_type CHECK
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO sys_user (username, password_hash, real_name, user_type, status)
                        VALUES ('bad_type', '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '坏类型', 'root', 'ENABLED')
                        """));

                // Wildcard permission CHECK
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO sys_permission (permission_code, permission_name) VALUES ('system:*', '通配')
                        """));

                // Duplicate user_role PK
                long studentRoleId = queryLong(stmt, "SELECT id FROM sys_role WHERE role_code = 'student'");
                stmt.executeUpdate("INSERT INTO sys_user_role (user_id, role_id) VALUES (" + userId + ", " + studentRoleId + ")");
                assertThrows(SQLException.class, () -> stmt.executeUpdate(
                        "INSERT INTO sys_user_role (user_id, role_id) VALUES (" + userId + ", " + studentRoleId + ")"));

                // Orphan FK rejected
                assertThrows(SQLException.class, () -> stmt.executeUpdate(
                        "INSERT INTO sys_student_profile (user_id, major) VALUES (99999999, 'CS')"));
                assertThrows(SQLException.class, () -> stmt.executeUpdate(
                        "INSERT INTO sys_teacher_profile (user_id, professional_title) VALUES (99999999, '教授')"));

                // ON DELETE RESTRICT protects referenced user
                assertThrows(SQLException.class, () -> stmt.executeUpdate(
                        "DELETE FROM sys_user WHERE id = " + userId));

                // V006 audit & retention indexes exist
                Set<String> auditIndexes = queryStrings(stmt,
                        "SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND tablename = 'sys_audit_log'");
                assertTrue(auditIndexes.containsAll(Set.of(
                        "idx_sys_audit_log_occurred_at_id",
                        "idx_sys_audit_log_target_time"
                )));

                // V007 course constraints: deferred FK rejects orphan owner on commit
                assertThrows(SQLException.class, () -> {
                    conn.setAutoCommit(false);
                    try (Statement txStmt = conn.createStatement()) {
                        txStmt.executeUpdate("""
                                INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id)
                                VALUES ('LL-2026-ORPHAN', '孤儿课', '1班', 2026, 'FIRST', %d)
                                """.formatted(teacherId));
                        conn.commit();
                    } catch (SQLException ex) {
                        conn.rollback();
                        throw ex;
                    } finally {
                        conn.setAutoCommit(true);
                    }
                });

                // Atomic insert of course + owner member succeeds
                conn.setAutoCommit(false);
                long courseId;
                try (Statement txStmt = conn.createStatement()) {
                    txStmt.executeUpdate("""
                            INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id, status)
                            VALUES ('LL-2026-AAA001', '数据库原理', '软件1班', 2026, 'FIRST', %d, 'ARCHIVED')
                            """.formatted(teacherId));
                    courseId = queryLong(txStmt, "SELECT id FROM course WHERE course_no = 'LL-2026-AAA001'");
                    txStmt.executeUpdate("""
                            INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                            VALUES (%d, %d, 'TEACHER', 'ACTIVE', 'COURSE_CREATE')
                            """.formatted(courseId, teacherId));
                    conn.commit();
                } finally {
                    conn.setAutoCommit(true);
                }

                // Duplicate course_no rejected
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id)
                        VALUES ('LL-2026-AAA001', '另一门课', '2班', 2026, 'FIRST', %d)
                        """.formatted(teacherId)));

                // Archived row still occupies offering unique index
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id)
                        VALUES ('LL-2026-AAA002', '  数据库原理  ', '软件1班', 2026, 'FIRST', %d)
                        """.formatted(teacherId)));

                // Invalid date range rejected
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id, start_date, end_date)
                        VALUES ('LL-2026-BADDT1', '日期错', '1班', 2026, 'FIRST', %d, '2026-10-01', '2026-09-01')
                        """.formatted(teacherId)));

                // Logically deleted row releases offering unique slot
                stmt.executeUpdate("UPDATE course SET deleted = TRUE WHERE id = " + courseId);
                long newCourseId;
                long secondCourseId;
                conn.setAutoCommit(false);
                try (Statement txStmt = conn.createStatement()) {
                    txStmt.executeUpdate("""
                            INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id)
                            VALUES ('LL-2026-AAA003', '数据库原理', '软件1班', 2026, 'FIRST', %d)
                            """.formatted(teacherId));
                    newCourseId = queryLong(txStmt, "SELECT id FROM course WHERE course_no = 'LL-2026-AAA003'");
                    txStmt.executeUpdate("""
                            INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                            VALUES (%d, %d, 'TEACHER', 'ACTIVE', 'COURSE_CREATE')
                            """.formatted(newCourseId, teacherId));
                    txStmt.executeUpdate("""
                            INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id)
                            VALUES ('LL-2026-AAA004', '数据库原理', '软件2班', 2026, 'FIRST', %d)
                            """.formatted(teacherId));
                    secondCourseId = queryLong(txStmt, "SELECT id FROM course WHERE course_no = 'LL-2026-AAA004'");
                    txStmt.executeUpdate("""
                            INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                            VALUES (%d, %d, 'TEACHER', 'ACTIVE', 'COURSE_CREATE')
                            """.formatted(secondCourseId, teacherId));
                    conn.commit();
                } finally {
                    conn.setAutoCommit(true);
                }

                // V011 course_invitation constraints
                String dummyVerifier = "a".repeat(64);
                // OPEN without required fields must fail
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO course_invitation (course_id, state)
                        VALUES (%d, 'OPEN')
                        """.formatted(newCourseId)));
                // CLOSED with leftover verifier must fail
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO course_invitation (course_id, code_verifier, state)
                        VALUES (%d, '%s', 'CLOSED')
                        """.formatted(newCourseId, dummyVerifier)));
                // Valid OPEN row succeeds
                stmt.executeUpdate("""
                        INSERT INTO course_invitation (course_id, code_verifier, code_hint, state, expires_at, issued_by, issued_at, version)
                        VALUES (%d, '%s', 'AB****89', 'OPEN', CURRENT_TIMESTAMP AT TIME ZONE 'UTC' + INTERVAL '7 days', %d, CURRENT_TIMESTAMP AT TIME ZONE 'UTC', 1)
                        """.formatted(newCourseId, dummyVerifier, teacherId));
                // Duplicate OPEN verifier across courses must fail
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO course_invitation (course_id, code_verifier, code_hint, state, expires_at, issued_by, issued_at, version)
                        VALUES (%d, '%s', 'AB****89', 'OPEN', CURRENT_TIMESTAMP AT TIME ZONE 'UTC' + INTERVAL '7 days', %d, CURRENT_TIMESTAMP AT TIME ZONE 'UTC', 1)
                        """.formatted(secondCourseId, dummyVerifier, teacherId)));
                // CLOSED rows with NULL verifier coexist without conflict
                stmt.executeUpdate("""
                        UPDATE course_invitation
                        SET state = 'CLOSED', code_verifier = NULL, code_hint = NULL, expires_at = NULL, version = version + 1
                        WHERE course_id = %d
                        """.formatted(newCourseId));
                stmt.executeUpdate("""
                        INSERT INTO course_invitation (course_id, state, issued_by, issued_at, version)
                        VALUES (%d, 'CLOSED', %d, CURRENT_TIMESTAMP AT TIME ZONE 'UTC', 1)
                        """.formatted(secondCourseId, teacherId));

                // V013 knowledge_point & knowledge_point_prerequisite constraints
                // 1) Root-level POINT and CHAPTER succeed; root sibling duplicate name (case/trim insensitive) rejected
                stmt.executeUpdate("""
                        INSERT INTO knowledge_point (course_id, parent_id, node_type, name, difficulty, estimated_minutes, is_key_point, sort_order)
                        VALUES (%d, NULL, 'POINT', '根层基础点', 'BASIC', 25, TRUE, 0)
                        """.formatted(newCourseId));
                long rootPointId = queryLong(stmt, "SELECT id FROM knowledge_point WHERE course_id = " + newCourseId + " AND name = '根层基础点'");
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO knowledge_point (course_id, parent_id, node_type, name, sort_order)
                        VALUES (%d, NULL, 'CHAPTER', '  根层基础点  ', 1)
                        """.formatted(newCourseId)));

                // 2) CHAPTER cannot carry POINT-only attributes or ARCHIVED status
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO knowledge_point (course_id, parent_id, node_type, name, difficulty, sort_order)
                        VALUES (%d, NULL, 'CHAPTER', '非法属性章节', 'BASIC', 1)
                        """.formatted(newCourseId)));
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO knowledge_point (course_id, parent_id, node_type, name, status, sort_order)
                        VALUES (%d, NULL, 'CHAPTER', '非法停用章节', 'ARCHIVED', 1)
                        """.formatted(newCourseId)));

                // 3) Child sibling uniqueness + logically deleted row releases sibling name slot
                stmt.executeUpdate("""
                        INSERT INTO knowledge_point (course_id, parent_id, node_type, name, sort_order)
                        VALUES (%d, NULL, 'CHAPTER', '第一章', 1)
                        """.formatted(newCourseId));
                long chapter1Id = queryLong(stmt, "SELECT id FROM knowledge_point WHERE course_id = " + newCourseId + " AND name = '第一章'");
                stmt.executeUpdate("""
                        INSERT INTO knowledge_point (course_id, parent_id, node_type, name, sort_order)
                        VALUES (%d, %d, 'POINT', 'SQL 查询', 0)
                        """.formatted(newCourseId, chapter1Id));
                long pointAId = queryLong(stmt, "SELECT id FROM knowledge_point WHERE course_id = " + newCourseId + " AND parent_id = " + chapter1Id + " AND name = 'SQL 查询'");
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO knowledge_point (course_id, parent_id, node_type, name, sort_order)
                        VALUES (%d, %d, 'POINT', 'sql 查询', 1)
                        """.formatted(newCourseId, chapter1Id)));

                // Soft-deleted row releases sibling unique slot
                stmt.executeUpdate("UPDATE knowledge_point SET deleted = TRUE WHERE id = " + rootPointId);
                stmt.executeUpdate("""
                        INSERT INTO knowledge_point (course_id, parent_id, node_type, name, sort_order)
                        VALUES (%d, NULL, 'POINT', '根层基础点', 2)
                        """.formatted(newCourseId));
                long rootPoint2Id = queryLong(stmt, "SELECT id FROM knowledge_point WHERE course_id = " + newCourseId + " AND name = '根层基础点' AND deleted = FALSE");

                // 4) Composite FK (course_id, id) rejects cross-course parent & cross-course prerequisite
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO knowledge_point (course_id, parent_id, node_type, name, sort_order)
                        VALUES (%d, %d, 'POINT', '跨课父节点', 0)
                        """.formatted(secondCourseId, chapter1Id)));
                stmt.executeUpdate("""
                        INSERT INTO knowledge_point (course_id, parent_id, node_type, name, sort_order)
                        VALUES (%d, NULL, 'POINT', '二课知识点', 0)
                        """.formatted(secondCourseId));
                long otherCoursePointId = queryLong(stmt, "SELECT id FROM knowledge_point WHERE course_id = " + secondCourseId + " AND name = '二课知识点'");

                // Self prerequisite rejected
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO knowledge_point_prerequisite (course_id, point_id, prerequisite_id)
                        VALUES (%d, %d, %d)
                        """.formatted(newCourseId, pointAId, pointAId)));

                // Cross-course prerequisite rejected by composite FK
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO knowledge_point_prerequisite (course_id, point_id, prerequisite_id)
                        VALUES (%d, %d, %d)
                        """.formatted(newCourseId, pointAId, otherCoursePointId)));

                // Valid same-course prerequisite succeeds and ON DELETE RESTRICT protects node
                stmt.executeUpdate("""
                        INSERT INTO knowledge_point_prerequisite (course_id, point_id, prerequisite_id)
                        VALUES (%d, %d, %d)
                        """.formatted(newCourseId, pointAId, rootPoint2Id));
                assertThrows(SQLException.class, () -> stmt.executeUpdate(
                        "DELETE FROM knowledge_point WHERE id = " + rootPoint2Id));

                // V016 course_task composite FK & CHECK constraints
                // 1) Minute-start alignment CHECK rejects non-zero seconds
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO course_task (course_id, title, due_at, created_by, updated_by)
                        VALUES (%d, '秒级截止', '2026-12-28 15:59:30', %d, %d)
                        """.formatted(newCourseId, teacherId, teacherId)));
                // 2) Published task requires non-blank title/instructions/task_type/published_by/published_at
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO course_task (course_id, title, status, created_by, updated_by)
                        VALUES (%d, '缺字段发布', 'PUBLISHED', %d, %d)
                        """.formatted(newCourseId, teacherId, teacherId)));
                // 3) Valid draft task + composite FK rejects cross-course knowledge point
                stmt.executeUpdate("""
                        INSERT INTO course_task (course_id, title, created_by, updated_by)
                        VALUES (%d, '合法草稿', %d, %d)
                        """.formatted(newCourseId, teacherId, teacherId));
                long draftTaskId = queryLong(stmt, "SELECT id FROM course_task WHERE course_id = " + newCourseId + " AND title = '合法草稿'");
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO course_task_knowledge_point (course_id, task_id, point_id)
                        VALUES (%d, %d, %d)
                        """.formatted(newCourseId, draftTaskId, otherCoursePointId)));
                stmt.executeUpdate("""
                        INSERT INTO course_task_knowledge_point (course_id, task_id, point_id)
                        VALUES (%d, %d, %d)
                        """.formatted(newCourseId, draftTaskId, rootPoint2Id));
                assertThrows(SQLException.class, () -> stmt.executeUpdate(
                        "DELETE FROM knowledge_point WHERE id = " + rootPoint2Id));

                // V023 AI model tables constraints
                stmt.executeUpdate("INSERT INTO ai_model_config (model_type, name) VALUES ('CHAT', '主对话模型')");
                long chatConfigId = queryLong(stmt, "SELECT id FROM ai_model_config WHERE name = '主对话模型'");
                stmt.executeUpdate("""
                        INSERT INTO ai_model_config_version
                            (config_id, model_type, version_no, provider, base_url, model_name,
                             credential_present, timeout_ms, max_retries, temperature, max_output_tokens,
                             context_window, stream_enabled, reasoning_compat)
                        VALUES (%d, 'CHAT', 1, 'OPENAI_COMPATIBLE', 'https://api.example.com', 'chat-model',
                                FALSE, 60000, 1, 0.2, 2048, 8192, FALSE, 'NONE')
                        """.formatted(chatConfigId));
                // Duplicate (config_id, version_no) rejected
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO ai_model_config_version
                            (config_id, model_type, version_no, provider, base_url, model_name,
                             credential_present, timeout_ms, max_retries, temperature, max_output_tokens,
                             context_window, stream_enabled, reasoning_compat)
                        VALUES (%d, 'CHAT', 1, 'OPENAI_COMPATIBLE', 'https://api.example.com', 'chat-model',
                                FALSE, 60000, 1, 0.2, 2048, 8192, FALSE, 'NONE')
                        """.formatted(chatConfigId)));
                // Second DRAFT for the same config rejected by partial unique index
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO ai_model_config_version
                            (config_id, model_type, version_no, provider, base_url, model_name,
                             credential_present, timeout_ms, max_retries, temperature, max_output_tokens,
                             context_window, stream_enabled, reasoning_compat)
                        VALUES (%d, 'CHAT', 2, 'OPENAI_COMPATIBLE', 'https://api.example.com', 'chat-model',
                                FALSE, 60000, 1, 0.2, 2048, 8192, FALSE, 'NONE')
                        """.formatted(chatConfigId)));
                // Credential partial fields rejected
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO ai_model_config_version
                            (config_id, model_type, version_no, provider, base_url, model_name,
                             credential_present, credential_ciphertext, timeout_ms, max_retries, temperature,
                             max_output_tokens, context_window, stream_enabled, reasoning_compat)
                        VALUES (%d, 'CHAT', 2, 'OPENAI_COMPATIBLE', 'https://api.example.com', 'chat-model',
                                TRUE, 'cipher-only', 60000, 1, 0.2, 2048, 8192, FALSE, 'NONE')
                        """.formatted(chatConfigId)));
                // Chat version must not carry embedding-only fields
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO ai_model_config_version
                            (config_id, model_type, version_no, provider, base_url, model_name,
                             credential_present, timeout_ms, max_retries, temperature, max_output_tokens,
                             context_window, stream_enabled, reasoning_compat, dimensions)
                        VALUES (%d, 'CHAT', 2, 'OPENAI_COMPATIBLE', 'https://api.example.com', 'chat-model',
                                FALSE, 60000, 1, 0.2, 2048, 8192, FALSE, 'NONE', 8)
                        """.formatted(chatConfigId)));
                // Cross-type composite FK rejected
                stmt.executeUpdate("INSERT INTO ai_model_config (model_type, name) VALUES ('EMBEDDING', '向量模型')");
                long embConfigId = queryLong(stmt, "SELECT id FROM ai_model_config WHERE name = '向量模型'");
                assertThrows(SQLException.class, () -> stmt.executeUpdate("""
                        INSERT INTO ai_model_config_version
                            (config_id, model_type, version_no, provider, base_url, model_name,
                             credential_present, timeout_ms, max_retries, dimensions, max_input_length,
                             max_batch_size, output_dimensions_enabled, input_processing_version)
                        VALUES (%d, 'EMBEDDING', 1, 'OPENAI_COMPATIBLE', 'https://api.example.com', 'emb-model',
                                FALSE, 30000, 2, 8, 512, 16, FALSE, 'v1')
                        """.formatted(chatConfigId)));
                stmt.executeUpdate("""
                        INSERT INTO ai_model_config_version
                            (config_id, model_type, version_no, provider, base_url, model_name,
                             credential_present, timeout_ms, max_retries, dimensions, max_input_length,
                             max_batch_size, output_dimensions_enabled, input_processing_version)
                        VALUES (%d, 'EMBEDDING', 1, 'OPENAI_COMPATIBLE', 'https://api.example.com', 'emb-model',
                                FALSE, 30000, 2, 8, 512, 16, FALSE, 'v1')
                        """.formatted(embConfigId));
                long embVersionId = queryLong(stmt, "SELECT id FROM ai_model_config_version WHERE config_id = " + embConfigId);
                // ACTIVE embedding version requires embedding_space_id
                assertThrows(SQLException.class, () -> stmt.executeUpdate(
                        "UPDATE ai_model_config_version SET status = 'ACTIVE' WHERE id = " + embVersionId));
                // Runtime control CHECK rejects invalid disabled state
                assertThrows(SQLException.class, () -> stmt.executeUpdate(
                        "UPDATE ai_runtime_control SET global_disabled = TRUE WHERE id = 1"));
                assertThrows(SQLException.class, () -> stmt.executeUpdate(
                        "INSERT INTO ai_runtime_control (id) VALUES (2)"));
            }
        } finally {
            dropDatabase(adminUrl, user, password, tempDb);
        }
    }

    @Test
    void upgradeFromV006PreservesM1DataAndGrantsCoursePermissions() throws Exception {
        String dbUrl = envOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:5434/learnloop");
        String user = envOrDefault("DB_USERNAME", "learnloop");
        String password = System.getenv("DB_PASSWORD");

        String adminUrl = replaceDatabase(dbUrl, "postgres");
        String tempDb = "learnloop_m2_upg_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String tempUrl = replaceDatabase(dbUrl, tempDb);

        createDatabase(adminUrl, user, password, tempDb);
        try {
            Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .target("006")
                    .load()
                    .migrate();

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("""
                        INSERT INTO sys_user (username, password_hash, real_name, user_type, status)
                        VALUES ('00123', '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '存量用户', 'student', 'ENABLED')
                        """);
                long uid = queryLong(stmt, "SELECT id FROM sys_user WHERE username = '00123'");
                stmt.executeUpdate("""
                        INSERT INTO sys_session (user_id, client_type, login_at, last_active_at, expires_at)
                        VALUES (%d, 'Mobile', '2026-01-01 10:00:00', '2026-01-01 10:05:00', '2026-01-15 10:00:00')
                        """.formatted(uid));
                stmt.executeUpdate("""
                        INSERT INTO sys_audit_log (event_id, event_type, actor_user_id, result, detail, occurred_at)
                        VALUES ('m1-keep-evt-1', 'LOGIN_SUCCESS', %d, 'SUCCESS', '{}'::jsonb, '2026-01-01 10:00:00')
                        """.formatted(uid));
            }

            MigrateResult upgrade = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(34, upgrade.migrationsExecuted);

            MigrateResult rerun = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(0, rerun.migrationsExecuted);

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_user WHERE username = '00123'"));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_session"));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_audit_log WHERE event_id = 'm1-keep-evt-1'"));

                Set<String> adminPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'admin'");
                assertEquals(expectedAdminPermissions(), adminPerms);
                assertEquals(0, adminPerms.stream().filter(c -> c.startsWith("course:")).count());

                Set<String> teacherPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'teacher'");
                assertEquals(EXPECTED_M2_TEACHER_PERMISSIONS, teacherPerms);

                Set<String> studentPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'student'");
                assertEquals(EXPECTED_M2_STUDENT_PERMISSIONS, studentPerms);
            }
        } finally {
            dropDatabase(adminUrl, user, password, tempDb);
        }
    }

    @Test
    void incrementalUpgradePreservesExistingUsers() throws Exception {
        String dbUrl = envOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:5434/learnloop");
        String user = envOrDefault("DB_USERNAME", "learnloop");
        String password = System.getenv("DB_PASSWORD");

        String adminUrl = replaceDatabase(dbUrl, "postgres");
        String tempDb = "learnloop_m1_upg_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String tempUrl = replaceDatabase(dbUrl, tempDb);

        createDatabase(adminUrl, user, password, tempDb);
        try {
            Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .target("001")
                    .load()
                    .migrate();

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("""
                        INSERT INTO sys_user (username, password_hash, real_name, user_type, status)
                        VALUES ('00123', '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '存量用户', 'student', 'ENABLED')
                        """);
            }

            MigrateResult upgrade = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(39, upgrade.migrationsExecuted);

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_user WHERE username = '00123'"));
                assertEquals(3, queryInt(stmt, "SELECT COUNT(*) FROM sys_role"));
            }
        } finally {
            dropDatabase(adminUrl, user, password, tempDb);
        }
    }

    @Test
    void upgradeFromV012PreservesM21CoursesAndAddsKnowledgeTablesAndPermissions() throws Exception {
        String dbUrl = envOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:5434/learnloop");
        String user = envOrDefault("DB_USERNAME", "learnloop");
        String password = System.getenv("DB_PASSWORD");

        String adminUrl = replaceDatabase(dbUrl, "postgres");
        String tempDb = "learnloop_m22_upg_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String tempUrl = replaceDatabase(dbUrl, tempDb);

        createDatabase(adminUrl, user, password, tempDb);
        try {
            Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .target("012")
                    .load()
                    .migrate();

            long courseId;
            try (Connection conn = DriverManager.getConnection(tempUrl, user, password)) {
                conn.setAutoCommit(false);
                try (Statement stmt = conn.createStatement()) {
                    stmt.executeUpdate("""
                            INSERT INTO sys_user (username, password_hash, real_name, user_type, status)
                            VALUES ('T20001', '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '存量教师', 'teacher', 'ENABLED')
                            """);
                    long tid = queryLong(stmt, "SELECT id FROM sys_user WHERE username = 'T20001'");
                    stmt.executeUpdate("""
                            INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id, status)
                            VALUES ('LL-2026-KEEP01', '存量课程', '1班', 2026, 'FIRST', %d, 'ONGOING')
                            """.formatted(tid));
                    courseId = queryLong(stmt, "SELECT id FROM course WHERE course_no = 'LL-2026-KEEP01'");
                    stmt.executeUpdate("""
                            INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                            VALUES (%d, %d, 'TEACHER', 'ACTIVE', 'COURSE_CREATE')
                            """.formatted(courseId, tid));
                    conn.commit();
                } finally {
                    conn.setAutoCommit(true);
                }
            }

            MigrateResult upgrade = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(28, upgrade.migrationsExecuted);

            MigrateResult rerun = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(0, rerun.migrationsExecuted);

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course WHERE id = " + courseId));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_member WHERE course_id = " + courseId));
                Set<String> tables = queryStrings(stmt, "SELECT tablename FROM pg_tables WHERE schemaname = 'public'");
                assertTrue(tables.containsAll(Set.of(
                        "knowledge_point", "knowledge_point_prerequisite",
                        "course_task", "course_task_knowledge_point", "course_task_assignment",
                        "course_task_progress", "course_task_event", "course_task_progress_event"
                )));
                assertTrue(tables.containsAll(Set.of(
                        "course_analytics_snapshot", "course_analytics_snapshot_detail",
                        "course_material", "course_material_file", "course_material_version",
                        "course_material_knowledge_point", "course_material_quota",
                        "course_material_idempotency", "course_material_access_log", "rag_index_job"
                )));

                Set<String> teacherPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'teacher'");
                assertEquals(EXPECTED_M2_TEACHER_PERMISSIONS, teacherPerms);
                Set<String> adminPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'admin'");
                assertEquals(expectedAdminPermissions(), adminPerms);
                Set<String> studentPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'student'");
                assertEquals(EXPECTED_M2_STUDENT_PERMISSIONS, studentPerms);
            }
        } finally {
            dropDatabase(adminUrl, user, password, tempDb);
        }
    }

    @Test
    void upgradeFromV015PreservesM22DataAndAddsTaskTablesAndPermissions() throws Exception {
        String dbUrl = envOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:5434/learnloop");
        String user = envOrDefault("DB_USERNAME", "learnloop");
        String password = System.getenv("DB_PASSWORD");

        String adminUrl = replaceDatabase(dbUrl, "postgres");
        String tempDb = "learnloop_m23_upg_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String tempUrl = replaceDatabase(dbUrl, tempDb);

        createDatabase(adminUrl, user, password, tempDb);
        try {
            Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .target("015")
                    .load()
                    .migrate();

            long courseId;
            long studentId;
            long pointId;
            try (Connection conn = DriverManager.getConnection(tempUrl, user, password)) {
                conn.setAutoCommit(false);
                try (Statement stmt = conn.createStatement()) {
                    stmt.executeUpdate("""
                            INSERT INTO sys_user (username, password_hash, real_name, user_type, status)
                            VALUES ('T23001', '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '存量教师', 'teacher', 'ENABLED')
                            """);
                    long tid = queryLong(stmt, "SELECT id FROM sys_user WHERE username = 'T23001'");
                    stmt.executeUpdate("""
                            INSERT INTO sys_user (username, password_hash, real_name, user_type, status)
                            VALUES ('2023009001', '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '存量学生', 'student', 'ENABLED')
                            """);
                    studentId = queryLong(stmt, "SELECT id FROM sys_user WHERE username = '2023009001'");
                    stmt.executeUpdate("""
                            INSERT INTO course (course_no, name, class_name, academic_year, term, owner_user_id, status)
                            VALUES ('LL-2026-V01501', 'V015存量课程', '1班', 2026, 'FIRST', %d, 'ONGOING')
                            """.formatted(tid));
                    courseId = queryLong(stmt, "SELECT id FROM course WHERE course_no = 'LL-2026-V01501'");
                    stmt.executeUpdate("""
                            INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                            VALUES (%d, %d, 'TEACHER', 'ACTIVE', 'COURSE_CREATE'),
                                   (%d, %d, 'STUDENT', 'ACTIVE', 'STUDENT_SINGLE_ADD')
                            """.formatted(courseId, tid, courseId, studentId));
                    stmt.executeUpdate("""
                            INSERT INTO knowledge_point (course_id, parent_id, node_type, name, sort_order)
                            VALUES (%d, NULL, 'POINT', '存量知识点', 0)
                            """.formatted(courseId));
                    pointId = queryLong(stmt, "SELECT id FROM knowledge_point WHERE course_id = " + courseId);
                    conn.commit();
                } finally {
                    conn.setAutoCommit(true);
                }
            }

            MigrateResult upgrade = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(25, upgrade.migrationsExecuted);

            MigrateResult rerun = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(0, rerun.migrationsExecuted);

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course WHERE id = " + courseId));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM course_member WHERE course_id = " + courseId + " AND user_id = " + studentId + " AND member_status = 'ACTIVE'"));
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM knowledge_point WHERE id = " + pointId));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task"));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM course_task_assignment"));

                Set<String> tables = queryStrings(stmt, "SELECT tablename FROM pg_tables WHERE schemaname = 'public'");
                assertTrue(tables.containsAll(Set.of(
                        "course_task", "course_task_knowledge_point", "course_task_assignment",
                        "course_task_progress", "course_task_event", "course_task_progress_event"
                )));
                assertTrue(tables.containsAll(Set.of(
                        "course_analytics_snapshot", "course_analytics_snapshot_detail",
                        "course_material", "course_material_file", "course_material_version",
                        "course_material_knowledge_point", "course_material_quota",
                        "course_material_idempotency", "course_material_access_log", "rag_index_job"
                )));

                Set<String> teacherPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'teacher'");
                assertEquals(EXPECTED_M2_TEACHER_PERMISSIONS, teacherPerms);
                Set<String> adminPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'admin'");
                assertEquals(expectedAdminPermissions(), adminPerms);
                Set<String> studentPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'student'");
                assertEquals(EXPECTED_M2_STUDENT_PERMISSIONS, studentPerms);
            }
        } finally {
            dropDatabase(adminUrl, user, password, tempDb);
        }
    }

    @Test
    void upgradeFromV017AddsStudentTaskAndWithdrawProgressPermissions() throws Exception {
        String dbUrl = envOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:5434/learnloop");
        String user = envOrDefault("DB_USERNAME", "learnloop");
        String password = System.getenv("DB_PASSWORD");

        String adminUrl = replaceDatabase(dbUrl, "postgres");
        String tempDb = "learnloop_m23_t08_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String tempUrl = replaceDatabase(dbUrl, tempDb);

        createDatabase(adminUrl, user, password, tempDb);
        try {
            Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .target("017")
                    .load()
                    .migrate();

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                Set<String> before = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'student'");
                assertEquals(7, before.size());
                assertEquals(0, before.stream().filter(c -> c.startsWith("course:task:")).count());
            }

            MigrateResult upgrade = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(23, upgrade.migrationsExecuted);

            MigrateResult rerun = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(0, rerun.migrationsExecuted);

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                Set<String> teacherPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'teacher'");
                assertEquals(EXPECTED_M2_TEACHER_PERMISSIONS, teacherPerms);
                assertEquals(0, teacherPerms.stream().filter(c -> Set.of(
                        "course:task:todo", "course:task:view", "course:task:complete", "course:task:history"
                ).contains(c)).count());
                Set<String> adminPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'admin'");
                assertEquals(expectedAdminPermissions(), adminPerms);
                Set<String> studentPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'student'");
                assertEquals(EXPECTED_M2_STUDENT_PERMISSIONS, studentPerms);
                assertEquals(29, studentPerms.size());
            }
        } finally {
            dropDatabase(adminUrl, user, password, tempDb);
        }
    }

    @Test
    void upgradeFromV022AddsAiAndMaterialTablesPermissionsAndIndexes() throws Exception {
        String dbUrl = envOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:5434/learnloop");
        String user = envOrDefault("DB_USERNAME", "learnloop");
        String password = System.getenv("DB_PASSWORD");

        String adminUrl = replaceDatabase(dbUrl, "postgres");
        String tempDb = "learnloop_m3_t01_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String tempUrl = replaceDatabase(dbUrl, tempDb);

        createDatabase(adminUrl, user, password, tempDb);
        try {
            Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .target("022")
                    .load()
                    .migrate();

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                assertTrue(queryStrings(stmt,
                        "SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename IN ('course_material', 'ai_model_config')"
                ).isEmpty());
                assertEquals(0, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_permission WHERE permission_code LIKE 'course:material:%'"));
                assertEquals(0, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_permission WHERE permission_code LIKE 'system:ai-model:%'"));
                assertEquals(0, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_permission WHERE permission_code LIKE 'course:rag:%'"));
            }

            MigrateResult upgrade = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(18, upgrade.migrationsExecuted);

            MigrateResult rerun = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            assertEquals(0, rerun.migrationsExecuted);

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                Set<String> tables = queryStrings(stmt,
                        "SELECT tablename FROM pg_tables WHERE schemaname = 'public'");
                assertTrue(tables.containsAll(Set.of(
                        "course_material", "course_material_file", "course_material_version",
                        "course_material_knowledge_point", "course_material_quota",
                        "course_material_idempotency", "course_material_access_log", "rag_index_job",
                        "ai_model_config", "ai_model_config_version", "ai_embedding_space",
                        "ai_runtime_control", "ai_invocation_log", "ai_idempotency_record",
                        "rag_chunk_set", "rag_document_chunk", "rag_chunk_embedding",
                        "rag_course_index_state", "rag_course_rebuild_target",
                        "rag_conversation", "rag_conversation_material", "rag_qa_turn",
                        "rag_qa_evidence", "rag_qa_citation", "rag_qa_turn_history",
                        "rag_qa_feedback"
                )));

                Set<String> indexes = queryStrings(stmt,
                        "SELECT indexname FROM pg_indexes WHERE schemaname = 'public'");
                assertTrue(indexes.containsAll(Set.of(
                        "uk_course_material_file_course_sha256",
                        "uk_course_material_version_current",
                        "uk_course_material_version_candidate",
                        "uk_course_material_idempotency_key",
                        "uk_rag_index_job_active_version"
                )));

                assertEquals(8, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_permission WHERE permission_code LIKE 'course:material:%'"));
                assertEquals(0, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_permission WHERE permission_code LIKE '%*%'"));
                assertEquals(6, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_permission WHERE permission_code LIKE 'course:rag:%'"));
                assertEquals(6, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE p.permission_code LIKE 'course:rag:%' AND r.role_code = 'teacher'"));
                assertEquals(0, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE p.permission_code LIKE 'course:rag:%' AND r.role_code <> 'teacher'"));
                assertEquals(8, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_permission WHERE permission_code LIKE 'course:qa:%'"));
                assertEquals(15, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE p.permission_code LIKE 'course:qa:%' AND r.role_code IN ('teacher', 'student')"));
                assertEquals(0, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE p.permission_code LIKE 'course:qa:%' AND r.role_code = 'admin'"));
                assertEquals(2, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_permission WHERE permission_code LIKE 'system:ai-monitoring:%'"));
                assertEquals(2, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE p.permission_code LIKE 'system:ai-monitoring:%' AND r.role_code = 'admin'"));
                assertEquals(0, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE p.permission_code LIKE 'system:ai-monitoring:%' AND r.role_code <> 'admin'"));

                Set<String> teacherPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'teacher'");
                assertEquals(EXPECTED_M2_TEACHER_PERMISSIONS, teacherPerms);
                Set<String> studentPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'student'");
                assertEquals(EXPECTED_M2_STUDENT_PERMISSIONS, studentPerms);
                Set<String> adminPerms = queryStrings(stmt,
                        "SELECT p.permission_code FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE r.role_code = 'admin'");
                assertEquals(expectedAdminPermissions(), adminPerms);
                assertEquals(0, adminPerms.stream().filter(c -> c.startsWith("course:material:")).count());
                assertEquals(0, adminPerms.stream().filter(c -> c.startsWith("course:rag:")).count());
            }
        } finally {
            dropDatabase(adminUrl, user, password, tempDb);
        }
    }

    private static void verifyFeedbackReasonConstraints(String tempUrl, String user, String password) throws SQLException {
        try (Connection conn = DriverManager.getConnection(tempUrl, user, password)) {
            long uid;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO sys_user (username, password_hash, real_name, user_type, status, must_change_password)
                    VALUES ('chk_fb_stu', 'x', '约束测试学生', 'student', 'ENABLED', FALSE) RETURNING id
                    """); ResultSet rs = ps.executeQuery()) {
                rs.next();
                uid = rs.getLong(1);
            }
            conn.setAutoCommit(false);
            try (Statement s = conn.createStatement()) {
                s.execute("SET CONSTRAINTS fk_course_owner_member DEFERRED");
            }
            long cid;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO course (course_no, name, class_name, academic_year, term, start_date, end_date, owner_user_id, status, lifecycle_history)
                    VALUES ('CHK-FB', '约束测试课', '一班', 2026, 'FIRST', CURRENT_DATE, CURRENT_DATE + 30, ?, 'ONGOING', '[]'::jsonb) RETURNING id
                    """)) {
                ps.setLong(1, uid);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    cid = rs.getLong(1);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO course_member (course_id, user_id, member_role, member_status, join_source)
                    VALUES (?, ?, 'TEACHER', 'ACTIVE', 'COURSE_CREATE')
                    """)) {
                ps.setLong(1, cid);
                ps.setLong(2, uid);
                ps.executeUpdate();
            }
            conn.commit();
            conn.setAutoCommit(true);

            long convId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO rag_conversation (course_id, user_id, title, scope_type)
                    VALUES (?, ?, '约束会话', 'ALL_COURSE') RETURNING id
                    """)) {
                ps.setLong(1, cid);
                ps.setLong(2, uid);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    convId = rs.getLong(1);
                }
            }
            long t1 = insertFeedbackConstraintTurn(conn, cid, convId, uid, "k1");
            long t2 = insertFeedbackConstraintTurn(conn, cid, convId, uid, "k2");

            assertCheckViolation(conn, cid, convId, t1, uid, "UNHELPFUL", null);
            assertCheckViolation(conn, cid, convId, t1, uid, "UNHELPFUL", "BOGUS");
            assertCheckViolation(conn, cid, convId, t1, uid, "HELPFUL", "INACCURATE");

            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO rag_qa_feedback (course_id, conversation_id, turn_id, user_id, rating, reason_code)
                    VALUES (?, ?, ?, ?, 'HELPFUL', NULL), (?, ?, ?, ?, 'UNHELPFUL', 'INACCURATE')
                    """)) {
                ps.setLong(1, cid);
                ps.setLong(2, convId);
                ps.setLong(3, t1);
                ps.setLong(4, uid);
                ps.setLong(5, cid);
                ps.setLong(6, convId);
                ps.setLong(7, t2);
                ps.setLong(8, uid);
                assertEquals(2, ps.executeUpdate());
            }
        }
    }

    private static long insertFeedbackConstraintTurn(Connection conn, long cid, long convId, long uid, String key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO rag_qa_turn (
                    course_id, conversation_id, user_id, request_key, request_hash, question,
                    execution_status, business_result, accepted_at, deadline_at, auth_session_id
                ) VALUES (?, ?, ?, ?, ?, 'q', 'COMPLETED', 'ANSWERED', CURRENT_TIMESTAMP AT TIME ZONE 'UTC',
                          (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') + INTERVAL '3 minutes', 1) RETURNING id
                """)) {
            ps.setLong(1, cid);
            ps.setLong(2, convId);
            ps.setLong(3, uid);
            ps.setString(4, key);
            ps.setString(5, "a".repeat(64));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static void assertCheckViolation(Connection conn, long cid, long convId, long turnId,
                                             long uid, String rating, String reasonCode) {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO rag_qa_feedback (course_id, conversation_id, turn_id, user_id, rating, reason_code)
                VALUES (?, ?, ?, ?, ?, ?)
                """)) {
            ps.setLong(1, cid);
            ps.setLong(2, convId);
            ps.setLong(3, turnId);
            ps.setLong(4, uid);
            ps.setString(5, rating);
            if (reasonCode == null) {
                ps.setNull(6, java.sql.Types.VARCHAR);
            } else {
                ps.setString(6, reasonCode);
            }
            ps.executeUpdate();
            throw new AssertionError("Expected CHECK violation for " + rating + " / " + reasonCode);
        } catch (SQLException ex) {
            assertEquals("23514", ex.getSQLState(), "Unexpected SQLState for " + rating + "/" + reasonCode);
        }
    }

    private static String envOrDefault(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val;
    }

    private static String replaceDatabase(String jdbcUrl, String dbName) {
        int lastSlash = jdbcUrl.lastIndexOf('/');
        if (lastSlash < 0) {
            return DEFAULT_ADMIN_URL;
        }
        int queryIdx = jdbcUrl.indexOf('?', lastSlash);
        String suffix = queryIdx >= 0 ? jdbcUrl.substring(queryIdx) : "";
        return jdbcUrl.substring(0, lastSlash + 1) + dbName + suffix;
    }

    private static void createDatabase(String adminUrl, String user, String password, String dbName) throws SQLException {
        try (Connection conn = DriverManager.getConnection(adminUrl, user, password);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("CREATE DATABASE \"" + dbName + "\"");
        }
        String targetUrl = replaceDatabase(adminUrl, dbName);
        try (Connection conn = DriverManager.getConnection(targetUrl, user, password);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("CREATE EXTENSION IF NOT EXISTS vector");
        }
    }

    private static void dropDatabase(String adminUrl, String user, String password, String dbName) {
        try (Connection conn = DriverManager.getConnection(adminUrl, user, password);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(
                    "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '" + dbName + "' AND pid <> pg_backend_pid()");
            stmt.executeUpdate("DROP DATABASE IF EXISTS \"" + dbName + "\"");
        } catch (SQLException ignored) {
            // best-effort cleanup
        }
    }

    private static Set<String> queryStrings(Statement stmt, String sql) throws SQLException {
        Set<String> result = new HashSet<>();
        try (ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                result.add(rs.getString(1));
            }
        }
        return result;
    }

    private static int queryInt(Statement stmt, String sql) throws SQLException {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static long queryLong(Statement stmt, String sql) throws SQLException {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
