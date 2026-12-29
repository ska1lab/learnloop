package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.domain.entity.AgentDraftEvidence;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 草案证据快照 Mapper。
 */
@Mapper
public interface AgentDraftEvidenceMapper {

    int insertEvidence(AgentDraftEvidence evidence);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<AgentDraftEvidence> selectByDraftId(@Param("courseId") Long courseId,
                                             @Param("draftId") Long draftId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int countActiveEvidenceChunk(@Param("courseId") Long courseId,
                                 @Param("materialId") Long materialId,
                                 @Param("versionId") Long versionId,
                                 @Param("chunkSetId") Long chunkSetId,
                                 @Param("chunkId") Long chunkId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int countMaterialKnowledgePointLink(@Param("courseId") Long courseId,
                                        @Param("materialId") Long materialId,
                                        @Param("knowledgePointId") Long knowledgePointId);
}
