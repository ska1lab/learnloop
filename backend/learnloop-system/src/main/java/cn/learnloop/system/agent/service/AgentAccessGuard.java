package cn.learnloop.system.agent.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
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
import java.util.Set;

/**
 * M4 助手双重权限与运行期主体复核（服务层直查 PostgreSQL，fail-closed）。
 */
@Component
@RequiredArgsConstructor
public class AgentAccessGuard {

    public static final String PERMISSION_TASK_GENERATE = "course:agent:task:generate";
    public static final String PERMISSION_TASK_CREATE = "course:task:create";
    public static final String PERMISSION_FEEDBACK_GENERATE = "course:agent:feedback:generate";
    public static final String PERMISSION_TASK_GRADE = "course:task:grade";
    public static final String PERMISSION_SUMMARY_GENERATE = "course:agent:summary:generate";
    public static final String PERMISSION_SETTING_MANAGE = "course:agent:setting:manage";
    public static final String PERMISSION_ANALYTICS_QUERY = "course:analytics:query";
    private static final Set<CourseStatus> WRITABLE =
            Set.of(CourseStatus.PREPARING, CourseStatus.ONGOING);

    private final CourseAccessService courseAccessService;
    private final SysPermissionMapper permissionMapper;
    private final SysSessionMapper sessionMapper;
    private final SysUserMapper userMapper;
    private final CourseMapper courseMapper;
    private final CourseMemberMapper memberMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final Clock clock;

    public static final Set<CourseStatus> ONGOING_ONLY = Set.of(CourseStatus.ONGOING);

