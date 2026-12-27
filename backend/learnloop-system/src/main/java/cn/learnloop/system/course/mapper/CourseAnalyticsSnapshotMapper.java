package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshot;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshotDetail;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 课程学情快照与明细 Mapper。
 * <p>快照仅追加，数据库触发器拒绝更新与删除；JSONB 列显式 {@code ::text} / {@code ::jsonb}。</p>
 */
@Mapper
public interface CourseAnalyticsSnapshotMapper {

    @Insert("""
            INSERT INTO course_analytics_snapshot
                (course_id, sequence_no, source, archived_at, captured_at,
                 actor_user_id, metric_version, summary)
            VALUES
                (#{courseId}, #{sequenceNo}, #{source}, #{archivedAt}, #{capturedAt},
                 #{actorUserId}, #{metricVersion}, CAST(#{summaryJson} AS jsonb))
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id", flushCache = Options.FlushCachePolicy.TRUE)
    int insertSnapshot(CourseAnalyticsSnapshot snapshot);

    @Insert("""
            INSERT INTO course_analytics_snapshot_detail
                (course_id, snapshot_id, dimension, item_key, payload)
            VALUES
                (#{courseId}, #{snapshotId}, #{dimension}, #{itemKey}, CAST(#{payloadJson} AS jsonb))
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int insertDetail(CourseAnalyticsSnapshotDetail detail);

    @Select("""
            SELECT id, course_id, sequence_no, source, archived_at, captured_at,
                   actor_user_id, metric_version, summary::text AS summary_json
            FROM course_analytics_snapshot
            WHERE course_id = #{courseId}
            ORDER BY sequence_no DESC
            LIMIT 1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseAnalyticsSnapshot selectLatestByCourseId(@Param("courseId") Long courseId);

    @Select("""
            SELECT id, course_id, sequence_no, source, archived_at, captured_at,
                   actor_user_id, metric_version, summary::text AS summary_json
            FROM course_analytics_snapshot
            WHERE course_id = #{courseId}
            ORDER BY sequence_no DESC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<CourseAnalyticsSnapshot> selectByCourseId(@Param("courseId") Long courseId);

    @Select("""
            SELECT id, course_id, sequence_no, source, archived_at, captured_at,
                   actor_user_id, metric_version, summary::text AS summary_json
            FROM course_analytics_snapshot
            WHERE course_id = #{courseId} AND id = #{snapshotId}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseAnalyticsSnapshot selectByIdAndCourseId(@Param("courseId") Long courseId,
                                                 @Param("snapshotId") Long snapshotId);

    @Select("""
            SELECT id, course_id, sequence_no, source, archived_at, captured_at,
                   actor_user_id, metric_version, summary::text AS summary_json
            FROM course_analytics_snapshot
            WHERE id = #{snapshotId}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseAnalyticsSnapshot selectById(@Param("snapshotId") Long snapshotId);

    @Select("""
            SELECT COUNT(*)
            FROM course_analytics_snapshot
            WHERE course_id = #{courseId}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    long countByCourseId(@Param("courseId") Long courseId);

    @Select("""
            SELECT COALESCE(MAX(sequence_no), 0)
            FROM course_analytics_snapshot
            WHERE course_id = #{courseId}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int selectMaxSequenceNo(@Param("courseId") Long courseId);

    @Select("""
            SELECT c.id
            FROM course c
            WHERE c.deleted = FALSE
              AND c.status = 'ARCHIVED'
              AND NOT EXISTS (
                  SELECT 1 FROM course_analytics_snapshot s WHERE s.course_id = c.id
              )
            ORDER BY c.id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<Long> selectArchivedCoursesMissingSnapshot();

    @Select("""
            SELECT course_id, snapshot_id, dimension, item_key, payload::text AS payload_json
            FROM course_analytics_snapshot_detail
            WHERE course_id = #{courseId} AND snapshot_id = #{snapshotId}
            ORDER BY dimension ASC, item_key ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<CourseAnalyticsSnapshotDetail> selectDetails(@Param("courseId") Long courseId,
                                                      @Param("snapshotId") Long snapshotId);
}
