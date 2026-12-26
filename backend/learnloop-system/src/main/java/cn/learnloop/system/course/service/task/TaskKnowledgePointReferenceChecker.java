package cn.learnloop.system.course.service.task;

import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.mapper.CourseTaskKnowledgePointMapper;
import cn.learnloop.system.course.service.knowledge.KnowledgePointReferenceChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * C04 知识点删除引用保护：仍被未删除教学任务（含草稿、已发布、已撤回）关联的知识点禁止直接删除。
 * <p>仅返回安全提示，不披露学生身份或学习记录信息。</p>
 */
@Component
@Order(30)
@RequiredArgsConstructor
public class TaskKnowledgePointReferenceChecker implements KnowledgePointReferenceChecker {

    private final CourseTaskKnowledgePointMapper taskKnowledgePointMapper;

    @Override
    public ReferenceCheckResult check(Long courseId, KnowledgePoint target) {
        if (target == null || !KnowledgeNodeType.POINT.name().equals(target.getNodeType())) {
            return ReferenceCheckResult.allowed();
        }
        long refCount = taskKnowledgePointMapper.countActiveTaskReferences(courseId, target.getId());
        if (refCount > 0) {
            return ReferenceCheckResult.blocked("TASK_REFERENCED", "该知识点已被教学任务引用，请先解除关联或改为停用");
        }
        return ReferenceCheckResult.allowed();
    }
}
