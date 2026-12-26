package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.bo.CoursePageFilter;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.vo.CourseQueryRow;
import cn.learnloop.system.course.domain.vo.CourseStatusCountRow;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程主表 Mapper。
 * <p>涉及 JSONB {@code lifecycle_history} 或行锁重读的方法均使用显式 SQL 与 {@code flushCache = TRUE}。</p>
 */
@Mapper
public interface CourseMapper extends BaseMapper<Course> {

    int insertCourse(Course course);

    @Select("""
            SELECT id, course_no, name, class_name, academic_year, term,
                   description, objective, cover_key, start_date, end_date,
                   owner_user_id, status, opened_at, archived_at,
                   lifecycle_history::text AS lifecycle_history,
                   version, create_idempotency_key, create_request_hash,
                   creator, create_time, updater, update_time, deleted
            FROM course
            WHERE id = #{id} AND deleted = FALSE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Course selectActiveById(@Param("id") Long id);

    @Select("""
            SELECT id, course_no, name, class_name, academic_year, term,
                   description, objective, cover_key, start_date, end_date,
                   owner_user_id, status, opened_at, archived_at,
                   lifecycle_history::text AS lifecycle_history,
                   version, create_idempotency_key, create_request_hash,
                   creator, create_time, updater, update_time, deleted
            FROM course
            WHERE id = #{id} AND deleted = FALSE
            FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Course selectActiveByIdForUpdate(@Param("id") Long id);

    @Select("""
            SELECT id, course_no, name, class_name, academic_year, term,
                   description, objective, cover_key, start_date, end_date,
                   owner_user_id, status, opened_at, archived_at,
                   lifecycle_history::text AS lifecycle_history,
                   version, create_idempotency_key, create_request_hash,
                   creator, create_time, updater, update_time, deleted
            FROM course
            WHERE owner_user_id = #{ownerUserId}
              AND create_idempotency_key = #{idempotencyKey}
            LIMIT 1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Course selectByOwnerAndIdempotencyKey(@Param("ownerUserId") Long ownerUserId,
                                          @Param("idempotencyKey") String idempotencyKey);

    String selectDuplicateOfferingStatus(@Param("ownerUserId") Long ownerUserId,
                                         @Param("academicYear") Integer academicYear,
                                         @Param("term") String term,
                                         @Param("name") String name,
                                         @Param("className") String className,
                                         @Param("excludeCourseId") Long excludeCourseId);

    int updateCourseBasic(@Param("id") Long id,
                          @Param("expectedVersion") Integer expectedVersion,
                          @Param("name") String name,
                          @Param("className") String className,
                          @Param("academicYear") Integer academicYear,
                          @Param("term") String term,
                          @Param("description") String description,
                          @Param("objective") String objective,
                          @Param("coverKey") String coverKey,
                          @Param("startDate") LocalDate startDate,
                          @Param("endDate") LocalDate endDate,
                          @Param("lifecycleHistory") String lifecycleHistory,
                          @Param("updater") String updater,
                          @Param("updatedAt") LocalDateTime updatedAt);

    int updateCourseStatus(@Param("id") Long id,
                           @Param("expectedStatus") String expectedStatus,
                           @Param("expectedVersion") Integer expectedVersion,
                           @Param("newStatus") String newStatus,
                           @Param("openedAt") LocalDateTime openedAt,
                           @Param("archivedAt") LocalDateTime archivedAt,
                           @Param("clearArchivedAt") boolean clearArchivedAt,
                           @Param("lifecycleHistory") String lifecycleHistory,
                           @Param("updater") String updater,
                           @Param("updatedAt") LocalDateTime updatedAt);

    List<cn.learnloop.system.course.domain.vo.TeachingOverviewVO.UpcomingArrangement> selectUpcomingCourseArrangements(
            @Param("teacherId") Long teacherId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            @Param("limit") int limit);

    int softDeleteCourse(@Param("id") Long id,
                         @Param("expectedVersion") Integer expectedVersion,
                         @Param("lifecycleHistory") String lifecycleHistory,
                         @Param("updater") String updater,
                         @Param("updatedAt") LocalDateTime updatedAt);

    long countTeacherCourses(@Param("filter") CoursePageFilter filter);

    List<CourseQueryRow> selectTeacherCoursePage(@Param("filter") CoursePageFilter filter,
                                                 @Param("offset") long offset,
                                                 @Param("limit") int limit);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseQueryRow selectCourseDetailRowById(@Param("courseId") Long courseId,
                                             @Param("includeDeleted") boolean includeDeleted);

    List<CourseStatusCountRow> selectOverviewStatusCounts(@Param("actorUserId") Long actorUserId);

    List<CourseQueryRow> selectRecentTeacherCourses(@Param("actorUserId") Long actorUserId,
                                                    @Param("limit") int limit);
}
