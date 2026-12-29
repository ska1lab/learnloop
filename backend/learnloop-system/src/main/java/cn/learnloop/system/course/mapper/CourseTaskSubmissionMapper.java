package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseTaskSubmission;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 单次作业提交 Mapper。写路径均在课程行锁与任务/分配锁之后执行。
 */
@Mapper
public interface CourseTaskSubmissionMapper {

    String COLUMNS = "id, course_id, task_id, student_id, content, submitted_at";

    @Insert("""
            INSERT INTO course_task_submission (
                course_id, task_id, student_id, content, submitted_at
            ) VALUES (
                #{courseId}, #{taskId}, #{studentId}, #{content}, #{submittedAt}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertSubmission(CourseTaskSubmission submission);

    @Select("SELECT " + COLUMNS + " FROM course_task_submission "
            + "WHERE course_id = #{courseId} AND task_id = #{taskId} AND student_id = #{studentId}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskSubmission selectByKey(@Param("courseId") Long courseId,
                                     @Param("taskId") Long taskId,
                                     @Param("studentId") Long studentId);

    @Select("SELECT " + COLUMNS + " FROM course_task_submission "
            + "WHERE course_id = #{courseId} AND task_id = #{taskId} AND student_id = #{studentId} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskSubmission selectByKeyForUpdate(@Param("courseId") Long courseId,
                                              @Param("taskId") Long taskId,
                                              @Param("studentId") Long studentId);

    @Select("SELECT " + COLUMNS + " FROM course_task_submission "
            + "WHERE course_id = #{courseId} AND task_id = #{taskId} AND id = #{submissionId}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskSubmission selectByTaskAndId(@Param("courseId") Long courseId,
                                           @Param("taskId") Long taskId,
                                           @Param("submissionId") Long submissionId);

    @Select("SELECT " + COLUMNS + " FROM course_task_submission "
            + "WHERE course_id = #{courseId} AND task_id = #{taskId} AND id = #{submissionId} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskSubmission selectByTaskAndIdForUpdate(@Param("courseId") Long courseId,
                                                    @Param("taskId") Long taskId,
                                                    @Param("submissionId") Long submissionId);
}
