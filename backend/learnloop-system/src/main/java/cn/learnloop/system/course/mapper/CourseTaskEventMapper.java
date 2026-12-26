package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseTaskEvent;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 教学任务生命周期事件 Mapper（仅追加）。
 */
@Mapper
public interface CourseTaskEventMapper {

    @Insert("""
            INSERT INTO course_task_event (
                course_id, task_id, actor_user_id, event_type, task_version,
                before_data, after_data, reason, occurred_at
            ) VALUES (
                #{courseId}, #{taskId}, #{actorUserId}, #{eventType}, #{taskVersion},
                CAST(#{beforeData} AS jsonb), CAST(#{afterData} AS jsonb), #{reason}, #{occurredAt}
            )
            """)
    int insertEvent(CourseTaskEvent event);

    @Select("""
            SELECT e.id, e.event_type, e.task_version, e.actor_user_id,
                   u.username AS actor_username, u.real_name AS actor_real_name,
                   e.reason, e.occurred_at,
                   e.before_data::text AS before_data, e.after_data::text AS after_data
            FROM course_task_event e
            LEFT JOIN sys_user u ON u.id = e.actor_user_id
            WHERE e.course_id = #{courseId} AND e.task_id = #{taskId}
            ORDER BY e.task_version DESC, e.id DESC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<EventRow> selectByTask(@Param("courseId") Long courseId, @Param("taskId") Long taskId);

    record EventRow(
            Long id,
            String eventType,
            int taskVersion,
            Long actorUserId,
            String actorUsername,
            String actorRealName,
            String reason,
            java.time.LocalDateTime occurredAt,
            String beforeData,
            String afterData
    ) {
    }
}
