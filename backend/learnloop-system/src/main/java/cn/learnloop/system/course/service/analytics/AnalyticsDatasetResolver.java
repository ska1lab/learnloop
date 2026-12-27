package cn.learnloop.system.course.service.analytics;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.analytics.AnalyticsDataset;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshot;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.mapper.CourseAnalyticsSnapshotMapper;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 学情数据集解析器：在已校验的只读事务内按课程状态与 {@code snapshotId} 统一解析 LIVE 或快照。
 * <p>调用前必须先完成当前成员资格校验；跨课快照按资源不匹配抛出
 * {@link CourseAccessDeniedInTxException}，由外层在事务释放后记拒绝审计。</p>
 */
@Component
@RequiredArgsConstructor
public class AnalyticsDatasetResolver {

    public static final String RESOURCE_SNAPSHOT = "COURSE_ANALYTICS_SNAPSHOT";

    private final CourseAnalyticsSnapshotMapper snapshotMapper;
    private final AnalyticsDatasetLoader datasetLoader;

    public Course requireReadableCourse(Course course) {
        if (course == null) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (CourseStatus.PREPARING.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }
        if (!CourseStatus.ONGOING.name().equals(course.getStatus())
                && !CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        return course;
    }

    public AnalyticsDataset resolveDataset(Course course,
                                           Long snapshotId,
                                           LocalDateTime now,
                                           LoginUser actor,
                                           String action,
                                           String resourceType,
                                           HttpRequestMeta meta,
                                           String requestPath) {
        if (snapshotId != null) {
            CourseAnalyticsSnapshot snapshot = snapshotMapper.selectById(snapshotId);
            if (snapshot == null) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_ANALYTICS_BATCH_UNAVAILABLE);
            }
            if (!course.getId().equals(snapshot.getCourseId())) {
                throw accessDenied(actor, course, action, resourceType, meta, requestPath);
            }
            return datasetLoader.loadSnapshot(snapshot);
        }
        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            CourseAnalyticsSnapshot latest = snapshotMapper.selectLatestByCourseId(course.getId());
            if (latest == null) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_ANALYTICS_BATCH_UNAVAILABLE);
            }
            return datasetLoader.loadSnapshot(latest);
        }
        if (CourseStatus.ONGOING.name().equals(course.getStatus())) {
            return datasetLoader.loadLive(course, now);
        }
        throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
    }

    public CourseAccessDeniedInTxException accessDenied(LoginUser actor,
                                                        Course course,
                                                        String action,
                                                        String resourceType,
                                                        HttpRequestMeta meta,
                                                        String requestPath) {
        return new CourseAccessDeniedInTxException(
                actor != null ? actor.getUserId() : null,
                actor != null ? actor.getSessionId() : null,
                actor != null ? actor.getClientType() : null,
                meta != null ? meta.clientIp() : null,
                course.getId(),
                course.getCourseNo(),
                action,
                CourseAccessService.REASON_RESOURCE_MISMATCH,
                requestPath,
                resourceType != null ? resourceType : RESOURCE_SNAPSHOT
        );
    }
}
