package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseTaskProgress;
import cn.learnloop.system.course.domain.task.CourseTaskProgressRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 学生个人任务进度表 {@code course_task_progress} Mapper。
 * <p>写路径均在持有课程行锁后调用；锁后重读显式启用 {@code flushCache = TRUE}。</p>
 */
@Mapper
public interface CourseTaskProgressMapper {

    String COLUMNS = "course_id, task_id, student_id, first_viewed_at, last_viewed_at, "
            + "completed, completed_at, last_revoked_at, version";

    @Select("SELECT " + COLUMNS + " FROM course_task_progress "
            + "WHERE course_id = #{courseId} AND task_id = #{taskId} AND student_id = #{studentId}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskProgress selectByKey(@Param("courseId") Long courseId,
                                   @Param("taskId") Long taskId,
                                   @Param("studentId") Long studentId);

    @Select("SELECT " + COLUMNS + " FROM course_task_progress "
            + "WHERE course_id = #{courseId} AND task_id = #{taskId} AND student_id = #{studentId} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskProgress selectForUpdate(@Param("courseId") Long courseId,
                                       @Param("taskId") Long taskId,
                                       @Param("studentId") Long studentId);

    /**
     * 首次查看创建 version=1 空进度行；已有行仅更新首次（若为空）与最近查看时间，不改变完成状态与版本。
     */
    @Insert("""
            INSERT INTO course_task_progress (
                course_id, task_id, student_id, first_viewed_at, last_viewed_at,
                completed, completed_at, last_revoked_at, version
            ) VALUES (
                #{courseId}, #{taskId}, #{studentId}, #{viewedAt}, #{viewedAt},
                FALSE, NULL, NULL, 1
            )
            ON CONFLICT (course_id, task_id, student_id) DO UPDATE
            SET first_viewed_at = COALESCE(course_task_progress.first_viewed_at, EXCLUDED.first_viewed_at),
                last_viewed_at = EXCLUDED.last_viewed_at
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int upsertView(@Param("courseId") Long courseId,
                   @Param("taskId") Long taskId,
                   @Param("studentId") Long studentId,
                   @Param("viewedAt") LocalDateTime viewedAt);

    /**
     * 无进度行时的首次有效完成：直接写入完成状态与目标版本（version 从 1 递增为 2）。
     */
    @Insert("""
            INSERT INTO course_task_progress (
                course_id, task_id, student_id, first_viewed_at, last_viewed_at,
                completed, completed_at, last_revoked_at, version
            ) VALUES (
                #{courseId}, #{taskId}, #{studentId}, NULL, NULL,
                TRUE, #{completedAt}, NULL, #{version}
            )
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int insertCompleted(@Param("courseId") Long courseId,
                        @Param("taskId") Long taskId,
                        @Param("studentId") Long studentId,
                        @Param("completedAt") LocalDateTime completedAt,
                        @Param("version") int version);

    @Update("""
            UPDATE course_task_progress
            SET completed = TRUE,
                completed_at = #{completedAt},
                version = version + 1
            WHERE course_id = #{courseId}
              AND task_id = #{taskId}
              AND student_id = #{studentId}
              AND completed = FALSE
              AND version = #{expectedVersion}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int completeIfVersion(@Param("courseId") Long courseId,
                          @Param("taskId") Long taskId,
                          @Param("studentId") Long studentId,
                          @Param("expectedVersion") int expectedVersion,
                          @Param("completedAt") LocalDateTime completedAt);

    @Update("""
            UPDATE course_task_progress
            SET completed = FALSE,
                completed_at = NULL,
                last_revoked_at = #{revokedAt},
                version = version + 1
            WHERE course_id = #{courseId}
              AND task_id = #{taskId}
              AND student_id = #{studentId}
              AND completed = TRUE
              AND version = #{expectedVersion}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int revokeIfVersion(@Param("courseId") Long courseId,
                        @Param("taskId") Long taskId,
                        @Param("studentId") Long studentId,
                        @Param("expectedVersion") int expectedVersion,
                        @Param("revokedAt") LocalDateTime revokedAt);

    // ---------- 教师只读任务进度查询（XML：CourseTaskProgressMapper.xml） ----------

    long countAssignmentsByTask(@Param("courseId") Long courseId, @Param("taskId") Long taskId);

    long countCompletedByTask(@Param("courseId") Long courseId, @Param("taskId") Long taskId);

    long countViewedByTask(@Param("courseId") Long courseId, @Param("taskId") Long taskId);

    long countProgressRows(@Param("courseId") Long courseId,
                           @Param("taskId") Long taskId,
                           @Param("requirement") String requirement,
                           @Param("completion") String completion,
                           @Param("scope") String scope);

    List<CourseTaskProgressRow> selectProgressRows(@Param("courseId") Long courseId,
                                                   @Param("taskId") Long taskId,
                                                   @Param("requirement") String requirement,
                                                   @Param("completion") String completion,
                                                   @Param("scope") String scope,
                                                   @Param("offset") long offset,
                                                   @Param("limit") int limit);
}
