package cn.learnloop.system.agent.plan;

import cn.learnloop.common.exception.ErrorCode;
import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AgentErrorCodeConstants;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.system.agent.config.AgentProperties;
import cn.learnloop.system.agent.domain.entity.AgentRun;
import cn.learnloop.system.agent.domain.entity.AgentToolCall;
import cn.learnloop.system.agent.domain.enums.AgentScene;
import cn.learnloop.system.agent.domain.enums.AgentToolName;
import cn.learnloop.system.agent.mapper.AgentRunMapper;
import cn.learnloop.system.agent.mapper.AgentToolCallMapper;
import cn.learnloop.system.agent.mapper.PlanDraftMapper;
import cn.learnloop.system.agent.mapper.StudyPlanItemMapper;
import cn.learnloop.system.agent.mapper.StudyPlanMapper;
import cn.learnloop.system.agent.mapper.StudyPlanShareMapper;
import cn.learnloop.system.agent.mapper.StudyPlanSourceMapper;
import cn.learnloop.system.agent.record.AuthorizedMistakeTool;
import cn.learnloop.system.agent.record.RecordRequest;
import cn.learnloop.system.agent.service.AgentChatGateway;
import cn.learnloop.system.agent.service.AgentCourseSwitchService;
import cn.learnloop.system.agent.service.AgentRuntimeGuard;
import cn.learnloop.system.agent.support.AgentOutputParser;
import cn.learnloop.system.agent.support.AgentProfileRegistry;
import cn.learnloop.system.agent.support.AgentProfileRegistry.AgentProfile;
import cn.learnloop.system.agent.support.AgentPromptBuilder.PromptSpec;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.service.model.AiCallControl;
import cn.learnloop.system.ai.service.model.AiCallResult;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.UtcTimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.*;
import java.util.function.Function;

