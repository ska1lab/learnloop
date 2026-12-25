package cn.learnloop.system.course.service.access;

import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;

import java.util.Set;

/**
 * 课程访问校验要求描述。
 *
 * @param requiredRole    要求的课程成员角色（TEACHER / STUDENT）
 * @param ownerOnly       是否仅限当前课程负责人
 * @param allowedStatuses 允许的课程状态集合；空或 null 表示任意未删除状态
 * @param action          审计用动作名称
 */
public record CourseAccessRequirement(
        CourseMemberRole requiredRole,
        boolean ownerOnly,
        Set<CourseStatus> allowedStatuses,
        String action
) {
}
