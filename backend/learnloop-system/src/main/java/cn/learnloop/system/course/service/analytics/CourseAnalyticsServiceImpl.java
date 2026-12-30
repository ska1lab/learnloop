package cn.learnloop.system.course.service.analytics;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.analytics.AnalyticsDataset;
import cn.learnloop.system.course.domain.analytics.AnalyticsMetaVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsRecordedCountRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsSnapshotSummary;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTrendVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsAttentionVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshot;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshotListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentDetailVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentPageVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsTaskPageVO;
import cn.learnloop.system.agent.mapper.StudyPlanShareMapper;
import cn.learnloop.system.agent.plan.PlanShareProgress;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTaskRequirement;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.mapper.CourseAnalyticsSnapshotMapper;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 教师端课程学情统计服务（M2.4 T10/T11）。
 * <p>所有读取在授权后的只读、可重复读事务内完成，使用 {@link AnalyticsDataset}：
 * ONGOING 默认 LIVE、显式 snapshotId 读本课历史批次；ARCHIVED 默认最新快照、可指定旧批次；
 * 快照不存在返回 {@code 200601}，跨课快照按资源不匹配 {@code 403} 审计，每次读取都先做当前资格校验。</p>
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
    private static final String ACTION_SNAPSHOTS = "VIEW_COURSE_ANALYTICS_SNAPSHOTS";
    private static final String ACTION_TREND = "VIEW_COURSE_ANALYTICS_TREND";
    private static final String ACTION_ATTENTION = "VIEW_COURSE_ANALYTICS_ATTENTION";
    private static final String RESOURCE_SNAPSHOT = AnalyticsDatasetResolver.RESOURCE_SNAPSHOT;
    private static final String RESOURCE_STUDENT = "STUDENT_ANALYTICS";

    private final CourseAnalyticsSnapshotMapper snapshotMapper;
    private final CourseMapper courseMapper;
    private final AnalyticsDatasetResolver datasetResolver;
    private final CourseAccessService courseAccessService;
    private final StudyPlanShareMapper shareMapper;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public CourseAnalyticsOverviewVO getOverview(LoginUser actor,
                                                 Long courseId,
                                                 Long snapshotId,
                                                 HttpRequestMeta meta,
                                                 String requestPath) {
        return read(actor, courseId, snapshotId, ACTION_OVERVIEW, RESOURCE_SNAPSHOT, meta, requestPath,
                (course, dataset) -> {
                    AnalyticsSnapshotSummary summary = dataset.getSummary();
                    CourseAnalyticsOverviewVO vo = new CourseAnalyticsOverviewVO();
                    vo.setMeta(dataset.meta());
                    vo.setCourseId(String.valueOf(courseId));
                    vo.setCourseName(summary.getCourseName());
                    vo.setClassName(summary.getClassName());
                    vo.setCourseStatus(summary.getCourseStatus());
                    vo.setActiveStudentCount(summary.getActiveStudentCount());
                    vo.setPublishedTaskCount(summary.getPublishedTaskCount());
                    vo.setRequiredTaskCount(summary.getRequiredTaskCount());
                    vo.setOptionalTaskCount(summary.getOptionalTaskCount());
                    vo.setRequiredCompletion(summary.getRequiredCompletion());
                    vo.setDeadlines(summary.getDeadlines());
                    vo.setStatusDistribution(summary.getStatusDistribution());
                    vo.setLowCompletionTasks(summary.getLowCompletionTasks() == null
                            ? new ArrayList<>() : new ArrayList<>(summary.getLowCompletionTasks()));
                    return vo;
                });
    }

    @Override
    public CourseAnalyticsTaskPageVO pageTasks(LoginUser actor,
                                               Long courseId,
                                               Long snapshotId,
                                               AnalyticsTaskPageQueryBO query,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        String requirementFilter = normalizeRequirement(query.getRequirement());
        String keyword = CourseRules.trimToNull(query.getKeyword());
        int pageNo = query.getPageNo() == null ? 1 : query.getPageNo();
        int pageSize = query.getPageSize() == null ? 10 : query.getPageSize();
        if (pageNo < 1 || pageSize < 1 || pageSize > 100) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "分页参数不正确");
        }

        return read(actor, courseId, snapshotId, ACTION_TASKS, RESOURCE_SNAPSHOT, meta, requestPath,
                (course, dataset) -> {
                    List<AnalyticsTaskRow> allTasks = dataset.getTasks();
                    List<AnalyticsTaskRow> filteredTasks = new ArrayList<>();
                    for (AnalyticsTaskRow task : allTasks) {
                        if (requirementFilter != null && !requirementFilter.equals(task.getRequirement())) {
                            continue;
                        }
                        if (keyword != null && !containsIgnoreCase(task.getTitle(), keyword)) {
                            continue;
                        }
                        filteredTasks.add(task);
                    }
                    Map<Long, List<AnalyticsPairRow>> pairsByTask = groupPairsByTask(dataset.getCurrentPairs());
                    long activeStudentCount = dataset.getSummary().getActiveStudentCount();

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
                                AnalyticsCalculator.RequiredSummary summary = AnalyticsCalculator.summarizeRequired(
                                        taskPairs, dataset.getAsOf());
                                item.setRequiredCompletion(summary.completionRatio());
                                item.setDeadlines(summary.deadlines());
                            } else {
                                AnalyticsCalculator.OptionalSummary optional = AnalyticsCalculator.summarizeOptional(
                                        taskPairs, activeStudentCount);
                                item.setOptionalParticipation(optional.participation());
                            }
                            items.add(item);
                        }
                    }

                    long requiredTaskCount = allTasks.stream()
                            .filter(task -> CourseTaskRequirement.REQUIRED.name().equals(task.getRequirement()))
                            .count();
                    CourseAnalyticsTaskPageVO vo = new CourseAnalyticsTaskPageVO();
                    vo.setMeta(dataset.meta());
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
                                                     Long snapshotId,
                                                     AnalyticsStudentPageQueryBO query,
                                                     HttpRequestMeta meta,
                                                     String requestPath) {
        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        String scope = normalizeStudentScope(query.getScope());
        String keyword = CourseRules.trimToNull(query.getKeyword());
        int pageNo = query.getPageNo() == null ? 1 : query.getPageNo();
        int pageSize = query.getPageSize() == null ? 10 : query.getPageSize();
        if (pageNo < 1 || pageSize < 1 || pageSize > 100) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "分页参数不正确");
        }

        return read(actor, courseId, snapshotId, ACTION_STUDENTS, RESOURCE_SNAPSHOT, meta, requestPath,
                (course, dataset) -> {
                    long activeStudentCount = dataset.getSummary().getActiveStudentCount();
                    long offset = (long) (pageNo - 1) * pageSize;
                    CourseAnalyticsStudentPageVO vo = new CourseAnalyticsStudentPageVO();
                    vo.setMeta(dataset.meta());
                    vo.setScope(scope);
                    vo.setPageNo(pageNo);
                    vo.setPageSize(pageSize);
                    vo.setActiveStudentCount(activeStudentCount);

                    if ("CURRENT".equals(scope)) {
                        List<AnalyticsStudentRow> filtered = filterStudents(dataset.getCurrentStudents(), keyword);
                        long total = filtered.size();
                        vo.setTotal(total);
                        if (total == 0L || offset >= total) {
                            return vo;
                        }
                        List<AnalyticsStudentRow> rows = pageOf(filtered, offset, pageSize);
                        Map<Long, List<AnalyticsPairRow>> pairsByStudent = groupPairsByStudent(dataset.getCurrentPairs());
                        Map<Long, PlanShareProgress> sharedProgress = "LIVE".equals(dataset.meta().getSource())
                                ? sharedProgress(courseId) : Map.of();
                        List<CourseAnalyticsStudentPageVO.Item> items = new ArrayList<>(rows.size());
                        for (AnalyticsStudentRow row : rows) {
                            List<AnalyticsPairRow> studentPairs =
                                    pairsByStudent.getOrDefault(row.getUserId(), List.of());
                            AnalyticsCalculator.RequiredSummary required = AnalyticsCalculator.summarizeRequired(
                                    studentPairs, dataset.getAsOf());
                            AnalyticsCalculator.OptionalSummary optional = AnalyticsCalculator.summarizeOptional(
                                    studentPairs, 0L);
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
                            PlanShareProgress progress = sharedProgress.get(row.getUserId());
                            if (progress != null) {
                                CourseAnalyticsStudentPageVO.PlanProgress planProgress =
                                        new CourseAnalyticsStudentPageVO.PlanProgress();
                                planProgress.setCompletedCount(progress.completedCount());
                                planProgress.setTotalCount(progress.totalCount());
                                planProgress.setPercent(progress.totalCount() == 0 ? null
                                        : (int) Math.round(progress.completedCount() * 100.0 / progress.totalCount()));
                                item.setPlanProgress(planProgress);
                            }
                            items.add(item);
                        }
                        vo.setItems(items);
                    } else {
                        List<AnalyticsStudentRow> filtered = filterStudents(dataset.getHistoricalStudents(), keyword);
                        long total = filtered.size();
                        vo.setTotal(total);
                        if (total == 0L || offset >= total) {
                            return vo;
                        }
                        List<AnalyticsStudentRow> rows = pageOf(filtered, offset, pageSize);
                        Map<Long, AnalyticsRecordedCountRow> recordedByStudent = new HashMap<>();
                        for (AnalyticsRecordedCountRow countRow : dataset.getRecordedCounts()) {
                            recordedByStudent.put(countRow.getStudentId(), countRow);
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
                                                           Long snapshotId,
                                                           HttpRequestMeta meta,
                                                           String requestPath) {
        return read(actor, courseId, snapshotId, ACTION_STUDENT_DETAIL, RESOURCE_STUDENT, meta, requestPath,
                (course, dataset) -> {
                    AnalyticsStudentRow target = findStudent(dataset, userId);
                    if (target == null || !CourseMemberRole.STUDENT.name().equals(target.getMemberRole())) {
                        throw datasetResolver.accessDenied(actor, course, ACTION_STUDENT_DETAIL,
                                RESOURCE_STUDENT, meta, requestPath);
                    }
                    boolean current = Boolean.TRUE.equals(target.getCurrentEligible());
                    CourseAnalyticsStudentDetailVO vo = new CourseAnalyticsStudentDetailVO();
                    vo.setMeta(dataset.meta());
                    vo.setUserId(String.valueOf(target.getUserId()));
                    vo.setUsername(target.getUsername());
                    vo.setRealName(target.getRealName());
                    vo.setClassName(target.getClassName());
                    vo.setMemberStatus(target.getMemberStatus());
                    vo.setAccountStatus(target.getAccountStatus());
                    vo.setIncludedInCurrentStats(current);
                    if (current) {
                        List<AnalyticsPairRow> pairs = dataset.getCurrentPairs().stream()
                                .filter(pair -> target.getUserId().equals(pair.getStudentId()))
                                .toList();
                        AnalyticsCalculator.RequiredSummary required = AnalyticsCalculator.summarizeRequired(
                                pairs, dataset.getAsOf());
                        AnalyticsCalculator.OptionalSummary optional = AnalyticsCalculator.summarizeOptional(pairs, 0L);
                        vo.setRequiredCompletion(required.completionRatio());
                        vo.setDeadlines(required.deadlines());
                        vo.setOptionalAssignedCount(optional.assignedCount());
                        vo.setOptionalCompletedCount(optional.completedCount());
                        vo.setHistoricalAssignedCount(
                                AnalyticsCalculator.countScope(pairs, TaskAssignmentScope.HISTORICAL));
                        vo.setPendingRequiredTasks(
                                AnalyticsCalculator.pendingRequiredTasks(pairs, dataset.getAsOf()));
                    } else {
                        List<AnalyticsPairRow> recordedPairs = new ArrayList<>(dataset.getRecordedPairs().stream()
                                .filter(pair -> target.getUserId().equals(pair.getStudentId()))
                                .toList());
                        recordedPairs.sort(Comparator
                                .comparing(AnalyticsPairRow::getPublishedAt,
                                        Comparator.nullsLast(Comparator.reverseOrder()))
                                .thenComparing(AnalyticsPairRow::getTaskId, Comparator.reverseOrder()));
                        List<CourseAnalyticsStudentDetailVO.RecordedTask> recordedTasks =
                                new ArrayList<>(recordedPairs.size());
                        for (AnalyticsPairRow pair : recordedPairs) {
                            CourseAnalyticsStudentDetailVO.RecordedTask item =
                                    new CourseAnalyticsStudentDetailVO.RecordedTask();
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
                                                              Long snapshotId,
                                                              HttpRequestMeta meta,
                                                              String requestPath) {
        return read(actor, courseId, snapshotId, ACTION_KNOWLEDGE, RESOURCE_SNAPSHOT, meta, requestPath,
                (course, dataset) -> {
                    CourseAnalyticsKnowledgeListVO vo = new CourseAnalyticsKnowledgeListVO();
                    vo.setMeta(dataset.meta());
                    vo.setCourseId(String.valueOf(courseId));
                    vo.setActiveStudentCount(dataset.getSummary().getActiveStudentCount());
                    vo.setItems(new ArrayList<>(dataset.getKnowledgeItems()));
                    return vo;
                });
    }

    @Override
    public CourseAnalyticsSnapshotListVO listSnapshots(LoginUser actor,
                                                       Long courseId,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, ACTION_SNAPSHOTS),
                meta,
                requestPath
        );
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        try {
            return tx.execute(status -> {
                Course course = datasetResolver.requireReadableCourse(courseMapper.selectActiveById(courseId));
                List<CourseAnalyticsSnapshot> snapshots = snapshotMapper.selectByCourseId(courseId);
                CourseAnalyticsSnapshotListVO vo = new CourseAnalyticsSnapshotListVO();
                vo.setCourseId(String.valueOf(courseId));
                vo.setDefaultSnapshotId(CourseStatus.ARCHIVED.name().equals(course.getStatus())
                        && !snapshots.isEmpty() ? String.valueOf(snapshots.get(0).getId()) : null);
                List<CourseAnalyticsSnapshotListVO.Item> items = new ArrayList<>();
                for (CourseAnalyticsSnapshot snapshot : snapshots) {
                    CourseAnalyticsSnapshotListVO.Item item = new CourseAnalyticsSnapshotListVO.Item();
                    item.setId(String.valueOf(snapshot.getId()));
                    item.setSequenceNo(snapshot.getSequenceNo());
                    item.setSource(snapshot.getSource());
                    item.setArchivedAt(AnalyticsCalculator.formatUtc(snapshot.getArchivedAt()));
                    item.setCapturedAt(AnalyticsCalculator.formatUtc(snapshot.getCapturedAt()));
                    item.setActorUserId(snapshot.getActorUserId() == null
                            ? null : String.valueOf(snapshot.getActorUserId()));
                    item.setMetricVersion(snapshot.getMetricVersion());
                    item.setDefaultSnapshot(String.valueOf(snapshot.getId()).equals(vo.getDefaultSnapshotId()));
                    items.add(item);
                }
                vo.setItems(items);
                return vo;
            });
        } catch (ServiceException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.error("[course-analytics][query error courseId={} action={} err={}]",
                    courseId, ACTION_SNAPSHOTS, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public AnalyticsTrendVO getTrend(LoginUser actor,
                                     Long courseId,
                                     Long snapshotId,
                                     String range,
                                     String from,
                                     String to,
                                     HttpRequestMeta meta,
                                     String requestPath) {
        return read(actor, courseId, snapshotId, ACTION_TREND, RESOURCE_SNAPSHOT, meta, requestPath,
                (course, dataset) -> {
                    AnalyticsTrendRules.ResolvedRange resolved =
                            AnalyticsTrendRules.resolveRange(range, from, to, dataset.getAsOf());
                    List<AnalyticsTrendVO.DayItem> days = AnalyticsTrendRules.buildDays(
                            dataset.getCurrentPairs(), resolved);
                    AnalyticsTrendVO vo = new AnalyticsTrendVO();
                    vo.setMeta(dataset.meta());
                    vo.setCourseId(String.valueOf(courseId));
                    vo.setMode(resolved.mode());
                    vo.setPresetDays(resolved.presetDays());
                    vo.setFrom(resolved.from().toString());
                    vo.setTo(resolved.to().toString());
                    vo.setItems(new ArrayList<>(days));
                    vo.setTotalCompletedCount(AnalyticsTrendRules.totalCompleted(days));
                    return vo;
                });
    }

    @Override
    public CourseAnalyticsAttentionVO getAttention(LoginUser actor,
                                                   Long courseId,
                                                   Long snapshotId,
                                                   HttpRequestMeta meta,
                                                   String requestPath) {
        return read(actor, courseId, snapshotId, ACTION_ATTENTION, RESOURCE_SNAPSHOT, meta, requestPath,
                (course, dataset) -> {
                    CourseAnalyticsAttentionVO vo = new CourseAnalyticsAttentionVO();
                    vo.setMeta(dataset.meta());
                    vo.setCourseId(String.valueOf(courseId));
                    vo.setRuleVersion(CourseAnalyticsAttentionVO.RULE_VERSION);
                    vo.setActiveStudentCount(dataset.getSummary().getActiveStudentCount());
                    vo.setItems(new ArrayList<>(AnalyticsAttentionRules.evaluate(
                            dataset.getCurrentStudents(), dataset.getCurrentPairs(), dataset.getAsOf())));
                    return vo;
                });
    }

    private <T> T read(LoginUser actor,
                       Long courseId,
                       Long snapshotId,
                       String action,
                       String resourceType,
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
        LocalDateTime now = nowUtcMicros();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        try {
            return tx.execute(status -> {
                Course course = datasetResolver.requireReadableCourse(courseMapper.selectActiveById(courseId));
                AnalyticsDataset dataset = datasetResolver.resolveDataset(
                        course, snapshotId, now, actor, action, resourceType, meta, requestPath);
                return work.load(course, dataset);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.error("[course-analytics][query error courseId={} action={} err={}]",
                    courseId, action, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private static AnalyticsStudentRow findStudent(AnalyticsDataset dataset, Long userId) {
        for (AnalyticsStudentRow row : dataset.getCurrentStudents()) {
            if (userId.equals(row.getUserId())) {
                return row;
            }
        }
        for (AnalyticsStudentRow row : dataset.getHistoricalStudents()) {
            if (userId.equals(row.getUserId())) {
                return row;
            }
        }
        return null;
    }

    private static List<AnalyticsStudentRow> filterStudents(List<AnalyticsStudentRow> rows, String keyword) {
        if (keyword == null) {
            return rows;
        }
        List<AnalyticsStudentRow> filtered = new ArrayList<>();
        for (AnalyticsStudentRow row : rows) {
            if (containsIgnoreCase(row.getUsername(), keyword) || containsIgnoreCase(row.getRealName(), keyword)) {
                filtered.add(row);
            }
        }
        return filtered;
    }

    private static boolean containsIgnoreCase(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT));
    }

    private static <T> List<T> pageOf(List<T> list, long offset, int pageSize) {
        int from = (int) offset;
        int to = (int) Math.min(list.size(), offset + pageSize);
        return list.subList(from, to);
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

    private Map<Long, PlanShareProgress> sharedProgress(Long courseId) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Shanghai")));
        List<PlanShareProgress> rows = shareMapper.selectEffectiveForCourse(courseId, today);
        Map<Long, PlanShareProgress> result = new HashMap<>();
        if (rows != null) {
            for (PlanShareProgress row : rows) {
                result.put(row.studentId(), row);
            }
        }
        return result;
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    @FunctionalInterface
    private interface AnalyticsRead<T> {
        T load(Course course, AnalyticsDataset dataset);
    }
}
