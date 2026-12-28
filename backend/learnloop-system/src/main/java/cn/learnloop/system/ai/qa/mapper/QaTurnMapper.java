package cn.learnloop.system.ai.qa.mapper;

import cn.learnloop.system.ai.qa.domain.entity.RagQaTurn;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface QaTurnMapper {

    int insertTurn(RagQaTurn turn);

    RagQaTurn selectTurnById(@Param("id") Long id);

    RagQaTurn selectTurnForUpdate(@Param("id") Long id);

    RagQaTurn selectByUserAndRequestKey(@Param("userId") Long userId,
                                        @Param("requestKey") String requestKey);

    RagQaTurn selectOwnedByConversation(@Param("courseId") Long courseId,
                                        @Param("conversationId") Long conversationId,
                                        @Param("turnId") Long turnId,
                                        @Param("userId") Long userId);

    List<RagQaTurn> selectByConversationId(@Param("courseId") Long courseId,
                                           @Param("conversationId") Long conversationId);

    long countActiveByConversation(@Param("conversationId") Long conversationId);

    long countActiveByUser(@Param("userId") Long userId);

    long countActiveGlobal();

    long countRunningGlobal();

    long countAcceptedByUserAfter(@Param("userId") Long userId,
                                  @Param("after") LocalDateTime after);

    long countAcceptedByUserFrom(@Param("userId") Long userId,
                                 @Param("from") LocalDateTime from);

    int incrementConversationTurn(@Param("courseId") Long courseId,
                                  @Param("conversationId") Long conversationId,
                                  @Param("maxTurns") int maxTurns,
                                  @Param("updater") String updater,
                                  @Param("now") LocalDateTime now);

    int acquireUserQuotaLock(@Param("userId") Long userId);

    int acquireGlobalQueueLock();

    int acquireClaimLock();

    List<RagQaTurn> selectPendingClaimable(@Param("now") LocalDateTime now,
                                            @Param("limit") int limit);

    int claimTurn(@Param("id") Long id,
                  @Param("workerOwner") String workerOwner,
                  @Param("leaseExpiresAt") LocalDateTime leaseExpiresAt,
                  @Param("updater") String updater,
                  @Param("now") LocalDateTime now);

    int releaseClaim(@Param("id") Long id,
                     @Param("workerOwner") String workerOwner,
                     @Param("updater") String updater,
                     @Param("now") LocalDateTime now);

    int renewLeases(@Param("workerOwner") String workerOwner,
                    @Param("leaseExpiresAt") LocalDateTime leaseExpiresAt,
                    @Param("updater") String updater,
                    @Param("now") LocalDateTime now);

    int beginGeneration(@Param("id") Long id,
                        @Param("workerOwner") String workerOwner,
                        @Param("spaceId") Long spaceId,
                        @Param("threshold") Double threshold,
                        @Param("topSimilarity") Double topSimilarity,
                        @Param("retrievalMs") Integer retrievalMs,
                        @Param("modelConfigId") Long modelConfigId,
                        @Param("modelVersionId") Long modelVersionId,
                        @Param("updater") String updater,
                        @Param("now") LocalDateTime now);

    int markValidating(@Param("id") Long id,
                       @Param("workerOwner") String workerOwner,
                       @Param("updater") String updater,
                       @Param("now") LocalDateTime now);

    int completeAnswered(@Param("id") Long id,
                         @Param("workerOwner") String workerOwner,
                         @Param("businessResult") String businessResult,
                         @Param("answerText") String answerText,
                         @Param("repairUsed") boolean repairUsed,
                         @Param("inputTokens") Integer inputTokens,
                         @Param("outputTokens") Integer outputTokens,
                         @Param("totalTokens") Integer totalTokens,
                         @Param("generationMs") Integer generationMs,
                         @Param("updater") String updater,
                         @Param("now") LocalDateTime now);

    int completeBusiness(@Param("id") Long id,
                         @Param("workerOwner") String workerOwner,
                         @Param("businessResult") String businessResult,
                         @Param("answerText") String answerText,
                         @Param("spaceId") Long spaceId,
                         @Param("threshold") Double threshold,
                         @Param("topSimilarity") Double topSimilarity,
                         @Param("retrievalMs") Integer retrievalMs,
                         @Param("updater") String updater,
                         @Param("now") LocalDateTime now);

    int markFailed(@Param("id") Long id,
                   @Param("workerOwner") String workerOwner,
                   @Param("failureCode") String failureCode,
                   @Param("failureReason") String failureReason,
                   @Param("updater") String updater,
                   @Param("now") LocalDateTime now);

    int markCancelledByUser(@Param("courseId") Long courseId,
                            @Param("conversationId") Long conversationId,
                            @Param("id") Long id,
                            @Param("userId") Long userId,
                            @Param("updater") String updater,
                            @Param("now") LocalDateTime now);

    int markTimedOutIfActive(@Param("id") Long id,
                             @Param("workerOwner") String workerOwner,
                             @Param("updater") String updater,
                             @Param("now") LocalDateTime now);

    int expireOverdue(@Param("updater") String updater,
                      @Param("now") LocalDateTime now);

    int recoverGenerating(@Param("updater") String updater,
                          @Param("now") LocalDateTime now);

    int recoverRetrieving(@Param("updater") String updater,
                          @Param("now") LocalDateTime now);

    List<RagQaTurn> selectHistoryCandidates(@Param("conversationId") Long conversationId,
                                            @Param("courseId") Long courseId,
                                            @Param("beforeTurnId") Long beforeTurnId,
                                            @Param("limit") int limit);

    int insertTurnHistory(@Param("courseId") Long courseId,
                          @Param("conversationId") Long conversationId,
                          @Param("turnId") Long turnId,
                          @Param("historyTurnId") Long historyTurnId,
                          @Param("position") int position);

    List<Long> selectHistoryTurnIds(@Param("turnId") Long turnId);

    List<Long> selectReachableTurnIds(@Param("turnId") Long turnId);
}
