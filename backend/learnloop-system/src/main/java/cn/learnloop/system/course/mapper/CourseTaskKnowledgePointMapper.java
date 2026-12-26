package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseTaskKnowledgePoint;
import cn.learnloop.system.course.domain.task.CourseTaskLinkedSummaryVO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * 任务与知识点关联表 Mapper。
 */
@Mapper
public interface CourseTaskKnowledgePointMapper {

    int batchInsert(@Param("courseId") Long courseId,
                    @Param("taskId") Long taskId,
                    @Param("pointIds") Collection<Long> pointIds);

    @Delete("""
            DELETE FROM course_task_knowledge_point
            WHERE course_id = #{courseId} AND task_id = #{taskId}
            """)
    int deleteByTask(@Param("courseId") Long courseId, @Param("taskId") Long taskId);

    @Select("""
            SELECT course_id, task_id, point_id
            FROM course_task_knowledge_point
            WHERE course_id = #{courseId} AND task_id = #{taskId}
            ORDER BY point_id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<CourseTaskKnowledgePoint> selectByTask(@Param("courseId") Long courseId, @Param("taskId") Long taskId);

    List<CourseTaskKnowledgePoint> selectByTaskIds(@Param("courseId") Long courseId,
                                                   @Param("taskIds") Collection<Long> taskIds);

    /**
     * C04 引用保护：统计仍未删除的任务（含草稿、已发布、已撤回）对该知识点的引用数。
     */
    @Select("""
            SELECT COUNT(*)
            FROM course_task_knowledge_point tkp
            JOIN course_task t ON t.course_id = tkp.course_id AND t.id = tkp.task_id
            WHERE tkp.course_id = #{courseId}
              AND tkp.point_id = #{pointId}
              AND t.deleted = FALSE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    long countActiveTaskReferences(@Param("courseId") Long courseId, @Param("pointId") Long pointId);

    /**
     * 查询某知识点关联的未删除任务摘要（仅供教师端知识点详情只读展示）。
     */
    @Select("""
            SELECT CAST(t.id AS VARCHAR) AS id,
                   COALESCE(NULLIF(btrim(t.title), ''), '未命名草稿') AS title,
                   t.status,
                   t.requirement
            FROM course_task_knowledge_point tkp
            JOIN course_task t ON t.course_id = tkp.course_id AND t.id = tkp.task_id
            WHERE tkp.course_id = #{courseId}
              AND tkp.point_id = #{pointId}
              AND t.deleted = FALSE
            ORDER BY CASE t.status WHEN 'PUBLISHED' THEN 0 WHEN 'DRAFT' THEN 1 ELSE 2 END,
                     t.update_time DESC,
                     t.id DESC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<CourseTaskLinkedSummaryVO> selectLinkedTaskSummaries(@Param("courseId") Long courseId,
                                                              @Param("pointId") Long pointId);
}
