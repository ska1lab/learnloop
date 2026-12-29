package cn.learnloop.system.ai.retrieval.mapper;

import cn.learnloop.system.ai.retrieval.domain.vo.RetrievedChunk;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 课程级受控检索 Mapper：所有 SQL 强制 course_id、有效成员、资料可见性、当前版本、
 * 活动切片集合、活动向量空间与维度过滤，不提供无课程过滤的裸向量检索。
 */
@Mapper
public interface RetrievalMapper {

    long countAccessibleScopeMaterials(@Param("courseId") Long courseId,
                                       @Param("actorUserId") Long actorUserId,
                                       @Param("memberRole") String memberRole,
                                       @Param("audienceRole") String audienceRole,
                                       @Param("scopeType") String scopeType,
                                       @Param("materialIds") List<Long> materialIds,
                                       @Param("knowledgePointId") Long knowledgePointId);

    long countReadyChunks(@Param("courseId") Long courseId,
                          @Param("actorUserId") Long actorUserId,
                          @Param("memberRole") String memberRole,
                          @Param("audienceRole") String audienceRole,
                          @Param("scopeType") String scopeType,
                          @Param("materialIds") List<Long> materialIds,
                          @Param("knowledgePointId") Long knowledgePointId,
                          @Param("spaceId") Long spaceId,
                          @Param("dimensions") Integer dimensions);

    List<RetrievedChunk> searchTopK(@Param("courseId") Long courseId,
                                    @Param("actorUserId") Long actorUserId,
                                    @Param("memberRole") String memberRole,
                                    @Param("audienceRole") String audienceRole,
                                    @Param("scopeType") String scopeType,
                                    @Param("materialIds") List<Long> materialIds,
                                    @Param("knowledgePointId") Long knowledgePointId,
                                    @Param("spaceId") Long spaceId,
                                    @Param("dimensions") Integer dimensions,
                                    @Param("vectorLiteral") String vectorLiteral,
                                    @Param("limit") int limit);

    List<Long> selectAuthorizedChunkIds(@Param("courseId") Long courseId,
                                        @Param("actorUserId") Long actorUserId,
                                        @Param("memberRole") String memberRole,
                                        @Param("audienceRole") String audienceRole,
                                        @Param("scopeType") String scopeType,
                                        @Param("materialIds") List<Long> materialIds,
                                        @Param("knowledgePointId") Long knowledgePointId,
                                        @Param("spaceId") Long spaceId,
                                        @Param("dimensions") Integer dimensions,
                                        @Param("chunkIds") List<Long> chunkIds);
}