import static cn.learnloop.common.exception.enums.AgentErrorCodeConstants.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class StudyPlanAgentServiceImpl implements IStudyPlanAgentService {
    private final PlanAccess access;
    private final StudyPlanMapper plans;
    private final StudyPlanShareMapper shares;
    private final StudyPlanItemMapper items;
    private final StudyPlanSourceMapper sources;
    private final KnowledgePointMapper points;
    private final PlanDraftMapper drafts;
    private final PlanDraftDecisions decisions;
    private final PlanViewAssembler views;
    private final PlanPayloadCodec codec;
    private final StudyPlanRules rules;
    private final PlanPromptBuilder prompts;
    private final PlanToolExecutor toolExecutor;
    private final AuthorizedMistakeTool mistakeTool;
    private final AgentCourseSwitchService courseSwitch;
    private final AgentRuntimeGuard runtimeGuard;
    private final AgentProfileRegistry profiles;
    private final AgentChatGateway chatGateway;
    private final AgentOutputParser outputParser;
    private final AgentProperties properties;
    private final AgentRunMapper runs;
    private final AgentToolCallMapper toolCalls;
    private final ObjectMapper json;
    private final Clock clock;

    private record Setup(boolean adjustment, String goal, int budget, LocalDate startDate, LocalDate endDate,
                         StudyPlan targetPlan, List<StudyPlanItem> baselineItems, LocalDateTime joined,
                         Map<Long, Integer> selectedMistakes) {
    }

    private record PromptContext(StudyPlan plan, List<StudyPlanItem> planItems,
                                 Map<Long, PlanFacts.TaskFact> tasks,
                                 Map<Long, KnowledgePoint> points,
                                 List<KnowledgePoint> allPoints,
                                 List<PlanFacts.EvaluationFact> evaluations) {
    }

    private record SnapshotResult(Map<String, Object> map, String invalidReason) {
    }

    private record Basis(Map<Long, Integer> selectedMistakes, List<Long> pointIds,
                         Long basePlanId, Integer basePlanVersion, Object snapshot) {
    }

    private record TxResult(PlanDecisionVO decision, ErrorCode error, String message) {
    }

    private record RegenResult(PlanDraft draft, ErrorCode failure) {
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

    @Override
    public IStudyPlanService.PlanDraftVO generate(PlanRequest r, GenerateBO body) {
        if (body == null || !Boolean.TRUE.equals(body.authorized())) {
            throw bad("需明确授权本次模型处理");
        }
        String goal = rules.normalizeGoal(body.goal());
        int budget = rules.normalizeBudget(body.dailyBudgetMinutes());
        return generateInternal(r, goal, budget);
    }

    private IStudyPlanService.PlanDraftVO generateInternal(PlanRequest r, String goal, int budget) {
        LocalDate start = rules.today(clock);
        LocalDate end = start.plusDays(6);
        Setup setup = access.inCourse(r, true, true, ctx -> {
            if (!courseSwitch.isEnabled(r.courseId())) {
                throw new ServiceException(AGENT_DISABLED);
            }
            StudyPlan base = plans.selectActiveForUpdate(r.courseId(), r.userId());
            return new Setup(false, goal, budget, start, end, base, List.of(), ctx.member().getJoinedAt(), Map.of());
        });
        return runProtected(r, AgentScene.PLAN_GENERATION, setup,
                profiles.resolve("STUDENT", AgentScene.PLAN_GENERATION), null);
    }

    @Override
    public IStudyPlanService.PlanDraftVO adjust(PlanRequest r, AdjustBO body) {
        if (body == null || !Boolean.TRUE.equals(body.authorized())) {
            throw bad("需明确授权本次模型处理");
        }
        if (body.planVersion() == null || body.planVersion() < 1) {
            throw bad("计划版本无效");
        }
        List<MistakeRef> refs = body.mistakes() == null ? List.of() : body.mistakes();
        return adjustInternal(r, body.planVersion(), refs);
    }

    private IStudyPlanService.PlanDraftVO adjustInternal(PlanRequest r, int planVersion, List<MistakeRef> refs) {
        Map<Long, Integer> selected = new LinkedHashMap<>();
        for (MistakeRef ref : refs) {
            if (ref == null || ref.id() == null || ref.id() <= 0 || ref.version() == null || ref.version() < 1) {
                throw bad("授权错题参数无效");
            }
            if (selected.put(ref.id(), ref.version()) != null) {
                throw bad("授权错题不能重复");
            }
        }
        access.inCourse(r, true, true, ctx -> {
            if (!courseSwitch.isEnabled(r.courseId())) {
                throw new ServiceException(AGENT_DISABLED);
            }
            StudyPlan plan = plans.selectActiveForUpdate(r.courseId(), r.userId());
            if (plan == null) {
                throw new ServiceException(CourseErrorCodeConstants.STUDY_PLAN_NOT_FOUND);
            }
            if (plan.version() != planVersion) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
            }
            return plan.id();
        });
        AuthorizedMistakeTool.Selection selection = null;
        if (!selected.isEmpty()) {
            selection = mistakeTool.authorize(
                    new RecordRequest(r.actor(), r.courseId(), r.meta(), r.path()), selected);
        }
        try {
            Setup setup = access.inCourse(r, true, true, ctx -> {
                if (!courseSwitch.isEnabled(r.courseId())) {
                    throw new ServiceException(AGENT_DISABLED);
                }
                StudyPlan plan = plans.selectActiveForUpdate(r.courseId(), r.userId());
                if (plan == null) {
                    throw new ServiceException(CourseErrorCodeConstants.STUDY_PLAN_NOT_FOUND);
                }
                if (plan.version() != planVersion) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }
                List<StudyPlanItem> baseline = items.listByPlan(r.courseId(), plan.id());
                return new Setup(true, plan.goal(), plan.dailyBudgetMinutes(), plan.startDate(), plan.endDate(),
                        plan, baseline, ctx.member().getJoinedAt(), selected);
            });
            return runProtected(r, AgentScene.PLAN_ADJUSTMENT, setup,
                    profiles.resolve("STUDENT", AgentScene.PLAN_ADJUSTMENT), selection);
        } finally {
            if (selection != null) {
                selection.close();
            }
        }
    }

    private IStudyPlanService.PlanDraftVO runProtected(PlanRequest r, AgentScene scene, Setup setup,
                                                       AgentProfile profile,
                                                       AuthorizedMistakeTool.Selection selection) {
        if (profile == null) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        LocalDateTime startedAt = now();
        AgentRun run = new AgentRun();
        run.setCourseId(r.courseId());
        run.setUserId(r.userId());
        run.setMemberRole("STUDENT");
        run.setAuthSessionId(r.actor().getSessionId());
        run.setScene(scene.name());
        run.setStatus("RUNNING");
        run.setPointId(null);
        run.setModelCalls(0);
        run.setToolCalls(0);
        run.setToolRounds(0);
        run.setStartedAt(startedAt);
        try {
            runs.insertRun(run);
        } catch (DataAccessException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        RunState state = new RunState(run.getId(), System.nanoTime(), scene.name());
        try {
            try {
                runtimeGuard.assertRateLimitAllowed(r.userId());
            } catch (ServiceException ex) {
                finalizeRun(state, "FAILED", isTooManyRequests(ex) ? "RATE_LIMITED" : "DEPENDENCY_UNAVAILABLE", null);
                throw ex;
            }
            AgentRuntimeGuard.RunLease lease;
            try {
                lease = runtimeGuard.acquireConcurrency(r.userId());
            } catch (ServiceException ex) {
                finalizeRun(state, "FAILED", isTooManyRequests(ex) ? "CONCURRENT" : "DEPENDENCY_UNAVAILABLE", null);
                throw ex;
            }
            try (lease) {
                AiCallControl control = new AiCallControl();
                control.setRemainingBudget(properties.getRunTimeout());
                try {
                    return executeAgent(r, state, setup, profile, selection, control);
                } finally {
                    control.cancel();
                }
            }
        } catch (ServiceException ex) {
            if (!state.finalized) {
                boolean refused = Objects.equals(ex.getCode(), AGENT_INSUFFICIENT_EVIDENCE.code());
                String failure = refused ? "INSUFFICIENT_EVIDENCE"
                        : isServiceUnavailable(ex) ? "DEPENDENCY_UNAVAILABLE" : String.valueOf(ex.getCode());
                finalizeRun(state, refused ? "REFUSED" : "FAILED", failure, null);
            }
            throw ex;
        } catch (DataAccessException ex) {
            if (!state.finalized) {
                finalizeRun(state, "FAILED", "DATABASE_UNAVAILABLE", null);
            }
            log.warn("[study-plan-agent][db error runId={} err={}]", state.runId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        } catch (RuntimeException ex) {
            if (!state.finalized) {
                finalizeRun(state, "FAILED", "AGENT_INTERNAL_ERROR", null);
            }
            log.warn("[study-plan-agent][unexpected error runId={} err={}]", state.runId,
                    ex.getClass().getSimpleName());
            throw new ServiceException(AGENT_RUN_FAILED);
        }
    }

    private IStudyPlanService.PlanDraftVO executeAgent(PlanRequest r, RunState state, Setup setup,
                                                       AgentProfile profile,
                                                       AuthorizedMistakeTool.Selection selection,
                                                       AiCallControl control) {
        List<PlanPromptBuilder.ToolTranscript> transcript = new ArrayList<>();
        int maxRounds = Math.max(0, properties.getMaxToolRounds());
        int maxCalls = Math.max(1, properties.getMaxToolCalls());
        int maxTurns = maxRounds + 1;
        for (int turn = 0; turn < maxTurns; turn++) {
            ensureNotTimedOut(state, control);
            PromptContext pc = access.inCourse(r, true, true, ctx -> promptContext(r, ctx, setup));
            String currentPlanJson = setup.adjustment() ? planJson(pc.plan(), pc.planItems()) : "null";
            String tasksJson = tasksCatalog(pc.tasks());
            String pointsJson = pointsCatalog(pc.allPoints());
            String evalsJson = setup.adjustment() ? evaluationsCatalog(pc.evaluations()) : "[]";
            List<Long> mistakeIds = new ArrayList<>(setup.selectedMistakes().keySet());
            Collections.sort(mistakeIds);
            PromptSpec spec = prompts.build(profile, setup.adjustment(), setup.goal(), setup.budget(),
                    rules.today(clock), setup.startDate(), setup.endDate(), currentPlanJson, tasksJson,
                    pointsJson, evalsJson, mistakeIds, transcript, state.toolRounds, maxRounds);
            AiCallResult<String> result = chatGateway.generate(spec, AiCallPurpose.AGENT_GENERATION,
                    String.valueOf(state.runId), control, "agent-study-plan");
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
            var parsed = outputParser.parsePlan(result.value());
            if (!parsed.valid()) {
                failRun(state, "FAILED", "OUTPUT_INVALID", parsed.errorCode(),
                        new ServiceException(AGENT_OUTPUT_INVALID));
            }
            if ("insufficient".equals(parsed.action())) {
                failRun(state, "REFUSED", "INSUFFICIENT_EVIDENCE", null,
                        new ServiceException(AGENT_INSUFFICIENT_EVIDENCE,
                                "当前课程事实依据不足，无法生成学习计划建议"));
            }
            if ("tool".equals(parsed.action())) {
                var toolAction = parsed.tool();
                if (!Boolean.TRUE.equals(toolAction.validArguments())) {
                    recordToolCall(state, r, sanitizeTool(toolAction.toolName()), state.toolRounds + 1,
                            state.toolCalls + 1, "DENIED",
                            toolAction.errorCode() == null ? "TOOL_ARGUMENTS_INVALID" : toolAction.errorCode(),
                            null, null, 0L);
                    failRun(state, "FAILED", "TOOL_REJECTED", "TOOL_ARGUMENTS_INVALID",
                            new ServiceException(AGENT_TOOL_REJECTED));
                }
                AgentToolName tool = AgentToolName.fromModelName(toolAction.toolName());
                if (tool == null || !profiles.isToolAllowed(profile, tool)) {
                    recordToolCall(state, r, sanitizeTool(toolAction.toolName()), state.toolRounds + 1,
                            state.toolCalls + 1, "DENIED", "TOOL_NOT_ALLOWED", null, null, 0L);
                    failRun(state, "FAILED", "TOOL_REJECTED", "TOOL_NOT_ALLOWED",
                            new ServiceException(AGENT_TOOL_REJECTED));
                }
                if (tool == AgentToolName.AUTHORIZED_MISTAKE_READ && selection == null) {
                    recordToolCall(state, r, tool.name(), state.toolRounds + 1, state.toolCalls + 1,
                            "DENIED", "TOOL_NOT_ALLOWED", null, null, 0L);
                    failRun(state, "FAILED", "TOOL_REJECTED", "TOOL_NOT_ALLOWED",
                            new ServiceException(AGENT_TOOL_REJECTED));
                }
                if (state.toolRounds >= maxRounds || state.toolCalls >= maxCalls) {
                    recordToolCall(state, r, tool.name(), state.toolRounds + 1, state.toolCalls + 1,
                            "DENIED", "TOOL_LIMIT", toolAction.query().length(), 0, 0L);
                    failRun(state, "FAILED", "TOOL_LIMIT", "TOOL_LIMIT",
                            new ServiceException(AGENT_TOOL_LIMIT));
                }
                ensureNotTimedOut(state, control);
                long startNanos = System.nanoTime();
                state.toolRounds++;
                state.toolCalls++;
                try {
                    var toolResult = toolExecutor.execute(tool, toolAction.query(), r,
                            setup.adjustment() && setup.targetPlan() != null ? setup.targetPlan().id() : null,
                            selection);
                    recordToolCall(state, r, tool.name(), state.toolRounds, state.toolCalls, "OK", null,
                            toolResult.queryLength(), toolResult.resultCount(), elapsedMs(startNanos));
                    transcript.add(new PlanPromptBuilder.ToolTranscript(
                            tool.name().toLowerCase(Locale.ROOT), toolResult.jsonBody()));
                    continue;
                } catch (ServiceException ex) {
                    recordToolCall(state, r, tool.name(), state.toolRounds, state.toolCalls, "ERROR",
                            String.valueOf(ex.getCode()), toolAction.query().length(), 0, elapsedMs(startNanos));
                    if (!state.finalized) {
                        finalizeRun(state, "FAILED", failureCode(ex), null);
                    }
                    throw ex;
                }
            }
            // "plan"
            if (!setup.adjustment() && parsed.noAdjustment()) {
                failRun(state, "FAILED", "OUTPUT_INVALID", "PLAN_INVALID",
                        new ServiceException(AGENT_OUTPUT_INVALID));
            }
            if (setup.adjustment() && parsed.noAdjustment()) {
                finalizeRun(state, "SUCCEEDED", null, null);
                return noAdjustmentVO(pc, setup, parsed.reason());
            }
            ensureNotTimedOut(state, control);
            List<StudyPlanRules.DraftItem> proposed = new ArrayList<>();
            for (var item : parsed.items()) {
                proposed.add(new StudyPlanRules.DraftItem(item.id(), item.date(), item.content(),
                        item.estimatedMinutes(), item.type(), item.taskId(), item.pointId()));
            }
            PlanDraft saved = persistDraft(r, state, setup, parsed.reason(), proposed);
            finalizeRun(state, "SUCCEEDED", null, null);
            return views.draftVO(saved);
        }
        failRun(state, "FAILED", "TOOL_LIMIT", "TURN_LIMIT", new ServiceException(AGENT_TOOL_LIMIT));
        throw new IllegalStateException("unreachable");
    }

    private PromptContext promptContext(PlanRequest r, CourseAccessContext ctx, Setup setup) {
        if (!courseSwitch.isEnabled(r.courseId())) {
            throw new ServiceException(AGENT_DISABLED);
        }
        if (!"STUDENT".equals(ctx.member().getMemberRole())
                || !Objects.equals(ctx.member().getJoinedAt(), setup.joined())) {
            throw access.denied(r, CourseAccessService.REASON_RESOURCE_MISMATCH);
        }
        StudyPlan active = plans.selectActiveForUpdate(r.courseId(), r.userId());
        if (setup.adjustment()) {
            if (active == null || setup.targetPlan() == null
                    || !active.id().equals(setup.targetPlan().id())
                    || active.version() != setup.targetPlan().version()) {
                throw new ServiceException(AGENT_DRAFT_INVALIDATED, "计划已变化，请重新发起");
            }
        } else {
            Long baseId = setup.targetPlan() == null ? null : setup.targetPlan().id();
            Integer baseVer = setup.targetPlan() == null ? null : setup.targetPlan().version();
            if ((baseId == null) != (active == null)
                    || active != null && (!active.id().equals(baseId) || active.version() != baseVer)) {
                throw new ServiceException(AGENT_DRAFT_INVALIDATED, "计划已变化，请重新发起");
            }
        }
        Map<Long, PlanFacts.TaskFact> taskMap = taskMap(r);
        List<KnowledgePoint> allPoints = activePoints(r);
        Map<Long, KnowledgePoint> pointMap = pointMap(allPoints);
        List<PlanFacts.EvaluationFact> evals = setup.adjustment()
                ? sources.selectStudentEvaluations(r.courseId(), r.userId()) : List.of();
        List<StudyPlanItem> currentItems = active == null ? List.of() : items.listByPlan(r.courseId(), active.id());
        return new PromptContext(active, currentItems, taskMap, pointMap, allPoints, evals);
    }

    private PlanDraft persistDraft(PlanRequest r, RunState state, Setup setup, String reason,
                                   List<StudyPlanRules.DraftItem> proposed) {
        return access.inCourse(r, true, true, ctx -> {
            if (!courseSwitch.isEnabled(r.courseId())) {
                throw new ServiceException(AGENT_DISABLED);
            }
            if (!"STUDENT".equals(ctx.member().getMemberRole())
                    || !Objects.equals(ctx.member().getJoinedAt(), setup.joined())) {
                throw access.denied(r, CourseAccessService.REASON_RESOURCE_MISMATCH);
            }
            StudyPlan active = plans.selectActiveForUpdate(r.courseId(), r.userId());
            List<StudyPlanItem> baseline;
            Long baselinePlanId;
            if (setup.adjustment()) {
                if (active == null || setup.targetPlan() == null
                        || !active.id().equals(setup.targetPlan().id())
                        || active.version() != setup.targetPlan().version()) {
                    throw new ServiceException(AGENT_DRAFT_INVALIDATED, "计划已变化，请重新生成");
                }
                baseline = items.listByPlan(r.courseId(), active.id());
                baselinePlanId = active.id();
            } else {
                Long baseId = setup.targetPlan() == null ? null : setup.targetPlan().id();
                Integer baseVer = setup.targetPlan() == null ? null : setup.targetPlan().version();
                if ((baseId == null) != (active == null)
                        || active != null && (!active.id().equals(baseId) || active.version() != baseVer)) {
                    throw new ServiceException(AGENT_DRAFT_INVALIDATED, "计划已变化，请重新生成");
                }
                baseline = List.of();
                baselinePlanId = null;
            }
            Map<Long, PlanFacts.TaskFact> taskMap = taskMap(r);
            Map<Long, KnowledgePoint> pointMap = pointMap(activePoints(r));
            StudyPlanRules.Validated validated;
            try {
                validated = rules.validate(setup.goal(), setup.budget(), setup.startDate(), setup.endDate(),
                        proposed, baselinePlanId, baselineMap(baseline), taskMap, pointMap, false);
            } catch (ServiceException ex) {
                throw new ServiceException(AGENT_OUTPUT_INVALID);
            }
            List<PlanPayloadCodec.PayloadItem> payloadItems = payloadItems(validated.items(), baseline);
            SortedSet<Long> pointIds = new TreeSet<>();
            for (StudyPlanItem row : baseline) {
                if ("POINT".equals(row.itemType()) && row.pointId() != null) {
                    pointIds.add(row.pointId());
                }
            }
            for (var item : payloadItems) {
                if ("POINT".equals(item.type()) && item.pointId() != null) {
                    pointIds.add(item.pointId());
                }
            }
            SnapshotResult snapshot = buildSnapshot(r, new ArrayList<>(pointIds), setup.selectedMistakes());
            if (snapshot.invalidReason() != null) {
                throw new ServiceException(AGENT_DRAFT_INVALIDATED);
            }
            var payload = new PlanPayloadCodec.Payload(validated.goal(), validated.dailyBudgetMinutes(),
                    validated.startDate(), validated.endDate(), payloadItems, false);
            String payloadJson = codec.encode(payload);
            var diff = codec.diff(baseline, payloadItems);
            String diffJson = codec.encodeDiff(diff);
            Map<String, Object> basis = new LinkedHashMap<>();
            basis.put("goal", validated.goal());
            basis.put("dailyBudgetMinutes", validated.dailyBudgetMinutes());
            basis.put("startDate", validated.startDate().toString());
            basis.put("endDate", validated.endDate().toString());
            if (setup.adjustment()) {
                basis.put("planId", String.valueOf(active.id()));
                basis.put("planVersion", active.version());
            } else {
                basis.put("basePlanId", active == null ? null : String.valueOf(active.id()));
                basis.put("basePlanVersion", active == null ? null : active.version());
            }
            List<Map<String, Object>> mistakes = new ArrayList<>();
            new TreeMap<>(setup.selectedMistakes()).forEach((id, version) -> {
                Map<String, Object> ref = new LinkedHashMap<>();
                ref.put("id", String.valueOf(id));
                ref.put("version", version);
                mistakes.add(ref);
            });
            basis.put("selectedMistakes", mistakes);
            basis.put("pointIds", pointIds.stream().map(String::valueOf).toList());
            basis.put("snapshot", snapshot.map());
            String basisJson = codec.writeJson(basis);
            LocalDateTime now = now();
            PlanDraft insert = new PlanDraft(null, r.courseId(), r.userId(), "STUDENT", setup.joined(),
                    setup.adjustment() ? AgentScene.PLAN_ADJUSTMENT.name() : AgentScene.PLAN_GENERATION.name(),
                    state.runId, setup.adjustment() ? active.id() : null,
                    setup.adjustment() ? active.version() : null, payloadJson, null, reason,
                    basisJson, diffJson, null, "PENDING", false,
                    now.plus(properties.getDraftTtl()), null, null, null);
            // Only a successfully validated new draft supersedes older pending plan drafts.
            decisions.invalidatePending(r, "REGENERATED");
            Long draftId;
            try {
                draftId = drafts.insert(r, setup.joined(), insert, now);
            } catch (org.springframework.dao.DuplicateKeyException ex) {
                throw new ServiceException(AGENT_DRAFT_STATE_CONFLICT);
            }
            return drafts.find(r, draftId);
        });
    }

    private List<PlanPayloadCodec.PayloadItem> payloadItems(List<StudyPlanRules.DraftItem> items,
                                                             List<StudyPlanItem> baseline) {
        Map<Long, StudyPlanItem> old = baselineMap(baseline);
        List<PlanPayloadCodec.PayloadItem> result = new ArrayList<>();
        for (var item : items) {
            StudyPlanItem base = item.id() == null ? null : old.get(item.id());
            result.add(new PlanPayloadCodec.PayloadItem(item.id(), item.date(), item.content(),
                    item.estimatedMinutes(), item.type(), item.taskId(), item.pointId(),
                    base != null && base.completed(), base == null ? null : base.completedAt(),
                    base == null ? null : base.version()));
        }
        return result;
    }

    private IStudyPlanService.PlanDraftVO noAdjustmentVO(PromptContext pc, Setup setup, String reason) {
        List<IStudyPlanService.PlanItemVO> itemVOs = new ArrayList<>();
        for (StudyPlanItem row : pc.planItems()) {
            boolean available = "TASK".equals(row.itemType())
                    ? pc.tasks().containsKey(row.taskId())
                    : "POINT".equals(row.itemType()) && pc.points().containsKey(row.pointId());
            itemVOs.add(views.itemVO(row, available));
        }
        StudyPlan plan = pc.plan();
        return new IStudyPlanService.PlanDraftVO(null, AgentScene.PLAN_ADJUSTMENT.name(), null, true,
                plan == null ? setup.goal() : plan.goal(),
                plan == null ? setup.budget() : plan.dailyBudgetMinutes(),
                plan == null ? setup.startDate().toString() : plan.startDate().toString(),
                plan == null ? setup.endDate().toString() : plan.endDate().toString(),
                itemVOs, reason, null, null, null, false);
    }

    @Override
    public PlanDecisionVO confirm(PlanRequest r, Long draftId, IStudyPlanService.PlanInput body) {
        if (draftId == null || draftId <= 0) {
            throw bad("草案编号无效");
        }
        if (body == null) {
            throw bad("请求体不能为空");
        }
        TxResult result = access.inCourse(r, true, true, ctx -> confirmTx(r, ctx, draftId, body));
        if (result.error() != null) {
            throw new ServiceException(result.error(), result.message());
        }
        return result.decision();
    }

    private TxResult confirmTx(PlanRequest r, CourseAccessContext ctx, Long draftId,
                               IStudyPlanService.PlanInput body) {
        PlanDraft draft = drafts.findForUpdate(r, draftId);
        if (draft == null) {
            throw access.denied(r, CourseAccessService.REASON_RESOURCE_MISMATCH);
        }
        if ("ACCEPTED".equals(draft.status())) {
            var payload = new PlanPayloadCodec.Payload(body.goal() == null ? null : body.goal().strip(),
                    body.dailyBudgetMinutes() == null ? 0 : body.dailyBudgetMinutes(), null, null,
                    requestPayloadItems(body), false);
            var finalPayload = codec.decode(draft.finalPlanPayload());
            if (finalPayload == null || !sameVisible(payload, finalPayload)) {
                return fail(AGENT_DRAFT_ALREADY_DECIDED);
            }
            return ok(new PlanDecisionVO(draftId.toString(), "ACCEPTED", draft.modified(),
                    draft.appliedPlanId() == null ? null : draft.appliedPlanId().toString(),
                    acceptedPlanVersion(draft), UtcTimeUtils.formatUtc(draft.decidedAt())));
        }
        if ("REJECTED".equals(draft.status())) {
            return fail(AGENT_DRAFT_ALREADY_DECIDED);
        }
        if ("INVALIDATED".equals(draft.status())) {
            return fail(AGENT_DRAFT_INVALIDATED);
        }
        if (!courseSwitch.isEnabled(r.courseId())) {
            return fail(AGENT_DISABLED);
        }
        LocalDateTime now = now();
        String invalidReason = invalidationReason(r, draft, ctx, now);
        if (invalidReason != null) {
            return invalidateAndFail(r, draft, invalidReason, now);
        }
        var original = codec.decode(draft.planPayload());
        if (original == null || original.startDate() == null || original.endDate() == null) {
            return fail(AGENT_DRAFT_INVALIDATED);
        }
        boolean adjustment = "PLAN_ADJUSTMENT".equals(draft.scene());
        StudyPlan active = plans.selectActiveForUpdate(r.courseId(), r.userId());
        List<StudyPlanItem> baseline = adjustment && active != null
                ? items.listByPlan(r.courseId(), active.id()) : List.of();
        Map<Long, StudyPlanItem> baselineMap = baselineMap(baseline);
        Map<Long, PlanFacts.TaskFact> taskMap = taskMap(r);
        Map<Long, KnowledgePoint> pointMap = pointMap(activePoints(r));
        List<StudyPlanRules.DraftItem> requested = toInputDrafts(body.items());
        StudyPlanRules.Validated validated = rules.validate(body.goal(), body.dailyBudgetMinutes(),
                original.startDate(), original.endDate(), requested,
                adjustment ? active.id() : null, baselineMap, taskMap, pointMap, false);
        List<PlanPayloadCodec.PayloadItem> finalItems = payloadItems(validated.items(), baseline);
        var finalPayload = new PlanPayloadCodec.Payload(validated.goal(), validated.dailyBudgetMinutes(),
                original.startDate(), original.endDate(), finalItems, false);
        String finalJson = codec.encode(finalPayload);
        String finalDiffJson = codec.encodeDiff(codec.diff(baseline, finalItems));
        boolean modified = !sameVisible(original, finalPayload);
        Long appliedPlanId;
        int newVersion;
        if (adjustment) {
            if (plans.updatePlan(r.courseId(), r.userId(), active.id(), active.version(), validated.goal(),
                    validated.dailyBudgetMinutes(), r.userId().toString(), now) != 1) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
            }
            Set<Long> keptIds = new HashSet<>();
            for (var item : validated.items()) {
                if (item.id() != null) {
                    keptIds.add(item.id());
                }
            }
            for (StudyPlanItem old : baseline) {
                if (!keptIds.contains(old.id())) {
                    if (items.deleteItem(r.courseId(), active.id(), old.id(), old.version()) != 1) {
                        throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                    }
                }
            }
            for (var item : validated.items()) {
                if (item.id() != null) {
                    StudyPlanItem old = baselineMap.get(item.id());
                    if (old.completed()) {
                        continue;
                    }
                    if (!StudyPlanRules.sameFields(old, item)) {
                        if (items.updateItem(r.courseId(), active.id(), item.id(), old.version(),
                                item.date(), item.content(), item.estimatedMinutes(), item.type(),
                                item.taskId(), item.pointId(), now) != 1) {
                            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                        }
                    }
                } else {
                    items.insert(r.courseId(), active.id(), item.date(), item.content(), item.estimatedMinutes(),
                            item.type(), item.taskId(), item.pointId(), false, null, now);
                }
            }
            appliedPlanId = active.id();
            newVersion = active.version() + 1;
        } else {
            if (active != null) {
                shares.revokeAllForStudent(r.courseId(), r.userId(), now);
                plans.replaceActive(r.courseId(), r.userId(), r.userId().toString(), now);
            }
            Long newId = plans.insert(r.courseId(), r.userId(), validated.goal(), validated.dailyBudgetMinutes(),
                    original.startDate(), original.endDate(), "AI", r.userId().toString(), now);
            for (var item : validated.items()) {
                items.insert(r.courseId(), newId, item.date(), item.content(), item.estimatedMinutes(),
                        item.type(), item.taskId(), item.pointId(), false, null, now);
            }
            appliedPlanId = newId;
            newVersion = 1;
        }
        if (drafts.accept(r, draftId, finalJson, finalDiffJson, modified, appliedPlanId, now) != 1) {
            throw new ServiceException(AGENT_DRAFT_STATE_CONFLICT);
        }
        PlanDraft updated = withStatus(draft, "ACCEPTED", modified, appliedPlanId, now, null);
        decisions.record(r, AuditEventType.AGENT_DRAFT_CONFIRMED, updated, "ACCEPTED", modified,
                appliedPlanId, newVersion, null);
        return ok(new PlanDecisionVO(draftId.toString(), "ACCEPTED", modified, appliedPlanId.toString(),
                newVersion, UtcTimeUtils.formatUtc(now)));
    }

    @Override
    public PlanDecisionVO reject(PlanRequest r, Long draftId) {
        if (draftId == null || draftId <= 0) {
            throw bad("草案编号无效");
        }
        TxResult result = access.inCourse(r, true, true, ctx -> rejectTx(r, ctx, draftId));
        if (result.error() != null) {
            throw new ServiceException(result.error(), result.message());
        }
        return result.decision();
    }

    private TxResult rejectTx(PlanRequest r, CourseAccessContext ctx, Long draftId) {
        PlanDraft draft = drafts.findForUpdate(r, draftId);
        if (draft == null) {
            throw access.denied(r, CourseAccessService.REASON_RESOURCE_MISMATCH);
        }
        if ("REJECTED".equals(draft.status())) {
            return ok(new PlanDecisionVO(draftId.toString(), "REJECTED", false,
                    draft.planId() == null ? null : draft.planId().toString(), draft.planVersion(),
                    UtcTimeUtils.formatUtc(draft.decidedAt())));
        }
        if (!"PENDING".equals(draft.status())) {
            return fail(AGENT_DRAFT_STATE_CONFLICT);
        }
        LocalDateTime now = now();
        String invalidReason = invalidationReason(r, draft, ctx, now);
        if (invalidReason != null) {
            return invalidateAndFail(r, draft, invalidReason, now);
        }
        if (drafts.reject(r, draftId, draft.planPayload(), now) != 1) {
            throw new ServiceException(AGENT_DRAFT_STATE_CONFLICT);
        }
        PlanDraft updated = withStatus(draft, "REJECTED", false, null, now, null);
        decisions.record(r, AuditEventType.AGENT_DRAFT_REJECTED, updated, "REJECTED", false,
                draft.planId(), draft.planVersion(), null);
        return ok(new PlanDecisionVO(draftId.toString(), "REJECTED", false,
                draft.planId() == null ? null : draft.planId().toString(), draft.planVersion(),
                UtcTimeUtils.formatUtc(now)));
    }

    @Override
    public IStudyPlanService.PlanDraftVO regenerate(PlanRequest r, Long draftId) {
        if (draftId == null || draftId <= 0) {
            throw bad("草案编号无效");
        }
        RegenResult regen = access.inCourse(r, true, true, ctx -> {
            PlanDraft draft = drafts.findForUpdate(r, draftId);
            if (draft == null) {
                throw access.denied(r, CourseAccessService.REASON_RESOURCE_MISMATCH);
            }
            if (!"PENDING".equals(draft.status())) {
                throw new ServiceException(AGENT_DRAFT_STATE_CONFLICT);
            }
            if (!courseSwitch.isEnabled(r.courseId())) {
                throw new ServiceException(AGENT_DISABLED);
            }
            LocalDateTime now = now();
            String invalidReason = invalidationReason(r, draft, ctx, now);
            String reason = invalidReason == null ? "REGENERATED" : invalidReason;
            if (drafts.invalidate(r, draftId, reason, now) != 1) {
                throw new ServiceException(AGENT_DRAFT_STATE_CONFLICT);
            }
            PlanDraft updated = withStatus(draft, "INVALIDATED", false, null, now, reason);
            decisions.record(r, AuditEventType.AGENT_DRAFT_INVALIDATED, updated, "INVALIDATED", false,
                    draft.planId(), draft.planVersion(), reason);
            if (invalidReason != null) {
                ErrorCode code = "EXPIRED".equals(invalidReason) ? AGENT_DRAFT_EXPIRED : AGENT_DRAFT_INVALIDATED;
                return new RegenResult(null, code);
            }
            return new RegenResult(draft, null);
        });
        if (regen.failure() != null) {
            throw new ServiceException(regen.failure());
        }
        PlanDraft draft = regen.draft();
        if ("PLAN_ADJUSTMENT".equals(draft.scene())) {
            Basis basis = parseBasis(draft.planBasis());
            if (basis == null || draft.planVersion() == null) {
                throw new ServiceException(AGENT_DRAFT_INVALIDATED);
            }
            List<MistakeRef> refs = new ArrayList<>();
            basis.selectedMistakes().forEach((id, version) -> refs.add(new MistakeRef(id, version)));
            return adjustInternal(r, draft.planVersion(), refs);
        }
        var payload = codec.decode(draft.planPayload());
        if (payload == null) {
            throw new ServiceException(AGENT_DRAFT_INVALIDATED);
        }
        String goal = rules.normalizeGoal(payload.goal());
        int budget = rules.normalizeBudget(payload.dailyBudgetMinutes());
        return generateInternal(r, goal, budget);
    }

    private TxResult invalidateAndFail(PlanRequest r, PlanDraft draft, String reason, LocalDateTime now) {
        if (drafts.invalidate(r, draft.id(), reason, now) != 1) {
            throw new ServiceException(AGENT_DRAFT_STATE_CONFLICT);
        }
        PlanDraft updated = withStatus(draft, "INVALIDATED", false, null, now, reason);
        decisions.record(r, AuditEventType.AGENT_DRAFT_INVALIDATED, updated, "INVALIDATED", false,
                draft.planId(), draft.planVersion(), reason);
        ErrorCode code = "EXPIRED".equals(reason) ? AGENT_DRAFT_EXPIRED : AGENT_DRAFT_INVALIDATED;
        return new TxResult(null, code, code.msg());
    }

    private String invalidationReason(PlanRequest r, PlanDraft draft, CourseAccessContext ctx, LocalDateTime now) {
        if (!now.isBefore(draft.expiresAt())) {
            return "EXPIRED";
        }
        if (!"STUDENT".equals(draft.memberRole())
                || !Objects.equals(ctx.member().getJoinedAt(), draft.memberJoinedAt())) {
            return "MEMBER_CHANGED";
        }
        if ("PLAN_GENERATION".equals(draft.scene())) {
            var generated = codec.decode(draft.planPayload());
            if (generated == null || generated.startDate() == null
                    || !generated.startDate().equals(rules.today(clock))) {
                return "EXPIRED";
            }
        }
        Basis basis = parseBasis(draft.planBasis());
        if (basis == null) {
            return "SOURCE_CHANGED";
        }
        StudyPlan active = plans.selectActiveForUpdate(r.courseId(), r.userId());
        if ("PLAN_ADJUSTMENT".equals(draft.scene())) {
            if (active == null || draft.planId() == null || !active.id().equals(draft.planId())
                    || draft.planVersion() == null || active.version() != draft.planVersion()) {
                return "PLAN_CHANGED";
            }
        } else {
            if ((basis.basePlanId() == null) != (active == null)) {
                return "PLAN_CHANGED";
            }
            if (active != null && (!active.id().equals(basis.basePlanId())
                    || !Objects.equals(active.version(), basis.basePlanVersion()))) {
                return "PLAN_CHANGED";
            }
        }
        SnapshotResult current = buildSnapshot(r, basis.pointIds(), basis.selectedMistakes());
        if (current.invalidReason() != null) {
            return current.invalidReason();
        }
        Object storedSnap = basis.snapshot();
        if (!(storedSnap instanceof Map<?, ?> storedMap)) {
            return "SOURCE_CHANGED";
        }
        Object currentSnap = jsonValue(current.map());
        if (!(currentSnap instanceof Map<?, ?> currentMap)) {
            return "SOURCE_CHANGED";
        }
        for (var pair : List.of(
                Map.entry("mistakes", "RECORD_CHANGED"),
                Map.entry("points", "POINT_CHANGED"),
                Map.entry("evaluations", "EVALUATION_CHANGED"),
                Map.entry("tasks", "TASK_CHANGED"))) {
            Object storedValue = jsonValue(storedMap.get(pair.getKey()));
            Object currentValue = jsonValue(currentMap.get(pair.getKey()));
            if (!Objects.equals(storedValue, currentValue)) {
                return pair.getValue();
            }
        }
        return null;
    }

    private SnapshotResult buildSnapshot(PlanRequest r, List<Long> pointIds, Map<Long, Integer> selectedMistakes) {
        Map<String, Object> snap = new LinkedHashMap<>();
        List<Map<String, Object>> tasks = new ArrayList<>();
        List<PlanFacts.TaskFact> taskFacts = new ArrayList<>(sources.selectStudentTasks(r.courseId(), r.userId()));
        taskFacts.sort(Comparator.comparing(PlanFacts.TaskFact::id));
        for (PlanFacts.TaskFact task : taskFacts) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(task.id()));
            row.put("taskVersion", task.taskVersion());
            row.put("title", task.title());
            row.put("status", task.status());
            row.put("dueAt", UtcTimeUtils.formatUtc(task.dueAt()));
            row.put("assignedDueAt", UtcTimeUtils.formatUtc(task.assignedDueAt()));
            row.put("requirement", task.requirement());
            row.put("completionMode", task.completionMode());
            row.put("completed", Boolean.TRUE.equals(task.completed()));
            row.put("progressVersion", task.progressVersion());
            row.put("submitted", Boolean.TRUE.equals(task.submitted()));
            row.put("requiredForStudent", Boolean.TRUE.equals(task.requiredForStudent()));
            row.put("estimatedMinutes", task.estimatedMinutes());
            tasks.add(row);
        }
        snap.put("tasks", tasks);
        List<Map<String, Object>> evaluations = new ArrayList<>();
        List<PlanFacts.EvaluationFact> evals = new ArrayList<>(
                sources.selectStudentEvaluations(r.courseId(), r.userId()));
        evals.sort(Comparator.comparing(PlanFacts.EvaluationFact::id));
        for (PlanFacts.EvaluationFact evaluation : evals) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(evaluation.id()));
            row.put("taskId", String.valueOf(evaluation.taskId()));
            row.put("version", evaluation.version());
            row.put("updatedAt", UtcTimeUtils.formatUtc(evaluation.updatedAt()));
            evaluations.add(row);
        }
        snap.put("evaluations", evaluations);
        List<Map<String, Object>> pointRows = new ArrayList<>();
        SortedSet<Long> sortedPointIds = new TreeSet<>();
        if (pointIds != null) {
            for (Long id : pointIds) {
                if (id != null) {
                    sortedPointIds.add(id);
                }
            }
        }
        for (Long id : sortedPointIds) {
            KnowledgePoint point = points.selectAnyById(id);
            if (point == null || !r.courseId().equals(point.getCourseId())
                    || Boolean.TRUE.equals(point.getDeleted())
                    || !"POINT".equals(point.getNodeType()) || !"ACTIVE".equals(point.getStatus())) {
                return new SnapshotResult(null, "POINT_CHANGED");
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(id));
            row.put("version", point.getVersion());
            pointRows.add(row);
        }
        snap.put("points", pointRows);
        List<Map<String, Object>> mistakes = new ArrayList<>();
        SortedMap<Long, Integer> selected = new TreeMap<>();
        if (selectedMistakes != null) {
            selected.putAll(selectedMistakes);
        }
        for (var entry : selected.entrySet()) {
            PlanFacts.MistakeFact mistake = sources.selectMistake(r.courseId(), r.userId(), entry.getKey());
            if (mistake == null || !"MISTAKE".equals(mistake.type())
                    || !Objects.equals(mistake.version(), entry.getValue())) {
                return new SnapshotResult(null, "RECORD_CHANGED");
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(entry.getKey()));
            row.put("version", entry.getValue());
            mistakes.add(row);
        }
        snap.put("mistakes", mistakes);
        return new SnapshotResult(snap, null);
    }

    private Basis parseBasis(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            JsonNode node = json.readTree(raw);
            if (node == null || !node.isObject()) {
                return null;
            }
            Map<Long, Integer> selected = new LinkedHashMap<>();
            JsonNode mistakesNode = node.get("selectedMistakes");
            if (mistakesNode != null && mistakesNode.isArray()) {
                for (JsonNode ref : mistakesNode) {
                    Long id = longValue(ref.get("id"));
                    Integer version = intValue(ref.get("version"));
                    if (id == null || version == null) {
                        return null;
                    }
                    selected.put(id, version);
                }
            }
            List<Long> pointIds = new ArrayList<>();
            JsonNode pointIdsNode = node.get("pointIds");
            if (pointIdsNode != null && pointIdsNode.isArray()) {
                for (JsonNode id : pointIdsNode) {
                    Long value = longValue(id);
                    if (value != null) {
                        pointIds.add(value);
                    }
                }
            }
            JsonNode snapshotNode = node.get("snapshot");
            Object snapshot = snapshotNode == null || !snapshotNode.isObject() ? null
                    : json.readValue(json.writeValueAsString(snapshotNode), Object.class);
            return new Basis(selected, pointIds, longValue(node.get("basePlanId")),
                    intValue(node.get("basePlanVersion")), snapshot);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private List<PlanPayloadCodec.PayloadItem> requestPayloadItems(IStudyPlanService.PlanInput body) {
        List<IStudyPlanService.ItemInput> raw = body.items();
        if (raw == null) {
            return List.of();
        }
        List<PlanPayloadCodec.PayloadItem> result = new ArrayList<>();
        for (var item : raw) {
            if (item == null) {
                return List.of();
            }
            LocalDate date;
            try {
                date = item.date() == null ? null : LocalDate.parse(item.date().strip());
            } catch (RuntimeException ex) {
                date = null;
            }
            result.add(new PlanPayloadCodec.PayloadItem(item.id(), date, item.content() == null ? null : item.content().strip(),
                    item.estimatedMinutes() == null ? 0 : item.estimatedMinutes(), item.type(), item.taskId(),
                    item.pointId(), false, null, null));
        }
        return result;
    }

    private static boolean sameVisible(PlanPayloadCodec.Payload a, PlanPayloadCodec.Payload b) {
        if (a == null || b == null) {
            return false;
        }
        if (!Objects.equals(a.goal(), b.goal()) || a.dailyBudgetMinutes() != b.dailyBudgetMinutes()) {
            return false;
        }
        List<PlanPayloadCodec.PayloadItem> ai = a.items() == null ? List.of() : a.items();
        List<PlanPayloadCodec.PayloadItem> bi = b.items() == null ? List.of() : b.items();
        if (ai.size() != bi.size()) {
            return false;
        }
        for (int i = 0; i < ai.size(); i++) {
            var x = ai.get(i);
            var y = bi.get(i);
            if (!Objects.equals(x.id(), y.id())
                    || !Objects.equals(x.date(), y.date())
                    || !Objects.equals(x.content(), y.content())
                    || x.estimatedMinutes() != y.estimatedMinutes()
                    || !Objects.equals(x.type(), y.type())
                    || !Objects.equals(x.taskId(), y.taskId())
                    || !Objects.equals(x.pointId(), y.pointId())) {
                return false;
            }
        }
        return true;
    }

    private static Integer acceptedPlanVersion(PlanDraft draft) {
        if ("PLAN_ADJUSTMENT".equals(draft.scene())) {
            return draft.planVersion() == null ? null : draft.planVersion() + 1;
        }
        return 1;
    }

    private PlanDraft withStatus(PlanDraft d, String status, boolean modified, Long appliedPlanId,
                                 LocalDateTime decidedAt, String reason) {
        return new PlanDraft(d.id(), d.courseId(), d.createdBy(), d.memberRole(), d.memberJoinedAt(),
                d.scene(), d.runId(), d.planId(), d.planVersion(), d.planPayload(), d.finalPlanPayload(),
                d.planReason(), d.planBasis(), d.planDiff(), appliedPlanId, status, modified, d.expiresAt(),
                decidedAt, reason, d.createTime());
    }

    private List<StudyPlanRules.DraftItem> toInputDrafts(List<IStudyPlanService.ItemInput> raw) {
        if (raw == null) {
            return List.of();
        }
        List<StudyPlanRules.DraftItem> result = new ArrayList<>();
        for (var item : raw) {
            if (item == null) {
                result.add(null);
                continue;
            }
            LocalDate date;
            try {
                date = item.date() == null ? null : LocalDate.parse(item.date().strip());
            } catch (RuntimeException ex) {
                throw bad("计划项日期格式无效");
            }
            result.add(new StudyPlanRules.DraftItem(item.id(), date, item.content(), item.estimatedMinutes(),
                    item.type(), item.taskId(), item.pointId()));
        }
        return result;
    }

    private Map<Long, PlanFacts.TaskFact> taskMap(PlanRequest r) {
        Map<Long, PlanFacts.TaskFact> map = new LinkedHashMap<>();
        for (PlanFacts.TaskFact task : sources.selectStudentTasks(r.courseId(), r.userId())) {
            map.put(task.id(), task);
        }
        return map;
    }

    private List<KnowledgePoint> activePoints(PlanRequest r) {
        return points.selectActiveByCourseId(r.courseId());
    }

    private Map<Long, KnowledgePoint> pointMap(List<KnowledgePoint> all) {
        Map<Long, KnowledgePoint> map = new LinkedHashMap<>();
        for (KnowledgePoint point : all) {
            if ("POINT".equals(point.getNodeType()) && "ACTIVE".equals(point.getStatus())
                    && !Boolean.TRUE.equals(point.getDeleted())) {
                map.put(point.getId(), point);
            }
        }
        return map;
    }

    private static Map<Long, StudyPlanItem> baselineMap(List<StudyPlanItem> rows) {
        Map<Long, StudyPlanItem> map = new LinkedHashMap<>();
        for (StudyPlanItem row : rows) {
            map.put(row.id(), row);
        }
        return map;
    }

    private String planJson(StudyPlan plan, List<StudyPlanItem> items) {
        if (plan == null) {
            return "null";
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("id", plan.id());
        root.put("goal", plan.goal());
        root.put("dailyBudgetMinutes", plan.dailyBudgetMinutes());
        root.put("startDate", plan.startDate().toString());
        root.put("endDate", plan.endDate().toString());
        root.put("version", plan.version());
        List<Map<String, Object>> list = new ArrayList<>();
        for (StudyPlanItem item : items) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.id());
            row.put("date", item.itemDate().toString());
            row.put("content", item.content());
            row.put("estimatedMinutes", item.estimatedMinutes());
            row.put("type", item.itemType());
            if (item.taskId() != null) {
                row.put("taskId", item.taskId());
            }
            if (item.pointId() != null) {
                row.put("pointId", item.pointId());
            }
            row.put("completed", item.completed());
            list.add(row);
        }
        root.put("items", list);
        return codec.writeJson(root);
    }

    private String tasksCatalog(Map<Long, PlanFacts.TaskFact> taskMap) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (PlanFacts.TaskFact task : taskMap.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", task.id());
            row.put("title", task.title());
            row.put("dueAt", UtcTimeUtils.formatUtc(task.dueAt()));
            row.put("requirement", task.requirement());
            row.put("completionMode", task.completionMode());
            row.put("completed", Boolean.TRUE.equals(task.completed()));
            row.put("submitted", Boolean.TRUE.equals(task.submitted()));
            row.put("requiredForStudent", Boolean.TRUE.equals(task.requiredForStudent()));
            row.put("estimatedMinutes", task.estimatedMinutes());
            list.add(row);
        }
        return codec.writeJson(list);
    }

    private String pointsCatalog(List<KnowledgePoint> all) {
        Map<Long, KnowledgePoint> byId = new LinkedHashMap<>();
        for (KnowledgePoint p : all) {
            byId.put(p.getId(), p);
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (KnowledgePoint point : all) {
            if (!"POINT".equals(point.getNodeType()) || !"ACTIVE".equals(point.getStatus())
                    || Boolean.TRUE.equals(point.getDeleted())) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", point.getId());
            row.put("name", point.getName());
            row.put("fullPath", PlanToolExecutor.fullPath(point, byId));
            row.put("version", point.getVersion());
            row.put("estimatedMinutes", point.getEstimatedMinutes());
            row.put("difficulty", point.getDifficulty());
            list.add(row);
        }
        return codec.writeJson(list);
    }

    private String evaluationsCatalog(List<PlanFacts.EvaluationFact> evals) {
        List<Map<String, Object>> list = new ArrayList<>();
        int count = 0;
        for (PlanFacts.EvaluationFact evaluation : evals) {
            if (count++ >= 50) {
                break;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", evaluation.id());
            row.put("taskId", evaluation.taskId());
            row.put("taskTitle", evaluation.taskTitle());
            row.put("score", evaluation.score());
            String feedback = evaluation.feedback() == null ? "" : evaluation.feedback();
            row.put("feedback", feedback.length() > 500 ? feedback.substring(0, 500) : feedback);
            row.put("version", evaluation.version());
            row.put("updatedAt", UtcTimeUtils.formatUtc(evaluation.updatedAt()));
            list.add(row);
        }
        return codec.writeJson(list);
    }

    private void recordToolCall(RunState state, PlanRequest r, String toolName, int roundNo, int callNo,
                                String status, String failureCode, Integer queryLength, Integer resultCount,
                                long durationMs) {
        try {
            AgentToolCall call = new AgentToolCall();
            call.setRunId(state.runId);
            call.setCourseId(r.courseId());
            call.setToolName(toolName);
            call.setRoundNo(Math.max(1, roundNo));
            call.setCallNo(Math.max(1, callNo));
            call.setStatus(status);
            call.setFailureCode(failureCode != null && failureCode.length() > 64
                    ? failureCode.substring(0, 64) : failureCode);
            call.setQueryLength(queryLength);
            call.setResultCount(resultCount);
            call.setDurationMs((int) Math.min(Integer.MAX_VALUE, Math.max(0L, durationMs)));
            call.setOccurredAt(now());
            toolCalls.insertToolCall(call);
        } catch (RuntimeException ex) {
            log.warn("[study-plan-agent][tool call log failed runId={} err={}]", state.runId,
                    ex.getClass().getSimpleName());
        }
    }

    private static String sanitizeTool(String raw) {
        AgentToolName name = AgentToolName.fromModelName(raw);
        return name == null ? "UNKNOWN" : name.name();
    }

    private void handleChatFailure(RunState state, AiCallResult<String> result, AiCallControl control) {
        AiFailureCategory category = result.failureCategory() == null
                ? AiFailureCategory.UNKNOWN : result.failureCategory();
        if (category == AiFailureCategory.CANCELLED) {
            if (control.isCancelled() || control.remainingMillis() <= 0L) {
                failRun(state, "FAILED", "TIMEOUT", "CANCELLED", new ServiceException(AGENT_TIMEOUT));
            }
            failRun(state, "FAILED", "MODEL_CALL_CANCELLED", category.name(),
                    new ServiceException(AGENT_MODEL_UNAVAILABLE));
        }
        if (category == AiFailureCategory.MODEL_UNAVAILABLE
                || category == AiFailureCategory.CREDENTIAL_UNAVAILABLE) {
            failRun(state, "FAILED", "MODEL_UNAVAILABLE", category.name(),
                    new ServiceException(AGENT_MODEL_UNAVAILABLE));
        }
        if (category == AiFailureCategory.TIMEOUT) {
            failRun(state, "FAILED", "TIMEOUT", category.name(), new ServiceException(AGENT_TIMEOUT));
        }
        failRun(state, "FAILED", "MODEL_CALL_FAILED", category.name(),
                new ServiceException(AGENT_RUN_FAILED));
    }

    private void ensureNotTimedOut(RunState state, AiCallControl control) {
        if (control.isCancelled() || control.remainingMillis() <= 0L) {
            failRun(state, "FAILED", "TIMEOUT", "TIMEOUT", new ServiceException(AGENT_TIMEOUT));
        }
    }

    private void failRun(RunState state, String status, String failureCode, String failureCategory,
                         ServiceException exception) {
        finalizeRun(state, status, failureCode, failureCategory);
        throw exception;
    }

    private void finalizeRun(RunState state, String status, String failureCode, String failureCategory) {
        if (state == null || state.finalized) {
            return;
        }
        state.finalized = true;
        try {
            runs.updateRunFinal(state.runId, status, truncate(failureCode), truncate(failureCategory),
                    state.modelConfigId, state.modelVersionId, state.modelCalls, state.toolCalls,
                    state.toolRounds, (int) Math.min(Integer.MAX_VALUE, elapsedMs(state.startNanos)), now());
        } catch (RuntimeException ex) {
            log.warn("[study-plan-agent][run finalize failed runId={} err={}]", state.runId,
                    ex.getClass().getSimpleName());
        }
    }

    private static String failureCode(ServiceException ex) {
        return ex.getCode() == null ? "AGENT_FAILED" : String.valueOf(ex.getCode());
    }

    private static String truncate(String value) {
        return value == null || value.length() <= 64 ? value : value.substring(0, 64);
    }

    private static boolean isTooManyRequests(ServiceException ex) {
        return ex.getCode() != null && ex.getCode() == GlobalErrorCodeConstants.TOO_MANY_REQUESTS.code();
    }

    private static boolean isServiceUnavailable(ServiceException ex) {
        return ex.getCode() != null && ex.getCode() == GlobalErrorCodeConstants.SERVICE_UNAVAILABLE.code();
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }

    private static ServiceException bad(String message) {
        return new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, message);
    }

    private static Long longValue(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        if (node.isString()) {
            try {
                return Long.parseLong(node.asString().strip());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private static Integer intValue(JsonNode node) {
        Long value = longValue(node);
        return value == null || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE ? null : value.intValue();
    }

    private Object jsonValue(Object value) {
        try {
            return json.readValue(json.writeValueAsString(value), Object.class);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static TxResult ok(PlanDecisionVO decision) {
        return new TxResult(decision, null, null);
    }

    private static TxResult fail(ErrorCode code) {
        return new TxResult(null, code, code.msg());
    }
}
