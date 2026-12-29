package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.domain.entity.AgentDraft;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 助手草案 Mapper。
 */
@Mapper
public interface AgentDraftMapper {

    int insertDraft(AgentDraft draft);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AgentDraft selectAnyById(@Param("id") Long id);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AgentDraft selectByIdForUpdate(@Param("courseId") Long courseId, @Param("id") Long id);

    int updateAccepted(@Param("courseId") Long courseId,
                       @Param("id") Long id,
                       @Param("finalTitle") String finalTitle,
                       @Param("finalInstructions") String finalInstructions,
                       @Param("modified") boolean modified,
                       @Param("taskId") Long taskId,
                       @Param("decidedBy") Long decidedBy,
                       @Param("decidedAt") LocalDateTime decidedAt,
                       @Param("updatedAt") LocalDateTime updatedAt);

    int updateRejected(@Param("courseId") Long courseId,
                       @Param("id") Long id,
                       @Param("finalTitle") String finalTitle,
                       @Param("finalInstructions") String finalInstructions,
                       @Param("decidedBy") Long decidedBy,
                       @Param("decidedAt") LocalDateTime decidedAt,
                       @Param("updatedAt") LocalDateTime updatedAt);

    int updateInvalidated(@Param("courseId") Long courseId,
                          @Param("id") Long id,
                          @Param("reason") String reason,
                          @Param("decidedBy") Long decidedBy,
                          @Param("decidedAt") LocalDateTime decidedAt,
                          @Param("updatedAt") LocalDateTime updatedAt);

    int invalidateOtherPending(@Param("courseId") Long courseId,
                               @Param("createdBy") Long createdBy,
                               @Param("scene") String scene,
                               @Param("excludeId") Long excludeId,
                               @Param("reason") String reason,
                               @Param("decidedBy") Long decidedBy,
                               @Param("decidedAt") LocalDateTime decidedAt,
                               @Param("updatedAt") LocalDateTime updatedAt);

    int invalidateOtherPendingFeedback(@Param("courseId") Long courseId,
                                       @Param("createdBy") Long createdBy,
                                       @Param("targetTaskId") Long targetTaskId,
                                       @Param("submissionId") Long submissionId,
                                       @Param("excludeId") Long excludeId,
                                       @Param("reason") String reason,
                                       @Param("decidedBy") Long decidedBy,
                                       @Param("decidedAt") LocalDateTime decidedAt,
                                       @Param("updatedAt") LocalDateTime updatedAt);

    int updateAcceptedFeedback(@Param("courseId") Long courseId,
                               @Param("id") Long id,
                               @Param("finalFeedback") String finalFeedback,
                               @Param("modified") boolean modified,
                               @Param("evaluationId") Long evaluationId,
                               @Param("decidedBy") Long decidedBy,
                               @Param("decidedAt") LocalDateTime decidedAt,
                               @Param("updatedAt") LocalDateTime updatedAt);

    int updateRejectedFeedback(@Param("courseId") Long courseId,
                               @Param("id") Long id,
                               @Param("finalFeedback") String finalFeedback,
                               @Param("decidedBy") Long decidedBy,
                               @Param("decidedAt") LocalDateTime decidedAt,
                               @Param("updatedAt") LocalDateTime updatedAt);
}
