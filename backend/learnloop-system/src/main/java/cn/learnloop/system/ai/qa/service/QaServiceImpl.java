package cn.learnloop.system.ai.qa.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AiGovernanceErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.QaErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialVisibility;
import cn.learnloop.system.ai.material.service.MaterialRules;
import cn.learnloop.system.ai.material.service.MaterialVersionGuard;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.qa.config.QaProperties;
import cn.learnloop.system.ai.qa.domain.bo.QaAskBO;
import cn.learnloop.system.ai.qa.domain.bo.QaConversationQueryBO;
import cn.learnloop.system.ai.qa.domain.bo.QaCreateConversationBO;
import cn.learnloop.system.ai.qa.domain.bo.QaFeedbackSubmitBO;
import cn.learnloop.system.ai.qa.domain.bo.QaRenameConversationBO;
import cn.learnloop.system.ai.qa.domain.bo.QaRetrievalTestBO;
import cn.learnloop.system.ai.qa.domain.entity.RagConversation;
import cn.learnloop.system.ai.qa.domain.entity.RagQaFeedback;
import cn.learnloop.system.ai.qa.domain.entity.RagQaTurn;
import cn.learnloop.system.ai.qa.domain.enums.QaBusinessResult;
import cn.learnloop.system.ai.qa.domain.enums.QaExecutionStatus;
import cn.learnloop.system.ai.qa.domain.enums.QaProtectionState;
import cn.learnloop.system.ai.qa.domain.enums.QaScopeType;
import cn.learnloop.system.ai.qa.domain.vo.QaChunkExcerptVO;
import cn.learnloop.system.ai.qa.domain.vo.QaCitationDetailVO;
import cn.learnloop.system.ai.qa.domain.vo.QaCitationRow;
import cn.learnloop.system.ai.qa.domain.vo.QaCitationVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationDetailVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationRow;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationStartVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationSummaryVO;
import cn.learnloop.system.ai.qa.domain.vo.QaFeedbackVO;
import cn.learnloop.system.ai.qa.domain.vo.QaRetrievalCandidateVO;
import cn.learnloop.system.ai.qa.domain.vo.QaRetrievalTestVO;
import cn.learnloop.system.ai.qa.domain.vo.QaTurnVO;
import cn.learnloop.system.ai.qa.mapper.QaConversationMapper;
import cn.learnloop.system.ai.qa.mapper.QaEvidenceMapper;
import cn.learnloop.system.ai.qa.mapper.QaFeedbackMapper;
import cn.learnloop.system.ai.qa.mapper.QaTurnMapper;
import cn.learnloop.system.ai.qa.service.QaAccessGuard.QaPrincipal;
import cn.learnloop.system.ai.qa.support.CitationValidator;
import cn.learnloop.system.ai.qa.support.QaFeedbackRules;
import cn.learnloop.system.ai.qa.support.QaQuotaRules;
import cn.learnloop.system.ai.qa.support.QaTurnStateMachine;
import cn.learnloop.system.ai.retrieval.domain.RetrievalOutcome;
import cn.learnloop.system.ai.retrieval.domain.RetrievalPrincipal;
import cn.learnloop.system.ai.retrieval.domain.RetrievalRequest;
import cn.learnloop.system.ai.retrieval.domain.vo.RetrievedChunk;
import cn.learnloop.system.ai.retrieval.service.RetrievalService;
import cn.learnloop.system.ai.retrieval.support.EvidenceSelector;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 课程问答应用服务（M3-E07）：本人会话/历史、首问原子创建或追加轮次、异步受理与幂等、
 * 停止轮次、引用核对、受保护历史与永久清理展示，以及教师纯检索诊断。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QaServiceImpl implements IQaService {

    private static final int MAX_QUESTION_LENGTH = 2000;
    private static final int MAX_TITLE_LENGTH = 50;
    private static final int TITLE_PREFIX_LENGTH = 30;
    private static final int MAX_KEYWORD_LENGTH = 100;

    private final QaAccessGuard accessGuard;
    private final QaScopeService scopeService;
    private final QaConversationMapper conversationMapper;
    private final QaTurnMapper turnMapper;
    private final QaEvidenceMapper evidenceMapper;
    private final QaFeedbackMapper feedbackMapper;
    private final QaEvidenceAuthorizer evidenceAuthorizer;
    private final QaTurnControlRegistry controlRegistry;
    private final QaRetrievalDiagnosticRateLimiter retrievalDiagnosticRateLimiter;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final RetrievalService retrievalService;
    private final EvidenceSelector evidenceSelector;
    private final QaProperties properties;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    private record TurnBundle(RagConversation conversation, RagQaTurn turn) {
    }

    private record ConversationBundle(RagConversation conversation, List<RagQaTurn> turns) {
    }

    @Override
    public PageResult<QaConversationSummaryVO> listConversations(LoginUser actor,
                                                                 Long courseId,
                                                                 QaConversationQueryBO query,
                                                                 HttpRequestMeta meta,
                                                                 String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "LIST_QA_CONVERSATIONS", "course:qa:list", meta, requestPath);
        QaConversationQueryBO safe = query == null ? new QaConversationQueryBO() : query;
        int pageNo = safe.getPageNo() == null ? 1 : safe.getPageNo();
        int pageSize = safe.getPageSize() == null ? 20 : safe.getPageSize();
        if (pageNo < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "页码最小值为 1");
        }
        if (pageSize < 1 || pageSize > 100) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "每页条数必须在 1 到 100 之间");
        }
        String keyword = safe.getKeyword() == null ? null : safe.getKeyword().strip();
        if (keyword != null && keyword.isEmpty()) {
            keyword = null;
        }
        if (keyword != null && keyword.length() > MAX_KEYWORD_LENGTH) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "搜索关键词不能超过 100 个字符");
        }
        String pattern = keyword == null ? null : CourseRules.escapeLikePattern(keyword);
        try {
            long total = conversationMapper.countOwnedActive(courseId, principal.userId(), pattern);
            if (total <= 0) {
                return new PageResult<>(List.of(), 0L);
            }
            long offset = (long) (pageNo - 1) * pageSize;
            List<QaConversationRow> rows = conversationMapper.selectOwnedPage(
                    courseId, principal.userId(), pattern, offset, pageSize);
            List<QaConversationSummaryVO> list = new ArrayList<>(rows.size());
            for (QaConversationRow row : rows) {
                list.add(toSummary(row));
            }
            return new PageResult<>(list, total);
        } catch (DataAccessException ex) {
            log.error("[qa][list conversations db error courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public QaConversationStartVO createConversation(LoginUser actor,
                                                    Long courseId,
                                                    QaCreateConversationBO bo,
                                                    String idempotencyKey,
                                                    HttpRequestMeta meta,
                                                    String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "CREATE_QA_CONVERSATION", "course:qa:ask", meta, requestPath);
        validateIdempotencyKey(idempotencyKey);
        String question = validateQuestion(bo, true);
        QaScopeService.ResolvedScope scope = scopeService.parseAndNormalizeScope(bo == null ? null : bo.getScope());
        String requestHash = hashConversation(courseId, scope, question);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            TurnBundle bundle = tx.execute(status -> {
                CourseAccessContext context = accessGuard.lock(
                        actor, courseId, "CREATE_QA_CONVERSATION", "course:qa:ask", meta, requestPath);
                turnMapper.acquireUserQuotaLock(principal.userId());
                RagQaTurn existing = turnMapper.selectByUserAndRequestKey(principal.userId(), idempotencyKey);
                if (existing != null) {
                    return resolveExistingStartInTx(existing, requestHash, courseId, principal.userId());
                }
                QaPrincipal lockedPrincipal = new QaPrincipal(
                        principal.userId(), courseId, context.member().getMemberRole(),
                        principal.sessionId(), principal.clientType(), context.owner());
                scopeService.validateResolvedScopeForCreateInTx(
                        actor, lockedPrincipal, scope, "CREATE_QA_CONVERSATION", meta, requestPath);
                turnMapper.acquireGlobalQueueLock();
                LocalDateTime now = nowUtc();
                enforceQuota(principal.userId(), now);
                RagConversation conversation = new RagConversation();
                conversation.setCourseId(courseId);
                conversation.setUserId(principal.userId());
                conversation.setTitle(titlePrefix(question));
                conversation.setScopeType(scope.type().name());
                conversation.setScopeKnowledgePointId(scope.knowledgePointId());
                conversation.setTurnCount(0);
                conversation.setVersion(1);
                conversation.setCreator(String.valueOf(principal.userId()));
                conversation.setUpdater(String.valueOf(principal.userId()));
                conversation.setCreateTime(now);
                conversation.setUpdateTime(now);
                conversationMapper.insertConversation(conversation);
                if (scope.type() == QaScopeType.MATERIALS) {
                    for (Long materialId : scope.materialIds()) {
                        conversationMapper.insertConversationMaterial(courseId, conversation.getId(), materialId);
                    }
                }
                RagQaTurn turn = insertTurn(principal, conversation.getId(), idempotencyKey,
                        requestHash, question, now);
                int updated = turnMapper.incrementConversationTurn(
                        courseId, conversation.getId(), properties.getMaxTurnsPerConversation(),
                        String.valueOf(principal.userId()), now);
                if (updated != 1) {
                    throw new ServiceException(QaErrorCodeConstants.QA_TURN_LIMIT_REACHED);
                }
                conversation.setTurnCount(1);
                conversation.setLastTurnAt(now);
                conversation.setUpdateTime(now);
                return new TurnBundle(conversation, turn);
            });
            if (bundle == null) {
                throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
            }
            return new QaConversationStartVO(
                    toSummary(bundle.conversation()),
                    toTurnVO(bundle.turn(), principal.memberRole()));
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordAccessDenied(ex);
            if (CourseAccessService.REASON_RESOURCE_MISMATCH.equals(ex.getReasonCode())) {
                throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_UNAVAILABLE);
            }
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            return resolveDuplicateCreate(principal, courseId, idempotencyKey, requestHash);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[qa][create conversation db error courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public QaConversationDetailVO getConversation(LoginUser actor,
                                                  Long courseId,
                                                  Long conversationId,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "VIEW_QA_CONVERSATION", "course:qa:query", meta, requestPath);
        RagConversation conversation = conversationMapper.selectOwnedActive(courseId, conversationId, principal.userId());
        if (conversation == null) {
            throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
        }
        List<RagQaTurn> turns = turnMapper.selectByConversationId(courseId, conversationId);
        Map<Long, RagQaFeedback> feedbackByTurn = new LinkedHashMap<>();
        if (!turns.isEmpty()) {
            List<Long> turnIds = turns.stream().map(RagQaTurn::getId).toList();
            List<RagQaFeedback> feedbackRows = feedbackMapper.selectActiveByTurnIds(turnIds, principal.userId());
            if (feedbackRows != null) {
                for (RagQaFeedback row : feedbackRows) {
                    if (row != null && row.getTurnId() != null) {
                        feedbackByTurn.put(row.getTurnId(), row);
                    }
                }
            }
        }
        List<QaTurnVO> turnVOs = new ArrayList<>(turns.size());
        for (RagQaTurn turn : turns) {
            turnVOs.add(toTurnVO(turn, principal.memberRole(), feedbackByTurn.get(turn.getId())));
        }
        return new QaConversationDetailVO(toSummary(conversation), turnVOs);
    }

    @Override
    public QaConversationSummaryVO renameConversation(LoginUser actor,
                                                      Long courseId,
                                                      Long conversationId,
                                                      QaRenameConversationBO bo,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "RENAME_QA_CONVERSATION", "course:qa:update", meta, requestPath);
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        String title = bo.getTitle() == null ? "" : bo.getTitle().strip();
        if (title.isEmpty() || title.length() > MAX_TITLE_LENGTH) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "会话标题需为 1 到 50 个字符");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            RagConversation updated = tx.execute(status -> {
                accessGuard.lock(actor, courseId, "RENAME_QA_CONVERSATION", "course:qa:update", meta, requestPath);
                RagConversation current = conversationMapper.selectOwnedActiveForUpdate(
                        courseId, conversationId, principal.userId());
                if (current == null) {
                    throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
                }
                LocalDateTime now = nowUtc();
                int affected = conversationMapper.updateTitle(
                        courseId, conversationId, principal.userId(), title,
                        String.valueOf(principal.userId()), now);
                if (affected != 1) {
                    throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
                }
                current.setTitle(title);
                return current;
            });
            if (updated == null) {
                throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
            }
            return toSummary(updated);
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[qa][rename conversation db error conversationId={} err={}]",
                    conversationId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public void deleteConversation(LoginUser actor,
                                   Long courseId,
                                   Long conversationId,
                                   HttpRequestMeta meta,
                                   String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "DELETE_QA_CONVERSATION", "course:qa:delete", meta, requestPath);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            List<Long> activeTurnIds = tx.execute(status -> {
                accessGuard.lock(actor, courseId, "DELETE_QA_CONVERSATION", "course:qa:delete", meta, requestPath);
                RagConversation conversation = conversationMapper.selectByIdForUpdate(conversationId);
                if (conversation == null
                        || !Objects.equals(conversation.getCourseId(), courseId)
                        || !Objects.equals(conversation.getUserId(), principal.userId())) {
                    throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
                }
                if (Boolean.TRUE.equals(conversation.getDeleted())
                        || conversation.getPurgedAt() != null) {
                    return List.<Long>of();
                }
                List<Long> active = conversationMapper.selectActiveTurnIdsByConversation(conversationId);
                LocalDateTime now = nowUtc();
                conversationMapper.cancelActiveTurnsByConversation(
                        conversationId, courseId, "CONVERSATION_DELETED",
                        String.valueOf(principal.userId()), now);
                int updated = conversationMapper.softDelete(
                        courseId, conversationId, principal.userId(),
                        String.valueOf(principal.userId()), now);
                if (updated != 1) {
                    throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
                }
                return active == null ? List.<Long>of() : active;
            });
            if (activeTurnIds != null) {
                for (Long turnId : activeTurnIds) {
                    controlRegistry.cancel(turnId);
                }
            }
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[qa][delete conversation db error conversationId={} err={}]",
                    conversationId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public QaTurnVO submitTurn(LoginUser actor,
                               Long courseId,
                               Long conversationId,
                               QaAskBO bo,
                               String idempotencyKey,
                               HttpRequestMeta meta,
                               String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "ASK_QA_TURN", "course:qa:ask", meta, requestPath);
        validateIdempotencyKey(idempotencyKey);
        String question = validateQuestion(bo, false);
        String requestHash = hashTurn(courseId, conversationId, question);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            TurnBundle bundle = tx.execute(status -> {
                CourseAccessContext context = accessGuard.lock(
                        actor, courseId, "ASK_QA_TURN", "course:qa:ask", meta, requestPath);
                String role = context.member().getMemberRole();
                turnMapper.acquireUserQuotaLock(principal.userId());
                RagQaTurn existing = turnMapper.selectByUserAndRequestKey(principal.userId(), idempotencyKey);
                if (existing != null) {
                    return resolveExistingTurnInTx(existing, requestHash, courseId, conversationId, principal.userId());
                }
                RagConversation conversation = conversationMapper.selectOwnedActiveForUpdate(
                        courseId, conversationId, principal.userId());
                if (conversation == null) {
                    throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
                }
                QaPrincipal lockedPrincipal = new QaPrincipal(
                        principal.userId(), courseId, role, principal.sessionId(),
                        principal.clientType(), principal.owner());
                scopeService.resolveForExisting(
                        actor, lockedPrincipal, conversation, "ASK_QA_TURN", meta, requestPath);
                if (conversation.getTurnCount() != null
                        && conversation.getTurnCount() >= properties.getMaxTurnsPerConversation()) {
                    throw new ServiceException(QaErrorCodeConstants.QA_TURN_LIMIT_REACHED);
                }
                if (turnMapper.countActiveByConversation(conversationId) >= 1) {
                    throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_BUSY);
                }
                turnMapper.acquireGlobalQueueLock();
                LocalDateTime now = nowUtc();
                enforceQuota(principal.userId(), now);
                RagQaTurn turn = insertTurn(principal, conversationId, idempotencyKey,
                        requestHash, question, now);
                int updated = turnMapper.incrementConversationTurn(
                        courseId, conversationId, properties.getMaxTurnsPerConversation(),
                        String.valueOf(principal.userId()), now);
                if (updated != 1) {
                    throw new ServiceException(QaErrorCodeConstants.QA_TURN_LIMIT_REACHED);
                }
                conversation.setTurnCount((conversation.getTurnCount() == null ? 0 : conversation.getTurnCount()) + 1);
                conversation.setLastTurnAt(now);
                conversation.setUpdateTime(now);
                return new TurnBundle(conversation, turn);
            });
            if (bundle == null) {
                throw new ServiceException(QaErrorCodeConstants.QA_TURN_NOT_FOUND);
            }
            return toTurnVO(bundle.turn(), principal.memberRole());
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordAccessDenied(ex);
            if (CourseAccessService.REASON_RESOURCE_MISMATCH.equals(ex.getReasonCode())) {
                throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_UNAVAILABLE);
            }
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            return resolveDuplicateTurn(principal, courseId, conversationId, idempotencyKey, requestHash);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[qa][submit turn db error courseId={} conversationId={} err={}]",
                    courseId, conversationId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public QaTurnVO getTurn(LoginUser actor,
                            Long courseId,
                            Long conversationId,
                            Long turnId,
                            HttpRequestMeta meta,
                            String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "VIEW_QA_TURN", "course:qa:query", meta, requestPath);
        RagConversation conversation = conversationMapper.selectOwnedActive(
                courseId, conversationId, principal.userId());
        if (conversation == null) {
            throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
        }
        RagQaTurn turn = turnMapper.selectOwnedByConversation(
                courseId, conversationId, turnId, principal.userId());
        if (turn == null) {
            throw new ServiceException(QaErrorCodeConstants.QA_TURN_NOT_FOUND);
        }
        RagQaFeedback feedback = feedbackMapper.selectByTurnId(turnId);
        if (feedback != null && (!Boolean.FALSE.equals(feedback.getWithdrawn())
                || !Objects.equals(feedback.getUserId(), principal.userId()))) {
            feedback = null;
        }
        return toTurnVO(turn, principal.memberRole(), feedback);
    }

    @Override
    public QaTurnVO cancelTurn(LoginUser actor,
                               Long courseId,
                               Long conversationId,
                               Long turnId,
                               HttpRequestMeta meta,
                               String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "CANCEL_QA_TURN", "course:qa:cancel", meta, requestPath);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        boolean cancelSignal = false;
        try {
            TurnBundle bundle = tx.execute(status -> {
                accessGuard.lock(actor, courseId, "CANCEL_QA_TURN", "course:qa:cancel", meta, requestPath);
                RagConversation conversation = conversationMapper.selectOwnedActiveForUpdate(
                        courseId, conversationId, principal.userId());
                if (conversation == null) {
                    throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
                }
                RagQaTurn turn = turnMapper.selectOwnedByConversation(
                        courseId, conversationId, turnId, principal.userId());
                if (turn == null) {
                    throw new ServiceException(QaErrorCodeConstants.QA_TURN_NOT_FOUND);
                }
                RagQaTurn locked = turnMapper.selectTurnForUpdate(turnId);
                if (locked == null || !Objects.equals(locked.getUserId(), principal.userId())) {
                    throw new ServiceException(QaErrorCodeConstants.QA_TURN_NOT_FOUND);
                }
                QaExecutionStatus executionStatus = QaExecutionStatus.fromCode(locked.getExecutionStatus());
                if (executionStatus == QaExecutionStatus.CANCELLED) {
                    return new TurnBundle(conversation, locked);
                }
                if (!QaTurnStateMachine.isActive(executionStatus)) {
                    throw new ServiceException(QaErrorCodeConstants.QA_TURN_STATE_CONFLICT);
                }
                LocalDateTime now = nowUtc();
                int updated = turnMapper.markCancelledByUser(
                        courseId, conversationId, turnId, principal.userId(),
                        String.valueOf(principal.userId()), now);
                if (updated != 1) {
                    RagQaTurn refreshed = turnMapper.selectTurnById(turnId);
                    if (refreshed != null
                            && QaExecutionStatus.CANCELLED.name().equals(refreshed.getExecutionStatus())) {
                        return new TurnBundle(conversation, refreshed);
                    }
                    throw new ServiceException(QaErrorCodeConstants.QA_TURN_STATE_CONFLICT);
                }
                return new TurnBundle(conversation, turnMapper.selectTurnById(turnId));
            });
            if (bundle == null) {
                throw new ServiceException(QaErrorCodeConstants.QA_TURN_NOT_FOUND);
            }
            cancelSignal = QaExecutionStatus.CANCELLED.name().equals(bundle.turn().getExecutionStatus());
            if (cancelSignal) {
                controlRegistry.cancel(turnId);
            }
            return toTurnVO(bundle.turn(), principal.memberRole());
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[qa][cancel turn db error turnId={} err={}]", turnId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public QaCitationDetailVO getCitation(LoginUser actor,
                                          Long courseId,
                                          Long conversationId,
                                          Long turnId,
                                          Long citationId,
                                          String expand,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "VIEW_QA_CITATION", "course:qa:query", meta, requestPath);
        String expandDirection = normalizeExpand(expand);
        RagConversation conversation = conversationMapper.selectOwnedActive(
                courseId, conversationId, principal.userId());
        if (conversation == null) {
            throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
        }
        RagQaTurn turn = turnMapper.selectOwnedByConversation(
                courseId, conversationId, turnId, principal.userId());
        if (turn == null) {
            throw new ServiceException(QaErrorCodeConstants.QA_TURN_NOT_FOUND);
        }
        QaProtectionState protection = evidenceAuthorizer.evaluateTurnProtection(turn, principal.memberRole());
        if (protection != QaProtectionState.NONE) {
            throw new ServiceException(QaErrorCodeConstants.QA_CITATION_RESTRICTED);
        }
        QaCitationRow row = evidenceMapper.selectCitationRow(
                citationId, turnId, conversationId, courseId, principal.userId());
        if (row == null) {
            throw new ServiceException(QaErrorCodeConstants.QA_CITATION_NOT_FOUND);
        }
        if (row.getSourcePurgedAt() != null) {
            throw new ServiceException(QaErrorCodeConstants.QA_CITATION_RESTRICTED);
        }
        CourseMaterial material = materialMapper.selectByIdAny(row.getMaterialId());
        CourseMaterialVersion version = versionMapper.selectById(row.getVersionId());
        if (!evidenceAccessibleForCitation(row, material, version, principal.memberRole())) {
            throw new ServiceException(QaErrorCodeConstants.QA_CITATION_RESTRICTED);
        }
        boolean currentVersion = material != null
                && Objects.equals(material.getCurrentVersionId(), row.getVersionId())
                && version != null
                && "CURRENT".equals(version.getState());
        QaCitationDetailVO vo = new QaCitationDetailVO();
        vo.setId(String.valueOf(row.getCitationId()));
        vo.setNumber(row.getCitationNo());
        vo.setMaterialId(String.valueOf(row.getMaterialId()));
        vo.setMaterialName(row.getMaterialName());
        vo.setVersionId(String.valueOf(row.getVersionId()));
        vo.setVersionNo(row.getVersionNo());
        vo.setDisplayLocation(row.getDisplayLocation());
        vo.setLocation(parseLocation(row.getLocation()));
        vo.setSnippet(row.getSnippet());
        vo.setCurrentVersion(currentVersion);
        vo.setOldVersion(!currentVersion);
        vo.setExpand(expandDirection);
        if ("PREV".equals(expandDirection)) {
            var chunk = evidenceMapper.selectPreviousChunk(
                    row.getChunkSetId(), row.getUnitIndex(), row.getChunkIndex());
            vo.setPrevious(toExcerpt(chunk));
        } else if ("NEXT".equals(expandDirection)) {
            var chunk = evidenceMapper.selectNextChunk(
                    row.getChunkSetId(), row.getUnitIndex(), row.getChunkIndex());
            vo.setNext(toExcerpt(chunk));
        }
        return vo;
    }

    @Override
    public QaRetrievalTestVO runRetrievalTest(LoginUser actor,
                                              Long courseId,
                                              QaRetrievalTestBO bo,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "RUN_RETRIEVAL_DIAGNOSTIC", "course:rag:test", meta, requestPath);
        if (!"TEACHER".equals(principal.memberRole())) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        String question = normalizeQuestion(bo.getQuestion());
        QaScopeService.ResolvedScope scope = scopeService.resolveForCreate(
                actor, principal, bo.getScope(), "RUN_RETRIEVAL_DIAGNOSTIC", meta, requestPath);
        retrievalDiagnosticRateLimiter.assertAllowed(principal.userId());
        RetrievalPrincipal retrievalPrincipal = new RetrievalPrincipal(
                courseId, principal.userId(), principal.memberRole());
        RetrievalOutcome outcome = retrievalService.retrieve(
                new RetrievalRequest(retrievalPrincipal, toRetrievalScope(scope), question, null),
                cn.learnloop.system.ai.domain.enums.AiCallPurpose.RETRIEVAL_DIAGNOSTIC,
                null);
        QaRetrievalTestVO vo = new QaRetrievalTestVO();
        vo.setQuestion(question);
        vo.setRetrievalText(outcome.retrievalText());
        vo.setScopeType(scope.type().name());
        vo.setMaterialIds(scope.materialIds().stream().map(String::valueOf).toList());
        vo.setKnowledgePointId(scope.knowledgePointId() == null ? null : String.valueOf(scope.knowledgePointId()));
        vo.setThreshold(outcome.threshold());
        vo.setTopSimilarity(outcome.topSimilarity());
        vo.setDurationMs(outcome.durationMs());
        vo.setStatus(outcome.status().name());
        vo.setGenerationSkipped(true);
        vo.setRefusalReason(refusalReason(outcome.status()));
        if (outcome.status() == RetrievalOutcome.Status.READY) {
            double threshold = outcome.threshold();
            int maxPerMaterial = scope.type() == QaScopeType.MATERIALS && scope.materialIds().size() == 1
                    ? properties.getSingleMaterialMaxEvidence() : properties.getMaxEvidencePerMaterial();
            EvidenceSelector.SelectionResult selection = evidenceSelector.select(
                    outcome.candidates(), threshold, properties.getMaxEvidence(), maxPerMaterial,
                    properties.getEvidenceTokenBudget());
            Map<Long, EvidenceSelector.Decision> decisionById = new LinkedHashMap<>();
            for (EvidenceSelector.Decision decision : selection.decisions()) {
                if (decision.chunkId() >= 0) {
                    decisionById.put(decision.chunkId(), decision);
                }
            }
            List<RetrievedChunk> ordered = new ArrayList<>(outcome.candidates());
            ordered.sort((left, right) -> Double.compare(
                    right.getSimilarity() == null ? Double.NEGATIVE_INFINITY : right.getSimilarity(),
                    left.getSimilarity() == null ? Double.NEGATIVE_INFINITY : left.getSimilarity()));
            int rank = 1;
            for (RetrievedChunk chunk : ordered) {
                EvidenceSelector.Decision decision = decisionById.get(chunk.getChunkId());
                QaRetrievalCandidateVO candidate = new QaRetrievalCandidateVO();
                candidate.setRank(rank++);
                candidate.setMaterialId(String.valueOf(chunk.getMaterialId()));
                candidate.setMaterialName(chunk.getMaterialName());
                candidate.setVersionId(String.valueOf(chunk.getVersionId()));
                candidate.setVersionNo(chunk.getVersionNo());
                candidate.setChunkIndex(chunk.getChunkIndex());
                candidate.setUnitIndex(chunk.getUnitIndex());
                candidate.setDisplayLocation(chunk.getDisplayLocation());
                candidate.setLocation(parseLocation(chunk.getLocation()));
                candidate.setContent(chunk.getContent());
                candidate.setScore(chunk.getSimilarity());
                candidate.setThreshold(threshold);
                candidate.setAboveThreshold(chunk.getSimilarity() != null && chunk.getSimilarity() >= threshold);
                candidate.setSelected(decision != null && decision.selected());
                candidate.setSelectionReason(decision != null ? decision.reason() : EvidenceSelector.REASON_BELOW_THRESHOLD);
                vo.getCandidates().add(candidate);
            }
            if (selection.selected().isEmpty()) {
                vo.setRefusalReason("INSUFFICIENT_EVIDENCE");
            }
        }
        return vo;
    }

    // =====================================================================================
    // 内部流程与映射
    // =====================================================================================

    private RagQaTurn insertTurn(QaPrincipal principal,
                                 Long conversationId,
                                 String idempotencyKey,
                                 String requestHash,
                                 String question,
                                 LocalDateTime now) {
        RagQaTurn turn = new RagQaTurn();
        turn.setCourseId(principal.courseId());
        turn.setConversationId(conversationId);
        turn.setUserId(principal.userId());
        turn.setRequestKey(idempotencyKey);
        turn.setRequestHash(requestHash);
        turn.setQuestion(question);
        turn.setExecutionStatus(QaExecutionStatus.PENDING.name());
        turn.setAcceptedAt(now);
        turn.setDeadlineAt(now.plus(properties.getTurnBudget()));
        turn.setAuthSessionId(principal.sessionId());
        turn.setVersion(1);
        turn.setCreator(String.valueOf(principal.userId()));
        turn.setUpdater(String.valueOf(principal.userId()));
        turn.setCreateTime(now);
        turn.setUpdateTime(now);
        turnMapper.insertTurn(turn);
        return turn;
    }

    private void enforceQuota(Long userId, LocalDateTime now) {
        long active = turnMapper.countActiveByUser(userId);
        long minute = turnMapper.countAcceptedByUserAfter(userId, now.minusSeconds(60));
        LocalDateTime dayStart = QaQuotaRules.beijingDayStartUtc(now);
        long today = turnMapper.countAcceptedByUserFrom(userId, dayStart);
        QaQuotaRules.QuotaCheck check = QaQuotaRules.check(
                clampInt(active), clampInt(minute), clampInt(today),
                new QaQuotaRules.Limits(
                        properties.getPerUserConcurrency(),
                        properties.getPerUserPerMinute(),
                        properties.getPerUserPerDay()));
        if (check != QaQuotaRules.QuotaCheck.OK) {
            throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS);
        }
        if (turnMapper.countActiveGlobal() >= properties.getGlobalQueueCapacity()) {
            throw new ServiceException(GlobalErrorCodeConstants.TOO_MANY_REQUESTS);
        }
    }

    private TurnBundle resolveExistingStartInTx(RagQaTurn existing,
                                                String requestHash,
                                                Long courseId,
                                                Long userId) {
        if (!Objects.equals(existing.getRequestHash(), requestHash)) {
            throw new ServiceException(QaErrorCodeConstants.QA_IDEMPOTENCY_CONFLICT);
        }
        RagConversation conversation = conversationMapper.selectById(existing.getConversationId());
        if (conversation == null
                || !Objects.equals(conversation.getCourseId(), courseId)
                || !Objects.equals(conversation.getUserId(), userId)
                || Boolean.TRUE.equals(conversation.getDeleted())
                || conversation.getPurgedAt() != null) {
            throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
        }
        return new TurnBundle(conversation, existing);
    }

    private TurnBundle resolveExistingTurnInTx(RagQaTurn existing,
                                               String requestHash,
                                               Long courseId,
                                               Long conversationId,
                                               Long userId) {
        if (!Objects.equals(existing.getRequestHash(), requestHash)
                || !Objects.equals(existing.getCourseId(), courseId)
                || !Objects.equals(existing.getConversationId(), conversationId)) {
            throw new ServiceException(QaErrorCodeConstants.QA_IDEMPOTENCY_CONFLICT);
        }
        RagConversation conversation = conversationMapper.selectById(existing.getConversationId());
        if (conversation == null
                || !Objects.equals(conversation.getCourseId(), courseId)
                || !Objects.equals(conversation.getUserId(), userId)
                || Boolean.TRUE.equals(conversation.getDeleted())
                || conversation.getPurgedAt() != null) {
            throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
        }
        return new TurnBundle(conversation, existing);
    }

    private QaConversationStartVO resolveDuplicateCreate(QaPrincipal principal,
                                                         Long courseId,
                                                         String idempotencyKey,
                                                         String requestHash) {
        RagQaTurn existing = turnMapper.selectByUserAndRequestKey(principal.userId(), idempotencyKey);
        if (existing == null) {
            throw new ServiceException(QaErrorCodeConstants.QA_IDEMPOTENCY_CONFLICT);
        }
        TurnBundle bundle = resolveExistingStartInTx(existing, requestHash, courseId, principal.userId());
        return new QaConversationStartVO(
                toSummary(bundle.conversation()),
                toTurnVO(bundle.turn(), principal.memberRole()));
    }

    private QaTurnVO resolveDuplicateTurn(QaPrincipal principal,
                                          Long courseId,
                                          Long conversationId,
                                          String idempotencyKey,
                                          String requestHash) {
        RagQaTurn existing = turnMapper.selectByUserAndRequestKey(principal.userId(), idempotencyKey);
        if (existing == null) {
            throw new ServiceException(QaErrorCodeConstants.QA_IDEMPOTENCY_CONFLICT);
        }
        TurnBundle bundle = resolveExistingTurnInTx(
                existing, requestHash, courseId, conversationId, principal.userId());
        return toTurnVO(bundle.turn(), principal.memberRole());
    }

    private QaConversationSummaryVO toSummary(QaConversationRow row) {
        RagConversation conversation = new RagConversation();
        conversation.setId(row.getId());
        conversation.setCourseId(row.getCourseId());
        conversation.setUserId(row.getUserId());
        conversation.setTitle(row.getTitle());
        conversation.setScopeType(row.getScopeType());
        conversation.setScopeKnowledgePointId(row.getScopeKnowledgePointId());
        conversation.setTurnCount(row.getTurnCount());
        conversation.setLastTurnAt(row.getLastTurnAt());
        conversation.setCreateTime(row.getCreateTime());
        conversation.setUpdateTime(row.getUpdateTime());
        return toSummary(conversation);
    }

    private QaConversationSummaryVO toSummary(RagConversation conversation) {
        QaConversationSummaryVO vo = new QaConversationSummaryVO();
        vo.setId(String.valueOf(conversation.getId()));
        vo.setTitle(conversation.getTitle());
        vo.setScopeType(conversation.getScopeType());
        vo.setScopeKnowledgePointId(conversation.getScopeKnowledgePointId() == null
                ? null : String.valueOf(conversation.getScopeKnowledgePointId()));
        if (QaScopeType.MATERIALS.name().equals(conversation.getScopeType())) {
            List<Long> ids = conversationMapper.selectConversationMaterialIds(
                    conversation.getCourseId(), conversation.getId());
            if (ids != null) {
                vo.setMaterialIds(ids.stream().map(String::valueOf).toList());
            }
        }
        vo.setTurnCount(conversation.getTurnCount());
        vo.setLastTurnAt(UtcTimeUtils.formatUtc(conversation.getLastTurnAt()));
        vo.setCreateTime(UtcTimeUtils.formatUtc(conversation.getCreateTime()));
        vo.setUpdateTime(UtcTimeUtils.formatUtc(conversation.getUpdateTime()));
        return vo;
    }

    private QaTurnVO toTurnVO(RagQaTurn turn, String memberRole) {
        return toTurnVO(turn, memberRole, null);
    }

    private QaTurnVO toTurnVO(RagQaTurn turn, String memberRole, RagQaFeedback feedback) {
        QaTurnVO vo = new QaTurnVO();
        vo.setId(String.valueOf(turn.getId()));
        vo.setConversationId(String.valueOf(turn.getConversationId()));
        vo.setCourseId(String.valueOf(turn.getCourseId()));
        vo.setQuestion(turn.getQuestion());
        vo.setExecutionStatus(turn.getExecutionStatus());
        vo.setBusinessResult(turn.getBusinessResult());
        // 学生端不暴露内部失败码，仅返回安全执行状态；教师端保留脱敏失败码用于教学排查
        vo.setFailureCode("STUDENT".equals(memberRole) ? null : turn.getFailureCode());
        vo.setAcceptedAt(UtcTimeUtils.formatUtc(turn.getAcceptedAt()));
        vo.setStartedAt(UtcTimeUtils.formatUtc(turn.getStartedAt()));
        vo.setCompletedAt(UtcTimeUtils.formatUtc(turn.getCompletedAt()));
        QaProtectionState protection = QaProtectionState.NONE;
        if (QaExecutionStatus.COMPLETED.name().equals(turn.getExecutionStatus())
                && (QaBusinessResult.ANSWERED.name().equals(turn.getBusinessResult())
                || QaBusinessResult.PARTIALLY_ANSWERED.name().equals(turn.getBusinessResult())
                || QaBusinessResult.INSUFFICIENT_EVIDENCE.name().equals(turn.getBusinessResult()))) {
            protection = evidenceAuthorizer.evaluateTurnProtection(turn, memberRole);
        }
        vo.setProtectedContent(protection != QaProtectionState.NONE);
        if (protection == QaProtectionState.PURGED) {
            vo.setProtectionReason("PURGED");
            vo.setProtectionMessage("部分依据已永久删除");
        } else if (protection == QaProtectionState.RESTRICTED) {
            vo.setProtectionReason("RESTRICTED");
            vo.setProtectionMessage("部分依据当前不可访问");
        }
        if (protection == QaProtectionState.NONE
                && QaExecutionStatus.COMPLETED.name().equals(turn.getExecutionStatus())) {
            if (QaBusinessResult.INSUFFICIENT_EVIDENCE.name().equals(turn.getBusinessResult())) {
                vo.setAnswerText(CitationValidator.INSUFFICIENT_ANSWER);
            } else if (QaBusinessResult.ANSWERED.name().equals(turn.getBusinessResult())
                    || QaBusinessResult.PARTIALLY_ANSWERED.name().equals(turn.getBusinessResult())) {
                vo.setAnswerText(turn.getAnswerText());
            }
        }
        if (QaExecutionStatus.COMPLETED.name().equals(turn.getExecutionStatus())
                && (QaBusinessResult.ANSWERED.name().equals(turn.getBusinessResult())
                || QaBusinessResult.PARTIALLY_ANSWERED.name().equals(turn.getBusinessResult()))) {
            List<QaCitationRow> rows = evidenceMapper.selectCitationRowsByTurn(turn.getId());
            List<QaCitationVO> citations = new ArrayList<>();
            if (rows != null) {
                for (QaCitationRow row : rows) {
                    QaCitationVO citation = new QaCitationVO();
                    citation.setNumber(row.getCitationNo());
                    if (protection != QaProtectionState.NONE) {
                        citation.setMasked(true);
                        citation.setVersionNo(row.getVersionNo());
                    } else {
                        citation.setId(String.valueOf(row.getCitationId()));
                        citation.setMasked(false);
                        citation.setMaterialId(String.valueOf(row.getMaterialId()));
                        citation.setMaterialName(row.getMaterialName());
                        citation.setVersionId(String.valueOf(row.getVersionId()));
                        citation.setVersionNo(row.getVersionNo());
                        citation.setDisplayLocation(row.getDisplayLocation());
                        citation.setLocation(parseLocation(row.getLocation()));
                        citation.setSnippet(row.getSnippet());
                    }
                    citations.add(citation);
                }
            }
            vo.setCitations(citations);
        }
        if (feedback != null
                && !Boolean.TRUE.equals(vo.getProtectedContent())
                && Boolean.FALSE.equals(feedback.getWithdrawn())
                && QaFeedbackRules.isEligibleTurn(turn.getExecutionStatus(), turn.getBusinessResult(), false)) {
            vo.setFeedback(toFeedbackVO(feedback));
        }
        return vo;
    }

    @Override
    public QaFeedbackVO submitFeedback(LoginUser actor,
                                       Long courseId,
                                       Long conversationId,
                                       Long turnId,
                                       QaFeedbackSubmitBO bo,
                                       HttpRequestMeta meta,
                                       String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "SUBMIT_QA_FEEDBACK", "course:qa:feedback", meta, requestPath);
        if (bo == null) {
            throw new ServiceException(AiGovernanceErrorCodeConstants.QA_FEEDBACK_INVALID, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(AiGovernanceErrorCodeConstants.QA_FEEDBACK_INVALID, "请求包含不支持的字段");
        }
        QaFeedbackRules.ValidationResult validated = QaFeedbackRules.validate(
                bo.getRating(), bo.getReasonCode(), bo.getComment());
        if (!validated.valid()) {
            throw new ServiceException(AiGovernanceErrorCodeConstants.QA_FEEDBACK_INVALID, validated.errorMessage());
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                CourseAccessContext context = accessGuard.lock(
                        actor, courseId, "SUBMIT_QA_FEEDBACK", "course:qa:feedback", meta, requestPath);
                RagConversation conversation = conversationMapper.selectOwnedActiveForUpdate(
                        courseId, conversationId, principal.userId());
                if (conversation == null) {
                    throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
                }
                RagQaTurn turn = turnMapper.selectOwnedByConversation(
                        courseId, conversationId, turnId, principal.userId());
                if (turn == null) {
                    throw new ServiceException(QaErrorCodeConstants.QA_TURN_NOT_FOUND);
                }
                requireFeedbackEligibleTurn(turn, context.member().getMemberRole());
                LocalDateTime now = nowUtc();
                RagQaFeedback feedback = new RagQaFeedback();
                feedback.setCourseId(courseId);
                feedback.setConversationId(conversationId);
                feedback.setTurnId(turnId);
                feedback.setUserId(principal.userId());
                feedback.setRating(validated.rating().name());
                feedback.setReasonCode(validated.reason() == null ? null : validated.reason().name());
                feedback.setComment(validated.comment());
                feedback.setWithdrawn(Boolean.FALSE);
                feedback.setCreator(String.valueOf(principal.userId()));
                feedback.setUpdater(String.valueOf(principal.userId()));
                feedback.setCreateTime(now);
                feedback.setUpdateTime(now);
                int affected = feedbackMapper.upsertFeedback(feedback);
                if (affected != 1) {
                    throw new ServiceException(AiGovernanceErrorCodeConstants.QA_FEEDBACK_NOT_ELIGIBLE);
                }
                RagQaFeedback saved = feedbackMapper.selectByTurnId(turnId);
                return toFeedbackVO(saved);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[qa][submit feedback db error turnId={} err={}]", turnId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public void withdrawFeedback(LoginUser actor,
                                 Long courseId,
                                 Long conversationId,
                                 Long turnId,
                                 HttpRequestMeta meta,
                                 String requestPath) {
        QaPrincipal principal = accessGuard.require(
                actor, courseId, "WITHDRAW_QA_FEEDBACK", "course:qa:feedback", meta, requestPath);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            tx.executeWithoutResult(status -> {
                CourseAccessContext context = accessGuard.lock(
                        actor, courseId, "WITHDRAW_QA_FEEDBACK", "course:qa:feedback", meta, requestPath);
                RagConversation conversation = conversationMapper.selectOwnedActiveForUpdate(
                        courseId, conversationId, principal.userId());
                if (conversation == null) {
                    throw new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND);
                }
                RagQaTurn turn = turnMapper.selectOwnedByConversation(
                        courseId, conversationId, turnId, principal.userId());
                if (turn == null) {
                    throw new ServiceException(QaErrorCodeConstants.QA_TURN_NOT_FOUND);
                }
                requireFeedbackEligibleTurn(turn, context.member().getMemberRole());
                LocalDateTime now = nowUtc();
                int updated = feedbackMapper.withdrawFeedback(
                        courseId, conversationId, turnId, principal.userId(),
                        String.valueOf(principal.userId()), now);
                if (updated != 1) {
                    throw new ServiceException(AiGovernanceErrorCodeConstants.QA_FEEDBACK_NOT_FOUND);
                }
            });
        } catch (CourseAccessDeniedInTxException ex) {
            accessGuard.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[qa][withdraw feedback db error turnId={} err={}]", turnId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private void requireFeedbackEligibleTurn(RagQaTurn turn, String memberRole) {
        QaProtectionState protection = QaProtectionState.NONE;
        if (QaExecutionStatus.COMPLETED.name().equals(turn.getExecutionStatus())
                && (QaBusinessResult.ANSWERED.name().equals(turn.getBusinessResult())
                || QaBusinessResult.PARTIALLY_ANSWERED.name().equals(turn.getBusinessResult())
                || QaBusinessResult.INSUFFICIENT_EVIDENCE.name().equals(turn.getBusinessResult()))) {
            protection = evidenceAuthorizer.evaluateTurnProtection(turn, memberRole);
        }
        if (!QaFeedbackRules.isEligibleTurn(
                turn.getExecutionStatus(), turn.getBusinessResult(), protection != QaProtectionState.NONE)) {
            throw new ServiceException(AiGovernanceErrorCodeConstants.QA_FEEDBACK_NOT_ELIGIBLE);
        }
    }

    private QaFeedbackVO toFeedbackVO(RagQaFeedback feedback) {
        QaFeedbackVO vo = new QaFeedbackVO();
        vo.setRating(feedback.getRating());
        vo.setReasonCode(feedback.getReasonCode());
        vo.setComment(feedback.getComment());
        vo.setUpdatedAt(UtcTimeUtils.formatUtc(feedback.getUpdateTime()));
        vo.setVersion(feedback.getVersion());
        return vo;
    }

    private boolean evidenceAccessibleForCitation(QaCitationRow row,
                                                  CourseMaterial material,
                                                  CourseMaterialVersion version,
                                                  String memberRole) {
        if (row.getSourcePurgedAt() != null) {
            return false;
        }
        if (material == null || Boolean.TRUE.equals(material.getDeleted()) || material.getPurgedAt() != null) {
            return false;
        }
        if (version == null || "PURGED".equals(version.getState())) {
            return false;
        }
        if ("STUDENT".equals(memberRole)) {
            return MaterialVisibility.ALL_COURSE.name().equals(material.getVisibility())
                    && MaterialVersionGuard.isOpenableForStudents(version);
        }
        return true;
    }

    private QaChunkExcerptVO toExcerpt(cn.learnloop.system.ai.indexing.domain.entity.RagDocumentChunk chunk) {
        if (chunk == null) {
            return null;
        }
        QaChunkExcerptVO vo = new QaChunkExcerptVO();
        vo.setChunkIndex(chunk.getChunkIndex());
        vo.setUnitIndex(chunk.getUnitIndex());
        vo.setDisplayLocation(chunk.getDisplayLocation());
        vo.setLocation(parseLocation(chunk.getLocation()));
        vo.setSnippet(chunk.getContent());
        return vo;
    }

    private cn.learnloop.system.ai.retrieval.domain.RetrievalScope toRetrievalScope(
            QaScopeService.ResolvedScope scope) {
        var type = switch (scope.type()) {
            case ALL_COURSE -> cn.learnloop.system.ai.retrieval.domain.enums.RetrievalScopeType.ALL_COURSE;
            case MATERIALS -> cn.learnloop.system.ai.retrieval.domain.enums.RetrievalScopeType.MATERIALS;
            case KNOWLEDGE_POINT -> cn.learnloop.system.ai.retrieval.domain.enums.RetrievalScopeType.KNOWLEDGE_POINT;
        };
        return new cn.learnloop.system.ai.retrieval.domain.RetrievalScope(
                type, scope.materialIds(), scope.knowledgePointId());
    }

    private String normalizeExpand(String expand) {
        if (expand == null || expand.isBlank()) {
            return null;
        }
        String normalized = expand.strip().toUpperCase(java.util.Locale.ROOT);
        if (!"PREV".equals(normalized) && !"NEXT".equals(normalized)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "expand 仅支持 PREV 或 NEXT");
        }
        return normalized;
    }

    private String validateQuestion(Object bo, boolean conversationBody) {
        String raw;
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (conversationBody) {
            QaCreateConversationBO create = (QaCreateConversationBO) bo;
            if (create.hasUnknownFields()) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
            }
            raw = create.getQuestion();
        } else {
            QaAskBO ask = (QaAskBO) bo;
            if (ask.hasUnknownFields()) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
            }
            raw = ask.getQuestion();
        }
        return normalizeQuestion(raw);
    }

    private String normalizeQuestion(String raw) {
        String question = raw == null ? "" : raw.strip();
        if (question.isEmpty() || question.length() > MAX_QUESTION_LENGTH) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "问题需为 1 到 2000 个字符");
        }
        return question;
    }

    private void validateIdempotencyKey(String key) {
        if (!CourseRules.isValidIdempotencyKey(key)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "缺少或非法的 Idempotency-Key");
        }
    }

    private String hashConversation(Long courseId, QaScopeService.ResolvedScope scope, String question) {
        return MaterialRules.sha256Hex(String.join("\u001F",
                "QA_CREATE_CONVERSATION",
                String.valueOf(courseId),
                scope.type().name(),
                scope.materialIds().stream().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse(""),
                scope.knowledgePointId() == null ? "" : String.valueOf(scope.knowledgePointId()),
                question));
    }

    private String hashTurn(Long courseId, Long conversationId, String question) {
        return MaterialRules.sha256Hex(String.join("\u001F",
                "QA_ASK_TURN",
                String.valueOf(courseId),
                String.valueOf(conversationId),
                question));
    }

    private String titlePrefix(String question) {
        int codePoints = question.codePointCount(0, question.length());
        if (codePoints <= TITLE_PREFIX_LENGTH) {
            return question;
        }
        int endIndex = question.offsetByCodePoints(0, TITLE_PREFIX_LENGTH);
        return question.substring(0, endIndex);
    }

    private String refusalReason(RetrievalOutcome.Status status) {
        return switch (status) {
            case READY -> null;
            case NO_AVAILABLE_MATERIAL -> "NO_AVAILABLE_MATERIAL";
            case INDEX_NOT_READY -> "INDEX_NOT_READY";
            case INDEX_REBUILD_REQUIRED -> "INDEX_REBUILD_REQUIRED";
            case MODEL_UNAVAILABLE -> "MODEL_UNAVAILABLE";
            case ACCESS_DENIED, FAILED -> status.name();
        };
    }

    private Object parseLocation(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        try {
            Object parsed = objectMapper.readValue(raw, Object.class);
            return parsed == null ? Map.of() : parsed;
        } catch (RuntimeException ex) {
            return Map.of();
        }
    }

    private static int clampInt(long value) {
        if (value <= 0) {
            return 0;
        }
        return (int) Math.min(Integer.MAX_VALUE, value);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
