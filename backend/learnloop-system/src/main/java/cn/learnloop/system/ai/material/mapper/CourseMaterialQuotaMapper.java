package cn.learnloop.system.ai.material.mapper;

import cn.learnloop.system.ai.material.domain.entity.CourseMaterialQuota;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 课程资料配额表 Mapper。
 */
@Mapper
public interface CourseMaterialQuotaMapper {

    CourseMaterialQuota selectByCourseId(@Param("courseId") Long courseId);

    CourseMaterialQuota selectByCourseIdForUpdate(@Param("courseId") Long courseId);

    int insertQuota(CourseMaterialQuota quota);

    int addUsed(@Param("courseId") Long courseId,
                @Param("bytes") long bytes,
                @Param("updater") String updater,
                @Param("updatedAt") LocalDateTime updatedAt);

    int releaseUsed(@Param("courseId") Long courseId,
                    @Param("bytes") long bytes,
                    @Param("updater") String updater,
                    @Param("updatedAt") LocalDateTime updatedAt);
}
