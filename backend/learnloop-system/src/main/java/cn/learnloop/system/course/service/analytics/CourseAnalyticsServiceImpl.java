package cn.learnloop.system.course.service.analytics;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.analytics.AnalyticsMetaVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsRatioVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsRecordedCountRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskRow;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentDetailVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentPageVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsTaskPageVO;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseTaskKnowledgePoint;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTaskRequirement;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.mapper.CourseAnalyticsMapper;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseTaskKnowledgePointMapper;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigInteger;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 教师端课程学情实时统计服务（M2.4 T10 / Issue #80）。
 * <p>所有读取在只读、可重复读事务内完成；{@code asOf} 每请求只取一次。
 * 当前仅 {@link CourseStatus#ONGOING} 返回 LIVE；{@link CourseStatus#ARCHIVED} 在授权后直接返回
 * {@code 200601}（归档快照由 T11 / #81 接入），{@link CourseStatus#PREPARING} 返回 {@code 200002}。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseAnalyticsServiceImpl implements ICourseAnalyticsService {

    private static final String ACTION_OVERVIEW = "VIEW_COURSE_ANALYTICS_OVERVIEW";
    private static final String ACTION_TASKS = "VIEW_COURSE_ANALYTICS_TASKS";
    private static final String ACTION_STUDENTS = "VIEW_COURSE_ANALYTICS_STUDENTS";
    private static final String ACTION_STUDENT_DETAIL = "VIEW_COURSE_ANALYTICS_STUDENT_DETAIL";
    private static final String ACTION_KNOWLEDGE = "VIEW_COURSE_ANALYTICS_KNOWLEDGE";
    private static final int LOW_COMPLETION_LIMIT = 5;

    private final CourseAnalyticsMapper analyticsMapper;
    private final CourseMapper courseMapper;
    private final CourseTaskKnowledgePointMapper taskKnowledgePointMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final CourseAccessService courseAccessService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public CourseAnalyticsOverviewVO getOverview(LoginUser actor,
                                                 Long courseId,
                                                 HttpRequestMeta meta,
                                                 String requestPath) {
        return read(actor, courseId, ACTION_OVERVIEW, meta, requestPath, (course, asOf, asOfText) -> {
            List<AnalyticsTaskRow> tasks = safeList(analyticsMapper.selectPublishedTasks(courseId, null, null));
            List<AnalyticsPairRow> pairs = safeList(analyticsMapper.selectCurrentPairs(courseId, null));
            long activeStudentCount = analyticsMapper.countCurrentStudents(courseId, null);
            AnalyticsCalculator.RequiredSummary required = AnalyticsCalculator.summarizeRequired(pairs, asOf);

            long requiredTaskCount = tasks.stream()
                    .filter(task -> CourseTaskRequirement.REQUIRED.name().equals(task.getRequirement()))
                    .count();
            long optionalTaskCount = tasks.size() - requiredTaskCount;

            Map<Long, List<AnalyticsPairRow>> pairsByTask = groupPairsByTask(pairs);
            List<LowCompletionCandidate> lowCandidates = new ArrayList<>();
            for (AnalyticsTaskRow task : tasks) {
                if (!CourseTaskRequirement.REQUIRED.name().equals(task.getRequirement())) {
                    continue;
                }
                AnalyticsCalculator.RequiredSummary taskSummary = AnalyticsCalculator.summarizeRequired(
                        pairsByTask.getOrDefault(task.getTaskId(), List.of()), asOf);
                if (taskSummary.total() > 0L) {
                    lowCandidates.add(new LowCompletionCandidate(task, taskSummary.completionRatio()));
                }
            }
            lowCandidates.sort(Comparator
                    .comparing((LowCompletionCandidate candidate) -> candidate.ratio().getPercent())
                    .thenComparing(candidate -> new BigInteger(candidate.task().getTaskId().toString())));
            List<CourseAnalyticsOverviewVO.LowCompletionTask> lowTasks = new ArrayList<>();
            for (LowCompletionCandidate candidate : lowCandidates) {
                if (lowTasks.size() >= LOW_COMPLETION_LIMIT) {
                    break;
                }
                CourseAnalyticsOverviewVO.LowCompletionTask item = new CourseAnalyticsOverviewVO.LowCompletionTask();
                item.setTaskId(String.valueOf(candidate.task().getTaskId()));
                item.setTitle(candidate.task().getTitle());
                item.setRequiredCompletion(candidate.ratio());
                lowTasks.add(item);
            }

            CourseAnalyticsOverviewVO vo = new CourseAnalyticsOverviewVO();
            vo.setMeta(meta(asOfText));
            vo.setCourseId(String.valueOf(courseId));
            vo.setCourseName(course.getName());
            vo.setClassName(course.getClassName());
            vo.setCourseStatus(course.getStatus());
            vo.setActiveStudentCount(activeStudentCount);
            vo.setPublishedTaskCount(tasks.size());
            vo.setRequiredTaskCount(requiredTaskCount);
            vo.setOptionalTaskCount(optionalTaskCount);
            vo.setRequiredCompletion(required.completionRatio());
            vo.setDeadlines(required.deadlines());
            vo.setStatusDistribution(required.statusDistribution());
            vo.setLowCompletionTasks(lowTasks);
            return vo;
        });
    }

    @Override
    public CourseAnalyticsTaskPageVO pageTasks(LoginUser actor,
                                               Long courseId,
                                               AnalyticsTaskPageQueryBO query,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        String requirementFilter = normalizeRequirement(query.getRequirement());
        String keywordPattern = CourseRules.escapeLikePattern(query.getKeyword());
        int pageNo = query.getPageNo() == null ? 1 : query.getPageNo();
        int pageSize = query.getPageSize() == null ? 10 : query.getPageSize();
        if (pageNo < 1 || pageSize < 1 || pageSize > 100) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "分页参数不正确");
        }

        return read(actor, courseId, ACTION_TASKS, meta, requestPath, (course, asOf, asOfText) -> {
            List<AnalyticsTaskRow> allTasks = safeList(analyticsMapper.selectPublishedTasks(courseId, null, null));
            List<AnalyticsTaskRow> filteredTasks = safeList(
                    analyticsMapper.selectPublishedTasks(courseId, requirementFilter, keywordPattern));
            List<AnalyticsPairRow> pairs = safeList(analyticsMapper.selectCurrentPairs(courseId, null));
            long activeStudentCount = analyticsMapper.countCurrentStudents(courseId, null);
            Map<Long, List<AnalyticsPairRow>> pairsByTask = groupPairsByTask(pairs);

            List<CourseAnalyticsTaskPageVO.Item> items = new ArrayList<>();
            long total = filteredTasks.size();
            long offset = (long) (pageNo - 1) * pageSize;
            if (offset < total) {
                int fromIndex = (int) offset;
                int toIndex = (int) Math.min(total, offset + pageSize);
                for (AnalyticsTaskRow task : filteredTasks.subList(fromIndex, toIndex)) {
                    List<AnalyticsPairRow> taskPairs = pairsByTask.getOrDefault(task.getTaskId(), List.of());
                    CourseAnalyticsTaskPageVO.Item item = new CourseAnalyticsTaskPageVO.Item();
                    item.setTaskId(String.valueOf(task.getTaskId()));
                    item.setTitle(task.getTitle());
                    item.setTaskType(task.getTaskType());
                    item.setRequirement(task.getRequirement());
                    item.setDueAt(AnalyticsCalculator.formatUtc(task.getDueAt()));
                    item.setPublishedAt(AnalyticsCalculator.formatUtc(task.getPublishedAt()));
                    if (CourseTaskRequirement.REQUIRED.name().equals(task.getRequirement())) {
                        AnalyticsCalculator.RequiredSummary summary = AnalyticsCalculator.summarizeRequired(taskPairs, asOf);
                        item.setRequiredCompletion(summary.completionRatio());
                        item.setDeadlines(summary.deadlines());
                    } else {
                        AnalyticsCalculator.OptionalSummary optional = AnalyticsCalculator.summarizeOptional(
                                taskPairs, activeStudentCount);
                        item.setOptionalParticipation(optional.participation());
                    }
                    item.setHistoricalExcludedCount(
                            AnalyticsCalculator.countScope(taskPairs, TaskAssignmentScope.HISTORICAL));
                    items.add(item);
                }
            }

            long requiredTaskCount = allTasks.stream()
                    .filter(task -> CourseTaskRequirement.REQUIRED.name().equals(task.getRequirement()))
                    .count();
            CourseAnalyticsTaskPageVO vo = new CourseAnalyticsTaskPageVO();
            vo.setMeta(meta(asOfText));
            vo.setTotal(total);
            vo.setPageNo(pageNo);
            vo.setPageSize(pageSize);
            vo.setActiveStudentCount(activeStudentCount);
            vo.setRequiredTaskCount(requiredTaskCount);
            vo.setOptionalTaskCount(allTasks.size() - requiredTaskCount);
            vo.setItems(items);
            return vo;
        });
    }

    @Override
    public CourseAnalyticsStudentPageVO pageStudents(LoginUser actor,
                                                     Long courseId,
                                                     AnalyticsStudentPageQueryBO query,
                                                     HttpRequestMeta meta,
                                                     String requestPath) {
        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        String scope = normalizeStudentScope(query.getScope());
        String keywordPattern = CourseRules.escapeLikePattern(query.getKeyword());
        int pageNo = query.getPageNo() == null ? 1 : query.getPageNo();
        int pageSize = query.getPageSize() == null ? 10 : query.getPageSize();
        if (pageNo < 1 || pageSize < 1 || pageSize > 100) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "分页参数不正确");
        }

        return read(actor, courseId, ACTION_STUDENTS, meta, requestPath, (course, asOf, asOfText) -> {
            long activeStudentCount = analyticsMapper.countCurrentStudents(courseId, null);
            long offset = (long) (pageNo - 1) * pageSize;
            CourseAnalyticsStudentPageVO vo = new CourseAnalyticsStudentPageVO();
            vo.setMeta(meta(asOfText));
            vo.setScope(scope);
            vo.setPageNo(pageNo);
            vo.setPageSize(pageSize);
            vo.setActiveStudentCount(activeStudentCount);

            if ("CURRENT".equals(scope)) {
                long total = analyticsMapper.countCurrentStudents(courseId, keywordPattern);
                vo.setTotal(total);
                if (total == 0L || offset >= total) {
                    return vo;
                }
                List<AnalyticsStudentRow> rows = safeList(analyticsMapper.selectCurrentStudents(
                        courseId, keywordPattern, offset, pageSize));
                Map<Long, List<AnalyticsPairRow>> pairsByStudent = groupPairsByStudent(
                        safeList(analyticsMapper.selectCurrentPairs(courseId, null)));
                List<CourseAnalyticsStudentPageVO.Item> items = new ArrayList<>(rows.size());
                for (AnalyticsStudentRow row : rows) {
                    List<AnalyticsPairRow> studentPairs = pairsByStudent.getOrDefault(row.getUserId(), List.of());
                    AnalyticsCalculator.RequiredSummary required = AnalyticsCalculator.summarizeRequired(studentPairs, asOf);
                    AnalyticsCalculator.OptionalSummary optional = AnalyticsCalculator.summarizeOptional(studentPairs, 0L);
                    CourseAnalyticsStudentPageVO.Item item = new CourseAnalyticsStudentPageVO.Item();
                    item.setUserId(String.valueOf(row.getUserId()));
                    item.setUsername(row.getUsername());
                    item.setRealName(row.getRealName());
                    item.setClassName(row.getClassName());
                    item.setMemberStatus(row.getMemberStatus());
                    item.setAccountStatus(row.getAccountStatus());
                    item.setIncludedInCurrentStats(true);
                    item.setRequiredCompletion(required.completionRatio());
                    item.setOverdueIncompleteCount(required.overdueIncompleteCount());
                    item.setOptionalAssignedCount(optional.assignedCount());
                    item.setOptionalCompletedCount(optional.completedCount());
                    item.setHistoricalAssignedCount(
                            AnalyticsCalculator.countScope(studentPairs, TaskAssignmentScope.HISTORICAL));
                    items.add(item);
                }
                vo.setItems(items);
            } else {
                long total = analyticsMapper.countHistoricalStudents(courseId, keywordPattern);
                vo.setTotal(total);
                if (total == 0L || offset >= total) {
                    return vo;
                }
                List<AnalyticsStudentRow> rows = safeList(analyticsMapper.selectHistoricalStudents(
                        courseId, keywordPattern, offset, pageSize));
                List<Long> userIds = rows.stream().map(AnalyticsStudentRow::getUserId).toList();
                Map<Long, AnalyticsRecordedCountRow> recordedByStudent = new HashMap<>();
                if (!userIds.isEmpty()) {
                    for (AnalyticsRecordedCountRow countRow : safeList(
                            analyticsMapper.selectRecordedCounts(courseId, userIds))) {
                        recordedByStudent.put(countRow.getStudentId(), countRow);
                    }
                }
                List<CourseAnalyticsStudentPageVO.Item> items = new ArrayList<>(rows.size());
                for (AnalyticsStudentRow row : rows) {
                    AnalyticsRecordedCountRow recorded = recordedByStudent.get(row.getUserId());
                    CourseAnalyticsStudentPageVO.Item item = new CourseAnalyticsStudentPageVO.Item();
                    item.setUserId(String.valueOf(row.getUserId()));
                    item.setUsername(row.getUsername());
                    item.setRealName(row.getRealName());
                    item.setClassName(row.getClassName());
                    item.setMemberStatus(row.getMemberStatus());
                    item.setAccountStatus(row.getAccountStatus());
                    item.setIncludedInCurrentStats(false);
                    item.setRecordedTaskCount(recorded == null || recorded.getRecordedTaskCount() == null
                            ? 0L : recorded.getRecordedTaskCount());
                    item.setRecordedCompletedCount(recorded == null || recorded.getRecordedCompletedCount() == null
                            ? 0L : recorded.getRecordedCompletedCount());
                    items.add(item);
                }
                vo.setItems(items);
            }
            return vo;
        });
    }

    @Override
    public CourseAnalyticsStudentDetailVO getStudentDetail(LoginUser actor,
                                                           Long courseId,
                                                           Long userId,
                                                           HttpRequestMeta meta,
                                                           String requestPath) {
        return read(actor, courseId, ACTION_STUDENT_DETAIL, meta, requestPath, (course, asOf, asOfText) -> {
            AnalyticsStudentRow target = analyticsMapper.selectStudentMember(courseId, userId);
            if (target == null || !CourseMemberRole.STUDENT.name().equals(target.getMemberRole())) {
                throw new CourseAccessDeniedInTxException(
                        actor != null ? actor.getUserId() : null,
                        actor != null ? actor.getSessionId() : null,
                        actor != null ? actor.getClientType() : null,
                        meta != null ? meta.clientIp() : null,
                        courseId,
                        course.getCourseNo(),
                        ACTION_STUDENT_DETAIL,
                        CourseAccessService.REASON_RESOURCE_MISMATCH,
                        requestPath,
                        "STUDENT_ANALYTICS"
                );
            }
            boolean current = Boolean.TRUE.equals(target.getCurrentEligible());
            CourseAnalyticsStudentDetailVO vo = new CourseAnalyticsStudentDetailVO();
            vo.setMeta(meta(asOfText));
            vo.setUserId(String.valueOf(target.getUserId()));
            vo.setUsername(target.getUsername());
            vo.setRealName(target.getRealName());
            vo.setClassName(target.getClassName());
            vo.setMemberStatus(target.getMemberStatus());
            vo.setAccountStatus(target.getAccountStatus());
            vo.setIncludedInCurrentStats(current);
            if (current) {
                List<AnalyticsPairRow> pairs = safeList(analyticsMapper.selectCurrentPairs(courseId, userId));
                AnalyticsCalculator.RequiredSummary required = AnalyticsCalculator.summarizeRequired(pairs, asOf);
                AnalyticsCalculator.OptionalSummary optional = AnalyticsCalculator.summarizeOptional(pairs, 0L);
                vo.setRequiredCompletion(required.completionRatio());
                vo.setDeadlines(required.deadlines());
                vo.setOptionalAssignedCount(optional.assignedCount());
                vo.setOptionalCompletedCount(optional.completedCount());
                vo.setHistoricalAssignedCount(
                        AnalyticsCalculator.countScope(pairs, TaskAssignmentScope.HISTORICAL));
                vo.setPendingRequiredTasks(AnalyticsCalculator.pendingRequiredTasks(pairs, asOf));
            } else {
                List<AnalyticsPairRow> recordedPairs = safeList(
                        analyticsMapper.selectRecordedPairsForStudent(courseId, userId));
                List<CourseAnalyticsStudentDetailVO.RecordedTask> recordedTasks = new ArrayList<>(recordedPairs.size());
                for (AnalyticsPairRow pair : recordedPairs) {
                    CourseAnalyticsStudentDetailVO.RecordedTask item = new CourseAnalyticsStudentDetailVO.RecordedTask();
                    item.setTaskId(String.valueOf(pair.getTaskId()));
                    item.setTitle(pair.getTitle());
                    item.setTaskType(pair.getTaskType());
                    item.setRequirement(pair.getRequirement());
                    item.setAssignmentScope(AnalyticsCalculator.scopeOf(pair).name());
                    item.setDueAt(AnalyticsCalculator.formatUtc(pair.getDueAt()));
                    item.setCompleted(AnalyticsCalculator.isCompleted(pair));
                    item.setCompletedAt(AnalyticsCalculator.formatUtc(pair.getCompletedAt()));
                    recordedTasks.add(item);
                }
                vo.setRecordedTasks(recordedTasks);
            }
            return vo;
        });
    }

    @Override
    public CourseAnalyticsKnowledgeListVO listKnowledgePoints(LoginUser actor,
                                                              Long courseId,
                                                              HttpRequestMeta meta,
                                                              String requestPath) {
        return read(actor, courseId, ACTION_KNOWLEDGE, meta, requestPath, (course, asOf, asOfText) -> {
            List<KnowledgePoint> points = safeList(knowledgePointMapper.selectActiveByCourseId(courseId));
            List<AnalyticsTaskRow> tasks = safeList(analyticsMapper.selectPublishedTasks(courseId, null, null));
            List<AnalyticsPairRow> pairs = safeList(analyticsMapper.selectCurrentPairs(courseId, null));
            List<Long> taskIds = tasks.stream().map(AnalyticsTaskRow::getTaskId).toList();
            List<CourseTaskKnowledgePoint> links = taskIds.isEmpty()
                    ? List.of()
                    : safeList(taskKnowledgePointMapper.selectByTaskIds(courseId, taskIds));
            List<CourseAnalyticsKnowledgeListVO.Item> items = AnalyticsCalculator.buildKnowledgeItems(
                    points, links, tasks, pairs);

            CourseAnalyticsKnowledgeListVO vo = new CourseAnalyticsKnowledgeListVO();
            vo.setMeta(meta(asOfText));
            vo.setCourseId(String.valueOf(courseId));
            vo.setActiveStudentCount(analyticsMapper.countCurrentStudents(courseId, null));
            vo.setItems(items);
            return vo;
        });
    }

    private <T> T read(LoginUser actor,
                       Long courseId,
                       String action,
                       HttpRequestMeta meta,
                       String requestPath,
                       AnalyticsRead<T> work) {
        courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, action),
                meta,
                requestPath
        );
        LocalDateTime asOf = nowUtcMicros();
        String asOfText = AnalyticsCalculator.formatUtc(asOf);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        try {
            return tx.execute(status -> {
                Course course = requireLiveCourse(courseMapper.selectActiveById(courseId));
                return work.load(course, asOf, asOfText);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[course-analytics][db error courseId={} action={} err={}]",
                    courseId, action, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private Course requireLiveCourse(Course course) {
        if (course == null) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (CourseStatus.PREPARING.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }
        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_ANALYTICS_BATCH_UNAVAILABLE);
        }
        if (!CourseStatus.ONGOING.name().equals(course.getStatus())) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        return course;
    }

    private static String normalizeRequirement(String raw) {
        String trimmed = CourseRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (CourseTaskRequirement.REQUIRED.name().equals(upper)
                || CourseTaskRequirement.OPTIONAL.name().equals(upper)) {
            return upper;
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "任务要求筛选仅支持 REQUIRED 或 OPTIONAL");
    }

    private static String normalizeStudentScope(String raw) {
        String trimmed = CourseRules.trimToNull(raw);
        if (trimmed == null) {
            return "CURRENT";
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if ("CURRENT".equals(upper) || "HISTORICAL".equals(upper)) {
            return upper;
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学生范围筛选仅支持 CURRENT 或 HISTORICAL");
    }

    private static Map<Long, List<AnalyticsPairRow>> groupPairsByTask(List<AnalyticsPairRow> pairs) {
        Map<Long, List<AnalyticsPairRow>> grouped = new HashMap<>();
        for (AnalyticsPairRow pair : pairs) {
            grouped.computeIfAbsent(pair.getTaskId(), k -> new ArrayList<>()).add(pair);
        }
        return grouped;
    }

    private static Map<Long, List<AnalyticsPairRow>> groupPairsByStudent(List<AnalyticsPairRow> pairs) {
        Map<Long, List<AnalyticsPairRow>> grouped = new HashMap<>();
        for (AnalyticsPairRow pair : pairs) {
            grouped.computeIfAbsent(pair.getStudentId(), k -> new ArrayList<>()).add(pair);
        }
        return grouped;
    }

    private static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static AnalyticsMetaVO meta(String asOfText) {
        return AnalyticsMetaVO.live(asOfText, AnalyticsRules.METRIC_VERSION);
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    private record LowCompletionCandidate(AnalyticsTaskRow task, AnalyticsRatioVO ratio) {
    }

    @FunctionalInterface
    private interface AnalyticsRead<T> {
        T load(Course course, LocalDateTime asOf, String asOfText);
    }
}
