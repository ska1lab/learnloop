package cn.learnloop.system.ai.qa.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.system.ai.qa.mapper.QaConversationMapper;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.service.lifecycle.CourseDeletableChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 筹备课程删除保护：课程内仍存在非负责人本人的问答记录时禁止删除；负责人本人试问允许随课程不可恢复清理。
 */
@Component
@Order(50)
@RequiredArgsConstructor
public class QaCourseDeletableChecker implements CourseDeletableChecker {

    private final QaConversationMapper conversationMapper;

    @Override
    public void assertDeletable(Course course) {
        long others = conversationMapper.countNonOwnerConversations(course.getId(), course.getOwnerUserId());
        if (others > 0) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_NOT_EMPTY, "课程仍包含其他成员的问答记录，不能删除");
        }
    }
}
