package cn.learnloop.system.ai.material.mapper;

import cn.learnloop.system.ai.material.domain.bo.MaterialPageFilter;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.vo.MaterialListRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程资料主表 Mapper（全部使用显式 XML SQL；事务内重读依赖 flushCache）。
 */
@Mapper
public interface CourseMaterialMapper {

    int insertMaterial(CourseMaterial material);

    CourseMaterial selectByIdAny(@Param("id") Long id);

    CourseMaterial selectByIdForUpdate(@Param("id") Long id);

    int bindInitialCurrentVersion(@Param("id") Long id,
                                  @Param("expectedVersion") Integer expectedVersion,
                                  @Param("currentVersionId") Long currentVersionId,
                                  @Param("updater") String updater,
                                  @Param("updatedAt") LocalDateTime updatedAt);

    int updateMetadata(@Param("id") Long id,
                       @Param("expectedVersion") Integer expectedVersion,
                       @Param("name") String name,
                       @Param("description") String description,
                       @Param("category") String category,
                       @Param("visibility") String visibility,
                       @Param("updater") String updater,
                       @Param("updatedAt") LocalDateTime updatedAt);

    int softDelete(@Param("id") Long id,
                   @Param("expectedVersion") Integer expectedVersion,
                   @Param("deletedBy") Long deletedBy,
                   @Param("deletedAt") LocalDateTime deletedAt,
                   @Param("updater") String updater);

    int restore(@Param("id") Long id,
                @Param("expectedVersion") Integer expectedVersion,
                @Param("updater") String updater,
                @Param("updatedAt") LocalDateTime updatedAt);

    int markPurged(@Param("id") Long id,
                   @Param("purgedAt") LocalDateTime purgedAt,
                   @Param("updater") String updater);

    long countMaterials(@Param("filter") MaterialPageFilter filter);

    List<MaterialListRow> selectMaterialPage(@Param("filter") MaterialPageFilter filter,
                                             @Param("offset") long offset,
                                             @Param("limit") int limit);

    List<Long> selectMaterialIdsDueForPurge(@Param("deletedBefore") LocalDateTime deletedBefore,
                                            @Param("limit") int limit);

    List<Long> selectMaterialIdsPendingPurge(@Param("limit") int limit);

    long countActiveByCourse(@Param("courseId") Long courseId);
}
