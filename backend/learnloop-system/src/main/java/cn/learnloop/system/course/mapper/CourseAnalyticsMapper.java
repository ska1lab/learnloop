package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsRecordedCountRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * M2.4 学情统计只读查询 Mapper（Issue #80）。
 * <p>所有查询强制带 {@code course_id}，先限定当前有效学生与已发布任务再从分配 LEFT JOIN 进度。
 * 方法均使用 {@code flushCache = true}，避免只读可重复读事务内的会话缓存。</p>
 */
@Mapper
public interface CourseAnalyticsMapper {

    List<AnalyticsStudentRow> selectAllCurrentStudents(@Param("courseId") Long courseId,
                                                       @Param("keywordPattern") String keywordPattern);

    List<AnalyticsStudentRow> selectAllHistoricalStudents(@Param("courseId") Long courseId,
                                                          @Param("keywordPattern") String keywordPattern);

    List<AnalyticsPairRow> selectCurrentPairs(@Param("courseId") Long courseId,
                                              @Param("studentId") Long studentId);

    List<AnalyticsPairRow> selectAllRecordedPairs(@Param("courseId") Long courseId);

    List<AnalyticsRecordedCountRow> selectAllRecordedCounts(@Param("courseId") Long courseId);

    List<AnalyticsTaskRow> selectPublishedTasks(@Param("courseId") Long courseId,
                                                @Param("requirement") String requirement,
                                                @Param("keywordPattern") String keywordPattern);
}
