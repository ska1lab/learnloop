package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.service.lifecycle.CourseDeletableChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * A05 课程逻辑删除保护扩展：课程下仍存在未删除的章节或知识点（含已停用）时禁止删除课程。
 */
@Component
@RequiredArgsConstructor
public class KnowledgePointCourseDeletableChecker implements CourseDeletableChecker {

    private final KnowledgePointMapper knowledgePointMapper;

    @Override
    public void assertDeletable(Course course) {
        long activeNodes = knowledgePointMapper.countActiveByCourseId(course.getId());
        if (activeNodes > 0) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_NOT_EMPTY, "课程仍包含知识点目录内容，不能删除");
        }
    }
}
