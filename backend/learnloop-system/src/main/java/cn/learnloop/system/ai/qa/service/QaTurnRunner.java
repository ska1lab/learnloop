package cn.learnloop.system.ai.qa.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.QaErrorCodeConstants;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.entity.AiRuntimeControl;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.mapper.AiRuntimeControlMapper;
import cn.learnloop.system.ai.qa.config.QaProperties;
import cn.learnloop.system.ai.qa.domain.entity.RagConversation;
import cn.learnloop.system.ai.qa.domain.entity.RagQaEvidence;
import cn.learnloop.system.ai.qa.domain.entity.RagQaTurn;
import cn.learnloop.system.ai.qa.domain.enums.QaBusinessResult;
import cn.learnloop.system.ai.qa.domain.enums.QaExecutionStatus;
import cn.learnloop.system.ai.qa.domain.enums.QaScopeType;
import cn.learnloop.system.ai.qa.mapper.QaConversationMapper;
import cn.learnloop.system.ai.qa.mapper.QaEvidenceMapper;
import cn.learnloop.system.ai.qa.mapper.QaTurnMapper;
import cn.learnloop.system.ai.qa.service.QaAccessGuard.TurnPrincipalCheck;
import cn.learnloop.system.ai.qa.support.CitationValidator;
import cn.learnloop.system.ai.qa.support.QaPromptBuilder;
import cn.learnloop.system.ai.qa.support.QaTokenEstimator;
import cn.learnloop.system.ai.qa.support.QaTurnStateMachine;
import cn.learnloop.system.ai.retrieval.domain.RetrievalOutcome;
import cn.learnloop.system.ai.retrieval.domain.RetrievalPrincipal;
import cn.learnloop.system.ai.retrieval.domain.RetrievalRequest;
import cn.learnloop.system.ai.retrieval.domain.RetrievalScope;
import cn.learnloop.system.ai.retrieval.domain.vo.RetrievedChunk;
import cn.learnloop.system.ai.retrieval.service.RetrievalService;
import cn.learnloop.system.ai.retrieval.support.EvidenceSelector;
import cn.learnloop.system.ai.service.model.AiCallControl;
import cn.learnloop.system.ai.service.model.AiCallResult;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 单轮异步问答执行：授权复核 → 检索诊断/证据选择/历史前文 → 生成与引用校验（最多修正一次）
 * → 交付前完整复核与一次性交付。所有失败仅落安全状态与脱敏原因，不保存未通过校验的正文。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QaTurnRunner {

    private final QaTurnMapper turnMapper;
    private final QaConversationMapper conversationMapper;
    private final QaEvidenceMapper evidenceMapper;
    private final QaAccessGuard accessGuard;
    private final QaScopeService scopeService;
    private final QaEvidenceAuthorizer evidenceAuthorizer;
    private final RetrievalService retrievalService;
    private final EvidenceSelector evidenceSelector;
    private final QaPromptBuilder promptBuilder;
    private final CitationValidator citationValidator;
    private final QaChatGateway chatGateway;
    private final QaDeliveryService deliveryService;
    private final QaTurnControlRegistry controlRegistry;
    private final AiRuntimeControlMapper runtimeControlMapper;
    private final AiModelConfigVersionMapper aiVersionMapper;
    private final QaProperties properties;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    private final ScheduledExecutorService deadlineScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "qa-turn-deadline");
        thread.setDaemon(true);
        return thread;
    });

    public void run(RagQaTurn claimed) {
        if (claimed == null || claimed.getId() == null) {
            return;
        }
        Long turnId = claimed.getId();
        String workerOwner = claimed.getWorkerInstance();
        AiCallControl control = controlRegistry.register(turnId);
        ScheduledFuture<?> deadlineTask = null;
        try {
            RagQaTurn turn = turnMapper.selectTurnById(turnId);
            if (turn == null || isTerminal(turn)) {
                return;
            }
            if (workerOwner == null || workerOwner.isBlank()) {
                workerOwner = turn.getWorkerInstance();
            }
            if (workerOwner == null || workerOwner.isBlank()
                    || !workerOwner.equals(turn.getWorkerInstance())) {
                return;
            }
            LocalDateTime now = nowUtc();
            long delayMs = Duration.between(now, turn.getDeadlineAt()).toMillis();
            if (delayMs <= 0) {
                turnMapper.markTimedOutIfActive(turnId, workerOwner, workerOwner, now);
                return;
            }
            control.setRemainingBudget(Duration.ofMillis(delayMs));
            deadlineTask = deadlineScheduler.schedule(control::cancel, delayMs, TimeUnit.MILLISECONDS);
            execute(turn, workerOwner, control);
        } catch (ServiceException ex) {
            if (ex.getCode() != null && ex.getCode() == 503) {
                log.warn("[qa][turn worker dependency unavailable turnId={}]", turnId);
                markFailedQuietly(turnId, workerOwner, "QA_DEPENDENCY_UNAVAILABLE", null);
                return;
            }
            if (ex.getCode() != null && ex.getCode() == 403) {
                log.warn("[qa][turn worker access denied turnId={}]", turnId);
                markFailedQuietly(turnId, workerOwner, "ACCESS_REVOKED", null);
                return;
            }
            log.warn("[qa][turn service exception turnId={} code={}]", turnId, ex.getCode());
            markFailedQuietly(turnId, workerOwner, "QA_INTERNAL_ERROR", null);
        } catch (DataAccessException ex) {
            log.warn("[qa][turn database error turnId={} err={}]", turnId, ex.getClass().getSimpleName());
            markFailedQuietly(turnId, workerOwner, "QA_DATABASE_UNAVAILABLE", null);
        } catch (RuntimeException ex) {
            log.warn("[qa][turn unexpected error turnId={} err={}]", turnId, ex.getClass().getSimpleName());
            markFailedQuietly(turnId, workerOwner, "QA_INTERNAL_ERROR", null);
        } finally {
            if (deadlineTask != null) {
                deadlineTask.cancel(false);
            }
            controlRegistry.unregister(turnId, control);
        }
    }

    private void execute(RagQaTurn turn, String workerOwner, AiCallControl control) {
        Long turnId = turn.getId();
        if (!stillActiveBeforeStage(turnId, workerOwner)) {
            return;
        }
        TurnPrincipalCheck principalCheck = accessGuard.checkTurnPrincipal(
                turn.getUserId(), turn.getCourseId(), turn.getAuthSessionId());
        if (!principalCheck.valid()) {
            markFailedQuietly(turnId, workerOwner, principalCheck.failureCode(), null);
            return;
        }
        String memberRole = principalCheck.memberRole();
        RagConversation conversation = conversationMapper.selectById(turn.getConversationId());
        if (conversation == null
                || !Objects.equals(conversation.getCourseId(), turn.getCourseId())
                || !Objects.equals(conversation.getUserId(), turn.getUserId())
                || Boolean.TRUE.equals(conversation.getDeleted())
                || conversation.getPurgedAt() != null) {
            accessGuard.recordAsyncAccessDenied(turn.getUserId(), turn.getCourseId(), turn.getAuthSessionId(),
                    "EXECUTE_QA_TURN", "ACCESS_REVOKED");
            markFailedQuietly(turnId, workerOwner, "ACCESS_REVOKED", null);
            return;
        }
        if (!scopeService.isScopeValidForTurn(conversation, memberRole)) {
            completeBusiness(turnId, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, null, null, null, null, null);
            return;
        }
        RetrievalScope retrievalScope = scopeService.snapshotForConversation(conversation);
        RetrievalPrincipal principal = new RetrievalPrincipal(turn.getCourseId(), turn.getUserId(), memberRole);
        List<RagQaTurn> history = selectAuthorizedHistory(conversation, turn, memberRole);
        String retrievalText = buildRetrievalText(turn.getQuestion(), history);
        RetrievalOutcome retrieval = retrievalService.retrieve(
                new RetrievalRequest(principal, retrievalScope, retrievalText, String.valueOf(turnId)),
                AiCallPurpose.EMBEDDING,
                control);
        if (handleTerminalOrTimeout(turnId, workerOwner, control)) {
            return;
        }
        Long spaceId = retrieval.spaceId();
        Double threshold = retrieval.threshold();
        Double topSimilarity = clampSimilarity(retrieval.topSimilarity());
        Integer retrievalMs = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, retrieval.durationMs()));
        switch (retrieval.status()) {
            case NO_AVAILABLE_MATERIAL -> {
                completeBusiness(turnId, workerOwner, QaBusinessResult.NO_AVAILABLE_MATERIAL, null,
                        spaceId, threshold, topSimilarity, retrievalMs);
                return;
            }
            case INDEX_NOT_READY -> {
                completeBusiness(turnId, workerOwner, QaBusinessResult.INDEX_NOT_READY, null,
                        spaceId, threshold, topSimilarity, retrievalMs);
                return;
            }
            case INDEX_REBUILD_REQUIRED -> {
                completeBusiness(turnId, workerOwner, QaBusinessResult.INDEX_REBUILD_REQUIRED, null,
                        spaceId, threshold, topSimilarity, retrievalMs);
                return;
            }
            case MODEL_UNAVAILABLE -> {
                completeBusiness(turnId, workerOwner, QaBusinessResult.MODEL_UNAVAILABLE, null,
                        spaceId, threshold, topSimilarity, retrievalMs);
                return;
            }
            case ACCESS_DENIED -> {
                accessGuard.recordAsyncAccessDenied(turn.getUserId(), turn.getCourseId(), turn.getAuthSessionId(),
                        "EXECUTE_QA_TURN", "ACCESS_REVOKED");
                markFailedQuietly(turnId, workerOwner, "ACCESS_REVOKED", null);
                return;
            }
            case FAILED -> {
                handleRetrievalFailure(turnId, workerOwner, control, retrieval, spaceId, threshold, topSimilarity, retrievalMs);
                return;
            }
            case READY -> {
                // continue below
            }
        }
        List<RetrievedChunk> candidates = retrieval.candidates();
        if (candidates == null || candidates.isEmpty()) {
            completeBusiness(turnId, workerOwner, QaBusinessResult.INSUFFICIENT_EVIDENCE,
                    CitationValidator.INSUFFICIENT_ANSWER, spaceId, threshold, topSimilarity, retrievalMs);
            return;
        }
        AiModelConfigVersion chatVersion = activeChatVersion();
        boolean singleMaterial = retrievalScope.type() == cn.learnloop.system.ai.retrieval.domain.enums.RetrievalScopeType.MATERIALS
                && retrievalScope.materialIds() != null && retrievalScope.materialIds().size() == 1;
        int maxPerMaterial = singleMaterial
                ? properties.getSingleMaterialMaxEvidence() : properties.getMaxEvidencePerMaterial();
        double effectiveThreshold = threshold == null ? properties.getDefaultThreshold() : threshold;
        int evidenceBudget = chatVersion == null
                ? properties.getEvidenceTokenBudget()
                : effectiveEvidenceBudget(chatVersion, turn.getQuestion(), history);
        EvidenceSelector.SelectionResult selection = evidenceSelector.select(
                candidates, effectiveThreshold, properties.getMaxEvidence(), maxPerMaterial,
                evidenceBudget);
        List<RetrievedChunk> selected = selection.selected();
        if (selected.isEmpty()) {
            completeBusiness(turnId, workerOwner, QaBusinessResult.INSUFFICIENT_EVIDENCE,
                    CitationValidator.INSUFFICIENT_ANSWER, spaceId, threshold, topSimilarity, retrievalMs);
            return;
        }
        if (chatVersion == null) {
            completeBusiness(turnId, workerOwner, QaBusinessResult.MODEL_UNAVAILABLE, null,
                    spaceId, threshold, topSimilarity, retrievalMs);
            return;
        }
        if (retrieval.dimensions() == null || spaceId == null) {
            completeBusiness(turnId, workerOwner, QaBusinessResult.MODEL_UNAVAILABLE, null,
                    spaceId, threshold, topSimilarity, retrievalMs);
            return;
        }
        List<Long> chunkIds = selected.stream().map(RetrievedChunk::getChunkId).filter(Objects::nonNull).toList();
        if (!evidenceStillAuthorized(principal, retrievalScope, spaceId, retrieval.dimensions(), chunkIds)
                || !scopeService.isScopeValidForTurn(conversation, memberRole)
                || !historyStillAuthorized(history, conversation, memberRole)) {
            completeBusiness(turnId, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, null,
                    spaceId, threshold, topSimilarity, retrievalMs);
            return;
        }
        List<QaPromptBuilder.PromptEvidence> promptEvidence = new ArrayList<>();
        for (int i = 0; i < selected.size(); i++) {
            RetrievedChunk chunk = selected.get(i);
            promptEvidence.add(new QaPromptBuilder.PromptEvidence(
                    i + 1,
                    chunk.getMaterialName(),
                    chunk.getVersionNo() == null ? 1 : chunk.getVersionNo(),
                    chunk.getDisplayLocation(),
                    chunk.getContent()));
        }
        List<QaPromptBuilder.PromptHistory> promptHistory = new ArrayList<>();
        for (RagQaTurn historyTurn : history) {
            promptHistory.add(new QaPromptBuilder.PromptHistory(
                    historyTurn.getQuestion(), historyTurn.getAnswerText()));
        }
        QaPromptBuilder.PromptSpec promptSpec = promptBuilder.build(turn.getQuestion(), promptEvidence, promptHistory);
        if (!beginGeneration(turn, workerOwner, selected, history, spaceId, effectiveThreshold,
                topSimilarity, retrievalMs, chatVersion)) {
            handleTerminalOrTimeout(turnId, workerOwner, control);
            return;
        }
        // H13/H14/H18：发出模型调用前复核主体/会话、证据授权、会话范围、历史前文依赖与 Chat 模型可用性
        if (handleTerminalOrTimeout(turnId, workerOwner, control)) {
            return;
        }
        TurnPrincipalCheck beforeChatCheck = accessGuard.checkTurnPrincipal(
                turn.getUserId(), turn.getCourseId(), turn.getAuthSessionId());
        if (!beforeChatCheck.valid()) {
            markFailedQuietly(turnId, workerOwner, beforeChatCheck.failureCode(), null);
            return;
        }
        if (!evidenceStillAuthorized(principal, retrievalScope, spaceId, retrieval.dimensions(), chunkIds)
                || !scopeService.isScopeValidForTurn(conversation, beforeChatCheck.memberRole())
                || !historyStillAuthorized(history, conversation, beforeChatCheck.memberRole())) {
            completeBusiness(turnId, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, null,
                    spaceId, threshold, topSimilarity, retrievalMs);
            return;
        }
        if (activeChatVersion() == null) {
            completeBusiness(turnId, workerOwner, QaBusinessResult.MODEL_UNAVAILABLE, null,
                    spaceId, threshold, topSimilarity, retrievalMs);
            return;
        }
        long generationStartNanos = System.nanoTime();
        AiCallResult<String> rawResult = chatGateway.generate(
                promptSpec, AiCallPurpose.ANSWER_GENERATION, String.valueOf(turnId), control);
        if (!rawResult.success()) {
            long generationMs = elapsedMs(generationStartNanos);
            handleChatFailure(turnId, workerOwner, control, rawResult, false, spaceId, threshold, topSimilarity, retrievalMs);
            return;
        }
        Integer inputTokens = rawResult.inputTokens();
        Integer outputTokens = rawResult.outputTokens();
        Integer totalTokens = rawResult.totalTokens();
        CitationValidator.ValidationResult parsed = citationValidator.validate(
                rawResult.value(), selected.size());
        boolean repairUsed = false;
        if (!parsed.valid()) {
            if (handleTerminalOrTimeout(turnId, workerOwner, control)) {
                return;
            }
            // ADR-0009/0017：修正前复核主体/会话、证据授权、范围与全部历史前文依赖，收权后不得再次发送受限证据
            TurnPrincipalCheck beforeRepairCheck = accessGuard.checkTurnPrincipal(
                    turn.getUserId(), turn.getCourseId(), turn.getAuthSessionId());
            if (!beforeRepairCheck.valid()) {
                markFailedQuietly(turnId, workerOwner, beforeRepairCheck.failureCode(), null);
                return;
            }
            if (!evidenceStillAuthorized(principal, retrievalScope, spaceId, retrieval.dimensions(), chunkIds)
                    || !scopeService.isScopeValidForTurn(conversation, beforeRepairCheck.memberRole())
                    || !historyStillAuthorized(history, conversation, beforeRepairCheck.memberRole())) {
                completeBusiness(turnId, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, null,
                        spaceId, threshold, topSimilarity, retrievalMs);
                return;
            }
            if (activeChatVersion() == null) {
                completeBusiness(turnId, workerOwner, QaBusinessResult.MODEL_UNAVAILABLE, null,
                        spaceId, threshold, topSimilarity, retrievalMs);
                return;
            }
            QaPromptBuilder.PromptSpec repairSpec = promptBuilder.buildRepair(promptSpec, parsed.errorCode());
            AiCallResult<String> repairResult = chatGateway.generate(
                    repairSpec, AiCallPurpose.CITATION_REPAIR, String.valueOf(turnId), control);
            repairUsed = true;
            if (!repairResult.success()) {
                handleChatFailure(turnId, workerOwner, control, repairResult, true, spaceId, threshold, topSimilarity, retrievalMs);
                return;
            }
            inputTokens = addNullable(inputTokens, repairResult.inputTokens());
            outputTokens = addNullable(outputTokens, repairResult.outputTokens());
            totalTokens = addNullable(totalTokens, repairResult.totalTokens());
            parsed = citationValidator.validate(repairResult.value(), selected.size());
            if (!parsed.valid()) {
                markFailedQuietly(turnId, workerOwner, "CITATION_VALIDATION_FAILED", parsed.errorCode());
                return;
            }
        }
        long generationMs = elapsedMs(generationStartNanos);
        if (handleTerminalOrTimeout(turnId, workerOwner, control)) {
            return;
        }
        LocalDateTime now = nowUtc();
        int validating = turnMapper.markValidating(turnId, workerOwner, workerOwner, now);
        if (validating != 1) {
            handleTerminalOrTimeout(turnId, workerOwner, control);
            return;
        }
        QaDeliveryService.DeliveryOutcome outcome;
        if (parsed.result() == QaBusinessResult.INSUFFICIENT_EVIDENCE) {
            outcome = deliveryService.completeBusinessWithAccessCheck(
                    turnId, workerOwner, QaBusinessResult.INSUFFICIENT_EVIDENCE,
                    CitationValidator.INSUFFICIENT_ANSWER,
                    spaceId, threshold, topSimilarity, retrievalMs);
        } else {
            outcome = deliveryService.deliverAnswered(turnId, workerOwner, parsed, repairUsed,
                    inputTokens, outputTokens, totalTokens, generationMs);
        }
        recordOutcomeAudit(turnId, outcome);
    }

    private List<RagQaTurn> selectAuthorizedHistory(RagConversation conversation,
                                                    RagQaTurn turn,
                                                    String memberRole) {
        if (properties.getMaxHistoryTurns() <= 0) {
            return List.of();
        }
        List<RagQaTurn> candidates = turnMapper.selectHistoryCandidates(
                turn.getConversationId(), turn.getCourseId(), turn.getId(), 12);
        List<RagQaTurn> selected = new ArrayList<>();
        int usedTokens = 0;
        int historyBudget = effectiveHistoryBudget();
        var qaScopeType = cn.learnloop.system.ai.qa.domain.enums.QaScopeType.fromCode(conversation.getScopeType());
        for (RagQaTurn candidate : candidates) {
            if (selected.size() >= properties.getMaxHistoryTurns()) {
                break;
            }
            if (!evidenceAuthorizer.isHistoryEligible(
                    candidate, memberRole, conversation.getCourseId(),
                    qaScopeType, conversation.getScopeKnowledgePointId())) {
                continue;
            }
            int tokens = QaTokenEstimator.estimate(candidate.getQuestion())
                    + QaTokenEstimator.estimate(candidate.getAnswerText());
            if (usedTokens + tokens > historyBudget) {
                continue;
            }
            selected.add(candidate);
            usedTokens += tokens;
        }
        Collections.reverse(selected);
        return selected;
    }

    private int effectiveHistoryBudget() {
        AiModelConfigVersion chat = activeChatVersion();
        if (chat == null || chat.getContextWindow() == null || chat.getContextWindow() <= 0) {
            return properties.getHistoryTokenBudget();
        }
        int window = chat.getContextWindow();
        int outputReserve = chat.getMaxOutputTokens() != null && chat.getMaxOutputTokens() > 0
                ? chat.getMaxOutputTokens() : 2048;
        int available = Math.max(256, window - outputReserve - 512);
        return Math.min(properties.getHistoryTokenBudget(), available);
    }

    private int effectiveEvidenceBudget(AiModelConfigVersion chat,
                                        String question,
                                        List<RagQaTurn> history) {
        int configured = properties.getEvidenceTokenBudget();
        if (chat == null || chat.getContextWindow() == null || chat.getContextWindow() <= 0) {
            return configured;
        }
        int outputReserve = chat.getMaxOutputTokens() != null && chat.getMaxOutputTokens() > 0
                ? chat.getMaxOutputTokens() : 2048;
        int historyTokens = 0;
        if (history != null) {
            for (RagQaTurn item : history) {
                historyTokens += QaTokenEstimator.estimate(item.getQuestion())
                        + QaTokenEstimator.estimate(item.getAnswerText());
            }
        }
        int available = chat.getContextWindow() - outputReserve - historyTokens
                - QaTokenEstimator.estimate(question) - 512;
        int budget = Math.min(configured, Math.max(256, available));
        return Math.max(1, budget);
    }

    private boolean evidenceStillAuthorized(RetrievalPrincipal principal,
                                            RetrievalScope scope,
                                            Long spaceId,
                                            Integer dimensions,
                                            List<Long> chunkIds) {
        if (spaceId == null || dimensions == null || chunkIds == null || chunkIds.isEmpty()) {
            return false;
        }
        List<Long> authorized = retrievalService.authorizedChunkIds(
                principal, scope, spaceId, dimensions, chunkIds);
        return authorized != null
                && authorized.size() == chunkIds.size()
                && authorized.containsAll(chunkIds);
    }

    private String buildRetrievalText(String question, List<RagQaTurn> history) {
        String current = question == null ? "" : question.strip();
        if (current.isEmpty() || history == null || history.isEmpty() || !isFollowUp(current)) {
            return current;
        }
        RagQaTurn latest = history.get(history.size() - 1);
        String prior = latest.getQuestion() == null ? "" : latest.getQuestion().strip();
        if (prior.isEmpty()) {
            return current;
        }
        int remainingBudget = 2000 - current.length();
        if (remainingBudget <= 1) {
            return current;
        }
        int priorLimit = Math.min(500, remainingBudget - 1);
        prior = truncateCodePoints(prior, priorLimit);
        if (prior.isEmpty()) {
            return current;
        }
        String combined = prior + "\n" + current;
        return combined.length() <= 2000 ? combined : current;
    }

    private static boolean isFollowUp(String question) {
        if (question.length() <= 60) {
            return true;
        }
        String lower = question.toLowerCase(java.util.Locale.ROOT);
        for (String cue : List.of("它", "这个", "那个", "上述", "前面", "刚才", "继续", "展开",
                "为什么", "怎么", "如何", "what about", "how about", "explain more", "about it",
                "about that", "in that", "those", "they")) {
            if (lower.contains(cue)) {
                return true;
            }
        }
        return false;
    }

    private static String truncateCodePoints(String text, int maxCodePoints) {
        if (text == null || maxCodePoints <= 0) {
            return "";
        }
        int count = text.codePointCount(0, text.length());
        if (count <= maxCodePoints) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, maxCodePoints));
    }

    private boolean historyStillAuthorized(List<RagQaTurn> history,
                                           RagConversation conversation,
                                           String memberRole) {
        if (history == null || history.isEmpty()) {
            return true;
        }
        QaScopeType scopeType = QaScopeType.fromCode(conversation.getScopeType());
        for (RagQaTurn item : history) {
            if (!evidenceAuthorizer.isHistoryEligible(
                    item, memberRole, conversation.getCourseId(),
                    scopeType, conversation.getScopeKnowledgePointId())) {
                return false;
            }
        }
        return true;
    }

    private boolean beginGeneration(RagQaTurn turn,
                                    String workerOwner,
                                    List<RetrievedChunk> selected,
                                    List<RagQaTurn> history,
                                    Long spaceId,
                                    double threshold,
                                    Double topSimilarity,
                                    Integer retrievalMs,
                                    AiModelConfigVersion chatVersion) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        Boolean result = tx.execute(status -> {
            LocalDateTime now = nowUtc();
            int updated = turnMapper.beginGeneration(
                    turn.getId(), workerOwner, spaceId, threshold, clampSimilarity(topSimilarity), retrievalMs,
                    chatVersion.getConfigId(), chatVersion.getId(), workerOwner, now);
            if (updated != 1) {
                return false;
            }
            for (int i = 0; i < selected.size(); i++) {
                RetrievedChunk chunk = selected.get(i);
                RagQaEvidence evidence = new RagQaEvidence();
                evidence.setTurnId(turn.getId());
                evidence.setCourseId(turn.getCourseId());
                evidence.setConversationId(turn.getConversationId());
                evidence.setMaterialId(chunk.getMaterialId());
                evidence.setVersionId(chunk.getVersionId());
                evidence.setChunkSetId(chunk.getChunkSetId());
                evidence.setChunkId(chunk.getChunkId());
                evidence.setSpaceId(spaceId);
                evidence.setMaterialName(chunk.getMaterialName() == null ? "" : chunk.getMaterialName());
                evidence.setVersionNo(chunk.getVersionNo() == null ? 1 : chunk.getVersionNo());
                evidence.setChunkIndex(chunk.getChunkIndex() == null ? 0 : chunk.getChunkIndex());
                evidence.setUnitIndex(chunk.getUnitIndex() == null ? 0 : chunk.getUnitIndex());
                evidence.setDisplayLocation(chunk.getDisplayLocation() == null ? "" : chunk.getDisplayLocation());
                evidence.setLocation(chunk.getLocation() == null || chunk.getLocation().isBlank()
                        ? "{}" : chunk.getLocation());
                evidence.setSnippet(chunk.getContent() == null ? "" : chunk.getContent());
                evidence.setSimilarity(clampSimilarity(chunk.getSimilarity() == null ? 0.0 : chunk.getSimilarity()));
                evidence.setEvidenceRank(i + 1);
                evidence.setCreateTime(now);
                evidenceMapper.insertEvidence(evidence);
            }
            for (int i = 0; i < history.size(); i++) {
                turnMapper.insertTurnHistory(turn.getCourseId(), turn.getConversationId(),
                        turn.getId(), history.get(i).getId(), i + 1);
            }
            return true;
        });
        return Boolean.TRUE.equals(result);
    }

    private void handleRetrievalFailure(Long turnId,
                                        String workerOwner,
                                        AiCallControl control,
                                        RetrievalOutcome retrieval,
                                        Long spaceId,
                                        Double threshold,
                                        Double topSimilarity,
                                        Integer retrievalMs) {
        AiFailureCategory category = retrieval.failureCategory();
        if (category == AiFailureCategory.CANCELLED) {
            if (handleTerminalOrTimeout(turnId, workerOwner, control)) {
                return;
            }
            if (activeEmbeddingUnavailable()) {
                completeBusiness(turnId, workerOwner, QaBusinessResult.MODEL_UNAVAILABLE, null,
                        spaceId, threshold, topSimilarity, retrievalMs);
                return;
            }
            markFailedQuietly(turnId, workerOwner, "RETRIEVAL_FAILED", "CANCELLED");
            return;
        }
        markFailedQuietly(turnId, workerOwner, "RETRIEVAL_FAILED", category == null ? null : category.name());
    }

    private void handleChatFailure(Long turnId,
                                   String workerOwner,
                                   AiCallControl control,
                                   AiCallResult<String> rawResult,
                                   boolean repair,
                                   Long spaceId,
                                   Double threshold,
                                   Double topSimilarity,
                                   Integer retrievalMs) {
        AiFailureCategory category = rawResult.failureCategory() == null
                ? AiFailureCategory.UNKNOWN : rawResult.failureCategory();
        if (category == AiFailureCategory.CANCELLED) {
            if (handleTerminalOrTimeout(turnId, workerOwner, control)) {
                return;
            }
            if (!chatModelAvailable()) {
                completeBusiness(turnId, workerOwner, QaBusinessResult.MODEL_UNAVAILABLE, null,
                        spaceId, threshold, topSimilarity, retrievalMs);
                return;
            }
            markFailedQuietly(turnId, workerOwner, repair ? "CITATION_REPAIR_FAILED" : "GENERATION_FAILED", "CANCELLED");
            return;
        }
        if (category == AiFailureCategory.MODEL_UNAVAILABLE
                || category == AiFailureCategory.CREDENTIAL_UNAVAILABLE) {
            completeBusiness(turnId, workerOwner, QaBusinessResult.MODEL_UNAVAILABLE, null,
                    spaceId, threshold, topSimilarity, retrievalMs);
            return;
        }
        markFailedQuietly(turnId, workerOwner, repair ? "CITATION_REPAIR_FAILED" : "GENERATION_FAILED", category.name());
    }

    private void completeBusiness(Long turnId,
                                  String workerOwner,
                                  QaBusinessResult result,
                                  String answerText,
                                  Long spaceId,
                                  Double threshold,
                                  Double topSimilarity,
                                  Integer retrievalMs) {
        if (handleTerminalOrTimeout(turnId, workerOwner, null)) {
            return;
        }
        QaDeliveryService.DeliveryOutcome outcome = deliveryService.completeBusinessWithAccessCheck(
                turnId, workerOwner, result, answerText, spaceId, threshold,
                clampSimilarity(topSimilarity), retrievalMs);
        recordOutcomeAudit(turnId, outcome);
    }

    private void recordOutcomeAudit(Long turnId, QaDeliveryService.DeliveryOutcome outcome) {
        if (outcome == null || outcome.failureCode() == null) {
            return;
        }
        String code = outcome.failureCode();
        if (!"ACCESS_REVOKED".equals(code)
                && !"AUTH_SESSION_REVOKED".equals(code)
                && !"PERMISSION_REVOKED".equals(code)) {
            return;
        }
        RagQaTurn turn = turnMapper.selectTurnById(turnId);
        if (turn == null) {
            return;
        }
        accessGuard.recordAsyncAccessDenied(turn.getUserId(), turn.getCourseId(), turn.getAuthSessionId(),
                "DELIVER_QA_TURN", code);
    }

    private boolean handleTerminalOrTimeout(Long turnId, String workerOwner, AiCallControl control) {
        RagQaTurn fresh = turnMapper.selectTurnById(turnId);
        if (fresh == null || isTerminal(fresh)) {
            return true;
        }
        if (workerOwner == null || !workerOwner.equals(fresh.getWorkerInstance())) {
            return true;
        }
        LocalDateTime now = nowUtc();
        if (!now.isBefore(fresh.getDeadlineAt())) {
            turnMapper.markTimedOutIfActive(turnId, workerOwner, workerOwner, now);
            return true;
        }
        if (control != null && control.isCancelled()) {
            turnMapper.markTimedOutIfActive(turnId, workerOwner, workerOwner, now);
            return true;
        }
        return false;
    }

    private boolean stillActiveBeforeStage(Long turnId, String workerOwner) {
        RagQaTurn fresh = turnMapper.selectTurnById(turnId);
        if (fresh == null || isTerminal(fresh)) {
            return false;
        }
        if (workerOwner == null || !workerOwner.equals(fresh.getWorkerInstance())) {
            return false;
        }
        LocalDateTime now = nowUtc();
        if (now.isAfter(fresh.getDeadlineAt()) || now.isEqual(fresh.getDeadlineAt())) {
            turnMapper.markTimedOutIfActive(turnId, workerOwner, workerOwner, now);
            return false;
        }
        return true;
    }

    private AiModelConfigVersion activeChatVersion() {
        AiRuntimeControl control = runtimeControlMapper.selectControl();
        if (control == null || Boolean.TRUE.equals(control.getGlobalDisabled())) {
            return null;
        }
        return aiVersionMapper.selectActiveByModelType(AiModelType.CHAT.name());
    }

    private boolean activeEmbeddingUnavailable() {
        AiRuntimeControl control = runtimeControlMapper.selectControl();
        if (control == null || Boolean.TRUE.equals(control.getGlobalDisabled())) {
            return true;
        }
        AiModelConfigVersion embedding = aiVersionMapper.selectActiveByModelType(AiModelType.EMBEDDING.name());
        return embedding == null || embedding.getEmbeddingSpaceId() == null;
    }

    private boolean chatModelAvailable() {
        return activeChatVersion() != null;
    }

    private void markFailedQuietly(Long turnId, String workerOwner, String failureCode, String failureReason) {
        if (workerOwner == null || workerOwner.isBlank()) {
            return;
        }
        try {
            turnMapper.markFailed(turnId, workerOwner, failureCode, truncateReason(failureReason), workerOwner, nowUtc());
        } catch (RuntimeException ex) {
            log.warn("[qa][failed to mark turn failure turnId={} err={}]", turnId, ex.getClass().getSimpleName());
        }
    }

    private static String truncateReason(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() <= 500 ? reason : reason.substring(0, 500);
    }

    private static boolean isTerminal(RagQaTurn turn) {
        return QaTurnStateMachine.isTerminal(QaExecutionStatus.fromCode(turn.getExecutionStatus()));
    }

    private static Double clampSimilarity(Double value) {
        if (value == null) {
            return null;
        }
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0;
        }
        return Math.max(-1.0, Math.min(1.0, value));
    }

    private static Integer addNullable(Integer left, Integer right) {
        if (left == null && right == null) {
            return null;
        }
        int sum = (left == null ? 0 : Math.max(0, left)) + (right == null ? 0 : Math.max(0, right));
        return Math.min(Integer.MAX_VALUE, sum);
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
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
