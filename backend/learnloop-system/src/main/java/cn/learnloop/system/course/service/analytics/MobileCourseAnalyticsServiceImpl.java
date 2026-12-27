package cn.learnloop.system.course.service.analytics;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.analytics.AnalyticsMetaVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskRow;
import cn.learnloop.system.course.domain.analytics.MobileCourseAnalyticsVO;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseTaskKnowledgePoint;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.mapper.CourseAnalyticsMapper;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseTaskKnowledgePointMapper;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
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
 * Mobile H5 学生本人学习概览服务（M2.4 T10 / Issue #80）。
 * <p>学生身份只来自登录会话，不接受 {@code studentId} 参数；不返回课程聚合、同学数据或排名。
 * 只读不写：不更新查看时间、进度、进度事件或成功审计。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MobileCourseAnalyticsServiceImpl implements IMobileCourseAnalyticsService {

    private static final String ACTION = "VIEW_MY_LEARNING_ANALYTICS";
    private static final int UPCOMING_LIMIT = 5;

    private final CourseAnalyticsMapper analyticsMapper;
    private final CourseMapper courseMapper;
    private final CourseTaskKnowledgePointMapper taskKnowledgePointMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final CourseAccessService courseAccessService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public MobileCourseAnalyticsVO getMyAnalytics(LoginUser actor,
                                                  Long courseId,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        var ctx = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.STUDENT, false, null, ACTION),
                meta,
                requestPath
        );
        // 筹备中课程对学生保持不可见：沿用课程详情的拒绝语义，不泄露存在性。
        if (CourseStatus.PREPARING.name().equals(ctx.course().getStatus())) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, ctx.course().getCourseNo(), ACTION,
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (CourseStatus.ARCHIVED.name().equals(ctx.course().getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_ANALYTICS_BATCH_UNAVAILABLE);
        }

        Long studentId = actor.getUserId();
        LocalDateTime asOf = nowUtcMicros();
        String asOfText = AnalyticsCalculator.formatUtc(asOf);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        try {
            return tx.execute(status -> {
                Course course = courseMapper.selectActiveById(courseId);
                if (course == null || CourseStatus.PREPARING.name().equals(course.getStatus())) {
                    throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
                }
                if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_ANALYTICS_BATCH_UNAVAILABLE);
                }
                if (!CourseStatus.ONGOING.name().equals(course.getStatus())) {
                    throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
                }

                List<AnalyticsPairRow> pairs = safeList(analyticsMapper.selectCurrentPairs(courseId, studentId));
                AnalyticsCalculator.RequiredSummary required = AnalyticsCalculator.summarizeRequired(pairs, asOf);
                AnalyticsCalculator.OptionalSummary optional = AnalyticsCalculator.summarizeOptional(pairs, 0L);

                MobileCourseAnalyticsVO vo = new MobileCourseAnalyticsVO();
                vo.setMeta(AnalyticsMetaVO.live(asOfText, AnalyticsRules.METRIC_VERSION));
                vo.setCourseId(String.valueOf(courseId));
                vo.setCourseStatus(course.getStatus());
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

                List<KnowledgePoint> points = safeList(knowledgePointMapper.selectActiveByCourseId(courseId));
                List<AnalyticsTaskRow> tasks = safeList(analyticsMapper.selectPublishedTasks(courseId, null, null));
                List<Long> taskIds = tasks.stream().map(AnalyticsTaskRow::getTaskId).toList();
                List<CourseTaskKnowledgePoint> links = taskIds.isEmpty()
                        ? List.of()
                        : safeList(taskKnowledgePointMapper.selectByTaskIds(courseId, taskIds));
                vo.setKnowledgePoints(AnalyticsCalculator.buildMobileKnowledgePoints(points, links, tasks, pairs));
                return vo;
            });
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-analytics][db error courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
