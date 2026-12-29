package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.plan.PlanFacts;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface StudyPlanSourceMapper {

    @Select("""
            SELECT t.id, t.title, t.status, t.due_at, a.due_at_assignment AS assigned_due_at,
                   t.requirement, t.completion_mode,
                   COALESCE(p.completed, FALSE) AS completed,
                   COALESCE(p.version, 1) AS progress_version,
                   EXISTS (
                       SELECT 1 FROM course_task_submission s
                       WHERE s.course_id = t.course_id AND s.task_id = t.id AND s.student_id = a.student_id
                   ) AS submitted,
                   a.required_for_student,
                   t.estimated_minutes,
                   t.version AS task_version
            FROM course_task_assignment a
            INNER JOIN course_task t ON t.course_id = a.course_id AND t.id = a.task_id
            INNER JOIN course c ON c.id = a.course_id
            INNER JOIN course_member cm ON cm.course_id = a.course_id
                AND cm.user_id = a.student_id AND cm.member_role = 'STUDENT' AND cm.member_status = 'ACTIVE'
            LEFT JOIN course_task_progress p ON p.course_id = a.course_id
                AND p.task_id = a.task_id AND p.student_id = a.student_id
            WHERE a.course_id = #{courseId}
              AND a.student_id = #{studentId}
              AND t.status = 'PUBLISHED'
              AND t.deleted = FALSE
              AND c.deleted = FALSE
            ORDER BY COALESCE(t.due_at, TIMESTAMP '9999-12-31 00:00:00') ASC, t.id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<PlanFacts.TaskFact> selectStudentTasks(@Param("courseId") Long courseId, @Param("studentId") Long studentId);

    @Select("""
            SELECT e.id, e.task_id, t.title AS task_title, e.score, e.feedback, e.version, e.updated_at
            FROM course_task_evaluation e
            INNER JOIN course_task t ON t.course_id = e.course_id AND t.id = e.task_id
            WHERE e.course_id = #{courseId}
              AND e.student_id = #{studentId}
              AND t.deleted = FALSE
            ORDER BY e.id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<PlanFacts.EvaluationFact> selectStudentEvaluations(@Param("courseId") Long courseId,
                                                            @Param("studentId") Long studentId);

    @Select("""
            SELECT id, type, title, version
            FROM learning_record
            WHERE course_id = #{courseId} AND owner_id = #{studentId} AND id = #{id}
              AND NOT deleted AND type = 'MISTAKE'
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    PlanFacts.MistakeFact selectMistake(@Param("courseId") Long courseId, @Param("studentId") Long studentId,
                                        @Param("id") Long id);
}
