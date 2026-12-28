package cn.learnloop.system.course.service.lifecycle;

import cn.learnloop.system.course.domain.entity.Course;

/**
 * 误建筹备课程删除同事务扩展点：由后续模块清理课程相关问答、引用等不可恢复数据。
 */
public interface CourseDeletedHook {

    void onCourseDeletedInTx(Course course, Long actorUserId);
}
