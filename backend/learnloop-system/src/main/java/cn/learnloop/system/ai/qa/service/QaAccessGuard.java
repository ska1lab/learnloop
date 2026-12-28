package cn.learnloop.system.ai.qa.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

/**
 * 问答双重权限与登录会话复核：控制器 @PreAuthorize 之外，服务层再按数据库核实成员、角色、
 * 账号状态、登录会话与具体权限码；依赖不可用时 fail-closed 返回 503。
 */
@Component
@RequiredArgsConstructor
public class QaAccessGuard {

    public record QaPrincipal(Long userId,
                              Long courseId,
                              String memberRole,
                              Long sessionId,
                              String clientType,
                              boolean owner) {
    }

    public record TurnPrincipalCheck(boolean valid, String memberRole, String failureCode) {
        public static TurnPrincipalCheck ok(String memberRole) {
            return new TurnPrincipalCheck(true, memberRole, null);
        }

        public static TurnPrincipalCheck invalid(String failureCode) {
            return new TurnPrincipalCheck(false, null, failureCode);
        }
    }

    private final CourseAccessService courseAccessService;
    private final SysSessionMapper sessionMapper;
    private final SysPermissionMapper permissionMapper;
    private final SysUserMapper userMapper;
    private final CourseMapper courseMapper;
    private final CourseMemberMapper memberMapper;
    private final Clock clock;

