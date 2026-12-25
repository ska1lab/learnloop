package cn.learnloop.system.course.service.access;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.system.domain.entity.SysUser;

/**
 * 课程双重权限校验通过后的上下文（数据均来自 PostgreSQL 直查）。
 */
public record CourseAccessContext(
        Course course,
        CourseMember member,
        SysUser actorUser,
        boolean owner
) {
}
