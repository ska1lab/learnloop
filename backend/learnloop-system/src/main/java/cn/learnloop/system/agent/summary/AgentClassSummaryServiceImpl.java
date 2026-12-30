package cn.learnloop.system.agent.summary;

import cn.learnloop.common.exception.ErrorCode;
import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AgentErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.agent.config.AgentProperties;
import cn.learnloop.system.agent.domain.entity.AgentRun;
import cn.learnloop.system.agent.domain.enums.AgentRunStatus;
import cn.learnloop.system.agent.domain.enums.AgentScene;
import cn.learnloop.system.agent.mapper.AgentRunMapper;
import cn.learnloop.system.agent.mapper.SummaryDraftMapper;
import cn.learnloop.system.agent.service.AgentAccessGuard;
import cn.learnloop.system.agent.service.AgentChatGateway;
import cn.learnloop.system.agent.service.AgentCourseSwitchService;
import cn.learnloop.system.agent.service.AgentPrincipal;
import cn.learnloop.system.agent.service.AgentRuntimeGuard;
import cn.learnloop.system.agent.support.AgentOutputParser;
import cn.learnloop.system.agent.support.AgentProfileRegistry;
import cn.learnloop.system.agent.support.AgentProfileRegistry.AgentProfile;
import cn.learnloop.system.agent.support.AgentPromptBuilder;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.service.model.AiCallControl;
import cn.learnloop.system.ai.service.model.AiCallResult;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.analytics.ICourseAnalyticsService;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * M4 MVP-05 教师班级学情摘要助手：只读取 M2 本课班级聚合统计，确认后仅教师可见最近结果。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentClassSummaryServiceImpl implements IClassSummaryAgentService {

    private static final String SCENE = AgentScene.CLASS_SUMMARY.name();
    private static final String AUDIENCE = "TEACHER";
    private static final String IMPACT = "确认后仅在本课教师学情页显示为最近一次内部摘要，不向学生发布；不改变任何任务或学习数据。";

    private final AgentAccessGuard accessGuard;
    private final AgentCourseSwitchService switchService;
    private final AgentRuntimeGuard runtimeGuard;
    private final AgentProfileRegistry profileRegistry;
    private final AgentPromptBuilder promptBuilder;
    private final AgentOutputParser outputParser;
    private final AgentChatGateway chatGateway;
    private final ICourseAnalyticsService analyticsService;
    private final AgentProperties properties;
    private final AgentRunMapper runMapper;
    private final SummaryDraftMapper draftMapper;
    private final AuditLogService auditLogService;
    private final CourseAccessService courseAccessService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    private record TxFailure(ErrorCode errorCode, String message) {
    }

    private record ConfirmTxResult(ClassSummaryDecisionVO decision, TxFailure failure) {
    }

    private record RegenerateResult(boolean regenerated, TxFailure failure) {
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
        int modelCalls;
        Long modelConfigId;
        Long modelVersionId;
        boolean finalized;

        RunState(long runId, long startNanos) {
            this.runId = runId;
            this.startNanos = startNanos;
        }
    }

    @Override
    public ClassSummaryDraftVO generate(SummaryRequest r) {
        requireRequest(r);
        AgentPrincipal principal = accessGuard.requireTeacherWithPermissions(
                r.actor(), r.courseId(), summaryPermissions(), AgentAccessGuard.ONGOING_ONLY,
                "GENERATE_CLASS_SUMMARY", r.meta(), r.path());
        AgentProfile profile = profileRegistry.resolve(principal.memberRole(), AgentScene.CLASS_SUMMARY);
        if (profile == null) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        LocalDateTime startedAt = nowUtc();
        AgentRun run = new AgentRun();
        run.setCourseId(r.courseId());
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
        RunState state = new RunState(run.getId(), System.nanoTime());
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
                return executeGeneration(state, r, principal, profile);
            }
        } catch (ServiceException ex) {
            if (!state.finalized) {
                finalizeRun(state, AgentRunStatus.FAILED,
                        isServiceUnavailable(ex) ? "DEPENDENCY_UNAVAILABLE" : "AGENT_FAILED", null);
            }
            throw ex;
        } catch (DataAccessException ex) {
            if (!state.finalized) {
                finalizeRun(state, AgentRunStatus.FAILED, "DATABASE_UNAVAILABLE", null);
            }
            log.warn("[agent-summary][run database error runId={} err={}]",
                    state.runId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        } catch (RuntimeException ex) {
            if (!state.finalized) {
                finalizeRun(state, AgentRunStatus.FAILED, "AGENT_INTERNAL_ERROR", null);
            }
            log.warn("[agent-summary][run unexpected error runId={} err={}]",
                    state.runId, ex.getClass().getSimpleName());
            throw new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED);
        }
    }

    private ClassSummaryDraftVO executeGeneration(RunState state,
                                                  SummaryRequest r,
                                                  AgentPrincipal principal,
                                                  AgentProfile profile) {
        if (!switchService.isEnabled(principal.courseId())) {
            failRun(state, AgentRunStatus.FAILED, "COURSE_DISABLED", null,
                    new ServiceException(AgentErrorCodeConstants.AGENT_DISABLED));
        }
        AiCallControl control = new AiCallControl();
        Duration timeout = properties.getRunTimeout();
        control.setRemainingBudget(timeout);
        try {
            CourseAnalyticsOverviewVO overview = analyticsService.getOverview(
                    r.actor(), r.courseId(), null, r.meta(), r.path());
            String basisJson = basisJson(overview);
            ensureNotTimedOut(state, control);
            recheckRuntime(state, principal, control, r.path());
            AgentPromptBuilder.PromptSpec spec = promptBuilder.buildSummary(profile, basisJson);
            AiCallResult<String> result = chatGateway.generate(
                    spec, AiCallPurpose.AGENT_GENERATION, String.valueOf(state.runId),
                    control, "agent-class-summary");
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
            ensureNotTimedOut(state, control);
            AgentOutputParser.SummaryResult parsed = outputParser.parseSummary(result.value());
            if (!parsed.valid()) {
                failRun(state, AgentRunStatus.FAILED, "OUTPUT_INVALID", parsed.errorCode(),
                        new ServiceException(AgentErrorCodeConstants.AGENT_OUTPUT_INVALID));
            }
            recheckRuntime(state, principal, control, r.path());
            ClassSummaryDraft saved = persistDraft(state, r, principal, overview, parsed.summary(), control);
            finalizeRun(state, AgentRunStatus.SUCCEEDED, null, null);
            return toDraftVO(saved);
        } catch (PersistFailure ex) {
            finalizeRun(state, AgentRunStatus.FAILED, ex.failureCode, ex.failureCategory);
            throw ex.serviceException;
        } finally {
            control.cancel();
        }
    }

    private ClassSummaryDraft persistDraft(RunState state,
                                           SummaryRequest r,
                                           AgentPrincipal principal,
                                           CourseAnalyticsOverviewVO overview,
                                           String summary,
                                           AiCallControl control) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        ClassSummaryDraft saved;
        try {
            saved = tx.execute(status -> {
                CourseAccessContext ctx = accessGuard.lockTeacherInTx(
                        r.actor(), r.courseId(), "GENERATE_CLASS_SUMMARY",
                        summaryPermissions(), AgentAccessGuard.ONGOING_ONLY, r.meta(), r.path());
                if (!switchService.isEnabled(r.courseId())) {
                    throw new PersistFailure("COURSE_DISABLED", null,
                            new ServiceException(AgentErrorCodeConstants.AGENT_DISABLED));
                }
                ensureNotTimedOut(state, control);
                if (!Objects.equals(ctx.member().getJoinedAt(), principal.memberJoinedAt())) {
                    throw new PersistFailure("MEMBER_CHANGED", "MEMBER_CHANGED",
                            new ServiceException(GlobalErrorCodeConstants.FORBIDDEN));
                }
                CourseAnalyticsOverviewVO fresh = analyticsService.getOverview(
                        r.actor(), r.courseId(), null, r.meta(), r.path());
                if (!Objects.equals(fingerprint(overview), fingerprint(fresh))) {
                    throw new PersistFailure("SOURCE_CHANGED", "SOURCE_CHANGED",
                            new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED,
                                    "班级学情统计已更新，请重新生成学情摘要"));
                }
                LocalDateTime now = nowUtc();
                Long draftId = draftMapper.insert(
                        r.courseId(), principal.userId(), ctx.member().getJoinedAt(), state.runId,
                        summary, basisJson(overview),
                        now.plus(properties.getDraftTtl()), now);
                if (draftId == null) {
                    throw new PersistFailure("DRAFT_SAVE_FAILED", null,
                            new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED));
                }
                draftMapper.invalidateOtherPending(r.courseId(), principal.userId(), draftId,
                        "REGENERATED", principal.userId(), now);
                return draftMapper.findAnyById(draftId);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordDeniedException(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (saved == null) {
            throw new PersistFailure("DRAFT_SAVE_FAILED", null,
                    new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED));
        }
        return saved;
    }

    @Override
    public ClassSummaryStateVO state(SummaryRequest r) {
        requireRequest(r);
        accessGuard.requireTeacherReader(
                r.actor(), r.courseId(), summaryPermissions(),
                "VIEW_CLASS_SUMMARY", r.meta(), r.path());
        ClassSummaryDraft latest = draftMapper.selectLatestAccepted(r.courseId());
        ClassSummaryDraft pending = draftMapper.selectOwnPending(r.courseId(), r.userId());
        return new ClassSummaryStateVO(
                latest == null ? null : toLatestVO(latest),
                pending == null ? null : toDraftVO(pending));
    }

    @Override
    public ClassSummaryDecisionVO confirm(SummaryRequest r, Long draftId, ConfirmBO body) {
        requireRequest(r);
        if (body == null || body.summary() == null || body.summary().strip().isEmpty()
                || body.summary().strip().length() > 5000) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "摘要内容不能为空且不超过 5000 个字符");
        }
        if (draftId == null || draftId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "草案编号无效");
        }
        String summary = body.summary().strip();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        ConfirmTxResult result;
        try {
            result = tx.execute(status -> confirmInTx(r, draftId, summary));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (result == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (result.failure() != null) {
            throw new ServiceException(result.failure().errorCode(), result.failure().message());
        }
        return result.decision();
    }

    private ConfirmTxResult confirmInTx(SummaryRequest r, Long draftId, String summary) {
        CourseAccessContext ctx = accessGuard.lockTeacherInTx(
                r.actor(), r.courseId(), "CONFIRM_CLASS_SUMMARY_DRAFT",
                summaryPermissions(), AgentAccessGuard.ONGOING_ONLY, r.meta(), r.path());
        ClassSummaryDraft draft = requireOwnDraftForUpdate(r, ctx, draftId, "CONFIRM_CLASS_SUMMARY_DRAFT");
        if ("ACCEPTED".equals(draft.status())) {
            if (!Objects.equals(draft.finalSummary(), summary)) {
                return failure(AgentErrorCodeConstants.AGENT_DRAFT_ALREADY_DECIDED);
            }
            return new ConfirmTxResult(toDecision(draft), null);
        }
        if ("REJECTED".equals(draft.status())) {
            return failure(AgentErrorCodeConstants.AGENT_DRAFT_ALREADY_DECIDED);
        }
        if ("INVALIDATED".equals(draft.status())) {
            return failure(AgentErrorCodeConstants.AGENT_DRAFT_INVALIDATED);
        }
        if (!switchService.isEnabled(r.courseId())) {
            return failure(AgentErrorCodeConstants.AGENT_DISABLED);
        }
        LocalDateTime now = nowUtc();
        String invalidReason = validateDraftStillEffective(r, r.actor(), ctx, draft, now);
        if (invalidReason != null) {
            return invalidateAndFail(r, ctx, draft, invalidReason, now);
        }
        boolean modified = !Objects.equals(draft.originalSummary(), summary);
        if (draftMapper.accept(r.courseId(), draftId, r.userId(), summary, modified, r.userId(), now) != 1) {
            return failure(AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT);
        }
        ClassSummaryDraft accepted = draftMapper.findAnyById(draftId);
        recordAudit(AuditEventType.AGENT_DRAFT_CONFIRMED, r, accepted, "ACCEPTED", modified, null);
        return new ConfirmTxResult(toDecision(accepted), null);
    }

    @Override
    public ClassSummaryDecisionVO reject(SummaryRequest r, Long draftId) {
        requireRequest(r);
        if (draftId == null || draftId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "草案编号无效");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        ConfirmTxResult result;
        try {
            result = tx.execute(status -> rejectInTx(r, draftId));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (result == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (result.failure() != null) {
            throw new ServiceException(result.failure().errorCode(), result.failure().message());
        }
        return result.decision();
    }

    private ConfirmTxResult rejectInTx(SummaryRequest r, Long draftId) {
        CourseAccessContext ctx = accessGuard.lockTeacherInTx(
                r.actor(), r.courseId(), "REJECT_CLASS_SUMMARY_DRAFT",
                summaryPermissions(), AgentAccessGuard.ONGOING_ONLY, r.meta(), r.path());
        ClassSummaryDraft draft = requireOwnDraftForUpdate(r, ctx, draftId, "REJECT_CLASS_SUMMARY_DRAFT");
        if ("REJECTED".equals(draft.status())) {
            return new ConfirmTxResult(toDecision(draft), null);
        }
        if (!"PENDING".equals(draft.status())) {
            return failure(AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT);
        }
        LocalDateTime now = nowUtc();
        String invalidReason = validateDraftStillEffective(r, r.actor(), ctx, draft, now);
        if (invalidReason != null) {
            return invalidateAndFail(r, ctx, draft, invalidReason, now);
        }
        if (draftMapper.reject(r.courseId(), draftId, r.userId(), r.userId(), now) != 1) {
            return failure(AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT);
        }
        ClassSummaryDraft rejected = draftMapper.findAnyById(draftId);
        recordAudit(AuditEventType.AGENT_DRAFT_REJECTED, r, rejected, "REJECTED", false, null);
        return new ConfirmTxResult(toDecision(rejected), null);
    }

    @Override
    public ClassSummaryDraftVO regenerate(SummaryRequest r, Long draftId) {
        requireRequest(r);
        if (draftId == null || draftId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "草案编号无效");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        RegenerateResult result;
        try {
            result = tx.execute(status -> regenerateInTx(r, draftId));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (result == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (result.failure() != null) {
            throw new ServiceException(result.failure().errorCode(), result.failure().message());
        }
        if (!result.regenerated()) {
            throw new ServiceException(AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT);
        }
        return generate(r);
    }

    private RegenerateResult regenerateInTx(SummaryRequest r, Long draftId) {
        CourseAccessContext ctx = accessGuard.lockTeacherInTx(
                r.actor(), r.courseId(), "REGENERATE_CLASS_SUMMARY_DRAFT",
                summaryPermissions(), AgentAccessGuard.ONGOING_ONLY, r.meta(), r.path());
        ClassSummaryDraft draft = requireOwnDraftForUpdate(r, ctx, draftId, "REGENERATE_CLASS_SUMMARY_DRAFT");
        if (!"PENDING".equals(draft.status())) {
            return new RegenerateResult(false, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT,
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT.msg()));
        }
        if (!switchService.isEnabled(r.courseId())) {
            return new RegenerateResult(false, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DISABLED, AgentErrorCodeConstants.AGENT_DISABLED.msg()));
        }
        LocalDateTime now = nowUtc();
        String invalidReason = validateDraftStillEffective(r, r.actor(), ctx, draft, now);
        String reason = invalidReason == null ? "REGENERATED" : invalidReason;
        if (draftMapper.invalidate(r.courseId(), draftId, reason, r.userId(), now) != 1) {
            return new RegenerateResult(false, new TxFailure(
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT,
                    AgentErrorCodeConstants.AGENT_DRAFT_STATE_CONFLICT.msg()));
        }
        ClassSummaryDraft invalidated = draftMapper.findAnyById(draftId);
        recordAudit(AuditEventType.AGENT_DRAFT_INVALIDATED, r, invalidated, "INVALIDATED", false, reason);
        if (invalidReason != null) {
            ErrorCode code = "EXPIRED".equals(invalidReason)
                    ? AgentErrorCodeConstants.AGENT_DRAFT_EXPIRED
                    : AgentErrorCodeConstants.AGENT_DRAFT_INVALIDATED;
            return new RegenerateResult(false, new TxFailure(code, code.msg()));
        }
        return new RegenerateResult(true, null);
    }

    private ClassSummaryDraft requireOwnDraftForUpdate(SummaryRequest r,
                                                       CourseAccessContext ctx,
                                                       Long draftId,
                                                       String action) {
        ClassSummaryDraft any = draftMapper.findAnyById(draftId);
        if (any == null || !Objects.equals(any.courseId(), r.courseId())) {
            throw accessGuard.deniedException(r.actor(), r.courseId(), ctx.course().getCourseNo(),
                    action, CourseAccessService.REASON_RESOURCE_MISMATCH,
                    r.meta(), r.path(), "AGENT_DRAFT");
        }
        if (!Objects.equals(any.createdBy(), r.userId())) {
            throw accessGuard.deniedException(r.actor(), r.courseId(), ctx.course().getCourseNo(),
                    action, "AGENT_DRAFT_OWNER_MISMATCH", r.meta(), r.path(), "AGENT_DRAFT");
        }
        ClassSummaryDraft draft = draftMapper.findForUpdate(r.courseId(), draftId);
        if (draft == null) {
            throw accessGuard.deniedException(r.actor(), r.courseId(), ctx.course().getCourseNo(),
                    action, CourseAccessService.REASON_RESOURCE_MISMATCH,
                    r.meta(), r.path(), "AGENT_DRAFT");
        }
        return draft;
    }

    private String validateDraftStillEffective(SummaryRequest r,
                                               LoginUser actor,
                                               CourseAccessContext ctx,
                                               ClassSummaryDraft draft,
                                               LocalDateTime now) {
        if (!now.isBefore(draft.expiresAt())) {
            return "EXPIRED";
        }
        if (!Objects.equals(ctx.member().getJoinedAt(), draft.memberJoinedAt())
                || !"TEACHER".equals(draft.memberRole())) {
            return "MEMBER_CHANGED";
        }
        JsonNode storedBasis = parseJson(draft.summaryBasis());
        JsonNode storedHash = storedBasis == null || !storedBasis.isObject()
                ? null : storedBasis.get("factsHash");
        if (storedHash == null || !storedHash.isString() || storedHash.asString().isBlank()) {
            return "SOURCE_CHANGED";
        }
        CourseAnalyticsOverviewVO current = analyticsService.getOverview(
                actor, r.courseId(), null, r.meta(), r.path());
        return Objects.equals(storedHash.asString(), fingerprint(current)) ? null : "SOURCE_CHANGED";
    }

    private ConfirmTxResult invalidateAndFail(SummaryRequest r,
                                              CourseAccessContext ctx,
                                              ClassSummaryDraft draft,
                                              String reason,
                                              LocalDateTime now) {
        draftMapper.invalidate(r.courseId(), draft.id(), reason, r.userId(), now);
        ClassSummaryDraft invalidated = draftMapper.findAnyById(draft.id());
        recordAudit(AuditEventType.AGENT_DRAFT_INVALIDATED, r, invalidated, "INVALIDATED", false, reason);
        ErrorCode code = "EXPIRED".equals(reason)
                ? AgentErrorCodeConstants.AGENT_DRAFT_EXPIRED
                : AgentErrorCodeConstants.AGENT_DRAFT_INVALIDATED;
        return new ConfirmTxResult(null, new TxFailure(code, code.msg()));
    }

    private void recordAudit(AuditEventType eventType,
                             SummaryRequest r,
                             ClassSummaryDraft draft,
                             String decision,
                             boolean modified,
                             String invalidatedReason) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(draft.courseId()));
        detail.put("draftId", String.valueOf(draft.id()));
        if (draft.runId() != null) {
            detail.put("runId", String.valueOf(draft.runId()));
        }
        detail.put("scene", draft.scene());
        detail.put("draftStatus", draft.status());
        detail.put("decision", decision);
        detail.put("modified", modified);
        if (invalidatedReason != null) {
            detail.put("invalidatedReason", invalidatedReason);
        }
        auditLogService.recordInCurrentTx(
                eventType,
                r.userId(),
                null,
                r.actor().getSessionId(),
                r.actor().getClientType(),
                r.meta() == null ? null : r.meta().clientIp(),
                true,
                "SUCCESS",
                detail);
    }

    private ClassSummaryDraftVO toDraftVO(ClassSummaryDraft draft) {
        JsonNode basis = parseJson(draft.summaryBasis());
        String asOf = metaText(basis, "asOf");
        String metricVersion = metaText(basis, "metricVersion");
        String source = metaText(basis, "source");
        return new ClassSummaryDraftVO(
                String.valueOf(draft.id()),
                String.valueOf(draft.courseId()),
                draft.scene(),
                draft.status(),
                draft.originalSummary(),
                draft.finalSummary(),
                draft.modified(),
                asOf,
                metricVersion,
                source,
                basis,
                UtcTimeUtils.formatUtc(draft.expiresAt()),
                UtcTimeUtils.formatUtc(draft.createTime()),
                UtcTimeUtils.formatUtc(draft.decidedAt()),
                draft.invalidatedReason(),
                AUDIENCE,
                IMPACT);
    }

    private ClassSummaryLatestVO toLatestVO(ClassSummaryDraft draft) {
        JsonNode basis = parseJson(draft.summaryBasis());
        return new ClassSummaryLatestVO(
                String.valueOf(draft.id()),
                draft.finalSummary(),
                draft.modified(),
                UtcTimeUtils.formatUtc(draft.decidedAt()),
                metaText(basis, "asOf"),
                metaText(basis, "metricVersion"),
                metaText(basis, "source"));
    }

    private ClassSummaryDecisionVO toDecision(ClassSummaryDraft draft) {
        return new ClassSummaryDecisionVO(
                String.valueOf(draft.id()),
                draft.status(),
                draft.modified(),
                UtcTimeUtils.formatUtc(draft.decidedAt()),
                draft.finalSummary());
    }

    private static ConfirmTxResult failure(ErrorCode code) {
        return new ConfirmTxResult(null, new TxFailure(code, code.msg()));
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

    private void recheckRuntime(RunState state, AgentPrincipal principal, AiCallControl control, String path) {
        ensureNotTimedOut(state, control);
        String check = accessGuard.recheckRunPrincipal(principal, summaryPermissions());
        if (check != null) {
            accessGuard.recordDenied(principal, "AGENT_RUN", check, path, "AGENT_RUN");
            failRun(state, AgentRunStatus.FAILED, check, check,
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
                    0,
                    0,
                    (int) Math.min(Integer.MAX_VALUE, elapsedMs(state.startNanos)),
                    nowUtc());
        } catch (RuntimeException ex) {
            log.warn("[agent-summary][run finalize failed runId={} err={}]",
                    state.runId, ex.getClass().getSimpleName());
        }
    }

    private String basisJson(CourseAnalyticsOverviewVO overview) {
        Map<String, Object> basis = ClassSummaryFacts.basis(overview);
        basis.put("factsHash", fingerprint(overview));
        return writeJson(basis);
    }

    private String fingerprint(CourseAnalyticsOverviewVO overview) {
        String canonical = writeJson(ClassSummaryFacts.facts(overview));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (RuntimeException ex) {
            throw new ServiceException(AgentErrorCodeConstants.AGENT_RUN_FAILED);
        }
    }

    private JsonNode parseJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String metaText(JsonNode basis, String field) {
        if (basis == null || !basis.isObject()) {
            return null;
        }
        JsonNode meta = basis.get("meta");
        if (meta == null || !meta.isObject()) {
            return null;
        }
        JsonNode value = meta.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private static List<String> summaryPermissions() {
        return List.of(AgentAccessGuard.PERMISSION_SUMMARY_GENERATE,
                AgentAccessGuard.PERMISSION_ANALYTICS_QUERY);
    }

    private static void requireRequest(SummaryRequest request) {
        if (request == null || request.courseId() == null || request.courseId() <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "课程编号无效");
        }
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

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
