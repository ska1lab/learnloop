package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseTaskProgressEvent;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 学生个人任务进度事件表 {@code course_task_progress_event} Mapper。
 */
@Mapper
public interface CourseTaskProgressEventMapper {

    @Insert("""
            INSERT INTO course_task_progress_event (
                course_id, task_id, student_id, event_type, progress_version, occurred_at
            ) VALUES (
                #{courseId}, #{taskId}, #{studentId}, #{eventType}, #{progressVersion}, #{occurredAt}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertEvent(CourseTaskProgressEvent event);

    @Select("""
            SELECT id, course_id, task_id, student_id, event_type, progress_version, occurred_at
            FROM course_task_progress_event
            WHERE course_id = #{courseId}
              AND task_id = #{taskId}
              AND student_id = #{studentId}
            ORDER BY occurred_at DESC, id DESC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<CourseTaskProgressEvent> selectByStudentTask(@Param("courseId") Long courseId,
                                                      @Param("taskId") Long taskId,
                                                      @Param("studentId") Long studentId);
}
