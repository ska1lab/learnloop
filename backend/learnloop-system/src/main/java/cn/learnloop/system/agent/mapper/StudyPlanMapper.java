package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.plan.StudyPlan;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Mapper
public interface StudyPlanMapper {
    String COLS = "id, course_id, student_id, goal, daily_budget_minutes, start_date, end_date, "
            + "status, source, version, create_time, update_time";

    @Select("SELECT " + COLS + " FROM study_plan WHERE course_id=#{courseId} AND student_id=#{studentId} AND status='ACTIVE'")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    StudyPlan selectActive(@Param("courseId") Long courseId, @Param("studentId") Long studentId);

    @Select("SELECT " + COLS + " FROM study_plan WHERE course_id=#{courseId} AND student_id=#{studentId} AND status='ACTIVE' FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    StudyPlan selectActiveForUpdate(@Param("courseId") Long courseId, @Param("studentId") Long studentId);

    @Select("SELECT " + COLS + " FROM study_plan WHERE course_id=#{courseId} AND student_id=#{studentId} AND id=#{id}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    StudyPlan findOwned(@Param("courseId") Long courseId, @Param("studentId") Long studentId, @Param("id") Long id);

    @Select(value = """
            INSERT INTO study_plan(course_id, student_id, goal, daily_budget_minutes, start_date, end_date,
                                   status, source, version, creator, updater, create_time, update_time)
            VALUES (#{courseId}, #{studentId}, #{goal}, #{dailyBudgetMinutes}, #{startDate}, #{endDate},
                    'ACTIVE', #{source}, 1, #{updater}, #{updater}, #{now}, #{now})
            RETURNING id
            """, affectData = true)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Long insert(@Param("courseId") Long courseId, @Param("studentId") Long studentId, @Param("goal") String goal,
                @Param("dailyBudgetMinutes") int dailyBudgetMinutes, @Param("startDate") LocalDate startDate,
                @Param("endDate") LocalDate endDate, @Param("source") String source,
                @Param("updater") String updater, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE study_plan SET status='REPLACED', version=version+1, update_time=#{now}, updater=#{updater}
            WHERE course_id=#{courseId} AND student_id=#{studentId} AND status='ACTIVE'
            """)
    int replaceActive(@Param("courseId") Long courseId, @Param("studentId") Long studentId,
                      @Param("updater") String updater, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE study_plan SET goal=#{goal}, daily_budget_minutes=#{dailyBudgetMinutes},
                   version=version+1, updater=#{updater}, update_time=#{now}
            WHERE course_id=#{courseId} AND student_id=#{studentId} AND id=#{id}
              AND version=#{expectedVersion} AND status='ACTIVE'
            """)
    int updatePlan(@Param("courseId") Long courseId, @Param("studentId") Long studentId, @Param("id") Long id,
                   @Param("expectedVersion") int expectedVersion, @Param("goal") String goal,
                   @Param("dailyBudgetMinutes") int dailyBudgetMinutes, @Param("updater") String updater,
                   @Param("now") LocalDateTime now);

    @Update("""
            UPDATE study_plan SET version=version+1, updater=#{updater}, update_time=#{now}
            WHERE course_id=#{courseId} AND student_id=#{studentId} AND id=#{id} AND status='ACTIVE'
            """)
    int bumpVersion(@Param("courseId") Long courseId, @Param("studentId") Long studentId, @Param("id") Long id,
                    @Param("updater") String updater, @Param("now") LocalDateTime now);
}
