package cn.learnloop.system.ai.indexing.mapper;

import cn.learnloop.system.ai.indexing.domain.entity.RagCourseIndexState;
import cn.learnloop.system.ai.indexing.domain.entity.RagCourseRebuildTarget;
import cn.learnloop.system.ai.indexing.domain.vo.IndexVersionKey;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程索引状态、重建目标、版本状态与原子切换 SQL（显式 XML；E03 生产 Mapper 只读复用，新增 SQL 全部位于此）。
 */
@Mapper
public interface IndexStateMapper {

    RagCourseIndexState selectCourseState(@Param("courseId") Long courseId);

    RagCourseIndexState selectCourseStateForUpdate(@Param("courseId") Long courseId);

    int upsertCoursePaused(@Param("courseId") Long courseId,
                           @Param("requiredSpaceId") Long requiredSpaceId,
                           @Param("requiredBy") Long requiredBy,
                           @Param("actor") String actor,
                           @Param("now") LocalDateTime now);

    int resumeCourseIfResolved(@Param("courseId") Long courseId,
                               @Param("actor") String actor,
                               @Param("now") LocalDateTime now);

    long countUnresolvedTargets(@Param("courseId") Long courseId,
                                @Param("spaceId") Long spaceId);

    List<RagCourseRebuildTarget> selectTargetsByCourseAndSpace(@Param("courseId") Long courseId,
                                                               @Param("spaceId") Long spaceId);

    List<RagCourseRebuildTarget> selectTargetsByCourse(@Param("courseId") Long courseId);

    List<RagCourseRebuildTarget> selectUnresolvedTargetsByCourse(@Param("courseId") Long courseId,
                                                                  @Param("spaceId") Long spaceId);

    List<RagCourseRebuildTarget> selectUnresolvedTargetsForPausedCourses();

    RagCourseRebuildTarget selectTargetById(@Param("id") Long id);

    RagCourseRebuildTarget selectTargetByIdForUpdate(@Param("id") Long id);

    RagCourseRebuildTarget selectTargetByScope(@Param("courseId") Long courseId,
                                               @Param("spaceId") Long spaceId,
                                               @Param("versionId") Long versionId);

    int upsertTargetPreservingResolved(@Param("courseId") Long courseId,
                                       @Param("spaceId") Long spaceId,
                                       @Param("materialId") Long materialId,
                                       @Param("versionId") Long versionId,
                                       @Param("actor") String actor,
                                       @Param("now") LocalDateTime now);

    int upsertTargetResetPending(@Param("courseId") Long courseId,
                                 @Param("spaceId") Long spaceId,
                                 @Param("materialId") Long materialId,
                                 @Param("versionId") Long versionId,
                                 @Param("actor") String actor,
                                 @Param("now") LocalDateTime now);

    int resetTargetPending(@Param("id") Long id,
                           @Param("actor") String actor,
                           @Param("now") LocalDateTime now);

    int markTargetReady(@Param("courseId") Long courseId,
                        @Param("spaceId") Long spaceId,
                        @Param("versionId") Long versionId,
                        @Param("actor") String actor,
                        @Param("now") LocalDateTime now);

    int markTargetFailed(@Param("courseId") Long courseId,
                         @Param("spaceId") Long spaceId,
                         @Param("versionId") Long versionId,
                         @Param("failureCode") String failureCode,
                         @Param("failureReason") String failureReason,
                         @Param("actor") String actor,
                         @Param("now") LocalDateTime now);

    int excludeTarget(@Param("id") Long id,
                      @Param("actorUserId") Long actorUserId,
                      @Param("actor") String actor,
                      @Param("now") LocalDateTime now);

    int deleteTargetsByMaterial(@Param("courseId") Long courseId,
                                @Param("materialId") Long materialId);

    int deleteTargetsByVersion(@Param("courseId") Long courseId,
                               @Param("versionId") Long versionId);

    List<IndexVersionKey> selectSearchableCurrentVersionsBySpace(@Param("spaceId") Long spaceId);

    List<CourseMaterialVersion> selectCurrentVersionsForRebuild(@Param("courseId") Long courseId);

    int markVersionIndexing(@Param("versionId") Long versionId,
                            @Param("actor") String actor,
                            @Param("now") LocalDateTime now);

    int markVersionPending(@Param("versionId") Long versionId,
                           @Param("actor") String actor,
                           @Param("now") LocalDateTime now);

    int resetIndexingVersionsByCourse(@Param("courseId") Long courseId,
                                      @Param("actor") String actor,
                                      @Param("now") LocalDateTime now);

    int resetOrphanedIndexingVersions(@Param("actor") String actor,
                                      @Param("now") LocalDateTime now);

    int resumeResolvedPausedCourses(@Param("actor") String actor,
                                    @Param("now") LocalDateTime now);

    int markVersionReady(@Param("courseId") Long courseId,
                         @Param("materialId") Long materialId,
                         @Param("versionId") Long versionId,
                         @Param("actor") String actor,
                         @Param("now") LocalDateTime now);

    int markVersionFailed(@Param("courseId") Long courseId,
                          @Param("materialId") Long materialId,
                          @Param("versionId") Long versionId,
                          @Param("failureCode") String failureCode,
                          @Param("failureReason") String failureReason,
                          @Param("actor") String actor,
                          @Param("now") LocalDateTime now);

    int switchCurrentVersion(@Param("materialId") Long materialId,
                             @Param("courseId") Long courseId,
                             @Param("expectedCurrentVersionId") Long expectedCurrentVersionId,
                             @Param("expectedMaterialVersion") Integer expectedMaterialVersion,
                             @Param("newVersionId") Long newVersionId,
                             @Param("actor") String actor,
                             @Param("now") LocalDateTime now);
}
