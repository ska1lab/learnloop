package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.domain.entity.StudyPlanShare;
import cn.learnloop.system.agent.plan.PlanShareProgress;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface StudyPlanShareMapper {

    String COLS = "id, course_id, plan_id, student_id, member_joined_at, shared, shared_at, revoked_at, "
            + "version, create_time, update_time";

    @Select("SELECT " + COLS + " FROM study_plan_share WHERE course_id=#{courseId} AND plan_id=#{planId}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    StudyPlanShare selectByPlan(@Param("courseId") Long courseId, @Param("planId") Long planId);

    @Select("SELECT " + COLS + " FROM study_plan_share WHERE course_id=#{courseId} AND plan_id=#{planId} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    StudyPlanShare selectByPlanForUpdate(@Param("courseId") Long courseId, @Param("planId") Long planId);

    @Update("""
            INSERT INTO study_plan_share(course_id, plan_id, student_id, member_joined_at,
                                         shared, shared_at, revoked_at, version, create_time, update_time)
            VALUES (#{courseId}, #{planId}, #{studentId}, #{memberJoinedAt},
                    #{shared}, CASE WHEN #{shared} THEN #{now} ELSE NULL END,
                    CASE WHEN #{shared} THEN NULL ELSE #{now} END, 1, #{now}, #{now})
            ON CONFLICT (course_id, plan_id) DO UPDATE SET
                student_id = EXCLUDED.student_id,
                member_joined_at = EXCLUDED.member_joined_at,
                shared = EXCLUDED.shared,
                shared_at = CASE WHEN EXCLUDED.shared THEN EXCLUDED.shared_at ELSE NULL END,
                revoked_at = CASE WHEN EXCLUDED.shared THEN NULL ELSE EXCLUDED.revoked_at END,
                version = study_plan_share.version + 1,
                update_time = EXCLUDED.update_time
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int upsert(@Param("courseId") Long courseId, @Param("planId") Long planId,
               @Param("studentId") Long studentId, @Param("memberJoinedAt") LocalDateTime memberJoinedAt,
               @Param("shared") boolean shared, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE study_plan_share
            SET shared = FALSE, shared_at = NULL, revoked_at = #{now},
                version = version + 1, update_time = #{now}
            WHERE course_id = #{courseId} AND student_id = #{studentId} AND shared = TRUE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int revokeAllForStudent(@Param("courseId") Long courseId, @Param("studentId") Long studentId,
                            @Param("now") LocalDateTime now);

    @Select("""
            SELECT sps.student_id AS student_id,
                   sps.plan_id AS plan_id,
                   COUNT(i.id) FILTER (WHERE i.completed)::int AS completed_count,
                   COUNT(i.id)::int AS total_count
            FROM study_plan_share sps
            JOIN study_plan sp ON sp.course_id = sps.course_id AND sp.id = sps.plan_id
            JOIN course c ON c.id = sps.course_id
            JOIN course_member cm ON cm.course_id = sps.course_id AND cm.user_id = sps.student_id
            LEFT JOIN study_plan_item i ON i.course_id = sps.course_id AND i.plan_id = sps.plan_id
            WHERE sps.course_id = #{courseId}
              AND sps.shared = TRUE
              AND sp.status = 'ACTIVE'
              AND c.status = 'ONGOING'
              AND c.deleted = FALSE
              AND cm.member_role = 'STUDENT'
              AND cm.member_status = 'ACTIVE'
              AND cm.joined_at = sps.member_joined_at
              AND sp.end_date >= #{today}
            GROUP BY sps.student_id, sps.plan_id
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<PlanShareProgress> selectEffectiveForCourse(@Param("courseId") Long courseId,
                                                     @Param("today") LocalDate today);
}
