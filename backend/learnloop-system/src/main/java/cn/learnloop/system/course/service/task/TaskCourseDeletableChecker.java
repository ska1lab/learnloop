package cn.learnloop.system.course.service.task;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.mapper.CourseTaskMapper;
import cn.learnloop.system.course.service.lifecycle.CourseDeletableChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * A05 课程逻辑删除保护扩展：课程下仍存在未删除的教学任务（含草稿、已发布、已撤回）时禁止删除课程。
 */
@Component
@RequiredArgsConstructor
public class TaskCourseDeletableChecker implements CourseDeletableChecker {

    private final CourseTaskMapper courseTaskMapper;

    @Override
    public void assertDeletable(Course course) {
        long activeTasks = courseTaskMapper.countActiveByCourseId(course.getId());
        if (activeTasks > 0) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_NOT_EMPTY, "课程仍包含教学任务内容，不能删除");
        }
    }
}
