package cn.learnloop.system.course.service.lifecycle;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 默认删除检查器：课程下除负责人外只要存在任何 {@code course_member} 记录（含 LEFT/REMOVED/协作者），即禁止删除。
 */
@Component
@RequiredArgsConstructor
public class MemberOnlyCourseDeletableChecker implements CourseDeletableChecker {

    private final CourseMemberMapper courseMemberMapper;

    @Override
    public void assertDeletable(Course course) {
        long otherMembers = courseMemberMapper.countOtherMembers(course.getId(), course.getOwnerUserId());
        if (otherMembers > 0) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_NOT_EMPTY);
        }
    }
}
