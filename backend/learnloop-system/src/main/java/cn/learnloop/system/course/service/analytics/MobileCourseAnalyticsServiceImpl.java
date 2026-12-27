package cn.learnloop.system.course.service.analytics;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.analytics.AnalyticsDataset;
import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTrendVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshot;
import cn.learnloop.system.course.domain.analytics.MobileCourseAnalyticsVO;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.mapper.CourseAnalyticsSnapshotMapper;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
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
 * Mobile H5 学生本人学习概览服务（M2.4 T10/T11）。
 * <p>学生身份只来自登录会话，不接受 {@code studentId} 参数；不返回课程聚合、同学数据或排名。
 * 进行中读取 LIVE；归档读取最新快照中本人的冻结记录，若归档时本人不在统计学生中则返回
 * {@code 200601}（不制造零值）。读取不更新查看时间、进度、事件或成功审计。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MobileCourseAnalyticsServiceImpl implements IMobileCourseAnalyticsService {

    private static final String ACTION = "VIEW_MY_LEARNING_ANALYTICS";
    private static final String ACTION_TREND = "VIEW_MY_LEARNING_TREND";
    private static final int UPCOMING_LIMIT = 5;

    private final CourseAnalyticsSnapshotMapper snapshotMapper;
    private final CourseMapper courseMapper;
    private final AnalyticsDatasetLoader datasetLoader;
    private final CourseAccessService courseAccessService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public MobileCourseAnalyticsVO getMyAnalytics(LoginUser actor,
                                                  Long courseId,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        requireStudentAccess(actor, courseId, ACTION, meta, requestPath);

        Long studentId = actor.getUserId();
        LocalDateTime now = nowUtcMicros();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        try {
            return tx.execute(status -> {
                Course course = courseMapper.selectActiveById(courseId);
                if (course == null || CourseStatus.PREPARING.name().equals(course.getStatus())) {
                    throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
                }
                AnalyticsDataset dataset = loadMyDataset(course, studentId, now);

                List<AnalyticsPairRow> pairs = dataset.getCurrentPairs().stream()
                        .filter(pair -> studentId.equals(pair.getStudentId()))
                        .toList();
                LocalDateTime asOf = dataset.getAsOf();
                AnalyticsCalculator.RequiredSummary required = AnalyticsCalculator.summarizeRequired(pairs, asOf);
                AnalyticsCalculator.OptionalSummary optional = AnalyticsCalculator.summarizeOptional(pairs, 0L);

                MobileCourseAnalyticsVO vo = new MobileCourseAnalyticsVO();
                vo.setMeta(dataset.meta());
                vo.setCourseId(String.valueOf(courseId));
                vo.setCourseStatus(dataset.getSummary().getCourseStatus());
                vo.setRequiredCompletion(required.completionRatio());
                vo.setRequiredCompletedCount(required.completed());
                vo.setRequiredIncompleteCount(required.total() - required.completed());
                vo.setDeadlines(AnalyticsCalculator.toMobileDeadline(required.deadlines()));
                vo.setOptionalAssignedCount(optional.assignedCount());
                vo.setOptionalCompletedCount(optional.completedCount());
                vo.setHistoricalAssignedCount(
                        AnalyticsCalculator.countScope(pairs, TaskAssignmentScope.HISTORICAL));
                vo.setHistoricalCompletedCount(
                        AnalyticsCalculator.countCompletedScope(pairs, TaskAssignmentScope.HISTORICAL));
                vo.setUpcomingDeadlines(
                        AnalyticsCalculator.upcomingRequiredTasks(pairs, asOf, UPCOMING_LIMIT));

                if (AnalyticsDatasetSource.isSnapshot(dataset)) {
                    vo.setKnowledgePoints(dataset.getMobileKnowledgeByStudent()
                            .getOrDefault(studentId, List.of()));
                } else {
                    vo.setKnowledgePoints(AnalyticsCalculator.buildMobileKnowledgePoints(
                            dataset.getRawKnowledgePoints(),
                            dataset.getRawKnowledgeLinks(),
                            dataset.getTasks(),
                            pairs));
                }
                return vo;
            });
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-analytics][db error courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public AnalyticsTrendVO getMyTrend(LoginUser actor,
                                       Long courseId,
                                       String range,
                                       String from,
                                       String to,
                                       HttpRequestMeta meta,
                                       String requestPath) {
        requireStudentAccess(actor, courseId, ACTION_TREND, meta, requestPath);
        Long studentId = actor.getUserId();
        LocalDateTime now = nowUtcMicros();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        try {
            return tx.execute(status -> {
                Course course = courseMapper.selectActiveById(courseId);
                if (course == null || CourseStatus.PREPARING.name().equals(course.getStatus())) {
                    throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
                }
                AnalyticsDataset dataset = loadMyDataset(course, studentId, now);
                List<AnalyticsPairRow> ownPairs = dataset.getCurrentPairs().stream()
                        .filter(pair -> studentId.equals(pair.getStudentId()))
                        .toList();
                AnalyticsTrendRules.ResolvedRange resolved =
                        AnalyticsTrendRules.resolveRange(range, from, to, dataset.getAsOf());
                List<AnalyticsTrendVO.DayItem> days = AnalyticsTrendRules.buildDays(ownPairs, resolved);
                AnalyticsTrendVO vo = new AnalyticsTrendVO();
                vo.setMeta(dataset.meta());
                vo.setCourseId(String.valueOf(courseId));
                vo.setMode(resolved.mode());
                vo.setPresetDays(resolved.presetDays());
                vo.setFrom(resolved.from().toString());
                vo.setTo(resolved.to().toString());
                vo.setItems(new java.util.ArrayList<>(days));
                vo.setTotalCompletedCount(AnalyticsTrendRules.totalCompleted(days));
                return vo;
            });
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-analytics][db error courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private CourseAccessContext requireStudentAccess(LoginUser actor,
                                                     Long courseId,
                                                     String action,
                                                     HttpRequestMeta meta,
                                                     String requestPath) {
        CourseAccessContext ctx = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.STUDENT, false, null, action),
                meta,
                requestPath
        );
        // 筹备中课程对学生保持不可见：沿用课程详情的拒绝语义，不泄露存在性。
        if (CourseStatus.PREPARING.name().equals(ctx.course().getStatus())) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, ctx.course().getCourseNo(), action,
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        return ctx;
    }

    private AnalyticsDataset loadMyDataset(Course course, Long studentId, LocalDateTime now) {
        Long courseId = course.getId();
        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            CourseAnalyticsSnapshot latest = snapshotMapper.selectLatestByCourseId(courseId);
            if (latest == null) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_ANALYTICS_BATCH_UNAVAILABLE);
            }
            AnalyticsDataset dataset = datasetLoader.loadSnapshot(latest);
            boolean participantAtCapture = dataset.getCurrentStudents().stream()
                    .anyMatch(row -> studentId.equals(row.getUserId()));
            if (!participantAtCapture) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_ANALYTICS_BATCH_UNAVAILABLE);
            }
            return dataset;
        }
        if (CourseStatus.ONGOING.name().equals(course.getStatus())) {
            return datasetLoader.loadLive(course, now);
        }
        throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
    }

    private static final class AnalyticsDatasetSource {
        private static boolean isSnapshot(AnalyticsDataset dataset) {
            return !"LIVE".equals(dataset.getSource());
        }
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
