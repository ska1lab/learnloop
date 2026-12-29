package cn.learnloop.system.course.service.task;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.CourseTask;
import cn.learnloop.system.course.domain.entity.CourseTaskEvaluation;
import cn.learnloop.system.course.domain.entity.CourseTaskSubmission;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTaskStatus;
import cn.learnloop.system.course.domain.enums.TaskAssignmentScope;
import cn.learnloop.system.course.domain.enums.TaskCompletionMode;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationCorrectBO;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationPublishBO;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionCounts;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionDetailVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionListItemVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionPageVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionQueryBO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionRow;
import cn.learnloop.system.course.mapper.CourseTaskEvaluationMapper;
import cn.learnloop.system.course.mapper.CourseTaskMapper;
import cn.learnloop.system.course.mapper.CourseTaskProgressMapper;
import cn.learnloop.system.course.mapper.CourseTaskSubmissionMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * M4 MVP-02 教师逐份批改、人工评价发布与修正（含脱敏审计）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseTaskEvaluationServiceImpl implements ICourseTaskEvaluationService {

    private static final String RESOURCE_SUBMISSION = "COURSE_TASK_SUBMISSION";
    private static final EnumSet<CourseStatus> READ_STATUSES = EnumSet.of(CourseStatus.ONGOING, CourseStatus.ARCHIVED);
    private static final EnumSet<CourseStatus> WRITE_STATUSES = EnumSet.of(CourseStatus.ONGOING);

    private final CourseTaskMapper taskMapper;
    private final CourseTaskProgressMapper progressMapper;
    private final CourseTaskSubmissionMapper submissionMapper;
    private final CourseTaskEvaluationMapper evaluationMapper;
    private final SysUserMapper sysUserMapper;
    private final SysPermissionMapper permissionMapper;
    private final CourseAccessService courseAccessService;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public CourseTaskSubmissionPageVO listSubmissions(LoginUser actor,
                                                      Long courseId,
                                                      Long taskId,
                                                      CourseTaskSubmissionQueryBO query,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        int pageNo = query.getPageNo() == null ? 1 : query.getPageNo();
        int pageSize = query.getPageSize() == null ? 20 : query.getPageSize();
        if (pageNo < 1 || pageSize < 1 || pageSize > 100) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "分页参数不正确");
        }
        String status = normalizeStatusFilter(query.getStatus());
        try {
            CourseAccessContext ctx = courseAccessService.requireAccess(
                    actor,
                    courseId,
                    new CourseAccessRequirement(CourseMemberRole.TEACHER, false, READ_STATUSES, "VIEW_TASK_SUBMISSIONS"),
                    meta,
                    requestPath
            );
            requirePermission(actor, ctx, courseId, "course:task:grade", "VIEW_TASK_SUBMISSIONS", meta, requestPath);
            CourseTask task = requireSubmissionTask(actor, ctx, courseId, taskId, "VIEW_TASK_SUBMISSIONS", meta, requestPath);
            CourseTaskSubmissionCounts counts = evaluationMapper.selectSubmissionCounts(courseId, taskId);
            long total = evaluationMapper.countSubmissionRows(courseId, taskId, status);
            CourseTaskSubmissionPageVO vo = new CourseTaskSubmissionPageVO();
            vo.setCourseId(String.valueOf(courseId));
            vo.setTaskId(String.valueOf(taskId));
            vo.setTitle(task.getTitle());
            vo.setCompletionMode(task.getCompletionMode());
            vo.setTaskStatus(task.getStatus());
            vo.setReadOnly(CourseTaskStatus.WITHDRAWN.name().equals(task.getStatus())
                    || CourseStatus.ARCHIVED.name().equals(ctx.course().getStatus()));
            vo.setAssignedCount(counts.getAssignedCount());
            vo.setUnsubmittedCount(counts.getUnsubmittedCount());
            vo.setSubmittedCount(counts.getSubmittedCount());
            vo.setEvaluatedCount(counts.getEvaluatedCount());
            vo.setTotal(total);
            vo.setPageNo(pageNo);
            vo.setPageSize(pageSize);
            if (total > 0L) {
                long offset = (long) (pageNo - 1) * pageSize;
                List<CourseTaskSubmissionRow> rows = evaluationMapper.selectSubmissionRows(
                        courseId, taskId, status, offset, pageSize);
                LocalDateTime nowUtc = nowUtcMicros();
                List<CourseTaskSubmissionListItemVO> items = new ArrayList<>();
                if (rows != null) {
                    for (CourseTaskSubmissionRow row : rows) {
                        items.add(toListItem(row, task, nowUtc));
                    }
                }
                vo.setItems(items);
            }
            return vo;
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task-evaluation][db error listing submissions courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public CourseTaskSubmissionDetailVO getSubmissionDetail(LoginUser actor,
                                                           Long courseId,
                                                           Long taskId,
                                                           Long submissionId,
                                                           HttpRequestMeta meta,
                                                           String requestPath) {
        if (submissionId == null || submissionId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "提交编号无效");
        }
        try {
            CourseAccessContext ctx = courseAccessService.requireAccess(
                    actor,
                    courseId,
                    new CourseAccessRequirement(CourseMemberRole.TEACHER, false, READ_STATUSES, "VIEW_TASK_SUBMISSION"),
                    meta,
                    requestPath
            );
            requirePermission(actor, ctx, courseId, "course:task:grade", "VIEW_TASK_SUBMISSION", meta, requestPath);
            CourseTask task = requireSubmissionTask(actor, ctx, courseId, taskId, "VIEW_TASK_SUBMISSION", meta, requestPath);
            CourseTaskSubmission submission = submissionMapper.selectByTaskAndId(courseId, taskId, submissionId);
            if (submission == null) {
                recordDenied(actor, ctx, courseId, "VIEW_TASK_SUBMISSION",
                        CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            }
            return toDetailVO(ctx, task, submission, evaluationMapper.selectByKey(
                    courseId, taskId, submission.getStudentId()));
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task-evaluation][db error reading submission courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public CourseTaskEvaluationVO publishEvaluation(LoginUser actor,
                                                    Long courseId,
                                                    Long taskId,
                                                    Long submissionId,
                                                    CourseTaskEvaluationPublishBO bo,
                                                    HttpRequestMeta meta,
                                                    String requestPath) {
        if (submissionId == null || submissionId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "提交编号无效");
        }
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        int score = CourseTaskEvaluationRules.normalizeScore(bo.getScore());
        String feedback = CourseTaskEvaluationRules.normalizeFeedback(bo.getFeedback());
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            CourseTaskEvaluationVO result = tx.execute(status -> publishInTx(
                    actor, courseId, taskId, submissionId, score, feedback, meta, requestPath));
            return result;
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task-evaluation][db error publishing evaluation courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private CourseTaskEvaluationVO publishInTx(LoginUser actor,
                                               Long courseId,
                                               Long taskId,
                                               Long submissionId,
                                               int score,
                                               String feedback,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITE_STATUSES, "PUBLISH_TASK_EVALUATION"),
                "course:task:grade",
                meta,
                requestPath
        );
        CourseTask task = requireSubmissionTaskForUpdate(actor, ctx, courseId, taskId,
                "PUBLISH_TASK_EVALUATION", meta, requestPath);
        requireWritableTaskStatus(ctx, "仅进行中课程的已发布作业型任务可发布评价");
        CourseTaskSubmission submission = submissionMapper.selectByTaskAndIdForUpdate(
                courseId, taskId, submissionId);
        if (submission == null) {
            throw deniedInTx(actor, ctx, courseId, "PUBLISH_TASK_EVALUATION",
                    CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath);
        }
        if (evaluationMapper.selectByKeyForUpdate(courseId, taskId, submission.getStudentId()) != null) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_EVALUATION_ALREADY_EXISTS);
        }
        return insertEvaluationAndAudit(actor, ctx, taskId, submission, score, feedback,
                "PUBLISH_TASK_EVALUATION", meta, requestPath);
    }

    @Override
    public CourseTaskEvaluationVO publishEvaluationInLockedTx(LoginUser actor,
                                                               CourseAccessContext ctx,
                                                               Long courseId,
                                                               Long taskId,
                                                               Long submissionId,
                                                               int score,
                                                               String feedback,
                                                               HttpRequestMeta meta,
                                                               String requestPath) {
        CourseTask task = requireSubmissionTaskForUpdate(actor, ctx, courseId, taskId,
                "PUBLISH_TASK_EVALUATION", meta, requestPath);
        requireWritableTaskStatus(ctx, "仅进行中课程的已发布作业型任务可发布评价");
        CourseTaskSubmission submission = submissionMapper.selectByTaskAndIdForUpdate(
                courseId, taskId, submissionId);
        if (submission == null) {
            throw deniedInTx(actor, ctx, courseId, "PUBLISH_TASK_EVALUATION",
                    CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath);
        }
        if (evaluationMapper.selectByKeyForUpdate(courseId, taskId, submission.getStudentId()) != null) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_EVALUATION_ALREADY_EXISTS);
        }
        return insertEvaluationAndAudit(actor, ctx, taskId, submission, score, feedback,
                "PUBLISH_TASK_EVALUATION", meta, requestPath);
    }

    private CourseTaskEvaluationVO insertEvaluationAndAudit(LoginUser actor,
                                                            CourseAccessContext ctx,
                                                            Long taskId,
                                                            CourseTaskSubmission submission,
                                                            int score,
                                                            String feedback,
                                                            String action,
                                                            HttpRequestMeta meta,
                                                            String requestPath) {
        LocalDateTime now = nowUtcMicros();
        CourseTaskEvaluation evaluation = new CourseTaskEvaluation();
        evaluation.setCourseId(ctx.course().getId());
        evaluation.setTaskId(taskId);
        evaluation.setStudentId(submission.getStudentId());
        evaluation.setScore(score);
        evaluation.setFeedback(feedback);
        evaluation.setPublishedBy(actor.getUserId());
        evaluation.setPublishedAt(now);
        evaluation.setUpdatedBy(actor.getUserId());
        evaluation.setUpdatedAt(now);
        evaluationMapper.insertEvaluation(evaluation);
        Map<String, Object> detail = evaluationAuditDetail(ctx, taskId, submission, evaluation, action);
        auditLogService.recordInCurrentTx(
                AuditEventType.COURSE_TASK_EVALUATION_PUBLISHED,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );
        return toEvaluationVO(evaluation);
    }

    @Override
    public CourseTaskEvaluationVO correctEvaluation(LoginUser actor,
                                                    Long courseId,
                                                    Long taskId,
                                                    Long submissionId,
                                                    Long evaluationId,
                                                    CourseTaskEvaluationCorrectBO bo,
                                                    HttpRequestMeta meta,
                                                    String requestPath) {
        if (submissionId == null || submissionId <= 0 || evaluationId == null || evaluationId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "评价或提交编号无效");
        }
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        int score = CourseTaskEvaluationRules.normalizeScore(bo.getScore());
        String feedback = CourseTaskEvaluationRules.normalizeFeedback(bo.getFeedback());
        int expectedVersion = CourseTaskEvaluationRules.normalizeVersion(bo.getVersion());
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> correctInTx(actor, courseId, taskId, submissionId, evaluationId,
                    expectedVersion, score, feedback, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task-evaluation][db error correcting evaluation courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private CourseTaskEvaluationVO correctInTx(LoginUser actor,
                                               Long courseId,
                                               Long taskId,
                                               Long submissionId,
                                               Long evaluationId,
                                               int expectedVersion,
                                               int score,
                                               String feedback,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITE_STATUSES, "CORRECT_TASK_EVALUATION"),
                "course:task:grade",
                meta,
                requestPath
        );
        CourseTask task = requireSubmissionTaskForUpdate(actor, ctx, courseId, taskId,
                "CORRECT_TASK_EVALUATION", meta, requestPath);
        requireWritableTaskStatus(ctx, "仅进行中课程的已发布作业型任务可修正评价");
        CourseTaskSubmission submission = submissionMapper.selectByTaskAndIdForUpdate(
                courseId, taskId, submissionId);
        if (submission == null) {
            throw deniedInTx(actor, ctx, courseId, "CORRECT_TASK_EVALUATION",
                    CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath);
        }
        CourseTaskEvaluation existing = evaluationMapper.selectByTaskAndIdForUpdate(
                courseId, taskId, evaluationId);
        if (existing == null || !existing.getStudentId().equals(submission.getStudentId())) {
            throw deniedInTx(actor, ctx, courseId, "CORRECT_TASK_EVALUATION",
                    CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath);
        }
        if (!existing.getVersion().equals(expectedVersion)) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }
        int previousScore = existing.getScore();
        String previousFeedback = existing.getFeedback();
        LocalDateTime now = nowUtcMicros();
        int updated = evaluationMapper.correctEvaluation(courseId, taskId, evaluationId, expectedVersion,
                score, feedback, actor.getUserId(), now);
        if (updated != 1) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }
        CourseTaskEvaluation saved = evaluationMapper.selectByTaskAndIdForUpdate(courseId, taskId, evaluationId);
        Map<String, Object> detail = evaluationAuditDetail(ctx, taskId, submission, saved, "CORRECT_TASK_EVALUATION");
        detail.put("previousScore", previousScore);
        detail.put("feedbackChanged", !previousFeedback.equals(feedback));
        auditLogService.recordInCurrentTx(
                AuditEventType.COURSE_TASK_EVALUATION_CORRECTED,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );
        return toEvaluationVO(saved);
    }

    private Map<String, Object> evaluationAuditDetail(CourseAccessContext ctx,
                                                      Long taskId,
                                                      CourseTaskSubmission submission,
                                                      CourseTaskEvaluation evaluation,
                                                      String action) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(ctx.course().getId()));
        detail.put("courseNo", ctx.course().getCourseNo());
        detail.put("taskId", String.valueOf(taskId));
        detail.put("submissionId", String.valueOf(submission.getId()));
        detail.put("studentId", String.valueOf(submission.getStudentId()));
        detail.put("evaluationId", String.valueOf(evaluation.getId()));
        detail.put("evaluationVersion", evaluation.getVersion());
        detail.put("score", evaluation.getScore());
        detail.put("action", action);
        return detail;
    }

    private CourseTask requireSubmissionTask(LoginUser actor,
                                             CourseAccessContext ctx,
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
                "COURSE_TASK",
                action,
                meta,
                requestPath
        );
        if (task == null || Boolean.TRUE.equals(task.getDeleted())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_UPDATE_NOT_ALLOWED, "任务不存在或已删除");
        }
        if (!CourseTaskStatus.PUBLISHED.name().equals(task.getStatus())
                && !CourseTaskStatus.WITHDRAWN.name().equals(task.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_UPDATE_NOT_ALLOWED,
                    "仅已发布或已撤回任务可查看批改与评价");
        }
        if (!TaskCompletionMode.SUBMISSION.name().equals(task.getCompletionMode())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_COMPLETION_MODE_NOT_ALLOWED,
                    "仅作业型任务支持提交与评价");
        }
        return task;
    }

    private CourseTask requireSubmissionTaskForUpdate(LoginUser actor,
                                                      CourseAccessContext ctx,
                                                      Long courseId,
                                                      Long taskId,
                                                      String action,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        CourseTask task = taskMapper.selectActiveByIdForUpdate(courseId, taskId);
        if (task == null) {
            throw deniedInTx(actor, ctx, courseId, action,
                    CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath);
        }
        if (CourseTaskStatus.WITHDRAWN.name().equals(task.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_WITHDRAWN);
        }
        if (!CourseTaskStatus.PUBLISHED.name().equals(task.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_UPDATE_NOT_ALLOWED,
                    "仅已发布任务可批改评价");
        }
        if (!TaskCompletionMode.SUBMISSION.name().equals(task.getCompletionMode())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_COMPLETION_MODE_NOT_ALLOWED,
                    "仅作业型任务支持提交与评价");
        }
        return task;
    }

    private void requireWritableTaskStatus(CourseAccessContext ctx, String message) {
        if (!CourseStatus.ONGOING.name().equals(ctx.course().getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED, message);
        }
    }

    private CourseTaskSubmissionListItemVO toListItem(CourseTaskSubmissionRow row,
                                                      CourseTask task,
                                                      LocalDateTime nowUtc) {
        CourseTaskSubmissionListItemVO item = new CourseTaskSubmissionListItemVO();
        TaskAssignmentScope scope = CourseTaskRules.deriveAssignmentScope(
                task.getRequirement(), Boolean.TRUE.equals(row.getRequiredForStudent()));
        item.setStudentId(String.valueOf(row.getStudentId()));
        item.setUsername(row.getUsername());
        item.setRealName(row.getRealName());
        item.setMemberStatus(row.getMemberStatus());
        item.setAssignedAt(UtcTimeUtils.formatUtc(row.getAssignedAt()));
        item.setAssignmentScope(scope.name());
        String status;
        if (row.getEvaluationId() != null) {
            status = "EVALUATED";
        } else if (row.getSubmissionId() != null) {
            status = "SUBMITTED";
        } else {
            status = "UNSUBMITTED";
        }
        item.setStatus(status);
        item.setSubmissionId(row.getSubmissionId() == null ? null : String.valueOf(row.getSubmissionId()));
        item.setSubmittedAt(UtcTimeUtils.formatUtc(row.getSubmittedAt()));
        item.setCompletedAt(UtcTimeUtils.formatUtc(row.getCompletedAt()));
        item.setEvaluationId(row.getEvaluationId() == null ? null : String.valueOf(row.getEvaluationId()));
        item.setScore(row.getScore());
        item.setEvaluationVersion(row.getEvaluationVersion());
        item.setEvaluationUpdatedAt(UtcTimeUtils.formatUtc(row.getEvaluationUpdatedAt()));
        boolean overdue;
        if (row.getSubmissionId() == null) {
            overdue = CourseTaskRules.isPastDue(task.getDueAt(), nowUtc);
        } else {
            overdue = CourseTaskRules.isPastDue(task.getDueAt(), row.getSubmittedAt());
        }
        item.setOverdue(overdue);
        return item;
    }

    private CourseTaskSubmissionDetailVO toDetailVO(CourseAccessContext ctx,
                                                    CourseTask task,
                                                    CourseTaskSubmission submission,
                                                    CourseTaskEvaluation evaluation) {
        CourseTaskSubmissionDetailVO vo = new CourseTaskSubmissionDetailVO();
        vo.setCourseId(String.valueOf(task.getCourseId()));
        vo.setTaskId(String.valueOf(task.getId()));
        vo.setTaskTitle(task.getTitle());
        vo.setTaskInstructions(task.getInstructions());
        vo.setTaskLearningObjective(task.getLearningObjective());
        vo.setTaskDueAt(UtcTimeUtils.formatUtc(task.getDueAt()));
        vo.setCompletionMode(task.getCompletionMode());
        vo.setTaskStatus(task.getStatus());
        vo.setReadOnly(CourseTaskStatus.WITHDRAWN.name().equals(task.getStatus())
                || CourseStatus.ARCHIVED.name().equals(ctx.course().getStatus()));
        vo.setSubmissionId(String.valueOf(submission.getId()));
        vo.setStudentId(String.valueOf(submission.getStudentId()));
        SysUser student = sysUserMapper.selectById(submission.getStudentId());
        if (student != null) {
            vo.setUsername(student.getUsername());
            vo.setRealName(student.getRealName());
        }
        vo.setContent(submission.getContent());
        vo.setSubmittedAt(UtcTimeUtils.formatUtc(submission.getSubmittedAt()));
        var progress = progressMapper.selectByKey(task.getCourseId(), task.getId(), submission.getStudentId());
        if (progress != null) {
            vo.setCompletedAt(UtcTimeUtils.formatUtc(progress.getCompletedAt()));
        }
        if (evaluation != null) {
            vo.setEvaluation(toEvaluationVO(evaluation));
        }
        return vo;
    }

    private CourseTaskEvaluationVO toEvaluationVO(CourseTaskEvaluation evaluation) {
        CourseTaskEvaluationVO vo = new CourseTaskEvaluationVO();
        vo.setId(String.valueOf(evaluation.getId()));
        vo.setTaskId(String.valueOf(evaluation.getTaskId()));
        vo.setStudentId(String.valueOf(evaluation.getStudentId()));
        vo.setScore(evaluation.getScore());
        vo.setFeedback(evaluation.getFeedback());
        vo.setVersion(evaluation.getVersion() == null ? 1 : evaluation.getVersion());
        vo.setPublishedAt(UtcTimeUtils.formatUtc(evaluation.getPublishedAt()));
        vo.setUpdatedAt(UtcTimeUtils.formatUtc(evaluation.getUpdatedAt()));
        return vo;
    }

    private CourseAccessDeniedInTxException deniedInTx(LoginUser actor,
                                                       CourseAccessContext ctx,
                                                       Long courseId,
                                                       String action,
                                                       String reasonCode,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        return new CourseAccessDeniedInTxException(
                actor.getUserId(),
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                courseId,
                ctx.course().getCourseNo(),
                action,
                reasonCode,
                requestPath,
                RESOURCE_SUBMISSION
        );
    }

    private void requirePermission(LoginUser actor,
                                   CourseAccessContext ctx,
                                   Long courseId,
                                   String permissionCode,
                                   String action,
                                   HttpRequestMeta meta,
                                   String requestPath) {
        List<String> granted = permissionMapper.selectPermissionCodesByUserId(actor.getUserId());
        if (granted == null || !granted.contains(permissionCode)) {
            recordDenied(actor, ctx, courseId, action,
                    CourseAccessService.REASON_PERMISSION_REVOKED, meta, requestPath);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private void recordDenied(LoginUser actor,
                              CourseAccessContext ctx,
                              Long courseId,
                              String action,
                              String reasonCode,
                              HttpRequestMeta meta,
                              String requestPath) {
        courseAccessService.recordAccessDenied(new CourseAccessDeniedInTxException(
                actor.getUserId(), actor.getSessionId(), actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                courseId, ctx.course().getCourseNo(), action, reasonCode, requestPath, RESOURCE_SUBMISSION));
    }

    private static String normalizeStatusFilter(String raw) {
        String trimmed = CourseTaskRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if ("UNSUBMITTED".equals(upper) || "SUBMITTED".equals(upper) || "EVALUATED".equals(upper)) {
            return upper;
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                "提交状态筛选仅支持 UNSUBMITTED、SUBMITTED 或 EVALUATED");
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
