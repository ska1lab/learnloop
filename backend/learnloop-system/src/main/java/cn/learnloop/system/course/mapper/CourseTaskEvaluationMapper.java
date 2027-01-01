package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseTaskEvaluation;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionCounts;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 作业评价与教师逐份列表 Mapper。
 */
@Mapper
public interface CourseTaskEvaluationMapper {

    String COLUMNS = "id, course_id, task_id, student_id, score, feedback, version, "
            + "published_by, published_at, updated_by, updated_at";

    @Insert("""
            INSERT INTO course_task_evaluation (
                course_id, task_id, student_id, score, feedback, version,
                published_by, published_at, updated_by, updated_at
            ) VALUES (
                #{courseId}, #{taskId}, #{studentId}, #{score}, #{feedback}, 1,
                #{publishedBy}, #{publishedAt}, #{updatedBy}, #{updatedAt}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertEvaluation(CourseTaskEvaluation evaluation);

    @Select("SELECT " + COLUMNS + " FROM course_task_evaluation "
            + "WHERE course_id = #{courseId} AND task_id = #{taskId} AND student_id = #{studentId}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskEvaluation selectByKey(@Param("courseId") Long courseId,
                                     @Param("taskId") Long taskId,
                                     @Param("studentId") Long studentId);

    @Select("SELECT " + COLUMNS + " FROM course_task_evaluation "
            + "WHERE course_id = #{courseId} AND task_id = #{taskId} AND student_id = #{studentId} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskEvaluation selectByKeyForUpdate(@Param("courseId") Long courseId,
                                              @Param("taskId") Long taskId,
                                              @Param("studentId") Long studentId);

    @Select("SELECT " + COLUMNS + " FROM course_task_evaluation "
            + "WHERE course_id = #{courseId} AND task_id = #{taskId} AND id = #{evaluationId} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseTaskEvaluation selectByTaskAndIdForUpdate(@Param("courseId") Long courseId,
                                                    @Param("taskId") Long taskId,
                                                    @Param("evaluationId") Long evaluationId);

    @Update("""
            UPDATE course_task_evaluation
            SET score = #{score},
                feedback = #{feedback},
                version = version + 1,
                updated_by = #{updatedBy},
                updated_at = #{updatedAt}
            WHERE course_id = #{courseId}
              AND task_id = #{taskId}
              AND id = #{evaluationId}
              AND version = #{expectedVersion}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int correctEvaluation(@Param("courseId") Long courseId,
                          @Param("taskId") Long taskId,
                          @Param("evaluationId") Long evaluationId,
                          @Param("expectedVersion") int expectedVersion,
                          @Param("score") int score,
                          @Param("feedback") String feedback,
                          @Param("updatedBy") Long updatedBy,
                          @Param("updatedAt") LocalDateTime updatedAt);

    CourseTaskSubmissionCounts selectSubmissionCounts(@Param("courseId") Long courseId,
                                                      @Param("taskId") Long taskId);

    long countSubmissionRows(@Param("courseId") Long courseId,
                             @Param("taskId") Long taskId,
                             @Param("status") String status);

    List<CourseTaskSubmissionRow> selectSubmissionRows(@Param("courseId") Long courseId,
                                                       @Param("taskId") Long taskId,
                                                       @Param("status") String status,
                                                       @Param("offset") long offset,
                                                       @Param("limit") int limit);

    List<cn.learnloop.system.course.domain.task.MobileRecentFeedbackVO> selectRecentFeedbackByStudent(
            @Param("studentId") Long studentId);
}
