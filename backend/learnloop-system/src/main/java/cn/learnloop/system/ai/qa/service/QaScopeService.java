package cn.learnloop.system.ai.qa.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.QaErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.domain.enums.MaterialVisibility;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.service.MaterialVersionGuard;
import cn.learnloop.system.ai.qa.domain.bo.QaScopeBO;
import cn.learnloop.system.ai.qa.domain.entity.RagConversation;
import cn.learnloop.system.ai.qa.domain.enums.QaScopeType;
import cn.learnloop.system.ai.qa.mapper.QaConversationMapper;
import cn.learnloop.system.ai.retrieval.domain.RetrievalScope;
import cn.learnloop.system.ai.retrieval.domain.enums.RetrievalScopeType;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 问答范围校验与规范化：会话范围固定，仅允许全课、同课 1–5 份资料或同课单个启用知识点；
 * 资料知识点不扩大访问范围，跨课标识整体拒绝。
 */
@Component
@RequiredArgsConstructor
public class QaScopeService {

    public record ResolvedScope(QaScopeType type, List<Long> materialIds, Long knowledgePointId) {
    }

    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final QaConversationMapper conversationMapper;
    private final CourseAccessService courseAccessService;

    public ResolvedScope parseAndNormalizeScope(QaScopeBO bo) {
        if (bo == null) {
            return new ResolvedScope(QaScopeType.ALL_COURSE, List.of(), null);
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        String rawType = bo.getType() == null ? "" : bo.getType().strip().toUpperCase(Locale.ROOT);
        QaScopeType type = QaScopeType.fromCode(rawType);
        if (type == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                    "scope.type 仅支持 ALL_COURSE、MATERIALS 或 KNOWLEDGE_POINT");
        }
        List<Long> materialIds = bo.getMaterialIds();
        Long knowledgePointId = bo.getKnowledgePointId();
        return switch (type) {
            case ALL_COURSE -> {
                if (materialIds != null || knowledgePointId != null) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                            "全课范围不允许传入 materialIds 或 knowledgePointId");
                }
                yield new ResolvedScope(type, List.of(), null);
            }
            case MATERIALS -> {
                if (knowledgePointId != null) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                            "资料范围不允许同时指定知识点");
                }
                if (materialIds == null || materialIds.isEmpty() || materialIds.size() > 5) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                            "资料范围需要指定 1 到 5 份资料");
                }
                yield new ResolvedScope(type, normalizeMaterialIds(materialIds), null);
            }
            case KNOWLEDGE_POINT -> {
                if (materialIds != null && !materialIds.isEmpty()) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                            "知识点范围不允许同时指定资料");
                }
                if (knowledgePointId == null || knowledgePointId <= 0) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                            "知识点范围需要提供有效的 knowledgePointId");
                }
                yield new ResolvedScope(type, List.of(), knowledgePointId);
            }
        };
    }

    public void validateResolvedScopeForCreateInTx(LoginUser actor,
                                                   QaAccessGuard.QaPrincipal principal,
                                                   ResolvedScope scope,
                                                   String action,
                                                   HttpRequestMeta meta,
                                                   String requestPath) {
        if (scope == null || scope.type() == QaScopeType.ALL_COURSE) {
            return;
        }
        switch (scope.type()) {
            case MATERIALS -> {
                for (Long materialId : scope.materialIds()) {
                    CourseMaterial material = materialMapper.selectByIdAny(materialId);
                    if (material == null || !Objects.equals(material.getCourseId(), principal.courseId())) {
                        courseAccessService.verifyResourceBelongsToCourse(
                                principal.courseId(), material == null ? null : material.getCourseId(),
                                actor, "MATERIAL", action, meta, requestPath);
                    }
                    if (!materialAccessible(material, principal.courseId(), principal.memberRole())) {
                        throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_UNAVAILABLE);
                    }
                }
            }
            case KNOWLEDGE_POINT -> {
                KnowledgePoint point = knowledgePointMapper.selectAnyById(scope.knowledgePointId());
                if (point == null || !Objects.equals(point.getCourseId(), principal.courseId())) {
                    courseAccessService.verifyResourceBelongsToCourse(
                            principal.courseId(), point == null ? null : point.getCourseId(),
                            actor, "KNOWLEDGE_POINT", action, meta, requestPath);
                }
                validateKnowledgePointUsable(point);
            }
            default -> throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_INVALID);
        }
    }

    public ResolvedScope resolveForCreate(LoginUser actor,
                                          QaAccessGuard.QaPrincipal principal,
                                          QaScopeBO bo,
                                          String action,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        ResolvedScope scope = parseAndNormalizeScope(bo);
        return switch (scope.type()) {
            case ALL_COURSE -> scope;
            case MATERIALS -> {
                for (Long materialId : scope.materialIds()) {
                    validateScopedMaterial(actor, principal, materialId, action, meta, requestPath, true);
                }
                yield scope;
            }
            case KNOWLEDGE_POINT -> {
                KnowledgePoint point = knowledgePointMapper.selectAnyById(scope.knowledgePointId());
                if (point == null || !Objects.equals(point.getCourseId(), principal.courseId())) {
                    auditResourceMismatch(actor, principal.courseId(), point == null ? null : point.getCourseId(),
                            "KNOWLEDGE_POINT", action, meta, requestPath);
                    throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_UNAVAILABLE);
                }
                validateKnowledgePointUsable(point);
                yield scope;
            }
        };
    }

    public ResolvedScope resolveForExisting(LoginUser actor,
                                            QaAccessGuard.QaPrincipal principal,
                                            RagConversation conversation,
                                            String action,
                                            HttpRequestMeta meta,
                                            String requestPath) {
        QaScopeType type = QaScopeType.fromCode(conversation.getScopeType());
        if (type == null) {
            throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_INVALID);
        }
        return switch (type) {
            case ALL_COURSE -> new ResolvedScope(type, List.of(), null);
            case MATERIALS -> {
                List<Long> ids = conversationMapper.selectConversationMaterialIds(
                        principal.courseId(), conversation.getId());
                if (ids == null || ids.isEmpty()) {
                    throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_UNAVAILABLE);
                }
                List<Long> normalized = normalizeMaterialIds(ids);
                for (Long materialId : normalized) {
                    validateScopedMaterial(actor, principal, materialId, action, meta, requestPath, false);
                }
                yield new ResolvedScope(type, normalized, null);
            }
            case KNOWLEDGE_POINT -> {
                Long kpId = conversation.getScopeKnowledgePointId();
                if (kpId == null || kpId <= 0) {
                    throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_UNAVAILABLE);
                }
                KnowledgePoint point = knowledgePointMapper.selectAnyById(kpId);
                if (point == null || !Objects.equals(point.getCourseId(), principal.courseId())) {
                    throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_UNAVAILABLE);
                }
                validateKnowledgePointUsable(point);
                yield new ResolvedScope(type, List.of(), kpId);
            }
        };
    }

    public RetrievalScope snapshotForConversation(RagConversation conversation) {
        QaScopeType type = QaScopeType.fromCode(conversation.getScopeType());
        if (type == null) {
            // 未知范围类型 fail-closed，绝不静默回退为全课检索
            throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_INVALID);
        }
        List<Long> ids = type == QaScopeType.MATERIALS
                ? conversationMapper.selectConversationMaterialIds(conversation.getCourseId(), conversation.getId())
                : List.of();
        Long kpId = type == QaScopeType.KNOWLEDGE_POINT ? conversation.getScopeKnowledgePointId() : null;
        RetrievalScopeType retrievalType = switch (type) {
            case ALL_COURSE -> RetrievalScopeType.ALL_COURSE;
            case MATERIALS -> RetrievalScopeType.MATERIALS;
            case KNOWLEDGE_POINT -> RetrievalScopeType.KNOWLEDGE_POINT;
        };
        return new RetrievalScope(retrievalType, ids, kpId);
    }

    /**
     * 轮次执行前的会话范围当前有效性复核（不构造面向客户端的错误）。
     */
    public boolean isScopeValidForTurn(RagConversation conversation, String memberRole) {
        if (conversation == null) {
            return false;
        }
        QaScopeType type = QaScopeType.fromCode(conversation.getScopeType());
        if (type == null) {
            return false;
        }
        return switch (type) {
            case ALL_COURSE -> true;
            case MATERIALS -> {
                List<Long> ids = conversationMapper.selectConversationMaterialIds(
                        conversation.getCourseId(), conversation.getId());
                if (ids == null || ids.isEmpty()) {
                    yield false;
                }
                for (Long materialId : ids) {
                    if (!materialAccessible(materialId, conversation.getCourseId(), memberRole)) {
                        yield false;
                    }
                }
                yield true;
            }
            case KNOWLEDGE_POINT -> {
                Long kpId = conversation.getScopeKnowledgePointId();
                if (kpId == null || kpId <= 0) {
                    yield false;
                }
                KnowledgePoint point = knowledgePointMapper.selectAnyById(kpId);
                yield point != null
                        && Objects.equals(point.getCourseId(), conversation.getCourseId())
                        && isKnowledgePointUsable(point);
            }
        };
    }

    public List<Long> normalizeMaterialIds(List<Long> materialIds) {
        LinkedHashSet<Long> unique = new LinkedHashSet<>();
        for (Long id : materialIds) {
            if (id == null || id <= 0) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "materialIds 必须为正整数");
            }
            if (!unique.add(id)) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "资料不能重复指定");
            }
        }
        List<Long> sorted = new ArrayList<>(unique);
        sorted.sort(Long::compareTo);
        return List.copyOf(sorted);
    }

    private void validateScopedMaterial(LoginUser actor,
                                        QaAccessGuard.QaPrincipal principal,
                                        Long materialId,
                                        String action,
                                        HttpRequestMeta meta,
                                        String requestPath,
                                        boolean auditCrossCourse) {
        CourseMaterial material = materialMapper.selectByIdAny(materialId);
        if (material == null || !Objects.equals(material.getCourseId(), principal.courseId())) {
            if (auditCrossCourse) {
                auditResourceMismatch(actor, principal.courseId(),
                        material == null ? null : material.getCourseId(),
                        "MATERIAL", action, meta, requestPath);
            }
            throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_UNAVAILABLE);
        }
        if (!materialAccessible(material, principal.courseId(), principal.memberRole())) {
            throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_UNAVAILABLE);
        }
    }

    private boolean materialAccessible(Long materialId, Long courseId, String memberRole) {
        if (materialId == null) {
            return false;
        }
        CourseMaterial material = materialMapper.selectByIdAny(materialId);
        return material != null && materialAccessible(material, courseId, memberRole);
    }

    private boolean materialAccessible(CourseMaterial material, Long courseId, String memberRole) {
        if (material == null || courseId == null
                || !Objects.equals(material.getCourseId(), courseId)
                || Boolean.TRUE.equals(material.getDeleted())
                || material.getPurgedAt() != null
                || material.getCurrentVersionId() == null) {
            return false;
        }
        CourseMaterialVersion version = versionMapper.selectById(material.getCurrentVersionId());
        if (version == null
                || !Objects.equals(version.getCourseId(), courseId)
                || !Objects.equals(version.getMaterialId(), material.getId())
                || !MaterialVersionState.CURRENT.name().equals(version.getState())) {
            return false;
        }
        if (CourseMemberRole.STUDENT.name().equals(memberRole)) {
            return MaterialVisibility.ALL_COURSE.name().equals(material.getVisibility())
                    && MaterialVersionGuard.isOpenableForStudents(version);
        }
        return true;
    }

    private void validateKnowledgePointUsable(KnowledgePoint point) {
        if (!isKnowledgePointUsable(point)) {
            throw new ServiceException(QaErrorCodeConstants.QA_SCOPE_UNAVAILABLE);
        }
    }

    private boolean isKnowledgePointUsable(KnowledgePoint point) {
        return point != null
                && !Boolean.TRUE.equals(point.getDeleted())
                && KnowledgeNodeType.POINT.name().equals(point.getNodeType())
                && KnowledgePointStatus.ACTIVE.name().equals(point.getStatus());
    }

    private void auditResourceMismatch(LoginUser actor,
                                       Long expectedCourseId,
                                       Long actualCourseId,
                                       String resourceType,
                                       String action,
                                       HttpRequestMeta meta,
                                       String requestPath) {
        try {
            courseAccessService.verifyResourceBelongsToCourse(
                    expectedCourseId, actualCourseId, actor, resourceType, action, meta, requestPath);
        } catch (ServiceException ignored) {
            // 已记录越权审计，对外统一返回范围失效避免存在性探测
        }
    }
}
