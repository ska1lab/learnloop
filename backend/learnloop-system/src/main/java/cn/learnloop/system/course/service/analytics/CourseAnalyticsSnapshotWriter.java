package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsDataset;
import cn.learnloop.system.course.domain.analytics.AnalyticsMetaVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshot;
import cn.learnloop.system.course.domain.entity.Course;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 课程学情快照写入器：正常归档与升级基线共用同一装载/序列化路径。
 * <p>必须在调用方事务内执行，不自开事务、不吞异常；写入失败由外层整体回滚。</p>
 */
@Component
@RequiredArgsConstructor
public class CourseAnalyticsSnapshotWriter {

    private final AnalyticsDatasetLoader datasetLoader;

    public CourseAnalyticsSnapshot writeArchiveInCurrentTx(Course course,
                                                           Long actorUserId,
                                                           LocalDateTime archivedAt) {
        AnalyticsDataset dataset = datasetLoader.loadLive(course, archivedAt);
        return datasetLoader.insertSnapshotInCurrentTx(
                course,
                dataset,
                AnalyticsMetaVO.SOURCE_ARCHIVE,
                actorUserId,
                archivedAt,
                archivedAt
        );
    }

    public CourseAnalyticsSnapshot writeUpgradeBaselineInCurrentTx(Course course, LocalDateTime capturedAt) {
        AnalyticsDataset dataset = datasetLoader.loadLive(course, capturedAt);
        return datasetLoader.insertSnapshotInCurrentTx(
                course,
                dataset,
                AnalyticsMetaVO.SOURCE_UPGRADE_BASELINE,
                null,
                course.getArchivedAt(),
                capturedAt
        );
    }
}
