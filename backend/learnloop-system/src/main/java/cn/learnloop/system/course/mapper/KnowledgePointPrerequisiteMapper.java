package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.KnowledgePointPrerequisite;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 同课程知识点前置关系 Mapper。
 */
@Mapper
public interface KnowledgePointPrerequisiteMapper {

    @Select("""
            SELECT course_id, point_id, prerequisite_id
            FROM knowledge_point_prerequisite
            WHERE course_id = #{courseId}
            ORDER BY point_id ASC, prerequisite_id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<KnowledgePointPrerequisite> selectByCourseId(@Param("courseId") Long courseId);

    @Select("""
            SELECT prerequisite_id
            FROM knowledge_point_prerequisite
            WHERE course_id = #{courseId} AND point_id = #{pointId}
            ORDER BY prerequisite_id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<Long> selectPrerequisiteIds(@Param("courseId") Long courseId, @Param("pointId") Long pointId);

    @Select("""
            SELECT point_id
            FROM knowledge_point_prerequisite
            WHERE course_id = #{courseId} AND prerequisite_id = #{prerequisiteId}
            ORDER BY point_id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<Long> selectDependentIds(@Param("courseId") Long courseId, @Param("prerequisiteId") Long prerequisiteId);

    @Select("""
            SELECT COUNT(*)
            FROM knowledge_point_prerequisite
            WHERE course_id = #{courseId}
              AND (point_id = #{nodeId} OR prerequisite_id = #{nodeId})
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    long countAnyReference(@Param("courseId") Long courseId, @Param("nodeId") Long nodeId);

    @Insert("""
            INSERT INTO knowledge_point_prerequisite (course_id, point_id, prerequisite_id)
            VALUES (#{courseId}, #{pointId}, #{prerequisiteId})
            ON CONFLICT (course_id, point_id, prerequisite_id) DO NOTHING
            """)
    int insertEdge(@Param("courseId") Long courseId,
                   @Param("pointId") Long pointId,
                   @Param("prerequisiteId") Long prerequisiteId);

    @Delete("""
            DELETE FROM knowledge_point_prerequisite
            WHERE course_id = #{courseId}
              AND point_id = #{pointId}
              AND prerequisite_id = #{prerequisiteId}
            """)
    int deleteEdge(@Param("courseId") Long courseId,
                   @Param("pointId") Long pointId,
                   @Param("prerequisiteId") Long prerequisiteId);
}
