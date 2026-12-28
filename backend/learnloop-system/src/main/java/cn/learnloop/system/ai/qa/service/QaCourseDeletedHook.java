package cn.learnloop.system.ai.qa.service;

import cn.learnloop.system.ai.qa.mapper.QaConversationMapper;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.service.lifecycle.CourseDeletedHook;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 误建筹备课程删除同事务钩子：不可恢复地清理课程全部问答会话、轮次、证据快照与引用。
 */
@Component
@Order(60)
@RequiredArgsConstructor
public class QaCourseDeletedHook implements CourseDeletedHook {

    private final QaConversationMapper conversationMapper;

    @Override
    public void onCourseDeletedInTx(Course course, Long actorUserId) {
        if (course != null && course.getId() != null) {
            conversationMapper.deleteByCourse(course.getId());
        }
    }
}
