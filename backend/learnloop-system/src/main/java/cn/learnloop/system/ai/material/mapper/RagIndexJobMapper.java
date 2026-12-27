package cn.learnloop.system.ai.material.mapper;

import cn.learnloop.system.ai.material.domain.entity.RagIndexJob;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 索引任务登记表 Mapper（E03 仅登记/取消/统计，不执行任务）。
 */
@Mapper
public interface RagIndexJobMapper {

    int insertJob(RagIndexJob job);

    int cancelActiveByMaterial(@Param("materialId") Long materialId,
                               @Param("failureCode") String failureCode,
                               @Param("updater") String updater,
                               @Param("updatedAt") LocalDateTime updatedAt);

    int cancelActiveByVersion(@Param("versionId") Long versionId,
                              @Param("failureCode") String failureCode,
                              @Param("updater") String updater,
                              @Param("updatedAt") LocalDateTime updatedAt);

    int cancelActiveCandidateByCourse(@Param("courseId") Long courseId,
                                      @Param("failureCode") String failureCode,
                                      @Param("updater") String updater,
                                      @Param("updatedAt") LocalDateTime updatedAt);

    long countActiveByCourse(@Param("courseId") Long courseId);

    long countActiveByFileId(@Param("fileId") Long fileId);
}
