package cn.learnloop.system.agent.record;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.system.agent.config.AgentProperties;
import cn.learnloop.system.agent.domain.entity.AgentDraftEvidence;
import cn.learnloop.system.agent.domain.entity.AgentRun;
import cn.learnloop.system.agent.mapper.AgentDraftEvidenceMapper;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.retrieval.domain.*;
import cn.learnloop.system.ai.retrieval.domain.enums.RetrievalScopeType;
import cn.learnloop.system.ai.retrieval.service.RetrievalService;
import cn.learnloop.system.ai.retrieval.support.EvidenceSelector;
import cn.learnloop.system.ai.service.model.AiCallControl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.util.*;
import static cn.learnloop.common.exception.enums.AgentErrorCodeConstants.*;
import static cn.learnloop.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;

@Component
@RequiredArgsConstructor
class RecordEvidence {
    private final RetrievalService retrieval;
    private final EvidenceSelector selector;
    private final AgentProperties properties;
    private final CourseMaterialMapper materials;
    private final CourseMaterialVersionMapper versions;
    private final AgentDraftEvidenceMapper evidence;

    static ServiceException modelFailure(AiFailureCategory category, AiCallControl control) {
        if (control.isCancelled() || control.remainingMillis() <= 0 || category == AiFailureCategory.TIMEOUT) {
            return new ServiceException(AGENT_TIMEOUT);
        }
        return switch (category) {
            case MODEL_UNAVAILABLE, CREDENTIAL_UNAVAILABLE, CANCELLED ->
                    new ServiceException(AGENT_MODEL_UNAVAILABLE, "模型不可用，可继续手动编辑");
            case null, default -> new ServiceException(AGENT_RUN_FAILED, "模型调用失败，可继续手动编辑");
        };
    }

    static ServiceException insufficient() {
        return new ServiceException(AGENT_INSUFFICIENT_EVIDENCE, "当前可见资料依据不足，无法分析错题");
    }

    List<AgentDraftEvidence> search(AgentRun run, LearningRecord row, AiCallControl control) {
        if ("NOTE".equals(row.type())) return List.of();
        var principal = new RetrievalPrincipal(run.getCourseId(), run.getUserId(), "STUDENT");
        var scope = row.pointId() == null ? RetrievalScope.allCourse()
                : new RetrievalScope(RetrievalScopeType.KNOWLEDGE_POINT, List.of(), row.pointId());
        var request = new RetrievalRequest(principal, scope, row.body(), run.getId().toString(), "STUDENT");
        var result = retrieval.retrieve(request, AiCallPurpose.AGENT_TOOL_RETRIEVAL, control, "agent-learning-record");
        switch (result.status()) {
            case NO_AVAILABLE_MATERIAL -> throw insufficient();
            case ACCESS_DENIED -> throw new ServiceException(FORBIDDEN);
            case MODEL_UNAVAILABLE -> throw modelFailure(AiFailureCategory.MODEL_UNAVAILABLE, control);
            case FAILED -> throw modelFailure(result.failureCategory(), control);
            case READY -> { }
            default -> throw new ServiceException(AGENT_RUN_FAILED, "资料检索暂不可用，可继续手动分析");
        }
        var selected = selector.select(result.candidates(), result.threshold(), properties.getMaxEvidence(), 3, 4000).selected();
        if (selected.isEmpty()) throw insufficient();
        List<AgentDraftEvidence> snapshots = new ArrayList<>();
        for (var chunk : selected) {
            var material = materials.selectByIdAny(chunk.getMaterialId());
            if (material == null || !run.getCourseId().equals(chunk.getCourseId())) throw new ServiceException(AGENT_DRAFT_INVALIDATED);
            var source = new AgentDraftEvidence();
            source.setCourseId(run.getCourseId());
            source.setEvidenceRank(snapshots.size() + 1);
            source.setMaterialId(chunk.getMaterialId());
            source.setMaterialName(chunk.getMaterialName());
            source.setMaterialVersionNo(material.getVersion());
            source.setVersionId(chunk.getVersionId());
            source.setVersionNo(chunk.getVersionNo());
            source.setChunkSetId(chunk.getChunkSetId());
            source.setChunkId(chunk.getChunkId());
            source.setDisplayLocation(chunk.getDisplayLocation());
            source.setLocation(chunk.getLocation());
            source.setSnippet(chunk.getContent());
            source.setSimilarity(Math.clamp(chunk.getSimilarity(), -1d, 1d));
            source.setCited(false);
            source.setCreateTime(run.getStartedAt());
            snapshots.add(source);
        }
        return snapshots;
    }

    void save(Long id, List<AgentDraftEvidence> sources) {
        for (var source : sources) {
            source.setDraftId(id);
            evidence.insertEvidence(source);
        }
    }

    List<AgentDraftEvidence> load(RecordRequest r, Long id) {
        return evidence.selectByDraftId(r.courseId(), id);
    }

    // Uncited fragments also influenced the model. Losing any dependency hides the whole generated part.
    boolean valid(RecordRequest r, LearningRecord row, List<AgentDraftEvidence> sources) {
        if ("NOTE".equals(row.type())) return sources.isEmpty();
        if (sources.isEmpty()) return false;
        for (var source : sources) {
            var course = r.courseId();
            var id = source.getMaterialId();
            var material = materials.selectByIdForUpdate(id);
            if (material == null || !course.equals(material.getCourseId()) || Boolean.TRUE.equals(material.getDeleted())
                    || material.getPurgedAt() != null || !"ALL_COURSE".equals(material.getVisibility())
                    || !source.getMaterialVersionNo().equals(material.getVersion())
                    || !source.getVersionId().equals(material.getCurrentVersionId())) return false;
            var version = versions.selectInMaterialForUpdate(course, id, source.getVersionId());
            if (version == null || !"CURRENT".equals(version.getState()) || !"READY".equals(version.getIndexStatus())) return false;
            if (!"CLEAR".equals(version.getHiddenContentStatus()) && !("HIDDEN_DETECTED".equals(version.getHiddenContentStatus())
                    && version.getHiddenConfirmedBy() != null && version.getHiddenConfirmedAt() != null)) return false;
            if (evidence.countActiveEvidenceChunk(course, id, source.getVersionId(), source.getChunkSetId(), source.getChunkId()) != 1
                    || row.pointId() != null && evidence.countMaterialKnowledgePointLink(course, id, row.pointId()) != 1) return false;
        }
        return true;
    }

    List<RecordCitationVO> citations(List<AgentDraftEvidence> sources) {
        return sources.stream().filter(s -> Boolean.TRUE.equals(s.getCited())).map(s -> new RecordCitationVO(
                s.getMaterialId().toString(), s.getMaterialName(), s.getDisplayLocation(), s.getSnippet())).toList();
    }
}
