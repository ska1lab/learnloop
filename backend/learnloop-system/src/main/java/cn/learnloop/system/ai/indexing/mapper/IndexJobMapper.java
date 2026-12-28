package cn.learnloop.system.ai.indexing.mapper;

import cn.learnloop.system.ai.indexing.domain.entity.IndexJob;
import cn.learnloop.system.ai.indexing.domain.vo.IndexVersionRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 索引任务执行 Mapper（显式 XML SQL；认领、续租、进度与发布均使用令牌条件更新防止陈旧执行者覆盖）。
 */
@Mapper
public interface IndexJobMapper {

    int insertJob(IndexJob job);

    IndexJob selectById(@Param("id") Long id);

    IndexJob selectByIdForUpdate(@Param("id") Long id);

    IndexJob selectLatestByVersion(@Param("versionId") Long versionId);

    IndexJob selectActiveByVersion(@Param("versionId") Long versionId);

    List<IndexJob> selectExpiredRunning(@Param("now") LocalDateTime now,
                                        @Param("limit") int limit);

    int reclaimExpiredLease(@Param("id") Long id,
                            @Param("now") LocalDateTime now,
                            @Param("updater") String updater);

    int acquireClaimLock();

    List<IndexJob> selectClaimCandidates(@Param("now") LocalDateTime now,
                                         @Param("limit") int limit);

    long countRunningGlobal();

    long countRunningByCourse(@Param("courseId") Long courseId);

    int claimJob(@Param("id") Long id,
                 @Param("expectedVersion") Integer expectedVersion,
                 @Param("leaseOwner") String leaseOwner,
                 @Param("leaseToken") String leaseToken,
                 @Param("now") LocalDateTime now,
                 @Param("leaseExpiresAt") LocalDateTime leaseExpiresAt);

    int renewLease(@Param("id") Long id,
                   @Param("leaseToken") String leaseToken,
                   @Param("now") LocalDateTime now,
                   @Param("leaseExpiresAt") LocalDateTime leaseExpiresAt);

    int updateStage(@Param("id") Long id,
                    @Param("leaseToken") String leaseToken,
                    @Param("now") LocalDateTime now,
                    @Param("stage") String stage);

    int updateProgress(@Param("id") Long id,
                       @Param("leaseToken") String leaseToken,
                       @Param("now") LocalDateTime now,
                       @Param("vectorSpaceId") Long vectorSpaceId,
                       @Param("chunkSetId") Long chunkSetId,
                       @Param("totalChunks") Integer totalChunks,
                       @Param("completedChunks") Integer completedChunks,
                       @Param("stage") String stage);

    int markSuccess(@Param("id") Long id,
                    @Param("leaseToken") String leaseToken,
                    @Param("now") LocalDateTime now);

    int markFailed(@Param("id") Long id,
                   @Param("leaseToken") String leaseToken,
                   @Param("now") LocalDateTime now,
                   @Param("failureCode") String failureCode,
                   @Param("failureReason") String failureReason);

    int markRetryWait(@Param("id") Long id,
                      @Param("leaseToken") String leaseToken,
                      @Param("now") LocalDateTime now,
                      @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
                      @Param("retryCount") int retryCount,
                      @Param("failureCode") String failureCode,
                      @Param("failureReason") String failureReason);

    int markBlocked(@Param("id") Long id,
                    @Param("leaseToken") String leaseToken,
                    @Param("now") LocalDateTime now,
                    @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
                    @Param("failureCode") String failureCode,
                    @Param("failureReason") String failureReason);

    int markCancelledByLease(@Param("id") Long id,
                             @Param("leaseToken") String leaseToken,
                             @Param("now") LocalDateTime now,
                             @Param("failureCode") String failureCode);

    int cancelActiveByMaterial(@Param("materialId") Long materialId,
                               @Param("failureCode") String failureCode,
                               @Param("updater") String updater,
                               @Param("now") LocalDateTime now);

    int cancelActiveByVersion(@Param("versionId") Long versionId,
                              @Param("failureCode") String failureCode,
                              @Param("updater") String updater,
                              @Param("now") LocalDateTime now);

    int cancelActiveBySpaceMismatch(@Param("courseId") Long courseId,
                                    @Param("expectedSpaceId") Long expectedSpaceId,
                                    @Param("failureCode") String failureCode,
                                    @Param("updater") String updater,
                                    @Param("now") LocalDateTime now);

    int cancelActiveById(@Param("id") Long id,
                         @Param("failureCode") String failureCode,
                         @Param("updater") String updater,
                         @Param("now") LocalDateTime now);

    long countActiveByCourse(@Param("courseId") Long courseId);

    long countActiveByVersion(@Param("versionId") Long versionId);

    List<IndexVersionRow> selectOverviewRows(@Param("courseId") Long courseId);

    int clearChunkSetReferenceByMaterial(@Param("courseId") Long courseId,
                                         @Param("materialId") Long materialId);
}
