package cn.learnloop.system.ai.qa.service;

import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.domain.enums.MaterialVisibility;
import cn.learnloop.system.ai.material.mapper.CourseMaterialKnowledgePointMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.service.MaterialVersionGuard;
import cn.learnloop.system.ai.qa.domain.entity.RagQaEvidence;
import cn.learnloop.system.ai.qa.domain.entity.RagQaTurn;
import cn.learnloop.system.ai.qa.domain.enums.QaProtectionState;
import cn.learnloop.system.ai.qa.domain.enums.QaScopeType;
import cn.learnloop.system.ai.qa.mapper.QaEvidenceMapper;
import cn.learnloop.system.ai.qa.mapper.QaTurnMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 问答历史证据保护评估：整轮隐藏依据直接证据与前文依赖的当前可访问性；
 * 永久清理后保持永久保护，不能因删除依赖记录而解除。
 */
@Component
@RequiredArgsConstructor
public class QaEvidenceAuthorizer {

    private final QaEvidenceMapper evidenceMapper;
    private final QaTurnMapper turnMapper;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final CourseMaterialKnowledgePointMapper materialKnowledgePointMapper;

    public QaProtectionState evaluateTurnProtection(RagQaTurn turn, String memberRole) {
        if (turn == null || turn.getId() == null) {
            return QaProtectionState.NONE;
        }
        return evaluate(turn, memberRole, new HashMap<>(), new HashSet<>());
    }

    private QaProtectionState evaluate(RagQaTurn turn,
                                       String memberRole,
                                       Map<Long, QaProtectionState> memo,
                                       Set<Long> visiting) {
        Long turnId = turn.getId();
        if (memo.containsKey(turnId)) {
            return memo.get(turnId);
        }
        if (!visiting.add(turnId)) {
            return QaProtectionState.RESTRICTED;
        }
        QaProtectionState result = QaProtectionState.NONE;
        List<RagQaEvidence> evidence = evidenceMapper.selectEvidenceByTurn(turnId);
        for (RagQaEvidence item : evidence) {
            CourseMaterial material = materialMapper.selectByIdAny(item.getMaterialId());
            CourseMaterialVersion version = versionMapper.selectById(item.getVersionId());
            QaProtectionState state = evaluateEvidenceSnapshot(item, memberRole, material, version, false);
            result = QaProtectionState.combine(result, state);
            if (result == QaProtectionState.PURGED) {
                break;
            }
        }
        if (result != QaProtectionState.PURGED) {
            for (Long historyId : turnMapper.selectHistoryTurnIds(turnId)) {
                RagQaTurn history = turnId.equals(historyId) ? null : turnMapper.selectTurnById(historyId);
                if (history == null) {
                    result = QaProtectionState.combine(result, QaProtectionState.RESTRICTED);
                } else {
                    QaProtectionState state = evaluate(history, memberRole, memo, visiting);
                    result = QaProtectionState.combine(result, state);
                }
                if (result == QaProtectionState.PURGED) {
                    break;
                }
            }
        }
        visiting.remove(turnId);
        memo.put(turnId, result);
        return result;
    }

    /**
     * 评估证据快照在当前权限下是否仍可展示；requireCurrentVersion=true 用于在途交付严格要求证据版本仍为当前版本。
     */
    public QaProtectionState evaluateEvidenceSnapshot(RagQaEvidence item,
                                                      String memberRole,
                                                      CourseMaterial material,
                                                      CourseMaterialVersion version,
                                                      boolean requireCurrentVersion) {
        if (item == null) {
            return QaProtectionState.RESTRICTED;
        }
        if (item.getSourcePurgedAt() != null) {
            return QaProtectionState.PURGED;
        }
        if (material == null) {
            return QaProtectionState.RESTRICTED;
        }
        if (material.getPurgedAt() != null) {
            return QaProtectionState.PURGED;
        }
        if (version == null || MaterialVersionState.PURGED.name().equals(version.getState())) {
            return QaProtectionState.PURGED;
        }
        if (Boolean.TRUE.equals(material.getDeleted())) {
            return QaProtectionState.RESTRICTED;
        }
        if (requireCurrentVersion) {
            if (!item.getVersionId().equals(material.getCurrentVersionId())
                    || !MaterialVersionState.CURRENT.name().equals(version.getState())) {
                return QaProtectionState.RESTRICTED;
            }
        }
        if ("STUDENT".equals(memberRole)) {
            if (!MaterialVisibility.ALL_COURSE.name().equals(material.getVisibility())) {
                return QaProtectionState.RESTRICTED;
            }
            if (!MaterialVersionGuard.isOpenableForStudents(version)) {
                return QaProtectionState.RESTRICTED;
            }
        }
        return QaProtectionState.NONE;
    }

    public boolean isHistoryEligible(RagQaTurn candidate, String memberRole) {
        if (candidate == null || !"COMPLETED".equals(candidate.getExecutionStatus())
                || candidate.getAnswerText() == null || candidate.getAnswerText().isBlank()) {
            return false;
        }
        String result = candidate.getBusinessResult();
        if (!"ANSWERED".equals(result) && !"PARTIALLY_ANSWERED".equals(result)) {
            return false;
        }
        return evaluateTurnProtection(candidate, memberRole) == QaProtectionState.NONE;
    }

    /**
     * 历史前文候选在当前会话固定范围下仍可用：知识点范围要求前文依赖资料仍关联该启用知识点。
     */
    public boolean isHistoryEligible(RagQaTurn candidate,
                                     String memberRole,
                                     Long courseId,
                                     QaScopeType scopeType,
                                     Long knowledgePointId) {
        if (!isHistoryEligible(candidate, memberRole)) {
            return false;
        }
        if (scopeType != QaScopeType.KNOWLEDGE_POINT || knowledgePointId == null) {
            return true;
        }
        List<Long> reachable = turnMapper.selectReachableTurnIds(candidate.getId());
        if (reachable == null || reachable.isEmpty()) {
            return false;
        }
        List<RagQaEvidence> evidence = evidenceMapper.selectEvidenceByTurnIds(reachable);
        if (evidence == null || evidence.isEmpty()) {
            return false;
        }
        for (RagQaEvidence item : evidence) {
            List<Long> linked = materialKnowledgePointMapper.selectKnowledgePointIds(
                    courseId, item.getMaterialId());
            if (linked == null || !linked.contains(knowledgePointId)) {
                return false;
            }
        }
        return true;
    }
}
