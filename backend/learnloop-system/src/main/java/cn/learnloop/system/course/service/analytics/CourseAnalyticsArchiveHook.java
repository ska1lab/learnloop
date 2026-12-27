package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.service.lifecycle.CourseArchiveHook;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 课程归档钩子：与课程状态更新、邀请码关闭、课程审计同一事务写不可变学情快照。
 * <p>快照写入失败时异常直接抛回归档事务，使课程状态、邀请码与审计一并回滚。</p>
 */
@Component
@RequiredArgsConstructor
public class CourseAnalyticsArchiveHook implements CourseArchiveHook {

    private final CourseAnalyticsSnapshotWriter snapshotWriter;

    @Override
    public void onCourseArchivedInTx(Course course, Long actorUserId, String operationId, LocalDateTime archivedAt) {
        snapshotWriter.writeArchiveInCurrentTx(course, actorUserId, archivedAt);
    }
}
