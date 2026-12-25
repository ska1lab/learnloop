package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 非空章节删除保护：包含未删除子节点时禁止删除。
 */
@Component
@Order(10)
@RequiredArgsConstructor
public class ChildNodeKnowledgePointReferenceChecker implements KnowledgePointReferenceChecker {

    private final KnowledgePointMapper knowledgePointMapper;

    @Override
    public ReferenceCheckResult check(Long courseId, KnowledgePoint target) {
        if (target == null || !KnowledgeNodeType.CHAPTER.name().equals(target.getNodeType())) {
            return ReferenceCheckResult.allowed();
        }
        long childCount = knowledgePointMapper.countActiveChildren(courseId, target.getId());
        if (childCount > 0) {
            return ReferenceCheckResult.blocked("HAS_CHILDREN", "章节包含子节点，请先移动或删除子节点");
        }
        return ReferenceCheckResult.allowed();
    }
}
