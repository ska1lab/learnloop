package cn.learnloop.system.course.service.lifecycle;

import cn.learnloop.system.course.domain.entity.Course;

import java.time.LocalDateTime;

/**
 * 课程归档扩展点（供后续 M2.1 邀请码关闭与 M2.4 归档快照实现，均在归档同一事务内执行）。
 */
public interface CourseArchiveHook {

    void onCourseArchivedInTx(Course course, Long actorUserId, String operationId, LocalDateTime archivedAt);
}
