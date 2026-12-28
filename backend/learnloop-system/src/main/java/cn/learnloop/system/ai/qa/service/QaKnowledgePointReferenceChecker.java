package cn.learnloop.system.ai.qa.service;

import cn.learnloop.system.ai.qa.mapper.QaConversationMapper;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.service.knowledge.KnowledgePointReferenceChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 知识点删除引用保护：未永久清理的私人会话保存该知识点范围时阻止删除，仅返回统一安全提示。
 */
@Component
@Order(60)
@RequiredArgsConstructor
public class QaKnowledgePointReferenceChecker implements KnowledgePointReferenceChecker {

    private final QaConversationMapper conversationMapper;

    @Override
    public ReferenceCheckResult check(Long courseId, KnowledgePoint target) {
        if (target == null || !KnowledgeNodeType.POINT.name().equals(target.getNodeType())) {
            return ReferenceCheckResult.allowed();
        }
        long refs = conversationMapper.countKnowledgePointReferences(courseId, target.getId());
        if (refs > 0) {
            return ReferenceCheckResult.blocked("QA_HISTORY_REFERENCED", "存在关联学习记录");
        }
        return ReferenceCheckResult.allowed();
    }
}
