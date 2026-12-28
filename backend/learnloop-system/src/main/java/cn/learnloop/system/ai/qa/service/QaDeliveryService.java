package cn.learnloop.system.ai.qa.service;

import cn.learnloop.system.ai.domain.entity.AiEmbeddingSpace;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.entity.AiRuntimeControl;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.indexing.domain.entity.RagCourseIndexState;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import cn.learnloop.system.ai.indexing.support.VectorLiteralValidator;
import cn.learnloop.system.ai.mapper.AiEmbeddingSpaceMapper;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.mapper.AiRuntimeControlMapper;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.domain.enums.MaterialVisibility;
import cn.learnloop.system.ai.material.mapper.CourseMaterialKnowledgePointMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.service.MaterialVersionGuard;
import cn.learnloop.system.ai.qa.domain.entity.RagConversation;
import cn.learnloop.system.ai.qa.domain.entity.RagQaCitation;
import cn.learnloop.system.ai.qa.domain.entity.RagQaEvidence;
import cn.learnloop.system.ai.qa.domain.entity.RagQaTurn;
import cn.learnloop.system.ai.qa.domain.enums.QaBusinessResult;
import cn.learnloop.system.ai.qa.domain.enums.QaExecutionStatus;
import cn.learnloop.system.ai.qa.domain.enums.QaProtectionState;
import cn.learnloop.system.ai.qa.domain.enums.QaScopeType;
import cn.learnloop.system.ai.qa.mapper.QaConversationMapper;
import cn.learnloop.system.ai.qa.mapper.QaEvidenceMapper;
import cn.learnloop.system.ai.qa.mapper.QaTurnMapper;
import cn.learnloop.system.ai.qa.support.CitationValidator;
import cn.learnloop.system.ai.qa.support.QaTurnStateMachine;
import cn.learnloop.system.ai.retrieval.domain.RetrievalPrincipal;
import cn.learnloop.system.ai.retrieval.domain.RetrievalScope;
import cn.learnloop.system.ai.retrieval.service.RetrievalService;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 回答一次性交付与业务终态落库：短事务按全局锁序复核账号、课程成员、登录会话、
 * 当前权限、范围、当前版本证据、活动向量空间与历史依赖（直接及间接），任一项失效只落业务状态不交付正文。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QaDeliveryService {

    public record DeliveryOutcome(boolean delivered,
                                  String terminalStatus,
                                  String businessResult,
                                  String failureCode) {
        public static DeliveryOutcome skipped(String status) {
            return new DeliveryOutcome(false, status, null, null);
        }

        public static DeliveryOutcome business(QaBusinessResult result) {
            return new DeliveryOutcome(false, QaExecutionStatus.COMPLETED.name(), result.name(), null);
        }

        public static DeliveryOutcome failed(String failureCode) {
            return new DeliveryOutcome(false, QaExecutionStatus.FAILED.name(), null, failureCode);
        }
    }

    private final QaTurnMapper turnMapper;
    private final QaConversationMapper conversationMapper;
    private final QaEvidenceMapper evidenceMapper;
    private final QaEvidenceAuthorizer authorizer;
    private final SysUserMapper userMapper;
    private final SysSessionMapper sessionMapper;
    private final SysPermissionMapper permissionMapper;
    private final CourseMapper courseMapper;
    private final CourseMemberMapper memberMapper;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final CourseMaterialKnowledgePointMapper materialKnowledgePointMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final AiRuntimeControlMapper runtimeControlMapper;
    private final AiModelConfigVersionMapper aiVersionMapper;
    private final AiEmbeddingSpaceMapper spaceMapper;
    private final IndexStateMapper stateMapper;
    private final RetrievalService retrievalService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    public DeliveryOutcome completeBusinessWithAccessCheck(Long turnId,
                                                           String workerOwner,
                                                           QaBusinessResult result,
                                                           String answerText,
                                                           Long spaceId,
                                                           Double threshold,
                                                           Double topSimilarity,
                                                           Integer retrievalMs) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        return tx.execute(status -> completeBusinessWithAccessCheckInTx(
                turnId, workerOwner, result, answerText, spaceId, threshold, topSimilarity, retrievalMs));
    }

    private DeliveryOutcome completeBusinessWithAccessCheckInTx(Long turnId,
                                                                String workerOwner,
                                                                QaBusinessResult result,
                                                                String answerText,
                                                                Long spaceId,
                                                                Double threshold,
                                                                Double topSimilarity,
                                                                Integer retrievalMs) {
        if (workerOwner == null || workerOwner.isBlank()) {
            return DeliveryOutcome.skipped(null);
        }
        RagQaTurn initial = turnMapper.selectTurnById(turnId);
        if (initial == null) {
            return DeliveryOutcome.skipped(null);
        }
        LocalDateTime now = nowUtc();
        SysUser user = userMapper.selectByIdForUpdate(initial.getUserId());
        Course course = courseMapper.selectActiveByIdForUpdate(initial.getCourseId());
        CourseMember member = memberMapper.selectMemberForUpdate(initial.getCourseId(), initial.getUserId());
        SysSession session = initial.getAuthSessionId() == null
                ? null : sessionMapper.selectByIdForUpdate(initial.getAuthSessionId());
        AccessCheck access = checkAccess(user, course, member, session, initial);
        if (access.failureCode != null) {
            return failLockedActive(turnId, workerOwner, access.failureCode, now);
        }
        RagConversation conversation = initial.getConversationId() == null
                ? null : conversationMapper.selectByIdForUpdate(initial.getConversationId());
        if (!ownedConversation(conversation, initial)) {
            return failLockedActive(turnId, workerOwner, "ACCESS_REVOKED", now);
        }
        List<Long> reachableTurnIds = turnMapper.selectReachableTurnIds(turnId);
        List<RagQaEvidence> reachableEvidence = reachableTurnIds == null || reachableTurnIds.isEmpty()
                ? List.of() : evidenceMapper.selectEvidenceByTurnIds(reachableTurnIds);
        List<RagQaEvidence> directEvidence = new ArrayList<>();
        for (RagQaEvidence evidence : reachableEvidence) {
            if (turnId.equals(evidence.getTurnId())) {
                directEvidence.add(evidence);
            }
        }
        directEvidence.sort(Comparator.comparing(RagQaEvidence::getEvidenceRank));
        QaScopeType scopeType = QaScopeType.fromCode(conversation.getScopeType());
        List<Long> boundMaterialIds = scopeType == QaScopeType.MATERIALS
                ? conversationMapper.selectConversationMaterialIds(initial.getCourseId(), initial.getConversationId())
                : List.of();
        Set<Long> materialIdSet = new TreeSet<>();
        for (RagQaEvidence evidence : reachableEvidence) {
            if (evidence.getMaterialId() != null) {
                materialIdSet.add(evidence.getMaterialId());
            }
        }
        materialIdSet.addAll(boundMaterialIds);
        Map<Long, CourseMaterial> lockedMaterials = new HashMap<>();
        for (Long materialId : materialIdSet) {
            lockedMaterials.put(materialId, materialMapper.selectByIdForUpdate(materialId));
        }
        RagQaTurn turn = turnMapper.selectTurnForUpdate(turnId);
        if (!isOwnedActive(turn, workerOwner)) {
            return DeliveryOutcome.skipped(turn == null ? null : turn.getExecutionStatus());
        }
        if (now.isAfter(turn.getDeadlineAt())) {
            return timeout(turn, workerOwner, now);
        }
        if (!scopeStillValid(conversation, access.memberRole, lockedMaterials, reachableEvidence)) {
            return completeBusinessLocked(turn, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, now);
        }
        if (result == QaBusinessResult.INSUFFICIENT_EVIDENCE) {
            ModelSpaceCheck modelSpace = checkModelAndSpace(initial, spaceId, course);
            if (modelSpace.failureResult != null) {
                return completeBusinessLocked(turn, workerOwner, modelSpace.failureResult, now);
            }
            if (!directEvidence.isEmpty()) {
                if (!evidenceSnapshotsValid(turnId, access.memberRole, lockedMaterials, reachableEvidence)) {
                    return completeBusinessLocked(turn, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, now);
                }
                RetrievalScope retrievalScope = scopeForConversation(conversation, boundMaterialIds);
                RetrievalPrincipal principal = new RetrievalPrincipal(
                        turn.getCourseId(), turn.getUserId(), access.memberRole);
                List<Long> directChunkIds = directEvidence.stream()
                        .map(RagQaEvidence::getChunkId)
                        .filter(Objects::nonNull)
                        .toList();
                List<Long> authorized = retrievalService.authorizedChunkIds(
                        principal, retrievalScope, modelSpace.spaceId, modelSpace.dimensions, directChunkIds);
                if (authorized == null || !new HashSet<>(authorized).containsAll(directChunkIds)) {
                    return completeBusinessLocked(turn, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, now);
                }
            }
        }
        int updated = turnMapper.completeBusiness(turn.getId(), workerOwner, result.name(), answerText,
                spaceId, threshold, topSimilarity, retrievalMs, workerOwner, now);
        if (updated != 1) {
            return DeliveryOutcome.skipped(turn.getExecutionStatus());
        }
        return DeliveryOutcome.business(result);
    }

    private DeliveryOutcome failLockedActive(Long turnId, String workerOwner, String failureCode, LocalDateTime now) {
        RagQaTurn locked = turnMapper.selectTurnForUpdate(turnId);
        if (!isOwnedActive(locked, workerOwner)) {
            return DeliveryOutcome.skipped(locked == null ? null : locked.getExecutionStatus());
        }
        if (now.isAfter(locked.getDeadlineAt())) {
            return timeout(locked, workerOwner, now);
        }
        return failLocked(locked, workerOwner, failureCode, now);
    }

    private boolean evidenceSnapshotsValid(Long turnId,
                                           String memberRole,
                                           Map<Long, CourseMaterial> lockedMaterials,
                                           List<RagQaEvidence> reachableEvidence) {
        Map<Long, CourseMaterialVersion> versionCache = new HashMap<>();
        for (RagQaEvidence evidence : reachableEvidence) {
            CourseMaterial material = lockedMaterials.get(evidence.getMaterialId());
            CourseMaterialVersion version = loadVersion(evidence.getVersionId(), versionCache);
            boolean direct = turnId.equals(evidence.getTurnId());
            if (authorizer.evaluateEvidenceSnapshot(evidence, memberRole, material, version, direct)
                    != QaProtectionState.NONE) {
                return false;
            }
        }
        return true;
    }

    public DeliveryOutcome deliverAnswered(Long turnId,
                                           String workerOwner,
                                           CitationValidator.ValidationResult parsed,
                                           boolean repairUsed,
                                           Integer inputTokens,
                                           Integer outputTokens,
                                           Integer totalTokens,
                                           long generationMs) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        return tx.execute(status -> deliverAnsweredInTx(
                turnId, workerOwner, parsed, repairUsed, inputTokens, outputTokens, totalTokens, generationMs));
    }

    private DeliveryOutcome deliverAnsweredInTx(Long turnId,
                                                String workerOwner,
                                                CitationValidator.ValidationResult parsed,
                                                boolean repairUsed,
                                                Integer inputTokens,
                                                Integer outputTokens,
                                                Integer totalTokens,
                                                long generationMs) {
        if (workerOwner == null || workerOwner.isBlank()) {
            return DeliveryOutcome.skipped(null);
        }
        RagQaTurn initial = turnMapper.selectTurnById(turnId);
        if (initial == null) {
            return DeliveryOutcome.skipped(null);
        }
        LocalDateTime now = nowUtc();
        SysUser user = userMapper.selectByIdForUpdate(initial.getUserId());
        Course course = courseMapper.selectActiveByIdForUpdate(initial.getCourseId());
        CourseMember member = memberMapper.selectMemberForUpdate(initial.getCourseId(), initial.getUserId());
        SysSession session = initial.getAuthSessionId() == null
                ? null : sessionMapper.selectByIdForUpdate(initial.getAuthSessionId());
        AccessCheck access = checkAccess(user, course, member, session, initial);
        if (access.failureCode != null) {
            return failLockedActive(turnId, workerOwner, access.failureCode, now);
        }
        RagConversation conversation = conversationMapper.selectByIdForUpdate(initial.getConversationId());
        if (!ownedConversation(conversation, initial)) {
            RagQaTurn locked = turnMapper.selectTurnForUpdate(turnId);
            if (!isOwnedActive(locked, workerOwner)) {
                return DeliveryOutcome.skipped(locked == null ? null : locked.getExecutionStatus());
            }
            return failLocked(locked, workerOwner, "ACCESS_REVOKED", now);
        }
        ModelSpaceCheck modelSpace = checkModelAndSpace(initial, initial.getEmbeddingSpaceId(), course);
        if (modelSpace.failureResult != null) {
            RagQaTurn locked = turnMapper.selectTurnForUpdate(turnId);
            if (!isOwnedActive(locked, workerOwner)) {
                return DeliveryOutcome.skipped(locked == null ? null : locked.getExecutionStatus());
            }
            if (now.isAfter(locked.getDeadlineAt())) {
                return timeout(locked, workerOwner, now);
            }
            return completeBusinessLocked(locked, workerOwner, modelSpace.failureResult, now);
        }
        List<Long> reachableTurnIds = turnMapper.selectReachableTurnIds(turnId);
        List<RagQaEvidence> reachableEvidence = reachableTurnIds == null || reachableTurnIds.isEmpty()
                ? List.of() : evidenceMapper.selectEvidenceByTurnIds(reachableTurnIds);
        List<RagQaEvidence> directEvidence = new ArrayList<>();
        for (RagQaEvidence evidence : reachableEvidence) {
            if (turnId.equals(evidence.getTurnId())) {
                directEvidence.add(evidence);
            }
        }
        directEvidence.sort(Comparator.comparing(RagQaEvidence::getEvidenceRank));
        if (directEvidence.isEmpty()) {
            RagQaTurn locked = turnMapper.selectTurnForUpdate(turnId);
            if (!isOwnedActive(locked, workerOwner)) {
                return DeliveryOutcome.skipped(locked == null ? null : locked.getExecutionStatus());
            }
            return completeBusinessLocked(locked, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, now);
        }
        Set<Long> materialIdSet = new TreeSet<>();
        for (RagQaEvidence evidence : reachableEvidence) {
            if (evidence.getMaterialId() != null) {
                materialIdSet.add(evidence.getMaterialId());
            }
        }
        QaScopeType scopeType = QaScopeType.fromCode(conversation.getScopeType());
        List<Long> boundMaterialIds = scopeType == QaScopeType.MATERIALS
                ? conversationMapper.selectConversationMaterialIds(initial.getCourseId(), initial.getConversationId())
                : List.of();
        materialIdSet.addAll(boundMaterialIds);
        Map<Long, CourseMaterial> lockedMaterials = new HashMap<>();
        for (Long materialId : materialIdSet) {
            lockedMaterials.put(materialId, materialMapper.selectByIdForUpdate(materialId));
        }
        RagQaTurn turn = turnMapper.selectTurnForUpdate(turnId);
        if (!isOwnedActive(turn, workerOwner)) {
            return DeliveryOutcome.skipped(turn == null ? null : turn.getExecutionStatus());
        }
        if (now.isAfter(turn.getDeadlineAt())) {
            return timeout(turn, workerOwner, now);
        }
        String memberRole = access.memberRole;
        Integer dimensions = modelSpace.dimensions;
        Long activeSpaceId = modelSpace.spaceId;
        if (activeSpaceId == null || !Objects.equals(activeSpaceId, turn.getEmbeddingSpaceId())) {
            return completeBusinessLocked(turn, workerOwner, QaBusinessResult.INDEX_REBUILD_REQUIRED, now);
        }
        if (!scopeStillValid(conversation, memberRole, lockedMaterials, reachableEvidence)) {
            return completeBusinessLocked(turn, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, now);
        }
        if (!evidenceSnapshotsValid(turnId, memberRole, lockedMaterials, reachableEvidence)) {
            return completeBusinessLocked(turn, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, now);
        }
        RetrievalScope retrievalScope = scopeForConversation(conversation, boundMaterialIds);
        RetrievalPrincipal principal = new RetrievalPrincipal(
                turn.getCourseId(), turn.getUserId(), memberRole);
        List<Long> directChunkIds = directEvidence.stream()
                .map(RagQaEvidence::getChunkId)
                .filter(Objects::nonNull)
                .toList();
        List<Long> authorized = retrievalService.authorizedChunkIds(
                principal, retrievalScope, activeSpaceId, dimensions, directChunkIds);
        if (authorized == null || !new HashSet<>(authorized).containsAll(directChunkIds)) {
            return completeBusinessLocked(turn, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, now);
        }
        Map<Integer, RagQaEvidence> byRank = new LinkedHashMap<>();
        for (RagQaEvidence evidence : directEvidence) {
            byRank.put(evidence.getEvidenceRank(), evidence);
        }
        for (Integer number : parsed.citationNumbers()) {
            RagQaEvidence cited = byRank.get(number);
            if (cited == null) {
                return completeBusinessLocked(turn, workerOwner, QaBusinessResult.EVIDENCE_CHANGED, now);
            }
            evidenceMapper.markEvidenceCited(cited.getId());
            RagQaCitation citation = new RagQaCitation();
            citation.setTurnId(turn.getId());
            citation.setEvidenceId(cited.getId());
            citation.setCitationNo(number);
            citation.setCreateTime(now);
            evidenceMapper.insertCitation(citation);
        }
        int updated = turnMapper.completeAnswered(
                turn.getId(),
                workerOwner,
                parsed.result().name(),
                parsed.answerText(),
                repairUsed,
                inputTokens,
                outputTokens,
                totalTokens,
                (int) Math.min(Integer.MAX_VALUE, Math.max(0L, generationMs)),
                workerOwner,
                now
        );
        if (updated != 1) {
            return DeliveryOutcome.skipped(turn.getExecutionStatus());
        }
        return new DeliveryOutcome(true, QaExecutionStatus.COMPLETED.name(), parsed.result().name(), null);
    }

    private boolean scopeStillValid(RagConversation conversation,
                                    String memberRole,
                                    Map<Long, CourseMaterial> lockedMaterials,
                                    List<RagQaEvidence> reachableEvidence) {
        QaScopeType scopeType = QaScopeType.fromCode(conversation.getScopeType());
        if (scopeType == null) {
            return false;
        }
        return switch (scopeType) {
            case ALL_COURSE -> true;
            case MATERIALS -> {
                List<Long> boundIds = conversationMapper.selectConversationMaterialIds(
                        conversation.getCourseId(), conversation.getId());
                if (boundIds == null || boundIds.isEmpty()) {
                    yield false;
                }
                for (Long materialId : boundIds) {
                    CourseMaterial material = lockedMaterials.get(materialId);
                    if (!materialAccessible(material, memberRole, true)) {
                        yield false;
                    }
                }
                yield true;
            }
            case KNOWLEDGE_POINT -> {
                Long kpId = conversation.getScopeKnowledgePointId();
                if (kpId == null) {
                    yield false;
                }
                KnowledgePoint point = knowledgePointMapper.selectAnyById(kpId);
                if (point == null
                        || !Objects.equals(point.getCourseId(), conversation.getCourseId())
                        || Boolean.TRUE.equals(point.getDeleted())
                        || !KnowledgeNodeType.POINT.name().equals(point.getNodeType())
                        || !KnowledgePointStatus.ACTIVE.name().equals(point.getStatus())) {
                    yield false;
                }
                for (RagQaEvidence evidence : reachableEvidence) {
                    List<Long> linked = materialKnowledgePointMapper.selectKnowledgePointIds(
                            conversation.getCourseId(), evidence.getMaterialId());
                    if (linked == null || !linked.contains(kpId)) {
                        yield false;
                    }
                }
                yield true;
            }
        };
    }

    private boolean materialAccessible(CourseMaterial material, String memberRole, boolean requireCurrent) {
        if (material == null || Boolean.TRUE.equals(material.getDeleted())
                || material.getPurgedAt() != null || material.getCurrentVersionId() == null) {
            return false;
        }
        CourseMaterialVersion version = versionMapper.selectById(material.getCurrentVersionId());
        if (version == null
                || !Objects.equals(version.getCourseId(), material.getCourseId())
                || !Objects.equals(version.getMaterialId(), material.getId())
                || !MaterialVersionState.CURRENT.name().equals(version.getState())) {
            return false;
        }
        if (CourseMemberRole.STUDENT.name().equals(memberRole)) {
            if (!MaterialVisibility.ALL_COURSE.name().equals(material.getVisibility())
                    || !MaterialVersionGuard.isOpenableForStudents(version)) {
                return false;
            }
        }
        return true;
    }

    private RetrievalScope scopeForConversation(RagConversation conversation, List<Long> boundMaterialIds) {
        QaScopeType type = QaScopeType.fromCode(conversation.getScopeType());
        if (type == QaScopeType.MATERIALS) {
            return new RetrievalScope(cn.learnloop.system.ai.retrieval.domain.enums.RetrievalScopeType.MATERIALS,
                    boundMaterialIds, null);
        }
        if (type == QaScopeType.KNOWLEDGE_POINT) {
            return new RetrievalScope(cn.learnloop.system.ai.retrieval.domain.enums.RetrievalScopeType.KNOWLEDGE_POINT,
                    List.of(), conversation.getScopeKnowledgePointId());
        }
        return RetrievalScope.allCourse();
    }

    private CourseMaterialVersion loadVersion(Long versionId, Map<Long, CourseMaterialVersion> cache) {
        if (versionId == null) {
            return null;
        }
        if (cache.containsKey(versionId)) {
            return cache.get(versionId);
        }
        CourseMaterialVersion version = versionMapper.selectById(versionId);
        cache.put(versionId, version);
        return version;
    }

    private record AccessCheck(String memberRole, String failureCode) {
    }

    private AccessCheck checkAccess(SysUser user,
                                    Course course,
                                    CourseMember member,
                                    SysSession session,
                                    RagQaTurn turn) {
        if (user == null || Boolean.TRUE.equals(user.getDeleted())
                || !UserStatus.ENABLED.getCode().equals(user.getStatus())
                || course == null
                || member == null || !CourseMemberStatus.ACTIVE.name().equals(member.getMemberStatus())) {
            return new AccessCheck(null, "ACCESS_REVOKED");
        }
        String role = member.getMemberRole();
        if (!QaAccessGuard.roleMatchesUserType(role, user.getUserType())
                || !QaAccessGuard.isCourseVisibleToRole(course, role)) {
            return new AccessCheck(null, "ACCESS_REVOKED");
        }
        if (session == null
                || !Objects.equals(session.getUserId(), turn.getUserId())
                || session.getRevokedAt() != null
                || session.getExpiresAt() == null
                || !session.getExpiresAt().isAfter(nowUtc())) {
            return new AccessCheck(null, "AUTH_SESSION_REVOKED");
        }
        String expectedClient = CourseMemberRole.TEACHER.name().equals(role)
                ? ClientType.WEB.getCode() : ClientType.MOBILE.getCode();
        if (!expectedClient.equals(session.getClientType())) {
            return new AccessCheck(null, "AUTH_SESSION_REVOKED");
        }
        List<String> permissions = permissionMapper.selectPermissionCodesByUserId(turn.getUserId());
        if (permissions == null || !permissions.contains("course:qa:ask")) {
            return new AccessCheck(null, "PERMISSION_REVOKED");
        }
        return new AccessCheck(role, null);
    }

    private record ModelSpaceCheck(Long spaceId, Integer dimensions, QaBusinessResult failureResult) {
    }

    private ModelSpaceCheck checkModelAndSpace(RagQaTurn turn, Long expectedSpaceId, Course course) {
        AiRuntimeControl control = runtimeControlMapper.selectControl();
        if (control == null || Boolean.TRUE.equals(control.getGlobalDisabled())) {
            return new ModelSpaceCheck(null, null, QaBusinessResult.MODEL_UNAVAILABLE);
        }
        AiModelConfigVersion activeChat = aiVersionMapper.selectActiveByModelType(AiModelType.CHAT.name());
        if (activeChat == null) {
            return new ModelSpaceCheck(null, null, QaBusinessResult.MODEL_UNAVAILABLE);
        }
        RagCourseIndexState state = stateMapper.selectCourseState(turn.getCourseId());
        if (state != null && "REBUILD_REQUIRED".equals(state.getState())) {
            return new ModelSpaceCheck(null, null, QaBusinessResult.INDEX_REBUILD_REQUIRED);
        }
        AiModelConfigVersion active = aiVersionMapper.selectActiveByModelType(AiModelType.EMBEDDING.name());
        if (active == null || active.getEmbeddingSpaceId() == null
                || !VectorLiteralValidator.validDimensions(active.getDimensions())) {
            return new ModelSpaceCheck(null, null, QaBusinessResult.MODEL_UNAVAILABLE);
        }
        AiEmbeddingSpace space = spaceMapper.selectSpaceById(active.getEmbeddingSpaceId());
        if (space == null || space.getRetiredAt() != null
                || !Objects.equals(space.getDimensions(), active.getDimensions())) {
            return new ModelSpaceCheck(null, null, QaBusinessResult.MODEL_UNAVAILABLE);
        }
        Long targetSpaceId = turn.getEmbeddingSpaceId() != null ? turn.getEmbeddingSpaceId() : expectedSpaceId;
        if (targetSpaceId != null && !Objects.equals(targetSpaceId, space.getId())) {
            return new ModelSpaceCheck(space.getId(), space.getDimensions(),
                    QaBusinessResult.INDEX_REBUILD_REQUIRED);
        }
        return new ModelSpaceCheck(space.getId(), space.getDimensions(), null);
    }

    private boolean ownedConversation(RagConversation conversation, RagQaTurn turn) {
        return conversation != null
                && Objects.equals(conversation.getId(), turn.getConversationId())
                && Objects.equals(conversation.getCourseId(), turn.getCourseId())
                && Objects.equals(conversation.getUserId(), turn.getUserId())
                && !Boolean.TRUE.equals(conversation.getDeleted())
                && conversation.getPurgedAt() == null;
    }

    private DeliveryOutcome completeBusinessLocked(RagQaTurn turn, String workerOwner,
                                                   QaBusinessResult result, LocalDateTime now) {
        String answer = result == QaBusinessResult.INSUFFICIENT_EVIDENCE
                ? CitationValidator.INSUFFICIENT_ANSWER : null;
        int updated = turnMapper.completeBusiness(turn.getId(), workerOwner, result.name(), answer,
                null, null, null, null, workerOwner, now);
        if (updated != 1) {
            return DeliveryOutcome.skipped(turn.getExecutionStatus());
        }
        return DeliveryOutcome.business(result);
    }

    private DeliveryOutcome failLocked(RagQaTurn turn, String workerOwner, String failureCode, LocalDateTime now) {
        int updated = turnMapper.markFailed(turn.getId(), workerOwner, failureCode, null, workerOwner, now);
        if (updated != 1) {
            return DeliveryOutcome.skipped(turn.getExecutionStatus());
        }
        return DeliveryOutcome.failed(failureCode);
    }

    private DeliveryOutcome timeout(RagQaTurn turn, String workerOwner, LocalDateTime now) {
        int updated = turnMapper.markTimedOutIfActive(turn.getId(), workerOwner, workerOwner, now);
        if (updated != 1) {
            return DeliveryOutcome.skipped(turn.getExecutionStatus());
        }
        return DeliveryOutcome.skipped(QaExecutionStatus.TIMED_OUT.name());
    }

    private static boolean isOwnedActive(RagQaTurn turn, String workerOwner) {
        return turn != null
                && workerOwner != null
                && workerOwner.equals(turn.getWorkerInstance())
                && isActive(turn);
    }

    private static boolean isActive(RagQaTurn turn) {
        return QaTurnStateMachine.isActive(QaExecutionStatus.fromCode(turn.getExecutionStatus()));
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
