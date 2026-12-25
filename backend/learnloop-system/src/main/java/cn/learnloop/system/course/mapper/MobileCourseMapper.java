package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.mobile.MobileCourseQueryRow;
import cn.learnloop.system.course.domain.mobile.MobileCourseTeacherRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * Mobile 学生端课程列表与详情 Mapper（Issue #73 独占）。
 */
@Mapper
public interface MobileCourseMapper {

    long countMobileCourses(@Param("studentUserId") Long studentUserId,
                            @Param("status") String status);

    List<MobileCourseQueryRow> selectMobileCoursePage(@Param("studentUserId") Long studentUserId,
                                                      @Param("status") String status,
                                                      @Param("offset") long offset,
                                                      @Param("limit") int limit);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    MobileCourseQueryRow selectMobileCourseDetailRow(@Param("courseId") Long courseId,
                                                     @Param("studentUserId") Long studentUserId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<MobileCourseTeacherRow> selectCourseTeachers(@Param("courseId") Long courseId);
}
