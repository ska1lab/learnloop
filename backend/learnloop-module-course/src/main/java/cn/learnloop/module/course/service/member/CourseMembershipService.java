package cn.learnloop.module.course.service.member;

import cn.learnloop.module.course.dal.dataobject.CourseMemberDO;
import cn.learnloop.module.course.dal.mapper.CourseMemberMapper;
import cn.learnloop.module.infra.service.audit.AuditLogService;
import org.springframework.security.access.AccessDeniedException;

import java.util.Objects;

/**
 * 课程成员与数据边界校验服务（供 course 与 ai/RAG 模块共用）。
 * 遵循 fail-closed 原则：非成员、角色不匹配或非本人数据一律抛 {@link AccessDeniedException}（HTTP 403）并写审计日志。
 */
public class CourseMembershipService {

    private final CourseMemberMapper memberMapper;
    private final AuditLogService auditLogService;

    public CourseMembershipService(CourseMemberMapper memberMapper, AuditLogService auditLogService) {
        this.memberMapper = memberMapper;
        this.auditLogService = auditLogService;
    }

    public boolean isMember(Long courseId, Long userId) {
        return getMember(courseId, userId) != null;
    }

    public boolean isTeacher(Long courseId, Long userId) {
        CourseMemberDO member = getMember(courseId, userId);
        return member != null && "teacher".equals(member.getMemberRole());
    }

    public CourseMemberDO requireMember(Long courseId, Long userId, String resource) {
        CourseMemberDO member = getMember(courseId, userId);
        if (member == null) {
            denyAndAudit(courseId, userId, "COURSE_ACCESS_DENIED", resource, "not a member of course");
        }
        return member;
    }

    public CourseMemberDO requireTeacher(Long courseId, Long userId, String resource) {
        CourseMemberDO member = getMember(courseId, userId);
        if (member == null || !"teacher".equals(member.getMemberRole())) {
            denyAndAudit(courseId, userId, "COURSE_TEACHER_DENIED", resource, "teacher role required in course");
        }
        return member;
    }

    public void requireOwner(Long courseId, Long ownerId, Long userId, String resource) {
        requireMember(courseId, userId, resource);
        if (!Objects.equals(ownerId, userId)) {
            denyAndAudit(courseId, userId, "COURSE_OWNER_DENIED", resource, "owner access required");
        }
    }

    public void requireOwnerOrTeacher(Long courseId, Long ownerId, Long userId, String resource) {
        CourseMemberDO member = requireMember(courseId, userId, resource);
        if (!"teacher".equals(member.getMemberRole()) && !Objects.equals(ownerId, userId)) {
            denyAndAudit(courseId, userId, "COURSE_OWNER_OR_TEACHER_DENIED", resource, "owner or teacher required");
        }
    }

    /**
     * 判断用户是否可访问指定可见范围的资料（供 RAG 检索过滤复用）。
     */
    public boolean canAccessVisibility(Long courseId, Long userId, String visibility) {
        CourseMemberDO member = getMember(courseId, userId);
        if (member == null) {
            return false;
        }
        if ("teacher_only".equals(visibility)) {
            return "teacher".equals(member.getMemberRole());
        }
        return "course".equals(visibility);
    }

    private CourseMemberDO getMember(Long courseId, Long userId) {
        if (courseId == null || userId == null) {
            return null;
        }
        return memberMapper.selectByCourseAndUser(courseId, userId);
    }

    private void denyAndAudit(Long courseId, Long userId, String action, String resource, String reason) {
        auditLogService.record(userId, "", action, resource, courseId, "DENIED", reason, "", "");
        throw new AccessDeniedException("无权访问该课程资源");
    }
}
