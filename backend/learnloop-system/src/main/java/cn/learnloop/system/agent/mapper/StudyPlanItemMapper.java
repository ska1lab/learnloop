package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.plan.StudyPlanItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface StudyPlanItemMapper {
    String COLS = "id, course_id, plan_id, item_date, content, estimated_minutes, item_type, task_id, point_id, "
            + "completed, completed_at, version, create_time, update_time";

    @Select("SELECT " + COLS + " FROM study_plan_item WHERE course_id=#{courseId} AND plan_id=#{planId} ORDER BY item_date ASC, id ASC")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<StudyPlanItem> listByPlan(@Param("courseId") Long courseId, @Param("planId") Long planId);

    @Select("SELECT " + COLS + " FROM study_plan_item WHERE course_id=#{courseId} AND plan_id=#{planId} AND id=#{id}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    StudyPlanItem find(@Param("courseId") Long courseId, @Param("planId") Long planId, @Param("id") Long id);

    @Select(value = """
            INSERT INTO study_plan_item(course_id, plan_id, item_date, content, estimated_minutes, item_type,
                                        task_id, point_id, completed, completed_at, version, create_time, update_time)
            VALUES (#{courseId}, #{planId}, #{itemDate}, #{content}, #{estimatedMinutes}, #{itemType},
                    #{taskId}, #{pointId}, #{completed}, #{completedAt}, 1, #{now}, #{now})
            RETURNING id
            """, affectData = true)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Long insert(@Param("courseId") Long courseId, @Param("planId") Long planId,
                @Param("itemDate") LocalDate itemDate, @Param("content") String content,
                @Param("estimatedMinutes") int estimatedMinutes, @Param("itemType") String itemType,
                @Param("taskId") Long taskId, @Param("pointId") Long pointId,
                @Param("completed") boolean completed, @Param("completedAt") LocalDateTime completedAt,
                @Param("now") LocalDateTime now);

    @Update("""
            UPDATE study_plan_item SET item_date=#{itemDate}, content=#{content},
                   estimated_minutes=#{estimatedMinutes}, item_type=#{itemType}, task_id=#{taskId}, point_id=#{pointId},
                   version=version+1, update_time=#{now}
            WHERE course_id=#{courseId} AND plan_id=#{planId} AND id=#{id}
              AND version=#{expectedVersion} AND completed=FALSE
            """)
    int updateItem(@Param("courseId") Long courseId, @Param("planId") Long planId, @Param("id") Long id,
                   @Param("expectedVersion") int expectedVersion, @Param("itemDate") LocalDate itemDate,
                   @Param("content") String content, @Param("estimatedMinutes") int estimatedMinutes,
                   @Param("itemType") String itemType, @Param("taskId") Long taskId, @Param("pointId") Long pointId,
                   @Param("now") LocalDateTime now);

    @Update("""
            UPDATE study_plan_item SET completed=TRUE, completed_at=#{now}, version=version+1, update_time=#{now}
            WHERE course_id=#{courseId} AND plan_id=#{planId} AND id=#{id}
              AND version=#{expectedVersion} AND completed=FALSE
            """)
    int completeItem(@Param("courseId") Long courseId, @Param("planId") Long planId, @Param("id") Long id,
                     @Param("expectedVersion") int expectedVersion, @Param("now") LocalDateTime now);

    @Update("""
            DELETE FROM study_plan_item
            WHERE course_id=#{courseId} AND plan_id=#{planId} AND id=#{id}
              AND version=#{expectedVersion} AND completed=FALSE
            """)
    int deleteItem(@Param("courseId") Long courseId, @Param("planId") Long planId, @Param("id") Long id,
                   @Param("expectedVersion") int expectedVersion);
}