    public QaPrincipal require(LoginUser actor,
                               Long courseId,
                               String action,
                               String permissionCode,
                               HttpRequestMeta meta,
                               String requestPath) {
        CourseMemberRole role = roleOf(actor);
        if (role == null) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, null, action, CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        CourseAccessRequirement requirement = new CourseAccessRequirement(role, false, null, action);
        CourseAccessContext context = courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (!isCourseVisibleToRole(context.course(), role.name())) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, context.course().getCourseNo(), action,
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        try {
            if (!isSessionActive(actor.getSessionId(), actor.getUserId(), role)) {
                courseAccessService.recordAccessDenied(
                        actor, courseId, context.course().getCourseNo(), action,
                        CourseAccessService.REASON_SESSION_INVALID, meta, requestPath, null);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            }
            if (!hasPermission(actor.getUserId(), permissionCode)) {
                courseAccessService.recordAccessDenied(
                        actor, courseId, context.course().getCourseNo(), action,
                        CourseAccessService.REASON_PERMISSION_REVOKED, meta, requestPath, null);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            }
        } catch (DataAccessException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        return new QaPrincipal(actor.getUserId(), courseId, role.name(),
                actor.getSessionId(), actor.getClientType(), context.owner());
    }

    public CourseAccessContext lock(LoginUser actor,
                                    Long courseId,
                                    String action,
                                    String permissionCode,
                                    HttpRequestMeta meta,
                                    String requestPath) {
        CourseMemberRole role = roleOf(actor);
        if (role == null) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, null, action, CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        CourseAccessContext context = courseAccessService.lockAndRequireAccessInTx(
                actor, courseId,
                new CourseAccessRequirement(role, false, null, action),
                permissionCode, meta, requestPath);
        if (!isCourseVisibleToRole(context.course(), role.name())) {
            throw new CourseAccessDeniedInTxException(
                    actor.getUserId(),
                    actor.getSessionId(),
                    actor.getClientType(),
                    meta != null ? meta.clientIp() : null,
                    courseId,
                    context.course().getCourseNo(),
                    action,
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE,
                    requestPath,
                    null);
        }
        return context;
    }

    public TurnPrincipalCheck checkTurnPrincipal(Long userId, Long courseId, Long sessionId) {
        try {
            SysUser user = userMapper.selectById(userId);
            if (user == null || Boolean.TRUE.equals(user.getDeleted())
                    || !UserStatus.ENABLED.getCode().equals(user.getStatus())) {
                recordAsyncAccessDenied(userId, courseId, sessionId, "ASYNC_QA_TURN", "ACCESS_REVOKED");
                return TurnPrincipalCheck.invalid("ACCESS_REVOKED");
            }
            Course course = courseMapper.selectActiveById(courseId);
            if (course == null) {
                recordAsyncAccessDenied(userId, courseId, sessionId, "ASYNC_QA_TURN", "ACCESS_REVOKED");
                return TurnPrincipalCheck.invalid("ACCESS_REVOKED");
            }
            CourseMember member = memberMapper.selectMember(courseId, userId);
            if (member == null || !CourseMemberStatus.ACTIVE.name().equals(member.getMemberStatus())) {
                recordAsyncAccessDenied(userId, courseId, sessionId, "ASYNC_QA_TURN", "ACCESS_REVOKED");
                return TurnPrincipalCheck.invalid("ACCESS_REVOKED");
            }
            String role = member.getMemberRole();
            if (!roleMatchesUserType(role, user.getUserType())) {
                recordAsyncAccessDenied(userId, courseId, sessionId, "ASYNC_QA_TURN", "ACCESS_REVOKED");
                return TurnPrincipalCheck.invalid("ACCESS_REVOKED");
            }
            if (!isCourseVisibleToRole(course, role)) {
                recordAsyncAccessDenied(userId, courseId, sessionId, "ASYNC_QA_TURN", "ACCESS_REVOKED");
                return TurnPrincipalCheck.invalid("ACCESS_REVOKED");
            }
            if (sessionId == null || !isSessionActive(sessionId, userId, CourseMemberRole.valueOf(role))) {
                recordAsyncAccessDenied(userId, courseId, sessionId, "ASYNC_QA_TURN", "AUTH_SESSION_REVOKED");
                return TurnPrincipalCheck.invalid("AUTH_SESSION_REVOKED");
            }
            if (!hasPermission(userId, "course:qa:ask")) {
                recordAsyncAccessDenied(userId, courseId, sessionId, "ASYNC_QA_TURN", "PERMISSION_REVOKED");
                return TurnPrincipalCheck.invalid("PERMISSION_REVOKED");
            }
            return TurnPrincipalCheck.ok(role);
        } catch (DataAccessException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    public void recordAccessDenied(CourseAccessDeniedInTxException ex) {
        courseAccessService.recordAccessDenied(ex);
    }

    /**
     * 异步轮次权限复核失败后的独立安全审计（已脱离业务事务）。
     */
    public void recordAsyncAccessDenied(Long userId,
                                       Long courseId,
                                       Long sessionId,
                                       String action,
                                       String reasonCode) {
        try {
            courseAccessService.recordAccessDenied(new CourseAccessDeniedInTxException(
                    userId, sessionId, null, null, courseId, null, action, reasonCode, null, "QA_TURN"));
        } catch (RuntimeException ignored) {
            // audit failure must not mask the safe failure state already persisted for the turn
        }
    }

    private CourseMemberRole roleOf(LoginUser actor) {
        if (actor == null || actor.getUserId() == null || actor.getUserType() == null) {
            return null;
        }
        if (UserType.TEACHER.getCode().equals(actor.getUserType())) {
            return CourseMemberRole.TEACHER;
        }
        if (UserType.STUDENT.getCode().equals(actor.getUserType())) {
            return CourseMemberRole.STUDENT;
        }
        return null;
    }

    private boolean isSessionActive(Long sessionId, Long userId, CourseMemberRole role) {
        if (sessionId == null || userId == null) {
            return false;
        }
        SysSession session = sessionMapper.selectById(sessionId);
        if (session == null || !Objects.equals(session.getUserId(), userId)
                || session.getRevokedAt() != null || session.getExpiresAt() == null) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
        if (!session.getExpiresAt().isAfter(now)) {
            return false;
        }
        String expectedClient = role == CourseMemberRole.TEACHER
                ? ClientType.WEB.getCode() : ClientType.MOBILE.getCode();
        return expectedClient.equals(session.getClientType());
    }

    private boolean hasPermission(Long userId, String permissionCode) {
        if (permissionCode == null || permissionCode.isBlank()) {
            return false;
        }
        List<String> granted = permissionMapper.selectPermissionCodesByUserId(userId);
        return granted != null && granted.contains(permissionCode);
    }

    public static boolean roleMatchesUserType(String memberRole, String userType) {
        return (CourseMemberRole.TEACHER.name().equals(memberRole) && UserType.TEACHER.getCode().equals(userType))
                || (CourseMemberRole.STUDENT.name().equals(memberRole) && UserType.STUDENT.getCode().equals(userType));
    }

    public static boolean isCourseVisibleToRole(Course course, String memberRole) {
        if (course == null) {
            return false;
        }
        if (CourseMemberRole.TEACHER.name().equals(memberRole)) {
            return true;
        }
        if (CourseMemberRole.STUDENT.name().equals(memberRole)) {
            CourseStatus status = CourseStatus.fromCode(course.getStatus());
            return status == CourseStatus.ONGOING || status == CourseStatus.ARCHIVED;
        }
        return false;
    }
}
