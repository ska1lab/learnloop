package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.mapper.CourseAnalyticsSnapshotMapper;
import cn.learnloop.system.course.mapper.CourseMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 存量已归档且缺快照课程的启动基线补建（F08）。
 * <p>每课独立事务、课程行锁内重查状态与无快照后写入，失败仅回滚该课并在下次启动重试；
 * 补建来源固定为 {@code UPGRADE_BASELINE}，不伪造原归档操作者或归档时间。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseAnalyticsBaselineBackfillService {

    private final CourseAnalyticsSnapshotMapper snapshotMapper;
    private final CourseMapper courseMapper;
    private final CourseAnalyticsSnapshotWriter snapshotWriter;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    public int backfillMissing() {
        List<Long> courseIds = snapshotMapper.selectArchivedCoursesMissingSnapshot();
        if (courseIds == null || courseIds.isEmpty()) {
            return 0;
        }
        int created = 0;
        for (Long courseId : courseIds) {
            try {
                Boolean result = backfillOne(courseId);
                if (Boolean.TRUE.equals(result)) {
                    created++;
                }
            } catch (RuntimeException ex) {
                log.warn("[course-analytics][baseline backfill failed courseId={} err={}]",
                        courseId, ex.getClass().getSimpleName());
            }
        }
        return created;
    }

    private Boolean backfillOne(Long courseId) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tx.execute(status -> {
            Course course = courseMapper.selectActiveByIdForUpdate(courseId);
            if (course == null || !CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
                return Boolean.FALSE;
            }
            if (snapshotMapper.countByCourseId(courseId) > 0) {
                return Boolean.FALSE;
            }
            LocalDateTime capturedAt = LocalDateTime.now(clock.withZone(ZoneOffset.UTC))
                    .truncatedTo(ChronoUnit.MICROS);
            snapshotWriter.writeUpgradeBaselineInCurrentTx(course, capturedAt);
            return Boolean.TRUE;
        });
    }
}
