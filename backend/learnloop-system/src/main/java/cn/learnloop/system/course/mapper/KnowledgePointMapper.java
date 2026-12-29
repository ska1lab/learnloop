package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 课程知识点/章节目录 Mapper。
 * <p>事务内加锁后的重读均显式启用 {@code flushCache = TRUE}，防止命中 MyBatis 一级缓存。</p>
 */
@Mapper
public interface KnowledgePointMapper extends BaseMapper<KnowledgePoint> {

    int insertKnowledgePoint(KnowledgePoint entity);

    @Select("""
            SELECT id, course_id, parent_id, node_type, name, description, learning_objective,
                   difficulty, estimated_minutes, is_key_point, sort_order, status, version,
                   create_idempotency_key, create_request_hash,
                   creator, create_time, updater, update_time, deleted
            FROM knowledge_point
            WHERE id = #{id}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    KnowledgePoint selectAnyById(@Param("id") Long id);

    @Select("""
            SELECT id, course_id, parent_id, node_type, name, description, learning_objective,
                   difficulty, estimated_minutes, is_key_point, sort_order, status, version,
                   create_idempotency_key, create_request_hash,
                   creator, create_time, updater, update_time, deleted
            FROM knowledge_point
            WHERE id = #{id}
            FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    KnowledgePoint selectAnyByIdForUpdate(@Param("id") Long id);

    List<KnowledgePoint> selectAnyByIds(@Param("ids") Collection<Long> ids);

    @Select("""
            SELECT id, course_id, parent_id, node_type, name, description, learning_objective,
                   difficulty, estimated_minutes, is_key_point, sort_order, status, version,
                   create_idempotency_key, create_request_hash,
                   creator, create_time, updater, update_time, deleted
            FROM knowledge_point
            WHERE course_id = #{courseId} AND deleted = FALSE
            ORDER BY parent_id NULLS FIRST, sort_order ASC, id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<KnowledgePoint> selectActiveByCourseId(@Param("courseId") Long courseId);

    @Select("""
            SELECT id, course_id, parent_id, node_type, name, description, learning_objective,
                   difficulty, estimated_minutes, is_key_point, sort_order, status, version,
                   create_idempotency_key, create_request_hash,
                   creator, create_time, updater, update_time, deleted
            FROM knowledge_point
            WHERE course_id = #{courseId}
              AND creator = #{creator}
              AND create_idempotency_key = #{idempotencyKey}
            LIMIT 1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    KnowledgePoint selectByCourseCreatorAndIdempotencyKey(@Param("courseId") Long courseId,
                                                          @Param("creator") String creator,
                                                          @Param("idempotencyKey") String idempotencyKey);

    @Select("""
            SELECT COUNT(*)
            FROM knowledge_point
            WHERE course_id = #{courseId} AND deleted = FALSE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    long countActiveByCourseId(@Param("courseId") Long courseId);

    @Select("""
            SELECT COUNT(*)
            FROM knowledge_point
            WHERE course_id = #{courseId} AND parent_id = #{parentId} AND deleted = FALSE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    long countActiveChildren(@Param("courseId") Long courseId, @Param("parentId") Long parentId);

    int countActiveSiblingWithSameName(@Param("courseId") Long courseId,
                                       @Param("parentId") Long parentId,
                                       @Param("name") String name,
                                       @Param("excludeId") Long excludeId);

    int updateAttributes(@Param("courseId") Long courseId,
                         @Param("id") Long id,
                         @Param("expectedVersion") Integer expectedVersion,
                         @Param("name") String name,
                         @Param("description") String description,
                         @Param("learningObjective") String learningObjective,
                         @Param("difficulty") String difficulty,
                         @Param("estimatedMinutes") Integer estimatedMinutes,
                         @Param("isKeyPoint") boolean isKeyPoint,
                         @Param("updater") String updater,
                         @Param("updatedAt") LocalDateTime updatedAt);

    int updatePositionAndVersion(@Param("courseId") Long courseId,
                                 @Param("id") Long id,
                                 @Param("expectedVersion") Integer expectedVersion,
                                 @Param("parentId") Long parentId,
                                 @Param("sortOrder") int sortOrder,
                                 @Param("updater") String updater,
                                 @Param("updatedAt") LocalDateTime updatedAt);

    int updateSortOrderOnly(@Param("courseId") Long courseId,
                            @Param("id") Long id,
                            @Param("sortOrder") int sortOrder);

    int updateStatus(@Param("courseId") Long courseId,
                     @Param("id") Long id,
                     @Param("expectedVersion") Integer expectedVersion,
                     @Param("status") String status,
                     @Param("updater") String updater,
                     @Param("updatedAt") LocalDateTime updatedAt);

    int bumpVersion(@Param("courseId") Long courseId,
                    @Param("id") Long id,
                    @Param("expectedVersion") Integer expectedVersion,
                    @Param("updater") String updater,
                    @Param("updatedAt") LocalDateTime updatedAt);

    int softDelete(@Param("courseId") Long courseId,
                   @Param("id") Long id,
                   @Param("expectedVersion") Integer expectedVersion,
                   @Param("updater") String updater,
                   @Param("updatedAt") LocalDateTime updatedAt);
}
