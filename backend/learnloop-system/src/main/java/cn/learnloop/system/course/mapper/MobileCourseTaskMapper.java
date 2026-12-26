package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.task.MobileTaskRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * Mobile 学生端个人任务待办、课程任务列表、详情与知识点关联任务查询 Mapper。
 * <p>所有查询均以当前学生 {@code student_id}、有效在课成员关系、已发布未删除任务为前置条件，
 * 并左联本人进度（无进度行时由 {@code COALESCE} 回退为未完成、版本 1）。</p>
 */
@Mapper
public interface MobileCourseTaskMapper {

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    long countOngoingCourses(@Param("studentId") Long studentId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<MobileTaskRow> selectTodoRows(@Param("studentId") Long studentId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<MobileTaskRow> selectStudentCourseTaskRows(@Param("courseId") Long courseId,
                                                    @Param("studentId") Long studentId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    MobileTaskRow selectStudentCourseTaskRow(@Param("courseId") Long courseId,
                                             @Param("taskId") Long taskId,
                                             @Param("studentId") Long studentId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<MobileTaskRow> selectLinkedTasksByPointId(@Param("courseId") Long courseId,
                                                   @Param("pointId") Long pointId,
                                                   @Param("studentId") Long studentId);
}
