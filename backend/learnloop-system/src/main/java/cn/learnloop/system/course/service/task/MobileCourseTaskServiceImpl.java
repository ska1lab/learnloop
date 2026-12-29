package cn.learnloop.system.course.service.task;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseTask;
import cn.learnloop.system.course.domain.entity.CourseTaskAssignment;
import cn.learnloop.system.course.domain.entity.CourseTaskKnowledgePoint;
import cn.learnloop.system.course.domain.entity.CourseTaskEvaluation;
import cn.learnloop.system.course.domain.entity.CourseTaskProgress;
import cn.learnloop.system.course.domain.entity.CourseTaskProgressEvent;
import cn.learnloop.system.course.domain.entity.CourseTaskSubmission;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTaskStatus;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.domain.enums.TaskCompletionMode;
import cn.learnloop.system.course.domain.task.MobileTaskCompletionBO;
import cn.learnloop.system.course.domain.task.MobileTaskDetailVO;
import cn.learnloop.system.course.domain.task.MobileTaskEvaluationVO;
import cn.learnloop.system.course.domain.task.MobileTaskKnowledgeRefVO;
import cn.learnloop.system.course.domain.task.MobileTaskListCountsVO;
import cn.learnloop.system.course.domain.task.MobileTaskListVO;
import cn.learnloop.system.course.domain.task.MobileTaskProgressEventListVO;
import cn.learnloop.system.course.domain.task.MobileTaskProgressEventVO;
import cn.learnloop.system.course.domain.task.MobileTaskProgressVO;
import cn.learnloop.system.course.domain.task.MobileTaskRow;
import cn.learnloop.system.course.domain.task.MobileTaskSubmissionBO;
import cn.learnloop.system.course.domain.task.MobileTaskSubmissionResultVO;
import cn.learnloop.system.course.domain.task.MobileTaskSubmissionVO;
import cn.learnloop.system.course.domain.task.MobileTaskSummaryVO;
import cn.learnloop.system.course.domain.task.MobileTaskTodoVO;
import cn.learnloop.system.course.domain.task.MobileTaskViewVO;
import cn.learnloop.system.course.mapper.CourseTaskAssignmentMapper;
import cn.learnloop.system.course.mapper.CourseTaskEvaluationMapper;
import cn.learnloop.system.course.mapper.CourseTaskKnowledgePointMapper;
import cn.learnloop.system.course.mapper.CourseTaskMapper;
import cn.learnloop.system.course.mapper.CourseTaskProgressEventMapper;
import cn.learnloop.system.course.mapper.CourseTaskProgressMapper;
import cn.learnloop.system.course.mapper.CourseTaskSubmissionMapper;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.mapper.MobileCourseTaskMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.knowledge.KnowledgePointTreeRules;
import cn.learnloop.system.course.service.task.StudentTaskRules.CompletionAction;
import cn.learnloop.system.course.service.task.StudentTaskRules.CompletionDecision;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Mobile H5 学生端个人任务执行、进度与待办服务实现（Issue #78）。
 * <p>双重权限：Controller {@code @PreAuthorize} + 服务层直查真实课程成员关系与课程状态（fail-closed）。
 * 写操作统一在 {@link CourseAccessService#lockAndRequireAccessInTx} 锁序（{@code sys_user -> course -> course_member -> sys_session}）
 * 内再按 {@code course_task -> course_task_assignment -> course_task_progress} 加锁，课程行锁保证与归档、撤回、移除/退课、
 * 补分配及彼此之间严格串行；锁后读取全部显式刷新 MyBatis 缓存。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MobileCourseTaskServiceImpl implements IMobileCourseTaskService {

    private static final String EVENT_COMPLETED = "COMPLETED";
    private static final String EVENT_REVOKED = "REVOKED";
    private static final String RESOURCE_TYPE_TASK = "COURSE_TASK";

    private final CourseTaskMapper taskMapper;
    private final CourseTaskAssignmentMapper assignmentMapper;
    private final CourseTaskProgressMapper progressMapper;
    private final CourseTaskProgressEventMapper progressEventMapper;
    private final CourseTaskSubmissionMapper submissionMapper;
    private final CourseTaskEvaluationMapper evaluationMapper;
    private final CourseTaskKnowledgePointMapper taskKpMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final MobileCourseTaskMapper mobileCourseTaskMapper;
    private final CourseAccessService courseAccessService;
    private final SysUserMapper sysUserMapper;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public MobileTaskTodoVO getTodo(LoginUser actor, HttpRequestMeta meta, String requestPath) {
        requireEnabledStudent(actor, "VIEW_TASK_TODO", meta, requestPath);
        Long studentId = actor.getUserId();
        try {
            long ongoingCourseCount = mobileCourseTaskMapper.countOngoingCourses(studentId);
            List<MobileTaskRow> rows = mobileCourseTaskMapper.selectTodoRows(studentId);
            LocalDateTime nowUtc = nowUtcMicros();

            List<MobileTaskRow> requiredRows = new ArrayList<>();
            List<MobileTaskRow> optionalRows = new ArrayList<>();
            if (rows != null) {
                for (MobileTaskRow row : rows) {
                    if (MobileTaskSummaryAssembler.isCompleted(row)) {
                        continue;
                    }
                    TaskAssignmentScope scope = MobileTaskSummaryAssembler.resolveScope(row);
                    if (scope == TaskAssignmentScope.REQUIRED) {
                        requiredRows.add(row);
                    } else if (scope == TaskAssignmentScope.OPTIONAL) {
                        optionalRows.add(row);
                    }
                    // HISTORICAL 补学任务不计入待办
                }
            }

            requiredRows.sort((a, b) -> StudentTaskRules.todoRequiredComparator()
                    .compare(MobileTaskSummaryAssembler.toOrderItem(a, nowUtc), MobileTaskSummaryAssembler.toOrderItem(b, nowUtc)));
            optionalRows.sort((a, b) -> StudentTaskRules.todoOptionalComparator()
                    .compare(MobileTaskSummaryAssembler.toOrderItem(a, nowUtc), MobileTaskSummaryAssembler.toOrderItem(b, nowUtc)));

            List<MobileTaskSummaryVO> requiredTasks = new ArrayList<>(requiredRows.size());
            int overdueRequiredCount = 0;
            for (MobileTaskRow row : requiredRows) {
                MobileTaskSummaryVO summary = MobileTaskSummaryAssembler.toSummary(row, nowUtc);
                if (summary.isOverdue()) {
                    overdueRequiredCount++;
                }
                requiredTasks.add(summary);
            }
            List<MobileTaskSummaryVO> optionalTasks = new ArrayList<>(optionalRows.size());
            for (MobileTaskRow row : optionalRows) {
                optionalTasks.add(MobileTaskSummaryAssembler.toSummary(row, nowUtc));
            }

            MobileTaskTodoVO vo = new MobileTaskTodoVO();
            vo.setOngoingCourseCount(ongoingCourseCount);
            vo.setPendingCount(requiredTasks.size() + optionalTasks.size());
            vo.setOverdueRequiredCount(overdueRequiredCount);
            vo.setRequiredTasks(requiredTasks);
            vo.setOptionalTasks(optionalTasks);
            return vo;
        } catch (DataAccessException ex) {
            log.error("[mobile-task][db error loading todo err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public MobileTaskListVO listCourseTasks(LoginUser actor,
                                            Long courseId,
                                            String scope,
                                            String completion,
                                            String due,
                                            HttpRequestMeta meta,
                                            String requestPath) {
        String scopeFilter = normalizeScopeFilter(scope);
        String completionFilter = normalizeCompletionFilter(completion);
        String dueFilter = normalizeDueFilter(due);

        try {
            CourseAccessContext ctx = requireStudentVisibleCourse(actor, courseId, "LIST_MY_TASKS", meta, requestPath);
            List<MobileTaskRow> rows = mobileCourseTaskMapper.selectStudentCourseTaskRows(courseId, actor.getUserId());
            LocalDateTime nowUtc = nowUtcMicros();

            MobileTaskListCountsVO counts = new MobileTaskListCountsVO();
            List<MobileTaskRow> filtered = new ArrayList<>();
            if (rows != null) {
                for (MobileTaskRow row : rows) {
                    TaskAssignmentScope rowScope = MobileTaskSummaryAssembler.resolveScope(row);
                    boolean completed = MobileTaskSummaryAssembler.isCompleted(row);
                    boolean overdue = MobileTaskSummaryAssembler.isOverdue(row, nowUtc);
                    accumulateCounts(counts, rowScope, completed);

                    if (scopeFilter != null && !scopeFilter.equals(rowScope.name())) {
                        continue;
                    }
                    if (completionFilter != null) {
                        boolean wantCompleted = "COMPLETED".equals(completionFilter);
                        if (completed != wantCompleted) {
                            continue;
                        }
                    }
                    if (dueFilter != null) {
                        boolean hasDue = row.getDueAt() != null;
                        if ("OVERDUE".equals(dueFilter) && !overdue) {
                            continue;
                        }
                        if ("WITH_DUE".equals(dueFilter) && !hasDue) {
                            continue;
                        }
                        if ("NO_DUE".equals(dueFilter) && hasDue) {
                            continue;
                        }
                    }
                    filtered.add(row);
                }
            }
            filtered.sort((a, b) -> StudentTaskRules.courseListComparator()
                    .compare(MobileTaskSummaryAssembler.toOrderItem(a, nowUtc), MobileTaskSummaryAssembler.toOrderItem(b, nowUtc)));

            List<MobileTaskSummaryVO> items = new ArrayList<>(filtered.size());
            for (MobileTaskRow row : filtered) {
                items.add(MobileTaskSummaryAssembler.toSummary(row, nowUtc));
            }

            String status = ctx.course().getStatus();
            MobileTaskListVO vo = new MobileTaskListVO();
            vo.setCourseId(String.valueOf(courseId));
            vo.setCourseStatus(status);
            vo.setReadOnly(CourseStatus.ARCHIVED.name().equals(status));
            vo.setCounts(counts);
            vo.setItems(items);
            return vo;
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-task][db error listing course tasks courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public MobileTaskDetailVO getTaskDetail(LoginUser actor,
                                            Long courseId,
                                            Long taskId,
                                            HttpRequestMeta meta,
                                            String requestPath) {
        try {
            requireStudentVisibleCourse(actor, courseId, "QUERY_MY_TASK", meta, requestPath);
            requireVisibleTaskForRead(actor, courseId, taskId, "QUERY_MY_TASK", meta, requestPath);
            Long studentId = actor.getUserId();
            MobileTaskRow row = mobileCourseTaskMapper.selectStudentCourseTaskRow(courseId, taskId, studentId);
            if (row == null) {
                recordTaskDenied(actor, courseId, "QUERY_MY_TASK", meta, requestPath);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            }
            LocalDateTime nowUtc = nowUtcMicros();
            MobileTaskDetailVO vo = new MobileTaskDetailVO();
            MobileTaskSummaryAssembler.populateSummary(vo, row, nowUtc);
            vo.setInstructions(row.getInstructions());
            vo.setLearningObjective(row.getLearningObjective());
            vo.setEstimatedMinutes(row.getEstimatedMinutes());
            vo.setKnowledgePoints(loadActiveKnowledgeRefs(courseId, taskId));
            CourseTaskSubmission submission = submissionMapper.selectByKey(courseId, taskId, studentId);
            if (submission != null) {
                MobileTaskSubmissionVO submissionVO = new MobileTaskSubmissionVO();
                submissionVO.setId(String.valueOf(submission.getId()));
                submissionVO.setContent(submission.getContent());
                submissionVO.setSubmittedAt(UtcTimeUtils.formatUtc(submission.getSubmittedAt()));
                vo.setSubmission(submissionVO);
                CourseTaskEvaluation evaluation = evaluationMapper.selectByKey(courseId, taskId, studentId);
                if (evaluation != null) {
                    MobileTaskEvaluationVO evaluationVO = new MobileTaskEvaluationVO();
                    evaluationVO.setId(String.valueOf(evaluation.getId()));
                    evaluationVO.setScore(evaluation.getScore());
                    evaluationVO.setFeedback(evaluation.getFeedback());
                    evaluationVO.setPublishedAt(UtcTimeUtils.formatUtc(evaluation.getPublishedAt()));
                    evaluationVO.setUpdatedAt(UtcTimeUtils.formatUtc(evaluation.getUpdatedAt()));
                    vo.setEvaluation(evaluationVO);
                }
            }
            return vo;
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-task][db error querying task courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public MobileTaskViewVO reportView(LoginUser actor,
                                       Long courseId,
                                       Long taskId,
                                       HttpRequestMeta meta,
                                       String requestPath) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> reportViewInTx(actor, courseId, taskId, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-task][db error reporting view courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private MobileTaskViewVO reportViewInTx(LoginUser actor,
                                            Long courseId,
                                            Long taskId,
                                            HttpRequestMeta meta,
                                            String requestPath) {
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.STUDENT, false, null, "VIEW_MY_TASK"),
                "course:task:view",
                meta,
                requestPath
        );
        Course course = ctx.course();
        if (CourseStatus.PREPARING.name().equals(course.getStatus())) {
            throw deniedInTx(actor, course, "VIEW_MY_TASK", CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath);
        }
        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED, "已归档课程只读，不能上报任务查看");
        }
        requireStudentTaskForWriteInTx(actor, course, courseId, taskId, "VIEW_MY_TASK", meta, requestPath);

        Long studentId = actor.getUserId();
        LocalDateTime nowUtc = nowUtcMicros();
        progressMapper.upsertView(courseId, taskId, studentId, nowUtc);
        MobileTaskRow row = mobileCourseTaskMapper.selectStudentCourseTaskRow(courseId, taskId, studentId);
        if (row == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        return new MobileTaskViewVO(
                UtcTimeUtils.formatUtc(row.getFirstViewedAt()),
                UtcTimeUtils.formatUtc(row.getLastViewedAt()),
                row.getProgressVersion() == null ? 1 : row.getProgressVersion()
        );
    }

    @Override
    public MobileTaskProgressVO updateCompletion(LoginUser actor,
                                                 Long courseId,
                                                 Long taskId,
                                                 MobileTaskCompletionBO bo,
                                                 HttpRequestMeta meta,
                                                 String requestPath) {
        validateCompletionBO(bo);
        boolean targetCompleted = Boolean.TRUE.equals(bo.getCompleted());
        int requestedVersion = bo.getProgressVersion();

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> updateCompletionInTx(
                    actor, courseId, taskId, targetCompleted, requestedVersion, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-task][db error updating completion courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private MobileTaskProgressVO updateCompletionInTx(LoginUser actor,
                                                      Long courseId,
                                                      Long taskId,
                                                      boolean targetCompleted,
                                                      int requestedVersion,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.STUDENT, false, null, "COMPLETE_MY_TASK"),
                "course:task:complete",
                meta,
                requestPath
        );
        Course course = ctx.course();
        if (CourseStatus.PREPARING.name().equals(course.getStatus())) {
            throw deniedInTx(actor, course, "COMPLETE_MY_TASK", CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath);
        }
        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED, "已归档课程只读，不能更改任务进度");
        }
        CourseTask task = requireStudentTaskForWriteInTx(
                actor, course, courseId, taskId, "COMPLETE_MY_TASK", meta, requestPath);
        if (TaskCompletionMode.SUBMISSION.name().equals(task.getCompletionMode())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_COMPLETION_MODE_NOT_ALLOWED);
        }

        Long studentId = actor.getUserId();
        CourseTaskProgress progress = progressMapper.selectForUpdate(courseId, taskId, studentId);
        boolean currentCompleted = progress != null && Boolean.TRUE.equals(progress.getCompleted());
        int currentVersion = progress != null && progress.getVersion() != null ? progress.getVersion() : 1;

        CompletionDecision decision = StudentTaskRules.decideCompletion(
                currentCompleted, currentVersion, targetCompleted, requestedVersion);
        if (decision.action() == CompletionAction.VERSION_CONFLICT) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_PROGRESS_NOT_CHANGEABLE);
        }

        LocalDateTime nowUtc = nowUtcMicros();
        if (decision.action() == CompletionAction.APPLY) {
            int newVersion = decision.newVersion();
            int changed;
            String eventType;
            if (targetCompleted) {
                changed = progress == null
                        ? progressMapper.insertCompleted(courseId, taskId, studentId, nowUtc, newVersion)
                        : progressMapper.completeIfVersion(courseId, taskId, studentId, currentVersion, nowUtc);
                eventType = EVENT_COMPLETED;
            } else {
                changed = progressMapper.revokeIfVersion(courseId, taskId, studentId, currentVersion, nowUtc);
                eventType = EVENT_REVOKED;
            }
            if (changed != 1) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_PROGRESS_NOT_CHANGEABLE);
            }
            CourseTaskProgressEvent event = new CourseTaskProgressEvent();
            event.setCourseId(courseId);
            event.setTaskId(taskId);
            event.setStudentId(studentId);
            event.setEventType(eventType);
            event.setProgressVersion(newVersion);
            event.setOccurredAt(nowUtc);
            progressEventMapper.insertEvent(event);
        }

        MobileTaskRow row = mobileCourseTaskMapper.selectStudentCourseTaskRow(courseId, taskId, studentId);
        if (row == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        return MobileTaskSummaryAssembler.toProgressVO(MobileTaskSummaryAssembler.toSummary(row, nowUtc));
    }

    @Override
    public MobileTaskSubmissionResultVO submitTask(LoginUser actor,
                                                   Long courseId,
                                                   Long taskId,
                                                   MobileTaskSubmissionBO bo,
                                                   HttpRequestMeta meta,
                                                   String requestPath) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        String content = CourseTaskEvaluationRules.normalizeSubmissionContent(bo.getContent());
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> submitTaskInTx(actor, courseId, taskId, content, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_SUBMISSION_ALREADY_EXISTS);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-task][db error submitting task courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private MobileTaskSubmissionResultVO submitTaskInTx(LoginUser actor,
                                                         Long courseId,
                                                         Long taskId,
                                                         String content,
                                                         HttpRequestMeta meta,
                                                         String requestPath) {
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.STUDENT, false, null, "SUBMIT_MY_TASK"),
                "course:task:submit",
                meta,
                requestPath
        );
        Course course = ctx.course();
        if (CourseStatus.PREPARING.name().equals(course.getStatus())) {
            throw deniedInTx(actor, course, "SUBMIT_MY_TASK",
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath);
        }
        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED,
                    "已归档课程只读，不能提交作业");
        }
        CourseTask task = requireStudentTaskForWriteInTx(
                actor, course, courseId, taskId, "SUBMIT_MY_TASK", meta, requestPath);
        if (!TaskCompletionMode.SUBMISSION.name().equals(task.getCompletionMode())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_COMPLETION_MODE_NOT_ALLOWED);
        }
        Long studentId = actor.getUserId();
        LocalDateTime nowUtc = nowUtcMicros();
        if (CourseTaskRules.isPastDue(task.getDueAt(), nowUtc)) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_SUBMISSION_PAST_DUE);
        }
        if (submissionMapper.selectByKeyForUpdate(courseId, taskId, studentId) != null) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_SUBMISSION_ALREADY_EXISTS);
        }
        CourseTaskProgress progress = progressMapper.selectForUpdate(courseId, taskId, studentId);
        if (progress != null && Boolean.TRUE.equals(progress.getCompleted())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_SUBMISSION_ALREADY_EXISTS);
        }
        CourseTaskSubmission submission = new CourseTaskSubmission();
        submission.setCourseId(courseId);
        submission.setTaskId(taskId);
        submission.setStudentId(studentId);
        submission.setContent(content);
        submission.setSubmittedAt(nowUtc);
        submissionMapper.insertSubmission(submission);

        int currentVersion = progress != null && progress.getVersion() != null ? progress.getVersion() : 1;
        int newVersion = currentVersion + 1;
        int changed;
        if (progress == null) {
            changed = progressMapper.insertCompleted(courseId, taskId, studentId, nowUtc, newVersion);
        } else {
            changed = progressMapper.completeIfVersion(
                    courseId, taskId, studentId, currentVersion, nowUtc);
        }
        if (changed != 1) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_SUBMISSION_ALREADY_EXISTS);
        }
        CourseTaskProgressEvent event = new CourseTaskProgressEvent();
        event.setCourseId(courseId);
        event.setTaskId(taskId);
        event.setStudentId(studentId);
        event.setEventType(EVENT_COMPLETED);
        event.setProgressVersion(newVersion);
        event.setOccurredAt(nowUtc);
        progressEventMapper.insertEvent(event);

        MobileTaskRow row = mobileCourseTaskMapper.selectStudentCourseTaskRow(courseId, taskId, studentId);
        if (row == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        MobileTaskSummaryVO summary = MobileTaskSummaryAssembler.toSummary(row, nowUtc);
        MobileTaskSubmissionResultVO result = new MobileTaskSubmissionResultVO();
        MobileTaskSubmissionVO submissionVO = new MobileTaskSubmissionVO();
        submissionVO.setId(String.valueOf(submission.getId()));
        submissionVO.setContent(submission.getContent());
        submissionVO.setSubmittedAt(UtcTimeUtils.formatUtc(submission.getSubmittedAt()));
        result.setSubmission(submissionVO);
        result.setCompleted(summary.isCompleted());
        result.setCompletedAt(summary.getCompletedAt());
        result.setProgressState(summary.getProgressState());
        result.setOverdue(summary.isOverdue());
        result.setProgressVersion(summary.getProgressVersion());
        result.setViewed(summary.isViewed());
        result.setCanComplete(false);
        result.setCanSubmit(false);
        result.setReadOnly(summary.isReadOnly());
        return result;
    }

    @Override
    public MobileTaskProgressEventListVO listProgressEvents(LoginUser actor,
                                                           Long courseId,
                                                           Long taskId,
                                                           HttpRequestMeta meta,
                                                           String requestPath) {
        try {
            requireStudentVisibleCourse(actor, courseId, "QUERY_MY_TASK_PROGRESS", meta, requestPath);
            CourseTask task = requireVisibleTaskForRead(
                    actor, courseId, taskId, "QUERY_MY_TASK_PROGRESS", meta, requestPath);
            Long studentId = actor.getUserId();
            List<CourseTaskProgressEvent> rows = progressEventMapper.selectByStudentTask(courseId, taskId, studentId);
            List<MobileTaskProgressEventVO> events = new ArrayList<>();
            if (rows != null) {
                for (CourseTaskProgressEvent row : rows) {
                    MobileTaskProgressEventVO vo = new MobileTaskProgressEventVO();
                    vo.setId(String.valueOf(row.getId()));
                    vo.setEventType(row.getEventType());
                    vo.setProgressVersion(row.getProgressVersion() == null ? 1 : row.getProgressVersion());
                    vo.setOccurredAt(UtcTimeUtils.formatUtc(row.getOccurredAt()));
                    events.add(vo);
                }
            }
            MobileTaskProgressEventListVO vo = new MobileTaskProgressEventListVO();
            vo.setTaskId(String.valueOf(taskId));
            vo.setCompletionMode(task.getCompletionMode());
            vo.setEvents(events);
            return vo;
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-task][db error querying progress events courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private CourseAccessContext requireStudentVisibleCourse(LoginUser actor,
                                                            Long courseId,
                                                            String action,
                                                            HttpRequestMeta meta,
                                                            String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.STUDENT, false, null, action);
        CourseAccessContext ctx = courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (CourseStatus.PREPARING.name().equals(ctx.course().getStatus())) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, ctx.course().getCourseNo(), action,
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        return ctx;
    }

    private CourseTask requireVisibleTaskForRead(LoginUser actor,
                                                 Long courseId,
                                                 Long taskId,
                                                 String action,
                                                 HttpRequestMeta meta,
                                                 String requestPath) {
        CourseTask task = taskMapper.selectAnyById(taskId);
        courseAccessService.verifyResourceBelongsToCourse(
                courseId,
                task != null ? task.getCourseId() : null,
                actor,
                RESOURCE_TYPE_TASK,
                action,
                meta,
                requestPath
        );
        if (Boolean.TRUE.equals(task.getDeleted())) {
            recordTaskDenied(actor, courseId, action, meta, requestPath);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        CourseTaskAssignment assignment = assignmentMapper.selectByKey(courseId, taskId, actor.getUserId());
        if (assignment == null) {
            recordTaskDenied(actor, courseId, action, meta, requestPath);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (CourseTaskStatus.WITHDRAWN.name().equals(task.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_WITHDRAWN);
        }
        if (!CourseTaskStatus.PUBLISHED.name().equals(task.getStatus())) {
            recordTaskDenied(actor, courseId, action, meta, requestPath);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        return task;
    }

    /**
     * 写事务内加锁复核任务与本人分配：锁序 {@code course_task -> course_task_assignment}。
     * 失败抛出 {@link CourseAccessDeniedInTxException} 由外层事务释放后记录审计。
     */
    private CourseTask requireStudentTaskForWriteInTx(LoginUser actor,
                                                      Course course,
                                                      Long courseId,
                                                      Long taskId,
                                                      String action,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        CourseTask task = taskMapper.selectActiveByIdForUpdate(courseId, taskId);
        if (task == null) {
            throw deniedInTx(actor, course, action, CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath);
        }
        if (CourseTaskStatus.WITHDRAWN.name().equals(task.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_WITHDRAWN);
        }
        if (!CourseTaskStatus.PUBLISHED.name().equals(task.getStatus())) {
            throw deniedInTx(actor, course, action, CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath);
        }
        CourseTaskAssignment assignment = assignmentMapper.selectForUpdate(courseId, taskId, actor.getUserId());
        if (assignment == null) {
            throw deniedInTx(actor, course, action, CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath);
        }
        return task;
    }

    private CourseAccessDeniedInTxException deniedInTx(LoginUser actor,
                                                       Course course,
                                                       String action,
                                                       String reasonCode,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        return new CourseAccessDeniedInTxException(
                actor.getUserId(),
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                course.getId(),
                course.getCourseNo(),
                action,
                reasonCode,
                requestPath,
                RESOURCE_TYPE_TASK
        );
    }

    private void recordTaskDenied(LoginUser actor,
                                  Long courseId,
                                  String action,
                                  HttpRequestMeta meta,
                                  String requestPath) {
        courseAccessService.recordAccessDenied(
                actor, courseId, null, action,
                CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath, RESOURCE_TYPE_TASK);
    }

    private void requireEnabledStudent(LoginUser actor, String action, HttpRequestMeta meta, String requestPath) {
        if (actor == null || actor.getUserId() == null) {
            courseAccessService.recordAccessDenied(actor, null, null, action,
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        SysUser user;
        try {
            user = sysUserMapper.selectById(actor.getUserId());
        } catch (DataAccessException ex) {
            log.error("[mobile-task][db error checking user err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        boolean eligible = user != null
                && !Boolean.TRUE.equals(user.getDeleted())
                && UserStatus.ENABLED.getCode().equals(user.getStatus())
                && Objects.equals(actor.getUserType(), user.getUserType())
                && UserType.STUDENT.getCode().equals(user.getUserType())
                && ClientType.MOBILE.getCode().equals(actor.getClientType());
        if (!eligible) {
            courseAccessService.recordAccessDenied(actor, null, null, action,
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private List<MobileTaskKnowledgeRefVO> loadActiveKnowledgeRefs(Long courseId, Long taskId) {
        List<CourseTaskKnowledgePoint> links = taskKpMapper.selectByTask(courseId, taskId);
        if (links == null || links.isEmpty()) {
            return List.of();
        }
        List<KnowledgePoint> allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
        Map<Long, KnowledgePoint> byId = new HashMap<>();
        if (allNodes != null) {
            for (KnowledgePoint node : allNodes) {
                if (node != null && !Boolean.TRUE.equals(node.getDeleted())
                        && KnowledgePointStatus.ACTIVE.name().equals(node.getStatus())) {
                    byId.put(node.getId(), node);
                }
            }
        }
        Set<Long> linkedPointIds = new LinkedHashSet<>();
        for (CourseTaskKnowledgePoint link : links) {
            linkedPointIds.add(link.getPointId());
        }
        List<MobileTaskKnowledgeRefVO> refs = new ArrayList<>();
        for (Long pointId : linkedPointIds) {
            KnowledgePoint node = byId.get(pointId);
            if (node == null || !KnowledgeNodeType.POINT.name().equals(node.getNodeType())) {
                continue;
            }
            refs.add(new MobileTaskKnowledgeRefVO(
                    String.valueOf(node.getId()),
                    node.getName(),
                    KnowledgePointTreeRules.buildFullPath(node.getId(), byId)
            ));
        }
        refs.sort(Comparator.comparing(MobileTaskKnowledgeRefVO::getFullPath)
                .thenComparing(MobileTaskKnowledgeRefVO::getId));
        return refs;
    }

    private static void accumulateCounts(MobileTaskListCountsVO counts, TaskAssignmentScope scope, boolean completed) {
        switch (scope) {
            case REQUIRED -> {
                counts.setRequiredTotal(counts.getRequiredTotal() + 1);
                if (!completed) {
                    counts.setRequiredIncomplete(counts.getRequiredIncomplete() + 1);
                }
            }
            case OPTIONAL -> {
                counts.setOptionalTotal(counts.getOptionalTotal() + 1);
                if (!completed) {
                    counts.setOptionalIncomplete(counts.getOptionalIncomplete() + 1);
                }
            }
            case HISTORICAL -> {
                counts.setHistoricalTotal(counts.getHistoricalTotal() + 1);
                if (!completed) {
                    counts.setHistoricalIncomplete(counts.getHistoricalIncomplete() + 1);
                }
            }
            default -> {
                // unreachable
            }
        }
    }

    private static void validateCompletionBO(MobileTaskCompletionBO bo) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        if (bo.getCompleted() == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "completed 不能为空");
        }
        if (bo.getProgressVersion() == null || bo.getProgressVersion() < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "progressVersion 必须为正整数");
        }
    }

    private static String normalizeScopeFilter(String raw) {
        String trimmed = CourseTaskRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        for (TaskAssignmentScope scope : TaskAssignmentScope.values()) {
            if (scope.name().equals(upper)) {
                return upper;
            }
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "任务范围筛选仅支持 REQUIRED、OPTIONAL 或 HISTORICAL");
    }

    private static String normalizeCompletionFilter(String raw) {
        String trimmed = CourseTaskRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if ("INCOMPLETE".equals(upper) || "COMPLETED".equals(upper)) {
            return upper;
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "完成状态筛选仅支持 INCOMPLETE 或 COMPLETED");
    }

    private static String normalizeDueFilter(String raw) {
        String trimmed = CourseTaskRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if ("OVERDUE".equals(upper) || "WITH_DUE".equals(upper) || "NO_DUE".equals(upper)) {
            return upper;
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "截止状态筛选仅支持 OVERDUE、WITH_DUE 或 NO_DUE");
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
