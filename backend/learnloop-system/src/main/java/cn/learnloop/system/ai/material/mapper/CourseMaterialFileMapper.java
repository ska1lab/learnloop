package cn.learnloop.system.ai.material.mapper;

import cn.learnloop.system.ai.material.domain.entity.CourseMaterialFile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程内去重物理原件登记表 Mapper。
 */
@Mapper
public interface CourseMaterialFileMapper {

    int insertFile(CourseMaterialFile file);

    CourseMaterialFile selectById(@Param("id") Long id);

    CourseMaterialFile selectByIdForUpdate(@Param("id") Long id);

    CourseMaterialFile selectActiveByCourseAndSha(@Param("courseId") Long courseId,
                                                  @Param("sha256") String sha256);

    int markPurgeRequestedByMaterialId(@Param("materialId") Long materialId,
                                       @Param("requestedAt") LocalDateTime requestedAt,
                                       @Param("updater") String updater);

    List<CourseMaterialFile> selectPurgeReadyFilesForMaterial(@Param("materialId") Long materialId);

    List<CourseMaterialFile> selectFilesForMaterial(@Param("materialId") Long materialId);

    int markPurged(@Param("id") Long id,
                   @Param("purgedAt") LocalDateTime purgedAt,
                   @Param("updater") String updater);

    long countUnpurgedByStorageKey(@Param("storageKey") String storageKey);

    long countUnpurgedReferencesForFileExcludingMaterial(@Param("fileId") Long fileId,
                                                         @Param("excludeMaterialId") Long excludeMaterialId);

    long countActiveJobsForStorageKey(@Param("storageKey") String storageKey);
}
