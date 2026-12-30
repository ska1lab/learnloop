package cn.learnloop.web;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 校验打包资源中随 JAR 提供的 V001–V028 Flyway 迁移脚本完整存在（不依赖数据库）。
 */
class MigrationResourcesTest {

    private static final List<String> EXPECTED_MIGRATIONS = List.of(
            "V001__create_user_and_profile_tables.sql",
            "V002__create_rbac_tables.sql",
            "V003__seed_rbac.sql",
            "V004__create_session_and_token_tables.sql",
            "V005__create_audit_tables.sql",
            "V006__add_audit_and_retention_indexes.sql",
            "V007__create_course_core_tables.sql",
            "V008__seed_course_base_permissions.sql",
            "V009__seed_course_team_and_handover_permissions.sql",
            "V010__seed_course_student_and_mobile_permissions.sql",
            "V011__create_course_invitation_table.sql",
            "V012__seed_course_invitation_permissions.sql",
            "V013__create_knowledge_point_tables.sql",
            "V014__seed_knowledge_point_permissions.sql",
            "V015__seed_knowledge_import_and_mobile_permissions.sql",
            "V016__create_course_task_tables.sql",
            "V017__seed_course_task_permissions.sql",
            "V018__seed_student_task_permissions.sql",
            "V019__seed_course_task_withdraw_progress_permissions.sql",
            "V020__seed_course_analytics_permissions.sql",
            "V021__create_course_analytics_snapshot_tables.sql",
            "V022__seed_course_analytics_export_permission.sql",
            "V023__create_ai_model_tables.sql",
            "V024__seed_ai_model_permissions.sql",
            "V025__create_course_material_tables.sql",
            "V026__seed_course_material_permissions.sql",
            "V027__create_rag_index_tables.sql",
            "V028__seed_rag_index_permissions.sql",
            "V029__create_rag_qa_tables.sql",
            "V030__seed_rag_qa_permissions.sql",
            "V031__create_rag_qa_feedback_and_retention_indexes.sql",
            "V032__seed_rag_governance_permissions.sql",
            "V033__create_agent_tables.sql",
            "V034__seed_agent_permissions.sql",
            "V035__extend_course_task_for_submission_evaluation.sql",
            "V036__extend_agent_for_submission_feedback.sql",
            "V037__seed_assignment_feedback_permissions.sql",
            "V038__student_learning_records.sql",
            "V039__student_study_plans.sql",
            "V040__class_summary_and_plan_share.sql"
    );

    @Test
    void classpathContainsAllReleasedMigrationsIncludingV032() throws Exception {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        for (String migration : EXPECTED_MIGRATIONS) {
            try (InputStream in = loader.getResourceAsStream("db/migration/" + migration)) {
                assertNotNull(in, "missing migration resource: " + migration);
            }
        }
    }
}
