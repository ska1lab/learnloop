package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.team.vo.PendingHandoverCourseRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 独立管理员课程负责人异常交接专属 Mapper（#72）。
 * <p>仅查询与更新交接所需最少字段，绝不读取教学内容、简介、目标或学生数据。</p>
 */
@Mapper
public interface CourseHandoverMapper {

    long countPendingHandovers(@Param("keywordPattern") String keywordPattern);

    List<PendingHandoverCourseRow> selectPendingHandoverPage(@Param("keywordPattern") String keywordPattern,
                                                             @Param("offset") long offset,
                                                             @Param("limit") int limit);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Long selectActiveCourseOwnerId(@Param("courseId") Long courseId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    PendingHandoverCourseRow selectPendingHandoverByIdFresh(@Param("courseId") Long courseId);

    /**
     * 异常交接更新负责人：严格保持 {@code status} 与 {@code archived_at} 不变（含已归档课程）。
     */
    int updateCourseOwnerForHandover(@Param("courseId") Long courseId,
                                     @Param("expectedOwnerUserId") Long expectedOwnerUserId,
                                     @Param("expectedVersion") Integer expectedVersion,
                                     @Param("newOwnerUserId") Long newOwnerUserId,
                                     @Param("lifecycleHistory") String lifecycleHistory,
                                     @Param("updater") String updater,
                                     @Param("updatedAt") LocalDateTime updatedAt);
}
