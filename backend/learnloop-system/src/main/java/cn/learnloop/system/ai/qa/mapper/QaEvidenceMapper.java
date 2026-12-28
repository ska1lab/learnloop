package cn.learnloop.system.ai.qa.mapper;

import cn.learnloop.system.ai.indexing.domain.entity.RagDocumentChunk;
import cn.learnloop.system.ai.qa.domain.entity.RagQaCitation;
import cn.learnloop.system.ai.qa.domain.entity.RagQaEvidence;
import cn.learnloop.system.ai.qa.domain.vo.QaCitationRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Mapper
public interface QaEvidenceMapper {

    int insertEvidence(RagQaEvidence evidence);

    List<RagQaEvidence> selectEvidenceByTurn(@Param("turnId") Long turnId);

    List<RagQaEvidence> selectEvidenceByTurnIds(@Param("turnIds") Collection<Long> turnIds);

    int markEvidenceCited(@Param("id") Long id);

    int insertCitation(RagQaCitation citation);

    List<QaCitationRow> selectCitationRowsByTurn(@Param("turnId") Long turnId);

    QaCitationRow selectCitationRow(@Param("citationId") Long citationId,
                                    @Param("turnId") Long turnId,
                                    @Param("conversationId") Long conversationId,
                                    @Param("courseId") Long courseId,
                                    @Param("userId") Long userId);

    RagDocumentChunk selectPreviousChunk(@Param("chunkSetId") Long chunkSetId,
                                         @Param("unitIndex") Integer unitIndex,
                                         @Param("beforeChunkIndex") Integer beforeChunkIndex);

    RagDocumentChunk selectNextChunk(@Param("chunkSetId") Long chunkSetId,
                                     @Param("unitIndex") Integer unitIndex,
                                     @Param("afterChunkIndex") Integer afterChunkIndex);

    int markEvidencePurgedByMaterial(@Param("courseId") Long courseId,
                                     @Param("materialId") Long materialId,
                                     @Param("now") LocalDateTime now);

    List<Long> selectTurnIdsProtectedByMaterial(@Param("courseId") Long courseId,
                                                @Param("materialId") Long materialId);

    int clearAnswerTextForTurns(@Param("turnIds") Collection<Long> turnIds,
                                @Param("now") LocalDateTime now);
}
