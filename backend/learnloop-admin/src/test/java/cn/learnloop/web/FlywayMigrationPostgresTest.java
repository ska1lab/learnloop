package cn.learnloop.web;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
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
 * 真实 PostgreSQL 迁移与约束集成测试。
 * <p>每次创建临时隔离数据库并在测试结束时清理，不污染共享开发库。</p>
 */
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
class FlywayMigrationPostgresTest {

    private static final String DEFAULT_ADMIN_URL = "jdbc:postgresql://127.0.0.1:5434/postgres";

    @Test
    void emptyDatabaseMigrationIsIdempotentAndEnforcesConstraints() throws Exception {
        String dbUrl = envOrDefault("DB_URL", "jdbc:postgresql://127.0.0.1:5434/learnloop");
        String user = envOrDefault("DB_USERNAME", "learnloop");
        String password = System.getenv("DB_PASSWORD");

        String adminUrl = replaceDatabase(dbUrl, "postgres");
        String tempDb = "learnloop_m1_t01_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String tempUrl = replaceDatabase(dbUrl, tempDb);

        createDatabase(adminUrl, user, password, tempDb);
        try {
            Flyway flyway = Flyway.configure()
                    .dataSource(tempUrl, user, password)
                    .locations("classpath:db/migration")
                    .load();

            MigrateResult first = flyway.migrate();
            assertEquals(6, first.migrationsExecuted);

            MigrateResult second = flyway.migrate();
            assertEquals(0, second.migrationsExecuted);

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                Set<String> tables = queryStrings(stmt,
                        "SELECT tablename FROM pg_tables WHERE schemaname = 'public'");
                assertTrue(tables.containsAll(Set.of(
                        "sys_user", "sys_student_profile", "sys_teacher_profile",
                        "sys_role", "sys_permission", "sys_user_role", "sys_role_permission",
                        "sys_session", "sys_session_token", "sys_audit_log", "sys_audit_outbox"
                )));

                assertEquals(3, queryInt(stmt, "SELECT COUNT(*) FROM sys_role"));
                assertEquals(12, queryInt(stmt, "SELECT COUNT(*) FROM sys_permission"));
                assertEquals(0, queryInt(stmt, "SELECT COUNT(*) FROM sys_permission WHERE permission_code LIKE '%*%'"));
                assertEquals(12, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id WHERE r.role_code = 'admin'"));
                assertEquals(0, queryInt(stmt,
                        "SELECT COUNT(*) FROM sys_role_permission rp JOIN sys_role r ON r.id = rp.role_id WHERE r.role_code IN ('student', 'teacher')"));

                // Insert user with leading zeros
                stmt.executeUpdate("""
                        INSERT INTO sys_user (username, password_hash, real_name, user_type, status)
                        VALUES ('00AbC', '$2a$10$dummyhashvalue000000000000000000000000000000000000000', '测试学生', 'student', 'ENABLED')
                        """);
                long userId = queryLong(stmt, "SELECT id FROM sys_user WHERE username = '00AbC'");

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
            assertEquals(5, upgrade.migrationsExecuted);

            try (Connection conn = DriverManager.getConnection(tempUrl, user, password);
                 Statement stmt = conn.createStatement()) {
                assertEquals(1, queryInt(stmt, "SELECT COUNT(*) FROM sys_user WHERE username = '00123'"));
                assertEquals(3, queryInt(stmt, "SELECT COUNT(*) FROM sys_role"));
            }
        } finally {
            dropDatabase(adminUrl, user, password, tempDb);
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
