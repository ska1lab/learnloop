package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseTask;
import cn.learnloop.system.course.domain.entity.CourseTaskAssignment;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 个人任务分配表 {@code course_task_assignment} Mapper。
 */
@Mapper
public interface CourseTaskAssignmentMapper {

    /**
     * 统计当前课程内符合发布分配条件的学生人数（ACTIVE 成员且平台账号 ENABLED、未删除）。
     */
    @Select("""
            SELECT COUNT(*)
            FROM course_member cm
            JOIN sys_user u ON u.id = cm.user_id
            WHERE cm.course_id = #{courseId}
              AND cm.member_role = 'STUDENT'
              AND cm.member_status = 'ACTIVE'
              AND u.user_type = 'student'
              AND u.status = 'ENABLED'
              AND u.deleted = FALSE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    long countEligibleActiveStudents(@Param("courseId") Long courseId);

    /**
     * 发布任务时为当前全体有效且启用的在课学生生成个人分配（冲突忽略保留原行）。
     */
    @Insert("""
            INSERT INTO course_task_assignment (
                course_id, task_id, student_id, assigned_at, source, required_for_student, due_at_assignment
            )
            SELECT cm.course_id,
                   #{taskId},
                   cm.user_id,
                   #{assignedAt},
                   'PUBLISH',
                   #{requiredForStudent},
                   #{dueAtAssignment}
            FROM course_member cm
            JOIN sys_user u ON u.id = cm.user_id
            WHERE cm.course_id = #{courseId}
              AND cm.member_role = 'STUDENT'
              AND cm.member_status = 'ACTIVE'
              AND u.user_type = 'student'
              AND u.status = 'ENABLED'
              AND u.deleted = FALSE
            ON CONFLICT (course_id, task_id, student_id) DO NOTHING
            """)
    int insertOnPublish(@Param("courseId") Long courseId,
                        @Param("taskId") Long taskId,
                        @Param("assignedAt") LocalDateTime assignedAt,
                        @Param("requiredForStudent") boolean requiredForStudent,
                        @Param("dueAtAssignment") LocalDateTime dueAtAssignment);

    @Select("""
            SELECT cm.course_id
            FROM course_member cm
            JOIN course c ON c.id = cm.course_id
            WHERE cm.user_id = #{studentId}
              AND cm.member_role = 'STUDENT'
              AND cm.member_status = 'ACTIVE'
              AND c.deleted = FALSE
              AND c.status = 'ONGOING'
            ORDER BY cm.course_id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<Long> selectOngoingCourseIdsForActiveStudent(@Param("studentId") Long studentId);

    List<Long> lockCoursesByIdsAscending(@Param("courseIds") Collection<Long> courseIds);

    @Select("""
            SELECT id, course_id, requirement, due_at, status
            FROM course_task
            WHERE course_id = #{courseId}
              AND status = 'PUBLISHED'
              AND deleted = FALSE
            ORDER BY id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<CourseTask> selectPublishedTasksByCourse(@Param("courseId") Long courseId);

    @Insert("""
            INSERT INTO course_task_assignment (
                course_id, task_id, student_id, assigned_at, source, required_for_student, due_at_assignment
            ) VALUES (
                #{courseId}, #{taskId}, #{studentId}, #{assignedAt}, #{source}, #{requiredForStudent}, #{dueAtAssignment}
            )
            ON CONFLICT (course_id, task_id, student_id) DO NOTHING
            """)
    int insertMissingAssignmentIgnoreConflict(@Param("courseId") Long courseId,
                                              @Param("taskId") Long taskId,
                                              @Param("studentId") Long studentId,
                                              @Param("assignedAt") LocalDateTime assignedAt,
                                              @Param("source") String source,
                                              @Param("requiredForStudent") boolean requiredForStudent,
                                              @Param("dueAtAssignment") LocalDateTime dueAtAssignment);

    @Select("""
            SELECT course_id, task_id, student_id, assigned_at, source, required_for_student, due_at_assignment
            FROM course_task_assignment
            WHERE course_id = #{courseId} AND task_id = #{taskId} AND student_id = #{studentId}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskAssignment selectByKey(@Param("courseId") Long courseId,
                                     @Param("taskId") Long taskId,
                                     @Param("studentId") Long studentId);

    @Select("""
            SELECT course_id, task_id, student_id, assigned_at, source, required_for_student, due_at_assignment
            FROM course_task_assignment
            WHERE course_id = #{courseId} AND task_id = #{taskId} AND student_id = #{studentId}
            FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskAssignment selectForUpdate(@Param("courseId") Long courseId,
                                         @Param("taskId") Long taskId,
                                         @Param("studentId") Long studentId);
}
