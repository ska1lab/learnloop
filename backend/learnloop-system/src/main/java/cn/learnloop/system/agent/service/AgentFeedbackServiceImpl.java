package cn.learnloop.system.agent.service;

import cn.learnloop.common.exception.ErrorCode;
import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AgentErrorCodeConstants;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.agent.config.AgentProperties;
import cn.learnloop.system.agent.domain.bo.AgentFeedbackConfirmBO;
import cn.learnloop.system.agent.domain.bo.AgentFeedbackGenerateBO;
import cn.learnloop.system.agent.domain.entity.AgentDraft;
import cn.learnloop.system.agent.domain.entity.AgentDraftEvidence;
import cn.learnloop.system.agent.domain.entity.AgentRun;
import cn.learnloop.system.agent.domain.entity.AgentToolCall;
import cn.learnloop.system.agent.domain.enums.AgentDraftStatus;
import cn.learnloop.system.agent.domain.enums.AgentRunStatus;
import cn.learnloop.system.agent.domain.enums.AgentScene;
import cn.learnloop.system.agent.domain.enums.AgentToolName;
import cn.learnloop.system.agent.domain.vo.AgentDraftVO;
import cn.learnloop.system.agent.domain.vo.AgentEvidenceVO;
import cn.learnloop.system.agent.domain.vo.AgentFeedbackDecisionVO;
import cn.learnloop.system.agent.mapper.AgentDraftEvidenceMapper;
import cn.learnloop.system.agent.mapper.AgentDraftMapper;
import cn.learnloop.system.agent.mapper.AgentRunMapper;
import cn.learnloop.system.agent.mapper.AgentToolCallMapper;
import cn.learnloop.system.agent.support.AgentOutputParser;
import cn.learnloop.system.agent.support.AgentOutputParser.ActionType;
import cn.learnloop.system.agent.support.AgentOutputParser.FeedbackFinalAction;
import cn.learnloop.system.agent.support.AgentOutputParser.ParsedAction;
import cn.learnloop.system.agent.support.AgentProfileRegistry;
import cn.learnloop.system.agent.support.AgentProfileRegistry.AgentProfile;
import cn.learnloop.system.agent.support.AgentPromptBuilder;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialHiddenContentStatus;
import cn.learnloop.system.ai.material.domain.enums.MaterialIndexStatus;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.domain.enums.MaterialVisibility;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.retrieval.domain.RetrievalOutcome;
import cn.learnloop.system.ai.retrieval.domain.RetrievalPrincipal;
import cn.learnloop.system.ai.retrieval.domain.RetrievalRequest;
import cn.learnloop.system.ai.retrieval.domain.RetrievalScope;
import cn.learnloop.system.ai.retrieval.domain.vo.RetrievedChunk;
import cn.learnloop.system.ai.retrieval.service.RetrievalService;
import cn.learnloop.system.ai.retrieval.support.EvidenceSelector;
import cn.learnloop.system.ai.service.model.AiCallControl;
import cn.learnloop.system.ai.service.model.AiCallResult;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseTask;
import cn.learnloop.system.course.domain.entity.CourseTaskEvaluation;
import cn.learnloop.system.course.domain.entity.CourseTaskSubmission;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTaskStatus;
import cn.learnloop.system.course.domain.enums.TaskCompletionMode;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationVO;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseTaskEvaluationMapper;
import cn.learnloop.system.course.mapper.CourseTaskMapper;
import cn.learnloop.system.course.mapper.CourseTaskSubmissionMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.task.CourseTaskEvaluationRules;
import cn.learnloop.system.course.service.task.ICourseTaskEvaluationService;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * M4 MVP-02 教师单份作业反馈助手：只读取选中单份作答与学生可见课程资料，生成纯文字反馈草案，
 * 由教师填写 0～100 分并确认后在同一事务发布人工评价。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentFeedbackServiceImpl implements IAgentFeedbackService {

    private static final String SCENE = AgentScene.SUBMISSION_FEEDBACK.name();
    private static final String TASK_REF = "agent-submission-feedback";
    private static final String AUDIENCE = "STUDENT";
    private static final String IMPACT =
            "确认后发布该学生的人工评价（文字反馈与手填分数）；不会修改作答、提交时间或任务完成时间，模型不参与给分。";
    private static final int MAX_PER_MATERIAL = 3;
    private static final int EVIDENCE_TOKEN_BUDGET = 4000;
    private static final List<String> GENERATE_PERMISSIONS = List.of(
            AgentAccessGuard.PERMISSION_FEEDBACK_GENERATE, AgentAccessGuard.PERMISSION_TASK_GRADE);
    private static final List<String> REJECT_PERMISSIONS = List.of(
            AgentAccessGuard.PERMISSION_FEEDBACK_GENERATE);

    private final AgentAccessGuard accessGuard;
    private final AgentCourseSwitchService switchService;
    private final AgentRuntimeGuard runtimeGuard;
    private final AgentProfileRegistry profileRegistry;
    private final AgentPromptBuilder promptBuilder;
    private final AgentOutputParser outputParser;
    private final AgentChatGateway chatGateway;
    private final RetrievalService retrievalService;
    private final EvidenceSelector evidenceSelector;
    private final AgentProperties properties;
    private final AgentRunMapper runMapper;
    private final AgentToolCallMapper toolCallMapper;
    private final AgentDraftMapper draftMapper;
    private final AgentDraftEvidenceMapper evidenceMapper;
    private final CourseMapper courseMapper;
    private final CourseTaskMapper taskMapper;
    private final CourseTaskSubmissionMapper submissionMapper;
    private final CourseTaskEvaluationMapper evaluationMapper;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final CourseAccessService courseAccessService;
    private final ICourseTaskEvaluationService evaluationService;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    private final ScheduledExecutorService deadlineScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "agent-feedback-deadline");
        thread.setDaemon(true);
        return thread;
    });

    private record TxFailure(ErrorCode errorCode, String message) {
    }

    private record ConfirmTxResult(AgentFeedbackDecisionVO decision, TxFailure failure) {
    }

    private record RegenerateTxResult(Long taskId, Long submissionId, TxFailure failure) {
    }

    private static final class PersistFailure extends RuntimeException {
        final String failureCode;
        final String failureCategory;
        final ServiceException serviceException;

        PersistFailure(String failureCode, String failureCategory, ServiceException serviceException) {
            super(failureCode);
            this.failureCode = failureCode;
            this.failureCategory = failureCategory;
            this.serviceException = serviceException;
        }
    }

    private static final class RunState {
        final long runId;
        final long startNanos;
        final String scene;
        int modelCalls;
        int toolCalls;
        int toolRounds;
        Long modelConfigId;
        Long modelVersionId;
        boolean finalized;

        RunState(long runId, long startNanos, String scene) {
            this.runId = runId;
            this.startNanos = startNanos;
            this.scene = scene;
        }
    }

    private static final class EvidenceItem {
        final RetrievedChunk chunk;
        boolean cited;

        EvidenceItem(RetrievedChunk chunk) {
            this.chunk = chunk;
        }
    }

    @Override
    public AgentDraftVO generateFeedbackDraft(LoginUser actor,
                                              Long courseId,
                                              AgentFeedbackGenerateBO bo,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        Long taskId = parsePositiveId(bo.getTaskId(), "taskId");
        Long submissionId = parsePositiveId(bo.getSubmissionId(), "submissionId");
        return generateInternal(actor, courseId, taskId, submissionId, meta, requestPath);
    }

    private AgentDraftVO generateInternal(LoginUser actor,
                                          Long courseId,
                                          Long taskId,
                                          Long submissionId,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        AgentPrincipal principal = accessGuard.requireTeacherWithPermissions(
                actor, courseId, GENERATE_PERMISSIONS, "GENERATE_SUBMISSION_FEEDBACK", meta, requestPath);
        AgentProfile profile = profileRegistry.resolve(principal.memberRole(), AgentScene.SUBMISSION_FEEDBACK);
        if (profile == null) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        Course course = courseMapper.selectActiveById(courseId);
        if (course == null || !CourseStatus.ONGOING.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED,
                    "仅进行中课程可生成作业反馈草案");
        }
        FeedbackTarget target = requireFeedbackTarget(
                actor, principal, courseId, taskId, submissionId, "GENERATE_SUBMISSION_FEEDBACK", meta, requestPath);
        LocalDateTime startedAt = nowUtc();
        AgentRun run = new AgentRun();
        run.setCourseId(courseId);
        run.setUserId(principal.userId());
        run.setMemberRole(principal.memberRole());
        run.setAuthSessionId(principal.sessionId());
        run.setScene(SCENE);
        run.setStatus(AgentRunStatus.RUNNING.name());
        run.setPointId(null);
        run.setModelCalls(0);
        run.setToolCalls(0);
        run.setToolRounds(0);
        run.setStartedAt(startedAt);
        try {
            runMapper.insertRun(run);
        } catch (DataAccessException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        RunState state = new RunState(run.getId(), System.nanoTime(), SCENE);
        try {
            try {
                runtimeGuard.assertRateLimitAllowed(principal.userId());
            } catch (ServiceException ex) {
                finalizeRun(state, AgentRunStatus.FAILED,
                        isTooManyRequests(ex) ? "RATE_LIMITED" : "DEPENDENCY_UNAVAILABLE", null);
                throw ex;
            }
            AgentRuntimeGuard.RunLease lease;
            try {
                lease = runtimeGuard.acquireConcurrency(principal.userId());
            } catch (ServiceException ex) {
                finalizeRun(state, AgentRunStatus.FAILED,
                        isTooManyRequests(ex) ? "CONCURRENT" : "DEPENDENCY_UNAVAILABLE", null);
                throw ex;
            }
            try (lease) {
                return executeGeneration(state, actor, principal, profile, target, meta, requestPath);
            }
        } catch (ServiceException ex) {
            if (!state.finalized) {
                String failureCode = isServiceUnavailable(ex)
                        ? "DEPENDENCY_UNAVAILABLE" : "AGENT_FAILED";
                finalizeRun(state, AgentRunStatus.FAILED, failureCode, null);
            }
            throw ex;
        } catch (DataAccessException ex) {
            if (!state.finalized) {
                finalizeRun(state, AgentRunStatus.FAILED, "DATABASE_UNAVAILABLE", null);
            }
            log.warn("[agent-feedback][run database error runId={} err={}]",
                    state.runId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        } catch (RuntimeException ex) {
            if (!state.finalized) {
                finalizeRun(state, AgentRunStatus.FAILED, "AGENT_INTERNAL_ERROR", null);
            }
            log.warn("[agent-feedback][run unexpected error runId={} err={}]",
                    state.runId, ex.getClass().getSimpleName());
            throw new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED);
        }
    }

    private AgentDraftVO executeGeneration(RunState state,
                                           LoginUser actor,
                                           AgentPrincipal principal,
                                           AgentProfile profile,
                                           FeedbackTarget target,
                                           HttpRequestMeta meta,
                                           String requestPath) {
        if (!switchService.isEnabled(principal.courseId())) {
            failRun(state, AgentRunStatus.FAILED, "COURSE_DISABLED", null,
                    new ServiceException(AgentErrorCodeConstants.AGENT_DISABLED));
        }
        AiCallControl control = new AiCallControl();
        Duration timeout = properties.getRunTimeout();
        long timeoutMillis = Math.max(1L, timeout.toMillis());
        control.setRemainingBudget(timeout);
        ScheduledFuture<?> deadlineTask = deadlineScheduler.schedule(
                control::cancel, timeoutMillis, TimeUnit.MILLISECONDS);
        try {
            RetrievalPrincipal retrievalPrincipal = new RetrievalPrincipal(
                    principal.courseId(), principal.userId(), CourseMemberRole.TEACHER.name());
            RetrievalScope scope = RetrievalScope.allCourse();
            RetrievalOutcome initial = retrievalService.retrieve(
                    new RetrievalRequest(retrievalPrincipal, scope,
                            buildInitialQuery(target.task()), String.valueOf(state.runId), AUDIENCE),
                    AiCallPurpose.AGENT_TOOL_RETRIEVAL,
                    control,
                    TASK_REF);
            ensureNotTimedOut(state, control);
            if (initial.status() != RetrievalOutcome.Status.READY) {
                handleRetrievalStatus(state, principal, initial, "INITIAL_RETRIEVAL", requestPath);
            }
            if (initial.spaceId() == null || initial.dimensions() == null) {
                failRun(state, AgentRunStatus.FAILED, "RETRIEVAL_FAILED", "NO_SPACE",
                        new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED));
            }
            List<EvidenceItem> evidence = new ArrayList<>();
            EvidenceSelector.SelectionResult initialSelection = evidenceSelector.select(
                    initial.candidates(), initial.threshold(),
                    properties.getMaxEvidence(), MAX_PER_MATERIAL, EVIDENCE_TOKEN_BUDGET);
            for (RetrievedChunk chunk : initialSelection.selected()) {
                addEvidence(evidence, chunk);
            }
            if (evidence.isEmpty()) {
                failRun(state, AgentRunStatus.REFUSED, "INSUFFICIENT_EVIDENCE", null,
                        new ServiceException(AgentErrorCodeConstants.AGENT_INSUFFICIENT_EVIDENCE,
                                "当前学生可见资料依据不足，无法生成反馈草案"));
            }
            int maxToolRounds = Math.max(0, properties.getMaxToolRounds());
            int toolRounds = 0;
            int toolCalls = 0;
            int maxTurns = maxToolRounds + 1;
            boolean repairingCitations = false;
            for (int turn = 0; turn < maxTurns; turn++) {
                ensureNotTimedOut(state, control);
                recheckRuntime(state, principal, control);
                AgentPromptBuilder.PromptSpec spec = promptBuilder.buildFeedback(
                        profile,
                        target.task().getTitle(),
                        target.task().getInstructions(),
                        target.task().getLearningObjective(),
                        target.submission().getContent(),
                        toPromptEvidence(evidence),
                        toolRounds,
                        maxToolRounds);
                if (repairingCitations) {
                    spec = promptBuilder.repairFeedbackCitations(spec);
                }
                AiCallResult<String> result = chatGateway.generate(
                        spec, AiCallPurpose.AGENT_GENERATION, String.valueOf(state.runId), control, TASK_REF);
                state.modelCalls++;
                if (result.configId() != null) {
                    state.modelConfigId = result.configId();
                }
                if (result.configVersionId() != null) {
                    state.modelVersionId = result.configVersionId();
                }
                if (!result.success()) {
                    handleChatFailure(state, result, control);
                }
                ParsedAction action = outputParser.parseFeedback(result.value(), evidence.size());
                // Reuse the remaining turn budget. A repair cannot start a new tool round.
                if (!repairingCitations && turn + 1 < maxTurns
                        && AgentOutputParser.ERROR_CITATIONS_MISSING.equals(action.errorCode())) {
                    repairingCitations = true;
                    continue;
                }
                if (action.type() == ActionType.INVALID || (repairingCitations && action.type() == ActionType.TOOL)) {
                    failRun(state, AgentRunStatus.FAILED, "OUTPUT_INVALID",
                            action.type() == ActionType.TOOL ? "REPAIR_TOOL_FORBIDDEN" : action.errorCode(),
                            new ServiceException(AgentErrorCodeConstants.AGENT_OUTPUT_INVALID));
                }
                if (action.type() == ActionType.INSUFFICIENT_EVIDENCE) {
                    failRun(state, AgentRunStatus.REFUSED, "INSUFFICIENT_EVIDENCE", null,
                            new ServiceException(AgentErrorCodeConstants.AGENT_INSUFFICIENT_EVIDENCE,
                                    "当前学生可见资料依据不足，无法生成反馈草案"));
                }
                if (action.type() == ActionType.FINAL) {
                    ensureNotTimedOut(state, control);
                    recheckRuntime(state, principal, control);
                    return persistDraft(state, actor, principal, target, scope,
                            initial.spaceId(), initial.dimensions(), evidence,
                            action.feedbackAction(), meta, requestPath);
                }
                if (!Boolean.TRUE.equals(action.tool().validArguments())) {
                    recordToolCall(state, principal, sanitizeToolName(action.tool().toolName()),
                            toolRounds + 1, toolCalls + 1, "DENIED",
                            action.tool().errorCode() == null ? "TOOL_ARGUMENTS_INVALID" : action.tool().errorCode(),
                            null, null, 0L);
                    failRun(state, AgentRunStatus.FAILED, "TOOL_REJECTED", "TOOL_ARGUMENTS_INVALID",
                            new ServiceException(AgentErrorCodeConstants.AGENT_TOOL_REJECTED));
                }
                AgentToolName tool = AgentToolName.fromModelName(action.tool().toolName());
                if (tool == null || !profileRegistry.isToolAllowed(profile, tool)) {
                    recordToolCall(state, principal, sanitizeToolName(action.tool().toolName()),
                            toolRounds + 1, toolCalls + 1, "DENIED", "TOOL_NOT_ALLOWED",
                            null, null, 0L);
                    failRun(state, AgentRunStatus.FAILED, "TOOL_REJECTED", "TOOL_NOT_ALLOWED",
                            new ServiceException(AgentErrorCodeConstants.AGENT_TOOL_REJECTED));
                }
                if (toolRounds >= maxToolRounds || toolCalls >= properties.getMaxToolCalls()) {
                    recordToolCall(state, principal, tool.name(), toolRounds + 1, toolCalls + 1,
                            "DENIED", "TOOL_LIMIT", action.tool().query().length(), 0, 0L);
                    failRun(state, AgentRunStatus.FAILED, "TOOL_LIMIT", "TOOL_LIMIT",
                            new ServiceException(AgentErrorCodeConstants.AGENT_TOOL_LIMIT));
                }
                ensureNotTimedOut(state, control);
                recheckRuntime(state, principal, control);
                long startNanos = System.nanoTime();
                RetrievalOutcome toolOutcome = retrievalService.retrieve(
                        new RetrievalRequest(retrievalPrincipal, scope, action.tool().query(),
                                String.valueOf(state.runId), AUDIENCE),
                        AiCallPurpose.AGENT_TOOL_RETRIEVAL,
                        control,
                        TASK_REF);
                long durationMs = elapsedMs(startNanos);
                toolRounds++;
                toolCalls++;
                state.toolRounds = toolRounds;
                state.toolCalls = toolCalls;
                int queryLength = action.tool().query().length();
                if (toolOutcome.status() == RetrievalOutcome.Status.READY) {
                    if (!Objects.equals(toolOutcome.spaceId(), initial.spaceId())
                            || !Objects.equals(toolOutcome.dimensions(), initial.dimensions())) {
                        recordToolCall(state, principal, tool.name(), toolRounds, toolCalls,
                                "ERROR", "INDEX_CHANGED", queryLength, 0, durationMs);
                        failRun(state, AgentRunStatus.FAILED, "EVIDENCE_CHANGED", "INDEX_CHANGED",
                                new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED,
                                        "课程向量索引已变化，请重新生成反馈草案"));
                    }
                    int remaining = Math.max(0, properties.getMaxEvidence() - evidence.size());
                    EvidenceSelector.SelectionResult selection = evidenceSelector.select(
                            toolOutcome.candidates(), toolOutcome.threshold(),
                            remaining, MAX_PER_MATERIAL, EVIDENCE_TOKEN_BUDGET);
                    int added = 0;
                    for (RetrievedChunk chunk : selection.selected()) {
                        if (addEvidence(evidence, chunk)) {
                            added++;
                        }
                    }
                    recordToolCall(state, principal, tool.name(), toolRounds, toolCalls,
                            "OK", null, queryLength, added, durationMs);
                    continue;
                }
                if (toolOutcome.status() == RetrievalOutcome.Status.ACCESS_DENIED) {
                    recordToolCall(state, principal, tool.name(), toolRounds, toolCalls,
                            "ERROR", "ACCESS_DENIED", queryLength, 0, durationMs);
                    accessGuard.recordDenied(principal, "AGENT_TOOL", "ACCESS_REVOKED", requestPath, "AGENT_TOOL");
                    failRun(state, AgentRunStatus.FAILED, "ACCESS_REVOKED", "ACCESS_DENIED",
                            new ServiceException(GlobalErrorCodeConstants.FORBIDDEN));
                }
                if (toolOutcome.status() == RetrievalOutcome.Status.MODEL_UNAVAILABLE) {
                    recordToolCall(state, principal, tool.name(), toolRounds, toolCalls,
                            "ERROR", "MODEL_UNAVAILABLE", queryLength, 0, durationMs);
                    failRun(state, AgentRunStatus.FAILED, "MODEL_UNAVAILABLE", "MODEL_UNAVAILABLE",
                            new ServiceException(AgentErrorCodeConstants.AGENT_MODEL_UNAVAILABLE));
                }
                if (toolOutcome.status() == RetrievalOutcome.Status.FAILED) {
                    if (toolOutcome.failureCategory() == AiFailureCategory.CANCELLED && control.isCancelled()) {
                        recordToolCall(state, principal, tool.name(), toolRounds, toolCalls,
                                "ERROR", "CANCELLED", queryLength, 0, durationMs);
                        failRun(state, AgentRunStatus.FAILED, "TIMEOUT", "CANCELLED",
                                new ServiceException(AgentErrorCodeConstants.AGENT_TIMEOUT));
                    }
                    String failureCategory = toolOutcome.failureCategory() == null
                            ? "FAILED" : toolOutcome.failureCategory().name();
                    recordToolCall(state, principal, tool.name(), toolRounds, toolCalls,
                            "ERROR", failureCategory, queryLength, 0, durationMs);
                    failRun(state, AgentRunStatus.FAILED, "RETRIEVAL_FAILED", failureCategory,
                            new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED));
                }
                recordToolCall(state, principal, tool.name(), toolRounds, toolCalls,
                        "ERROR", toolOutcome.status().name(), queryLength, 0, durationMs);
            }
            failRun(state, AgentRunStatus.FAILED, "TOOL_LIMIT", "TURN_LIMIT",
                    new ServiceException(AgentErrorCodeConstants.AGENT_TOOL_LIMIT));
            throw new IllegalStateException("unreachable");
        } finally {
            deadlineTask.cancel(false);
        }
    }

    private void recheckRuntime(RunState state, AgentPrincipal principal, AiCallControl control) {
        ensureNotTimedOut(state, control);
        String check = accessGuard.recheckRunPrincipal(principal, GENERATE_PERMISSIONS);
        if (check != null) {
            accessGuard.recordDenied(principal, "AGENT_RUN", check, null, "AGENT_RUN");
            failRun(state, AgentRunStatus.FAILED, check, check,
                    new ServiceException(GlobalErrorCodeConstants.FORBIDDEN));
        }
        Course course = courseMapper.selectActiveById(principal.courseId());
        if (course == null || !CourseStatus.ONGOING.name().equals(course.getStatus())) {
            failRun(state, AgentRunStatus.FAILED, "COURSE_REVOKED", "COURSE_REVOKED",
                    new ServiceException(GlobalErrorCodeConstants.FORBIDDEN));
        }
        if (!switchService.isEnabled(principal.courseId())) {
            failRun(state, AgentRunStatus.FAILED, "COURSE_DISABLED", null,
                    new ServiceException(AgentErrorCodeConstants.AGENT_DISABLED));
        }
    }

    private void ensureNotTimedOut(RunState state, AiCallControl control) {
        if (control.isCancelled() || control.remainingMillis() <= 0L) {
            failRun(state, AgentRunStatus.FAILED, "TIMEOUT", "TIMEOUT",
                    new ServiceException(AgentErrorCodeConstants.AGENT_TIMEOUT));
        }
    }

    private void handleRetrievalStatus(RunState state,
                                       AgentPrincipal principal,
                                       RetrievalOutcome outcome,
                                       String stage,
                                       String requestPath) {
        switch (outcome.status()) {
            case NO_AVAILABLE_MATERIAL -> failRun(state, AgentRunStatus.REFUSED,
                    "INSUFFICIENT_EVIDENCE", null,
                    new ServiceException(AgentErrorCodeConstants.AGENT_INSUFFICIENT_EVIDENCE,
                            "当前学生可见资料依据不足，无法生成反馈草案"));
            case INDEX_NOT_READY, INDEX_REBUILD_REQUIRED -> failRun(state, AgentRunStatus.FAILED,
                    "INDEX_NOT_READY", outcome.status().name(),
                    new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED,
                            "当前课程资料索引尚未就绪，请稍后重试或手动填写反馈"));
            case MODEL_UNAVAILABLE -> failRun(state, AgentRunStatus.FAILED,
                    "MODEL_UNAVAILABLE", "MODEL_UNAVAILABLE",
                    new ServiceException(AgentErrorCodeConstants.AGENT_MODEL_UNAVAILABLE));
            case ACCESS_DENIED -> {
                accessGuard.recordDenied(principal, stage, "ACCESS_REVOKED", requestPath, "AGENT_RUN");
                failRun(state, AgentRunStatus.FAILED, "ACCESS_REVOKED", "ACCESS_DENIED",
                        new ServiceException(GlobalErrorCodeConstants.FORBIDDEN));
            }
            case FAILED -> {
                String category = outcome.failureCategory() == null ? null : outcome.failureCategory().name();
                failRun(state, AgentRunStatus.FAILED, "RETRIEVAL_FAILED", category,
                        new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED,
                                "课程资料检索失败，请稍后重试或手动填写反馈"));
            }
            default -> {
                // READY handled by caller
            }
        }
    }

    private void handleChatFailure(RunState state, AiCallResult<String> result, AiCallControl control) {
        AiFailureCategory category = result.failureCategory() == null
                ? AiFailureCategory.UNKNOWN : result.failureCategory();
        if (category == AiFailureCategory.CANCELLED) {
            if (control.isCancelled() || control.remainingMillis() <= 0L) {
                failRun(state, AgentRunStatus.FAILED, "TIMEOUT", "CANCELLED",
                        new ServiceException(AgentErrorCodeConstants.AGENT_TIMEOUT));
            }
            failRun(state, AgentRunStatus.FAILED, "MODEL_CALL_CANCELLED", category.name(),
                    new ServiceException(AgentErrorCodeConstants.AGENT_MODEL_UNAVAILABLE));
        }
        if (category == AiFailureCategory.MODEL_UNAVAILABLE
                || category == AiFailureCategory.CREDENTIAL_UNAVAILABLE) {
            failRun(state, AgentRunStatus.FAILED, "MODEL_UNAVAILABLE", category.name(),
                    new ServiceException(AgentErrorCodeConstants.AGENT_MODEL_UNAVAILABLE));
        }
        if (category == AiFailureCategory.TIMEOUT) {
            failRun(state, AgentRunStatus.FAILED, "TIMEOUT", category.name(),
                    new ServiceException(AgentErrorCodeConstants.AGENT_TIMEOUT));
        }
        failRun(state, AgentRunStatus.FAILED, "MODEL_CALL_FAILED", category.name(),
                new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED));
    }

    private AgentDraftVO persistDraft(RunState state,
                                      LoginUser actor,
                                      AgentPrincipal principal,
                                      FeedbackTarget target,
                                      RetrievalScope scope,
                                      Long spaceId,
                                      Integer dimensions,
                                      List<EvidenceItem> evidence,
                                      FeedbackFinalAction finalAction,
                                      HttpRequestMeta meta,
                                      String requestPath) {
        Set<Integer> citedRanks = new LinkedHashSet<>(finalAction.citations());
        List<EvidenceItem> snapshotItems = List.copyOf(evidence);
        for (int i = 0; i < snapshotItems.size(); i++) {
            snapshotItems.get(i).cited = citedRanks.contains(i + 1);
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        Long draftId;
        try {
            draftId = tx.execute(status -> {
                CourseTask currentTask = taskMapper.selectActiveByIdForUpdate(
                        principal.courseId(), target.task().getId());
                if (!taskEligibleForFeedback(currentTask, target.task())) {
                    throw new PersistFailure("EVIDENCE_CHANGED", "TASK_CHANGED",
                            new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED,
                                    "任务已变化，请重新生成反馈草案"));
                }
                CourseTaskSubmission currentSubmission = submissionMapper.selectByTaskAndIdForUpdate(
                        principal.courseId(), target.task().getId(), target.submission().getId());
                if (currentSubmission == null
                        || !Objects.equals(currentSubmission.getStudentId(), target.submission().getStudentId())) {
                    throw new PersistFailure("EVIDENCE_CHANGED", "SUBMISSION_CHANGED",
                            new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED,
                                    "作答已变化，请重新生成反馈草案"));
                }
                if (evaluationMapper.selectByKeyForUpdate(principal.courseId(), target.task().getId(),
                        target.submission().getStudentId()) != null) {
                    throw new PersistFailure("EVALUATION_EXISTS", "EVALUATION_EXISTS",
                            new ServiceException(CourseErrorCodeConstants.COURSE_TASK_EVALUATION_ALREADY_EXISTS));
                }
                List<Long> chunkIds = snapshotItems.stream()
                        .map(i -> i.chunk.getChunkId())
                        .filter(Objects::nonNull)
                        .toList();
                if (chunkIds.size() != snapshotItems.size()) {
                    throw new PersistFailure("EVIDENCE_CHANGED", "CHUNK_MISSING",
                            new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED));
                }
                RetrievalPrincipal retrievalPrincipal = new RetrievalPrincipal(
                        principal.courseId(), principal.userId(), CourseMemberRole.TEACHER.name());
                List<Long> authorized = retrievalService.authorizedChunkIds(
                        retrievalPrincipal, scope, spaceId, dimensions, chunkIds, AUDIENCE);
                if (authorized == null || authorized.size() != chunkIds.size() || !authorized.containsAll(chunkIds)) {
                    throw new PersistFailure("EVIDENCE_CHANGED", "SOURCE_UNAUTHORIZED",
                            new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED,
                                    "课程资料权限或版本已变化，请重新生成反馈草案"));
                }
                Map<Long, CourseMaterial> materialSnapshots = new LinkedHashMap<>();
                for (EvidenceItem item : snapshotItems) {
                    RetrievedChunk chunk = item.chunk;
                    CourseMaterial material = materialMapper.selectByIdAny(chunk.getMaterialId());
                    if (!materialSourceValid(material, principal.courseId(), chunk.getVersionId())) {
                        throw new PersistFailure("EVIDENCE_CHANGED", "SOURCE_CHANGED",
                                new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED,
                                        "课程资料来源已变化，请重新生成反馈草案"));
                    }
                    CourseMaterialVersion version = versionMapper.selectInMaterial(
                            principal.courseId(), chunk.getMaterialId(), chunk.getVersionId());
                    if (!versionSourceValid(version)) {
                        throw new PersistFailure("EVIDENCE_CHANGED", "VERSION_CHANGED",
                                new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED,
                                        "课程资料版本已变化，请重新生成反馈草案"));
                    }
                    materialSnapshots.put(chunk.getMaterialId(), material);
                }
                LocalDateTime now = nowUtc();
                AgentDraft draft = new AgentDraft();
                draft.setCourseId(principal.courseId());
                draft.setCreatedBy(principal.userId());
                draft.setMemberRole(principal.memberRole());
                draft.setMemberJoinedAt(principal.memberJoinedAt());
                draft.setScene(SCENE);
                draft.setRunId(state.runId);
                draft.setPointId(null);
                draft.setPointVersion(null);
                draft.setInputRequirement(null);
                draft.setOriginalTitle(null);
                draft.setOriginalInstructions(null);
                draft.setTargetTaskId(target.task().getId());
                draft.setTargetTaskVersion(target.task().getVersion() == null ? 1 : target.task().getVersion());
                draft.setStudentId(target.submission().getStudentId());
                draft.setSubmissionId(target.submission().getId());
                draft.setOriginalFeedback(finalAction.feedback());
                draft.setFinalFeedback(null);
                draft.setEvaluationId(null);
                draft.setTaskId(null);
                draft.setModified(false);
                draft.setStatus(AgentDraftStatus.PENDING.name());
                draft.setExpiresAt(now.plus(properties.getDraftTtl()));
                draft.setVersion(1);
                draft.setCreateTime(now);
                draft.setUpdateTime(now);
                draftMapper.insertDraft(draft);
                draftMapper.invalidateOtherPendingFeedback(
                        principal.courseId(), principal.userId(),
                        target.task().getId(), target.submission().getId(),
                        draft.getId(), "REGENERATED", principal.userId(), now, now);
                int rank = 0;
                for (EvidenceItem item : snapshotItems) {
                    rank++;
                    RetrievedChunk chunk = item.chunk;
                    CourseMaterial material = materialSnapshots.get(chunk.getMaterialId());
                    AgentDraftEvidence row = new AgentDraftEvidence();
                    row.setDraftId(draft.getId());
                    row.setCourseId(principal.courseId());
                    row.setEvidenceRank(rank);
                    row.setMaterialId(chunk.getMaterialId());
                    row.setVersionId(chunk.getVersionId());
                    row.setMaterialVersionNo(material.getVersion() == null ? 1 : material.getVersion());
                    row.setMaterialName(chunk.getMaterialName() == null ? "" : chunk.getMaterialName());
                    row.setVersionNo(chunk.getVersionNo() == null ? 1 : chunk.getVersionNo());
                    row.setChunkSetId(chunk.getChunkSetId());
                    row.setChunkId(chunk.getChunkId());
                    row.setDisplayLocation(chunk.getDisplayLocation() == null ? "" : chunk.getDisplayLocation());
                    row.setLocation(chunk.getLocation() == null || chunk.getLocation().isBlank()
                            ? "{}" : chunk.getLocation());
                    row.setSnippet(chunk.getContent() == null ? "" : chunk.getContent());
                    row.setSimilarity(clampSimilarity(chunk.getSimilarity()));
                    row.setCited(item.cited);
                    row.setCreateTime(now);
                    evidenceMapper.insertEvidence(row);
                }
                return draft.getId();
            });
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordDeniedException(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (PersistFailure ex) {
            finalizeRun(state, AgentRunStatus.FAILED, ex.failureCode, ex.failureCategory);
            throw ex.serviceException;
        } catch (ServiceException | DataAccessException ex) {
            throw ex;
        }
        if (draftId == null) {
            failRun(state, AgentRunStatus.FAILED, "DRAFT_SAVE_FAILED", null,
                    new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED));
        }
        finalizeRun(state, AgentRunStatus.SUCCEEDED, null, null);
        AgentDraft saved = draftMapper.selectAnyById(draftId);
        List<AgentDraftEvidence> savedEvidence = evidenceMapper.selectByDraftId(principal.courseId(), draftId);
        return toDraftVO(saved, savedEvidence);
    }

    @Override
    public AgentFeedbackDecisionVO confirmFeedbackDraft(LoginUser actor,
                                                        Long courseId,
                                                        Long draftId,
                                                        AgentFeedbackConfirmBO bo,
                                                        HttpRequestMeta meta,
                                                        String requestPath) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        int score = CourseTaskEvaluationRules.normalizeScore(bo.getScore());
        String feedback = CourseTaskEvaluationRules.normalizeFeedback(bo.getFeedback());
        if (draftId == null || draftId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "草案编号无效");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        ConfirmTxResult result;
        try {
            result = tx.execute(status -> confirmInTx(actor, courseId, draftId, score, feedback, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordDeniedException(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[agent-feedback][db error confirming draft draftId={} err={}]",
                    draftId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (result == null) {
            throw new ServiceException(AgentErrorCodeConstants.AGENT_DRAFT_NOT_FOUND);
        }
        if (result.failure() != null) {
            throw new ServiceException(result.failure().errorCode(), result.failure().message());
        }
        return result.decision();
    }

    private ConfirmTxResult confirmInTx(LoginUser actor,
                                        Long courseId,
                                        Long draftId,
                                        int score,
                                        String feedback,
                                        HttpRequestMeta meta,
                                        String requestPath) {
        CourseAccessContext ctx = accessGuard.lockTeacherInTx(
                actor, courseId, "CONFIRM_AGENT_FEEDBACK", GENERATE_PERMISSIONS, meta, requestPath);
        AgentDraft draft = loadOwnedFeedbackDraftForUpdate(actor, ctx, courseId, draftId,
                "CONFIRM_AGENT_FEEDBACK", meta, requestPath);
        if (!CourseStatus.ONGOING.name().equals(ctx.course().getStatus())) {
            return new ConfirmTxResult(null, new TxFailure(
                    CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED, "仅进行中课程可确认发布评价"));
        }
        if (AgentDraftStatus.ACCEPTED.name().equals(draft.getStatus())) {
            CourseTaskEvaluation evaluation = evaluationMapper.selectByKey(
                    courseId, draft.getTargetTaskId(), draft.getStudentId());
            boolean sameContent = evaluation != null
                    && Objects.equals(evaluation.getScore(), score)
                    && Objects.equals(draft.getFinalFeedback(), feedback);
            if (!sameContent) {
                return new ConfirmTxResult(null, new TxFailure(
                        AgentErrorCodeConstants.AGENT_DRAFT_ALREADY_DECIDED,
                        AgentErrorCodeConstants.AGENT_DRAFT_ALREADY_DECIDED.msg()));
            }
            return new ConfirmTxResult(buildDecision(draft, evaluation), null);
        }
        if (AgentDraftStatus.REJECTED.name().equals(draft.getStatus())) {
            return new ConfirmTxResult(null, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DRAFT_ALREADY_DECIDED,
                    AgentErrorCodeConstants.AGENT_DRAFT_ALREADY_DECIDED.msg()));
        }
        if (AgentDraftStatus.INVALIDATED.name().equals(draft.getStatus())) {
            return new ConfirmTxResult(null, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DRAFT_INVALIDATED,
                    AgentErrorCodeConstants.AGENT_DRAFT_INVALIDATED.msg()));
        }
        if (!switchService.isEnabled(courseId)) {
            return new ConfirmTxResult(null, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DISABLED, AgentErrorCodeConstants.AGENT_DISABLED.msg()));
        }
        LocalDateTime now = nowUtc();
        String invalidReason = validateDraftStillEffective(ctx, draft, now);
        if (invalidReason != null) {
            draftMapper.updateInvalidated(courseId, draftId, invalidReason, actor.getUserId(), now, now);
            draft.setStatus(AgentDraftStatus.INVALIDATED.name());
            draft.setInvalidatedReason(invalidReason);
            draft.setDecidedBy(actor.getUserId());
            draft.setDecidedAt(now);
            recordDraftAudit(AuditEventType.AGENT_DRAFT_INVALIDATED, actor, ctx, draft,
                    "INVALIDATED", null, invalidReason, now, meta, requestPath);
            ErrorCode code = "EXPIRED".equals(invalidReason)
                    ? AgentErrorCodeConstants.AGENT_DRAFT_EXPIRED
                    : AgentErrorCodeConstants.AGENT_DRAFT_INVALIDATED;
            return new ConfirmTxResult(null, new TxFailure(code, code.msg()));
        }
        CourseTaskEvaluationVO evaluation = evaluationService.publishEvaluationInLockedTx(
                actor, ctx, courseId, draft.getTargetTaskId(), draft.getSubmissionId(),
                score, feedback, meta, requestPath);
        boolean modified = !Objects.equals(feedback, draft.getOriginalFeedback());
        int updated = draftMapper.updateAcceptedFeedback(courseId, draftId, feedback, modified,
                Long.valueOf(evaluation.getId()), actor.getUserId(), now, now);
        if (updated != 1) {
            throw new ServiceException(AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT);
        }
        AgentDraft accepted = draftMapper.selectAnyById(draftId);
        recordDraftAudit(AuditEventType.AGENT_DRAFT_CONFIRMED, actor, ctx, accepted,
                "ACCEPTED", Long.valueOf(evaluation.getId()), null, now, meta, requestPath);
        AgentFeedbackDecisionVO decision = buildDecision(accepted, null);
        decision.setEvaluation(evaluation);
        decision.setEvaluationId(evaluation.getId());
        return new ConfirmTxResult(decision, null);
    }

    @Override
    public AgentFeedbackDecisionVO rejectFeedbackDraft(LoginUser actor,
                                                       Long courseId,
                                                       Long draftId,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        if (draftId == null || draftId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "草案编号无效");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        ConfirmTxResult result;
        try {
            result = tx.execute(status -> rejectInTx(actor, courseId, draftId, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordDeniedException(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[agent-feedback][db error rejecting draft draftId={} err={}]",
                    draftId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (result == null) {
            throw new ServiceException(AgentErrorCodeConstants.AGENT_DRAFT_NOT_FOUND);
        }
        if (result.failure() != null) {
            throw new ServiceException(result.failure().errorCode(), result.failure().message());
        }
        return result.decision();
    }

    private ConfirmTxResult rejectInTx(LoginUser actor,
                                       Long courseId,
                                       Long draftId,
                                       HttpRequestMeta meta,
                                       String requestPath) {
        CourseAccessContext ctx = accessGuard.lockTeacherInTx(
                actor, courseId, "REJECT_AGENT_FEEDBACK", REJECT_PERMISSIONS, meta, requestPath);
        AgentDraft draft = loadOwnedFeedbackDraftForUpdate(actor, ctx, courseId, draftId,
                "REJECT_AGENT_FEEDBACK", meta, requestPath);
        if (AgentDraftStatus.REJECTED.name().equals(draft.getStatus())) {
            return new ConfirmTxResult(buildDecision(draft, null), null);
        }
        if (!AgentDraftStatus.PENDING.name().equals(draft.getStatus())) {
            return new ConfirmTxResult(null, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT,
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT.msg()));
        }
        LocalDateTime now = nowUtc();
        String invalidReason = validateDraftStillEffective(ctx, draft, now);
        if (invalidReason != null) {
            draftMapper.updateInvalidated(courseId, draftId, invalidReason, actor.getUserId(), now, now);
            draft.setStatus(AgentDraftStatus.INVALIDATED.name());
            draft.setInvalidatedReason(invalidReason);
            draft.setDecidedBy(actor.getUserId());
            draft.setDecidedAt(now);
            recordDraftAudit(AuditEventType.AGENT_DRAFT_INVALIDATED, actor, ctx, draft,
                    "INVALIDATED", null, invalidReason, now, meta, requestPath);
            ErrorCode code = "EXPIRED".equals(invalidReason)
                    ? AgentErrorCodeConstants.AGENT_DRAFT_EXPIRED
                    : AgentErrorCodeConstants.AGENT_DRAFT_INVALIDATED;
            return new ConfirmTxResult(null, new TxFailure(code, code.msg()));
        }
        int updated = draftMapper.updateRejectedFeedback(courseId, draftId,
                draft.getOriginalFeedback(), actor.getUserId(), now, now);
        if (updated != 1) {
            return new ConfirmTxResult(null, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT,
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT.msg()));
        }
        AgentDraft rejected = draftMapper.selectAnyById(draftId);
        recordDraftAudit(AuditEventType.AGENT_DRAFT_REJECTED, actor, ctx, rejected,
                "REJECTED", null, null, now, meta, requestPath);
        return new ConfirmTxResult(buildDecision(rejected, null), null);
    }

    @Override
    public AgentDraftVO regenerateFeedbackDraft(LoginUser actor,
                                                Long courseId,
                                                Long draftId,
                                                HttpRequestMeta meta,
                                                String requestPath) {
        if (draftId == null || draftId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "草案编号无效");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        RegenerateTxResult result;
        try {
            result = tx.execute(status -> regenerateInTx(actor, courseId, draftId, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordDeniedException(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[agent-feedback][db error regenerating draft draftId={} err={}]",
                    draftId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (result == null) {
            throw new ServiceException(AgentErrorCodeConstants.AGENT_DRAFT_NOT_FOUND);
        }
        if (result.failure() != null) {
            throw new ServiceException(result.failure().errorCode(), result.failure().message());
        }
        return generateInternal(actor, courseId, result.taskId(), result.submissionId(), meta, requestPath);
    }

    private RegenerateTxResult regenerateInTx(LoginUser actor,
                                              Long courseId,
                                              Long draftId,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        CourseAccessContext ctx = accessGuard.lockTeacherInTx(
                actor, courseId, "REGENERATE_AGENT_FEEDBACK", GENERATE_PERMISSIONS, meta, requestPath);
        AgentDraft draft = loadOwnedFeedbackDraftForUpdate(actor, ctx, courseId, draftId,
                "REGENERATE_AGENT_FEEDBACK", meta, requestPath);
        if (!AgentDraftStatus.PENDING.name().equals(draft.getStatus())) {
            return new RegenerateTxResult(null, null, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT,
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT.msg()));
        }
        if (!switchService.isEnabled(courseId)) {
            return new RegenerateTxResult(null, null, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DISABLED, AgentErrorCodeConstants.AGENT_DISABLED.msg()));
        }
        LocalDateTime now = nowUtc();
        String invalidReason = validateDraftStillEffective(ctx, draft, now);
        String reason = invalidReason == null ? "REGENERATED" : invalidReason;
        int updated = draftMapper.updateInvalidated(courseId, draftId, reason, actor.getUserId(), now, now);
        if (updated != 1) {
            return new RegenerateTxResult(null, null, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT,
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT.msg()));
        }
        AgentDraft invalidated = draftMapper.selectAnyById(draftId);
        recordDraftAudit(AuditEventType.AGENT_DRAFT_INVALIDATED, actor, ctx, invalidated,
                "INVALIDATED", null, reason, now, meta, requestPath);
        return new RegenerateTxResult(draft.getTargetTaskId(), draft.getSubmissionId(), null);
    }

    private AgentDraft loadOwnedFeedbackDraftForUpdate(LoginUser actor,
                                                       CourseAccessContext ctx,
                                                       Long courseId,
                                                       Long draftId,
                                                       String action,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        AgentDraft any = draftMapper.selectAnyById(draftId);
        if (any == null || !Objects.equals(any.getCourseId(), courseId)) {
            throw accessGuard.deniedException(actor, courseId, ctx.course().getCourseNo(),
                    action, CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath, "AGENT_DRAFT");
        }
        if (!Objects.equals(any.getCreatedBy(), actor.getUserId())) {
            throw accessGuard.deniedException(actor, courseId, ctx.course().getCourseNo(),
                    action, "AGENT_DRAFT_OWNER_MISMATCH", meta, requestPath, "AGENT_DRAFT");
        }
        if (!AgentScene.SUBMISSION_FEEDBACK.name().equals(any.getScene())) {
            throw new ServiceException(AgentErrorCodeConstants.AGENT_DRAFT_NOT_FOUND);
        }
        AgentDraft draft = draftMapper.selectByIdForUpdate(courseId, draftId);
        if (draft == null) {
            throw accessGuard.deniedException(actor, courseId, ctx.course().getCourseNo(),
                    action, CourseAccessService.REASON_RESOURCE_MISMATCH, meta, requestPath, "AGENT_DRAFT");
        }
        return draft;
    }

    private String validateDraftStillEffective(CourseAccessContext ctx, AgentDraft draft, LocalDateTime now) {
        if (!now.isBefore(draft.getExpiresAt())) {
            return "EXPIRED";
        }
        if (!Objects.equals(ctx.member().getJoinedAt(), draft.getMemberJoinedAt())
                || !CourseMemberRole.TEACHER.name().equals(draft.getMemberRole())) {
            return "MEMBER_CHANGED";
        }
        CourseTask task = taskMapper.selectActiveByIdForUpdate(draft.getCourseId(), draft.getTargetTaskId());
        if (task == null
                || !CourseTaskStatus.PUBLISHED.name().equals(task.getStatus())
                || !TaskCompletionMode.SUBMISSION.name().equals(task.getCompletionMode())
                || !Objects.equals(task.getVersion(), draft.getTargetTaskVersion())) {
            return "TASK_CHANGED";
        }
        CourseTaskSubmission submission = submissionMapper.selectByKeyForUpdate(
                draft.getCourseId(), draft.getTargetTaskId(), draft.getStudentId());
        if (submission == null || !Objects.equals(submission.getId(), draft.getSubmissionId())) {
            return "SUBMISSION_CHANGED";
        }
        if (evaluationMapper.selectByKeyForUpdate(draft.getCourseId(), draft.getTargetTaskId(),
                draft.getStudentId()) != null) {
            return "EVALUATION_EXISTS";
        }
        List<AgentDraftEvidence> evidence = evidenceMapper.selectByDraftId(draft.getCourseId(), draft.getId());
        if (evidence == null || evidence.isEmpty()) {
            return "SOURCE_MISSING";
        }
        for (AgentDraftEvidence row : evidence) {
            CourseMaterial material = materialMapper.selectByIdForUpdate(row.getMaterialId());
            if (!materialSourceValid(material, draft.getCourseId(), row.getVersionId())
                    || !Objects.equals(material.getVersion(), row.getMaterialVersionNo())) {
                return "SOURCE_CHANGED";
            }
            CourseMaterialVersion version = versionMapper.selectInMaterialForUpdate(
                    draft.getCourseId(), row.getMaterialId(), row.getVersionId());
            if (!versionSourceValid(version)) {
                return "SOURCE_CHANGED";
            }
            if (evidenceMapper.countActiveEvidenceChunk(draft.getCourseId(), row.getMaterialId(),
                    row.getVersionId(), row.getChunkSetId(), row.getChunkId()) != 1) {
                return "SOURCE_CHANGED";
            }
        }
        return null;
    }

    private AgentFeedbackDecisionVO buildDecision(AgentDraft draft, CourseTaskEvaluation evaluation) {
        AgentFeedbackDecisionVO vo = new AgentFeedbackDecisionVO();
        vo.setDraftId(String.valueOf(draft.getId()));
        vo.setStatus(draft.getStatus());
        vo.setModified(Boolean.TRUE.equals(draft.getModified()));
        vo.setDecidedAt(UtcTimeUtils.formatUtc(draft.getDecidedAt()));
        vo.setSubmissionId(draft.getSubmissionId() == null ? null : String.valueOf(draft.getSubmissionId()));
        if (draft.getEvaluationId() != null) {
            vo.setEvaluationId(String.valueOf(draft.getEvaluationId()));
        }
        if (evaluation != null) {
            vo.setEvaluation(toEvaluationVO(evaluation));
            vo.setEvaluationId(String.valueOf(evaluation.getId()));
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

    private void recordDraftAudit(AuditEventType eventType,
                                  LoginUser actor,
                                  CourseAccessContext ctx,
                                  AgentDraft draft,
                                  String decision,
                                  Long evaluationId,
                                  String invalidatedReason,
                                  LocalDateTime now,
                                  HttpRequestMeta meta,
                                  String requestPath) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(draft.getCourseId()));
        detail.put("draftId", String.valueOf(draft.getId()));
        detail.put("runId", String.valueOf(draft.getRunId()));
        detail.put("scene", draft.getScene());
        detail.put("draftStatus", draft.getStatus());
        detail.put("decision", decision);
        detail.put("modified", Boolean.TRUE.equals(draft.getModified()));
        if (draft.getTargetTaskId() != null) {
            detail.put("taskId", String.valueOf(draft.getTargetTaskId()));
        }
        if (draft.getSubmissionId() != null) {
            detail.put("submissionId", String.valueOf(draft.getSubmissionId()));
        }
        if (draft.getStudentId() != null) {
            detail.put("studentId", String.valueOf(draft.getStudentId()));
        }
        if (evaluationId != null) {
            detail.put("evaluationId", String.valueOf(evaluationId));
        }
        if (invalidatedReason != null) {
            detail.put("invalidatedReason", invalidatedReason);
        }
        auditLogService.recordInCurrentTx(
                eventType,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                "SUCCESS",
                detail);
    }

    private AgentDraftVO toDraftVO(AgentDraft draft, List<AgentDraftEvidence> evidence) {
        AgentDraftVO vo = new AgentDraftVO();
        vo.setId(String.valueOf(draft.getId()));
        vo.setCourseId(String.valueOf(draft.getCourseId()));
        vo.setScene(draft.getScene());
        vo.setStatus(draft.getStatus());
        vo.setTargetTaskId(draft.getTargetTaskId() == null ? null : String.valueOf(draft.getTargetTaskId()));
        vo.setTargetTaskVersion(draft.getTargetTaskVersion());
        vo.setStudentId(draft.getStudentId() == null ? null : String.valueOf(draft.getStudentId()));
        vo.setSubmissionId(draft.getSubmissionId() == null ? null : String.valueOf(draft.getSubmissionId()));
        vo.setOriginalFeedback(draft.getOriginalFeedback());
        vo.setFinalFeedback(draft.getFinalFeedback());
        vo.setModified(Boolean.TRUE.equals(draft.getModified()));
        vo.setExpiresAt(UtcTimeUtils.formatUtc(draft.getExpiresAt()));
        vo.setCreateTime(UtcTimeUtils.formatUtc(draft.getCreateTime()));
        vo.setDecidedAt(UtcTimeUtils.formatUtc(draft.getDecidedAt()));
        vo.setInvalidatedReason(draft.getInvalidatedReason());
        vo.setEvaluationId(draft.getEvaluationId() == null ? null : String.valueOf(draft.getEvaluationId()));
        vo.setAudience(AUDIENCE);
        vo.setImpact(IMPACT);
        List<AgentEvidenceVO> items = new ArrayList<>();
        if (evidence != null) {
            for (AgentDraftEvidence row : evidence) {
                AgentEvidenceVO item = new AgentEvidenceVO();
                item.setRank(row.getEvidenceRank());
                item.setMaterialId(String.valueOf(row.getMaterialId()));
                item.setMaterialName(row.getMaterialName());
                item.setVersionId(String.valueOf(row.getVersionId()));
                item.setVersionNo(row.getVersionNo());
                item.setChunkId(String.valueOf(row.getChunkId()));
                item.setDisplayLocation(row.getDisplayLocation());
                item.setLocation(parseLocation(row.getLocation()));
                item.setSnippet(row.getSnippet());
                item.setCited(Boolean.TRUE.equals(row.getCited()));
                items.add(item);
            }
        }
        vo.setEvidence(items);
        return vo;
    }

    private Object parseLocation(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private FeedbackTarget requireFeedbackTarget(LoginUser actor,
                                                 AgentPrincipal principal,
                                                 Long courseId,
                                                 Long taskId,
                                                 Long submissionId,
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
        if (!CourseTaskStatus.PUBLISHED.name().equals(task.getStatus())) {
            if (CourseTaskStatus.WITHDRAWN.name().equals(task.getStatus())) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_WITHDRAWN);
            }
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_UPDATE_NOT_ALLOWED, "仅已发布任务可生成反馈");
        }
        if (!TaskCompletionMode.SUBMISSION.name().equals(task.getCompletionMode())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_COMPLETION_MODE_NOT_ALLOWED,
                    "仅作业型任务支持生成反馈");
        }
        CourseTaskSubmission submission = submissionMapper.selectByTaskAndId(courseId, taskId, submissionId);
        if (submission == null) {
            accessGuard.recordDenied(principal, action, CourseAccessService.REASON_RESOURCE_MISMATCH,
                    requestPath, "COURSE_TASK_SUBMISSION");
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        return new FeedbackTarget(task, submission);
    }

    private boolean taskEligibleForFeedback(CourseTask current, CourseTask original) {
        return current != null
                && !Boolean.TRUE.equals(current.getDeleted())
                && CourseTaskStatus.PUBLISHED.name().equals(current.getStatus())
                && TaskCompletionMode.SUBMISSION.name().equals(current.getCompletionMode())
                && Objects.equals(current.getVersion(), original.getVersion());
    }

    private boolean materialSourceValid(CourseMaterial material, Long courseId, Long versionId) {
        return material != null
                && Objects.equals(material.getCourseId(), courseId)
                && !Boolean.TRUE.equals(material.getDeleted())
                && material.getPurgedAt() == null
                && MaterialVisibility.ALL_COURSE.name().equals(material.getVisibility())
                && Objects.equals(material.getCurrentVersionId(), versionId);
    }

    private static boolean versionSourceValid(CourseMaterialVersion version) {
        if (version == null
                || !MaterialVersionState.CURRENT.name().equals(version.getState())
                || !MaterialIndexStatus.READY.name().equals(version.getIndexStatus())) {
            return false;
        }
        String hidden = version.getHiddenContentStatus();
        return MaterialHiddenContentStatus.CLEAR.name().equals(hidden)
                || (MaterialHiddenContentStatus.HIDDEN_DETECTED.name().equals(hidden)
                && version.getHiddenConfirmedBy() != null && version.getHiddenConfirmedAt() != null);
    }

    private boolean addEvidence(List<EvidenceItem> evidence, RetrievedChunk chunk) {
        if (chunk == null || chunk.getChunkId() == null || evidence.size() >= properties.getMaxEvidence()) {
            return false;
        }
        for (EvidenceItem existing : evidence) {
            if (Objects.equals(existing.chunk.getChunkId(), chunk.getChunkId())) {
                return false;
            }
        }
        evidence.add(new EvidenceItem(chunk));
        return true;
    }

    private List<AgentPromptBuilder.PromptEvidence> toPromptEvidence(List<EvidenceItem> evidence) {
        List<AgentPromptBuilder.PromptEvidence> result = new ArrayList<>();
        for (int i = 0; i < evidence.size(); i++) {
            RetrievedChunk chunk = evidence.get(i).chunk;
            result.add(new AgentPromptBuilder.PromptEvidence(
                    i + 1,
                    chunk.getMaterialName(),
                    chunk.getVersionNo() == null ? 1 : chunk.getVersionNo(),
                    chunk.getDisplayLocation(),
                    chunk.getContent()));
        }
        return result;
    }

    private void recordToolCall(RunState state,
                                AgentPrincipal principal,
                                String toolName,
                                int roundNo,
                                int callNo,
                                String status,
                                String failureCode,
                                Integer queryLength,
                                Integer resultCount,
                                long durationMs) {
        try {
            AgentToolCall call = new AgentToolCall();
            call.setRunId(state.runId);
            call.setCourseId(principal.courseId());
            call.setToolName(toolName);
            call.setRoundNo(Math.max(1, roundNo));
            call.setCallNo(Math.max(1, callNo));
            call.setStatus(status);
            call.setFailureCode(failureCode != null && failureCode.length() > 64
                    ? failureCode.substring(0, 64) : failureCode);
            call.setQueryLength(queryLength);
            call.setResultCount(resultCount);
            call.setDurationMs((int) Math.min(Integer.MAX_VALUE, Math.max(0L, durationMs)));
            call.setOccurredAt(nowUtc());
            toolCallMapper.insertToolCall(call);
        } catch (RuntimeException ex) {
            log.warn("[agent-feedback][tool call log failed runId={} err={}]",
                    state.runId, ex.getClass().getSimpleName());
        }
    }

    private void failRun(RunState state,
                         AgentRunStatus status,
                         String failureCode,
                         String failureCategory,
                         ServiceException exception) {
        finalizeRun(state, status, failureCode, failureCategory);
        throw exception;
    }

    private void finalizeRun(RunState state,
                             AgentRunStatus status,
                             String failureCode,
                             String failureCategory) {
        if (state == null || state.finalized) {
            return;
        }
        state.finalized = true;
        try {
            runMapper.updateRunFinal(
                    state.runId,
                    status.name(),
                    truncateFailure(failureCode),
                    truncateFailure(failureCategory),
                    state.modelConfigId,
                    state.modelVersionId,
                    state.modelCalls,
                    state.toolCalls,
                    state.toolRounds,
                    (int) Math.min(Integer.MAX_VALUE, elapsedMs(state.startNanos)),
                    nowUtc());
        } catch (RuntimeException ex) {
            log.warn("[agent-feedback][run finalize failed runId={} err={}]",
                    state.runId, ex.getClass().getSimpleName());
        }
    }

    private String buildInitialQuery(CourseTask task) {
        StringBuilder text = new StringBuilder();
        if (task.getTitle() != null) {
            text.append(task.getTitle()).append(' ');
        }
        if (task.getInstructions() != null && !task.getInstructions().isBlank()) {
            text.append(task.getInstructions()).append(' ');
        }
        if (task.getLearningObjective() != null && !task.getLearningObjective().isBlank()) {
            text.append(task.getLearningObjective()).append(' ');
        }
        String value = text.toString().strip();
        return value.length() > 2000 ? value.substring(0, 2000) : value;
    }

    private static Long parsePositiveId(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, field + " 不能为空");
        }
        try {
            long value = Long.parseLong(raw.strip());
            if (value <= 0) {
                throw new NumberFormatException("non-positive");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, field + " 必须为正整数");
        }
    }

    private static String sanitizeToolName(String raw) {
        AgentToolName tool = AgentToolName.fromModelName(raw);
        return tool == null ? "UNKNOWN" : tool.name();
    }

    private static boolean isTooManyRequests(ServiceException ex) {
        return ex.getCode() != null && ex.getCode() == GlobalErrorCodeConstants.TOO_MANY_REQUESTS.code();
    }

    private static boolean isServiceUnavailable(ServiceException ex) {
        return ex.getCode() != null && ex.getCode() == GlobalErrorCodeConstants.SERVICE_UNAVAILABLE.code();
    }

    private static String truncateFailure(String value) {
        if (value == null) {
            return null;
        }
        return value.length() > 64 ? value.substring(0, 64) : value;
    }

    private static Double clampSimilarity(Double value) {
        if (value == null || Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0;
        }
        return Math.max(-1.0, Math.min(1.0, value));
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    private record FeedbackTarget(CourseTask task, CourseTaskSubmission submission) {
    }

    @PreDestroy
    public void shutdown() {
        try {
            deadlineScheduler.shutdownNow();
        } catch (RuntimeException ignored) {
            // ignore shutdown race
        }
    }
}
