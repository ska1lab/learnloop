package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.mapper.KnowledgePointPrerequisiteMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 前置关系双向引用保护：作为前置节点或已配置前置依赖的知识点均禁止直接删除。
 */
@Component
@Order(20)
@RequiredArgsConstructor
public class PrerequisiteKnowledgePointReferenceChecker implements KnowledgePointReferenceChecker {

    private final KnowledgePointPrerequisiteMapper prerequisiteMapper;

    @Override
    public ReferenceCheckResult check(Long courseId, KnowledgePoint target) {
        if (target == null || !KnowledgeNodeType.POINT.name().equals(target.getNodeType())) {
            return ReferenceCheckResult.allowed();
        }
        long refCount = prerequisiteMapper.countAnyReference(courseId, target.getId());
        if (refCount > 0) {
            return ReferenceCheckResult.blocked("PREREQUISITE_REFERENCED", "该知识点存在前置或后继依赖关系，请先解除关联或改为停用");
        }
        return ReferenceCheckResult.allowed();
    }
}