    public AgentPrincipal requireTeacher(LoginUser actor,
                                         Long courseId,
                                         String permissionCode,
                                         String action,
                                         HttpRequestMeta meta,
                                         String requestPath) {
        CourseAccessContext context = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITABLE, action),
                meta,
                requestPath);
        verifySessionAndPermission(actor, context.course(), permissionCode, action, meta, requestPath);
        return principal(actor, courseId, context);
    }

    public AgentPrincipal requireTeacherWithPermissions(LoginUser actor,
                                                        Long courseId,
                                                        List<String> permissionCodes,
                                                        String action,
                                                        HttpRequestMeta meta,
                                                        String requestPath) {
        return requireTeacherWithPermissions(actor, courseId, permissionCodes, WRITABLE, action, meta, requestPath);
    }

    public AgentPrincipal requireTeacherWithPermissions(LoginUser actor,
                                                        Long courseId,
                                                        List<String> permissionCodes,
                                                        Set<CourseStatus> allowedStatuses,
                                                        String action,
                                                        HttpRequestMeta meta,
                                                        String requestPath) {
        requirePermissionList(permissionCodes);
        CourseAccessContext context = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, allowedStatuses, action),
                meta,
                requestPath);
        verifySessionAndPermission(actor, context.course(), permissionCodes.get(0), action, meta, requestPath);
        verifyAdditionalPermissions(actor, courseId, context.course().getCourseNo(), permissionCodes,
                action, meta, requestPath);
        return principal(actor, courseId, context);
    }

    /**
     * 只读教师端访问（允许课程任意未删除状态），复核会话与全部权限。
     */
    public AgentPrincipal requireTeacherReader(LoginUser actor,
                                               Long courseId,
                                               List<String> permissionCodes,
                                               String action,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        requirePermissionList(permissionCodes);
        CourseAccessContext context = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, action),
                meta,
                requestPath);
        verifySessionAndPermission(actor, context.course(), permissionCodes.get(0), action, meta, requestPath);
        verifyAdditionalPermissions(actor, courseId, context.course().getCourseNo(), permissionCodes,
                action, meta, requestPath);
        return principal(actor, courseId, context);
    }

    public CourseAccessContext lockTeacherInTx(LoginUser actor,
                                               Long courseId,
                                               String action,
                                               List<String> permissionCodes,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        return lockTeacherInTx(actor, courseId, action, permissionCodes, WRITABLE, meta, requestPath);
    }

    public CourseAccessContext lockTeacherInTx(LoginUser actor,
                                               Long courseId,
                                               String action,
                                               List<String> permissionCodes,
                                               Set<CourseStatus> allowedStatuses,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        return lockTeacherAccessInTx(actor, courseId, action, permissionCodes, false, allowedStatuses, meta, requestPath);
    }

    /**
     * 仅当前课程负责人在事务内加锁并复核操作权限（用于课程 AI 总开关）。
     */
    public CourseAccessContext lockTeacherOwnerInTx(LoginUser actor,
                                                    Long courseId,
                                                    String action,
                                                    String permissionCode,
                                                    HttpRequestMeta meta,
                                                    String requestPath) {
        List<String> permissions = permissionCode == null || permissionCode.isBlank()
                ? List.of() : List.of(permissionCode);
        return lockTeacherAccessInTx(actor, courseId, action, permissions, true, WRITABLE, meta, requestPath);
    }

    private CourseAccessContext lockTeacherAccessInTx(LoginUser actor,
                                                      Long courseId,
                                                      String action,
                                                      List<String> permissionCodes,
                                                      boolean ownerOnly,
                                                      Set<CourseStatus> allowedStatuses,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        String primary = (permissionCodes == null || permissionCodes.isEmpty()) ? null : permissionCodes.get(0);
        CourseAccessContext context = courseAccessService.lockAndRequireAccessInTx(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, ownerOnly, allowedStatuses, action),
                primary,
                meta,
                requestPath);
        if (permissionCodes != null) {
            for (String permission : permissionCodes) {
                if (permission != null && !permission.isBlank() && !hasPermission(actor.getUserId(), permission)) {
                    throw new CourseAccessDeniedInTxException(
                            actor.getUserId(),
                            actor.getSessionId(),
                            actor.getClientType(),
                            meta != null ? meta.clientIp() : null,
                            courseId,
                            context.course().getCourseNo(),
                            action,
                            CourseAccessService.REASON_PERMISSION_REVOKED,
                            requestPath,
                            null);
                }
            }
        }
        return context;
    }

    private static void requirePermissionList(List<String> permissionCodes) {
        if (permissionCodes == null || permissionCodes.isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private void verifyAdditionalPermissions(LoginUser actor,
                                             Long courseId,
                                             String courseNo,
                                             List<String> permissionCodes,
                                             String action,
                                             HttpRequestMeta meta,
                                             String requestPath) {
        for (int i = 1; i < permissionCodes.size(); i++) {
            String code = permissionCodes.get(i);
            if (code != null && !code.isBlank() && !hasPermission(actor.getUserId(), code)) {
                courseAccessService.recordAccessDenied(new CourseAccessDeniedInTxException(
                        actor.getUserId(), actor.getSessionId(), actor.getClientType(),
                        meta != null ? meta.clientIp() : null, courseId, courseNo,
                        action, CourseAccessService.REASON_PERMISSION_REVOKED, requestPath, null));
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            }
        }
    }

    private static AgentPrincipal principal(LoginUser actor, Long courseId, CourseAccessContext context) {
        return new AgentPrincipal(actor.getUserId(), courseId, context.member().getMemberRole(),
                actor.getSessionId(), actor.getClientType(), context.owner(), context.member().getJoinedAt());
    }

    public boolean hasPermission(Long userId, String permissionCode) {
        if (userId == null || permissionCode == null || permissionCode.isBlank()) {
            return false;
        }
        try {
            List<String> granted = permissionMapper.selectPermissionCodesByUserId(userId);
            return granted != null && granted.contains(permissionCode);
        } catch (DataAccessException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    public KnowledgePoint requireActivePoint(LoginUser actor,
                                             Long courseId,
                                             Long pointId,
                                             String action,
                                             HttpRequestMeta meta,
                                             String requestPath) {
        if (pointId == null || pointId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "知识点无效");
        }
        KnowledgePoint point = knowledgePointMapper.selectAnyById(pointId);
        if (point == null || !Objects.equals(point.getCourseId(), courseId)) {
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId, point == null ? null : point.getCourseId(),
                    actor, "KNOWLEDGE_POINT", action, meta, requestPath);
        }
        if (Boolean.TRUE.equals(point.getDeleted())) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "所选知识点不存在或已删除");
        }
        if (!KnowledgeNodeType.POINT.name().equals(point.getNodeType())) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "只能选择具体知识点");
        }
        if (!KnowledgePointStatus.ACTIVE.name().equals(point.getStatus())) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "所选知识点已停用");
        }
        return point;
    }

    public void recordDeniedException(CourseAccessDeniedInTxException ex) {
        courseAccessService.recordAccessDenied(ex);
    }

    public CourseAccessDeniedInTxException deniedException(LoginUser actor,
                                                           Long courseId,
                                                           String courseNo,
                                                           String action,
                                                           String reasonCode,
                                                           HttpRequestMeta meta,
                                                           String requestPath,
                                                           String resourceType) {
        return new CourseAccessDeniedInTxException(
                actor != null ? actor.getUserId() : null,
                actor != null ? actor.getSessionId() : null,
                actor != null ? actor.getClientType() : null,
                meta != null ? meta.clientIp() : null,
                courseId, courseNo, action, reasonCode, requestPath, resourceType);
    }

    public void recordDenied(AgentPrincipal principal,
                             String action,
                             String reasonCode,
                             String requestPath,
                             String resourceType) {
        if (principal == null) {
            return;
        }
        courseAccessService.recordAccessDenied(new CourseAccessDeniedInTxException(
                principal.userId(), principal.sessionId(), principal.clientType(), null,
                principal.courseId(), null, action, reasonCode, requestPath, resourceType));
    }

    /**
     * 运行中复核主体、成员、课程、会话与权限；返回失败码或 null 表示仍有效。
     */
    public String recheckRunPrincipal(AgentPrincipal principal, List<String> permissionCodes) {
        if (permissionCodes == null || permissionCodes.isEmpty()) {
            return recheckRunPrincipal(principal, (String) null);
        }
        String first = recheckRunPrincipal(principal, permissionCodes.get(0));
        if (first != null) {
            return first;
        }
        for (int i = 1; i < permissionCodes.size(); i++) {
            String code = permissionCodes.get(i);
            if (code != null && !code.isBlank() && !hasPermission(principal.userId(), code)) {
                return "PERMISSION_REVOKED";
            }
        }
        return null;
    }

    public String recheckRunPrincipal(AgentPrincipal principal, String permissionCode) {
        if (principal == null || principal.userId() == null || principal.courseId() == null) {
            return "ACCESS_REVOKED";
        }
        try {
            SysUser user = userMapper.selectById(principal.userId());
            if (user == null || Boolean.TRUE.equals(user.getDeleted())
                    || !UserStatus.ENABLED.getCode().equals(user.getStatus())
                    || !UserType.TEACHER.getCode().equals(user.getUserType())) {
                return "ACCESS_REVOKED";
            }
            Course course = courseMapper.selectActiveById(principal.courseId());
            if (course == null || !WRITABLE.contains(CourseStatus.fromCode(course.getStatus()))) {
                return "COURSE_REVOKED";
            }
            CourseMember member = memberMapper.selectMember(principal.courseId(), principal.userId());
            if (member == null
                    || !CourseMemberStatus.ACTIVE.name().equals(member.getMemberStatus())
                    || !CourseMemberRole.TEACHER.name().equals(member.getMemberRole())
                    || !Objects.equals(member.getJoinedAt(), principal.memberJoinedAt())) {
                return "ACCESS_REVOKED";
            }
            if (!isSessionActive(principal.sessionId(), principal.userId(), ClientType.WEB)) {
                return "AUTH_SESSION_REVOKED";
            }
            if (!hasPermission(principal.userId(), permissionCode)) {
                return "PERMISSION_REVOKED";
            }
            return null;
        } catch (DataAccessException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private void verifySessionAndPermission(LoginUser actor,
                                            Course course,
                                            String permissionCode,
                                            String action,
                                            HttpRequestMeta meta,
                                            String requestPath) {
        if (actor.getSessionId() == null
                || !isSessionActive(actor.getSessionId(), actor.getUserId(), ClientType.WEB)) {
            courseAccessService.recordAccessDenied(new CourseAccessDeniedInTxException(
                    actor.getUserId(), actor.getSessionId(), actor.getClientType(),
                    meta != null ? meta.clientIp() : null, course.getId(), course.getCourseNo(),
                    action, CourseAccessService.REASON_SESSION_INVALID, requestPath, null));
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (permissionCode != null && !hasPermission(actor.getUserId(), permissionCode)) {
            courseAccessService.recordAccessDenied(new CourseAccessDeniedInTxException(
                    actor.getUserId(), actor.getSessionId(), actor.getClientType(),
                    meta != null ? meta.clientIp() : null, course.getId(), course.getCourseNo(),
                    action, CourseAccessService.REASON_PERMISSION_REVOKED, requestPath, null));
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    public boolean isSessionActive(Long sessionId, Long userId, ClientType expectedClient) {
        if (sessionId == null || userId == null) {
            return false;
        }
        SysSession session = sessionMapper.selectById(sessionId);
        if (session == null || !Objects.equals(session.getUserId(), userId)
                || session.getRevokedAt() != null || session.getExpiresAt() == null) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
        return session.getExpiresAt().isAfter(now)
                && expectedClient.getCode().equals(session.getClientType());
    }
}
