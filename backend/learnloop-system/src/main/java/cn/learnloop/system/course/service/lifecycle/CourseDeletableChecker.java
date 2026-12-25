package cn.learnloop.system.course.service.lifecycle;

import cn.learnloop.system.course.domain.entity.Course;

/**
 * 筹备课程可删除检查扩展点（不满足时抛出 {@code COURSE_NOT_EMPTY}）。
 */
public interface CourseDeletableChecker {

    void assertDeletable(Course course);
}
