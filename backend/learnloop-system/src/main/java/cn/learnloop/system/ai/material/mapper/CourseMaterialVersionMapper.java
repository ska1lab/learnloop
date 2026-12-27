package cn.learnloop.system.ai.material.mapper;

import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 资料版本表 Mapper。
 */
@Mapper
public interface CourseMaterialVersionMapper {

    int insertVersion(CourseMaterialVersion version);

    CourseMaterialVersion selectById(@Param("id") Long id);

    CourseMaterialVersion selectByIdForUpdate(@Param("id") Long id);

    CourseMaterialVersion selectInMaterial(@Param("courseId") Long courseId,
                                           @Param("materialId") Long materialId,
                                           @Param("id") Long id);

    CourseMaterialVersion selectInMaterialForUpdate(@Param("courseId") Long courseId,
                                                    @Param("materialId") Long materialId,
                                                    @Param("id") Long id);

    List<CourseMaterialVersion> selectByMaterialId(@Param("materialId") Long materialId);

    CourseMaterialVersion selectCurrentByMaterial(@Param("materialId") Long materialId);

    CourseMaterialVersion selectCandidateByMaterial(@Param("materialId") Long materialId);

    int maxVersionNo(@Param("materialId") Long materialId);

    int updateState(@Param("id") Long id,
                    @Param("expectedState") String expectedState,
                    @Param("newState") String newState,
                    @Param("updater") String updater,
                    @Param("updatedAt") LocalDateTime updatedAt);

    int invalidateCandidatesByMaterial(@Param("materialId") Long materialId,
                                       @Param("updater") String updater,
                                       @Param("updatedAt") LocalDateTime updatedAt);

    int invalidateCandidatesByCourse(@Param("courseId") Long courseId,
                                     @Param("updater") String updater,
                                     @Param("updatedAt") LocalDateTime updatedAt);

    int updateHiddenConfirm(@Param("id") Long id,
                            @Param("confirmedBy") Long confirmedBy,
                            @Param("confirmedAt") LocalDateTime confirmedAt,
                            @Param("updater") String updater);

    int resetIndexForRestore(@Param("id") Long id,
                             @Param("updater") String updater,
                             @Param("updatedAt") LocalDateTime updatedAt);

    int resetHiddenForRestore(@Param("id") Long id,
                              @Param("hiddenContentStatus") String hiddenContentStatus,
                              @Param("updater") String updater,
                              @Param("updatedAt") LocalDateTime updatedAt);

    int markPurgedByMaterialId(@Param("materialId") Long materialId,
                               @Param("updater") String updater,
                               @Param("updatedAt") LocalDateTime updatedAt);

    long countCandidatesByCourse(@Param("courseId") Long courseId);
}
