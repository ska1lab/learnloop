package cn.learnloop.system.ai.material.service;

import cn.learnloop.system.ai.material.mapper.CourseMaterialKnowledgePointMapper;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.service.knowledge.KnowledgePointReferenceChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 知识点删除引用保护：正常资料与回收站资料（未永久清理）的关联均阻止删除知识点；
 * 永久清理后自动释放。仅返回安全提示，不披露资料内容。
 */
@Component
@Order(40)
@RequiredArgsConstructor
public class MaterialKnowledgePointReferenceChecker implements KnowledgePointReferenceChecker {

    private final CourseMaterialKnowledgePointMapper materialKnowledgePointMapper;

    @Override
    public ReferenceCheckResult check(Long courseId, KnowledgePoint target) {
        if (target == null || !KnowledgeNodeType.POINT.name().equals(target.getNodeType())) {
            return ReferenceCheckResult.allowed();
        }
        long refs = materialKnowledgePointMapper.countReferencesByKnowledgePoint(courseId, target.getId());
        if (refs > 0) {
            return ReferenceCheckResult.blocked("MATERIAL_REFERENCED", "该知识点已被课程资料引用，请先解除关联或改为停用");
        }
        return ReferenceCheckResult.allowed();
    }
}
