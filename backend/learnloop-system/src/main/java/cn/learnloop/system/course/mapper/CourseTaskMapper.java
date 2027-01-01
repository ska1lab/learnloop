package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseTask;
import cn.learnloop.system.course.domain.task.CourseTaskFilter;
import cn.learnloop.system.course.domain.task.CourseTaskQueryRow;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程教学任务表 Mapper。
 */
@Mapper
public interface CourseTaskMapper extends BaseMapper<CourseTask> {

    int insertTask(CourseTask task);

    @Select("""
            SELECT id, course_id, title, task_type, instructions, learning_objective,
                   estimated_minutes, priority, requirement, completion_mode, due_at, status, source,
                   created_by, updated_by, published_by, published_at, withdrawn_at,
                   version, create_idempotency_key, create_request_hash,
                   creator, create_time, updater, update_time, deleted
            FROM course_task
            WHERE id = #{id}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTask selectAnyById(@Param("id") Long id);

    @Select("""
            SELECT id, course_id, title, task_type, instructions, learning_objective,
                   estimated_minutes, priority, requirement, completion_mode, due_at, status, source,
                   created_by, updated_by, published_by, published_at, withdrawn_at,
                   version, create_idempotency_key, create_request_hash,
                   creator, create_time, updater, update_time, deleted
            FROM course_task
            WHERE id = #{id} AND course_id = #{courseId} AND deleted = FALSE
            FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTask selectActiveByIdForUpdate(@Param("courseId") Long courseId, @Param("id") Long id);

    @Select("""
            SELECT id, course_id, title, task_type, instructions, learning_objective,
                   estimated_minutes, priority, requirement, completion_mode, due_at, status, source,
                   created_by, updated_by, published_by, published_at, withdrawn_at,
                   version, create_idempotency_key, create_request_hash,
                   creator, create_time, updater, update_time, deleted
            FROM course_task
            WHERE course_id = #{courseId}
              AND created_by = #{createdBy}
              AND create_idempotency_key = #{idempotencyKey}
            LIMIT 1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTask selectByCourseCreatorAndIdempotencyKey(@Param("courseId") Long courseId,
                                                      @Param("createdBy") Long createdBy,
                                                      @Param("idempotencyKey") String idempotencyKey);

    @Select("""
            SELECT COUNT(*)
            FROM course_task
            WHERE course_id = #{courseId} AND deleted = FALSE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    long countActiveByCourseId(@Param("courseId") Long courseId);

    long countTaskPage(@Param("filter") CourseTaskFilter filter);

    List<CourseTaskQueryRow> selectTaskPage(@Param("filter") CourseTaskFilter filter,
                                            @Param("offset") long offset,
                                            @Param("limit") int limit);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskQueryRow selectTaskDetailRow(@Param("courseId") Long courseId, @Param("taskId") Long taskId);

    int updateDraftTask(@Param("courseId") Long courseId,
                        @Param("taskId") Long taskId,
                        @Param("expectedVersion") int expectedVersion,
                        @Param("title") String title,
                        @Param("taskType") String taskType,
                        @Param("instructions") String instructions,
                        @Param("learningObjective") String learningObjective,
                        @Param("estimatedMinutes") Integer estimatedMinutes,
                        @Param("priority") String priority,
                        @Param("requirement") String requirement,
                        @Param("completionMode") String completionMode,
                        @Param("dueAt") LocalDateTime dueAt,
                        @Param("updatedBy") Long updatedBy,
                        @Param("updater") String updater,
                        @Param("updatedAt") LocalDateTime updatedAt);

    int markPublished(@Param("courseId") Long courseId,
                      @Param("taskId") Long taskId,
                      @Param("expectedVersion") int expectedVersion,
                      @Param("publishedBy") Long publishedBy,
                      @Param("publishedAt") LocalDateTime publishedAt,
                      @Param("updater") String updater);

    int updatePublishedTask(@Param("courseId") Long courseId,
                            @Param("taskId") Long taskId,
                            @Param("expectedVersion") int expectedVersion,
                            @Param("title") String title,
                            @Param("instructions") String instructions,
                            @Param("learningObjective") String learningObjective,
                            @Param("estimatedMinutes") Integer estimatedMinutes,
                            @Param("priority") String priority,
                            @Param("dueAt") LocalDateTime dueAt,
                            @Param("updatedBy") Long updatedBy,
                            @Param("updater") String updater,
                            @Param("updatedAt") LocalDateTime updatedAt);

    int withdrawTask(@Param("courseId") Long courseId,
                     @Param("taskId") Long taskId,
                     @Param("expectedVersion") int expectedVersion,
                     @Param("updatedBy") Long updatedBy,
                     @Param("updater") String updater,
                     @Param("withdrawnAt") LocalDateTime withdrawnAt);

    long countPendingDraftTasks(@Param("teacherId") Long teacherId);

    long countUpcomingDueTasks(@Param("teacherId") Long teacherId,
                               @Param("dueAfterExclusive") LocalDateTime dueAfterExclusive,
                               @Param("windowEnd") LocalDateTime windowEnd);

    List<cn.learnloop.system.course.domain.vo.TeachingOverviewVO.UpcomingArrangement> selectUpcomingDueArrangements(
            @Param("teacherId") Long teacherId,
            @Param("dueAfterExclusive") LocalDateTime dueAfterExclusive,
            @Param("windowEnd") LocalDateTime windowEnd,
            @Param("limit") int limit);

    List<cn.learnloop.system.course.domain.vo.TeachingOverviewVO.PendingGradingTask> selectPendingGradingTasks(
            @Param("teacherId") Long teacherId);

    int softDeleteDraft(@Param("courseId") Long courseId,
                        @Param("taskId") Long taskId,
                        @Param("expectedVersion") int expectedVersion,
                        @Param("updatedBy") Long updatedBy,
                        @Param("updater") String updater,
                        @Param("updatedAt") LocalDateTime updatedAt);
}
