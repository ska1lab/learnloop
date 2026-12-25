package cn.learnloop.system.course.service.access;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 课程双重权限与成员关系直查服务（M2 不做成员授权缓存，fail-closed）。
 * <p>锁顺序遵循全局规范：{@code sys_user} -> {@code course} -> {@code course_member} -> {@code sys_session}。</p>
 * <p>注意：{@link #lockAndRequireAccessInTx} 绝不在持锁事务内调用 {@code REQUIRES_NEW} 审计，
 * 而是抛出 {@link CourseAccessDeniedInTxException} 由外层在事务释放后调用 {@link #recordAccessDenied}。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseAccessService {

    public static final String REASON_USER_NOT_ELIGIBLE = "COURSE_USER_NOT_ELIGIBLE";
    public static final String REASON_COURSE_NOT_ACCESSIBLE = "COURSE_NOT_ACCESSIBLE";
    public static final String REASON_NOT_MEMBER = "COURSE_NOT_MEMBER";
    public static final String REASON_ROLE_MISMATCH = "COURSE_ROLE_MISMATCH";
    public static final String REASON_OWNER_REQUIRED = "COURSE_OWNER_REQUIRED";
    public static final String REASON_RESOURCE_MISMATCH = "COURSE_RESOURCE_MISMATCH";
    public static final String REASON_SESSION_INVALID = "COURSE_SESSION_INVALID";
    public static final String REASON_PERMISSION_REVOKED = "COURSE_PERMISSION_REVOKED";

    private final SysUserMapper sysUserMapper;
    private final SysSessionMapper sysSessionMapper;
    private final SysPermissionMapper sysPermissionMapper;
    private final CourseMapper courseMapper;
    private final CourseMemberMapper courseMemberMapper;
    private final AuditLogService auditLogService;
    private final Clock clock;

    /**
     * 校验当前操作者是启用的 Web 教师（含兼任管理员的教师，排除独立管理员与学生），供创建课程入口使用。
     */
    public SysUser requireEnabledTeacherForCreate(LoginUser actor, HttpRequestMeta meta, String requestPath) {
        return requireEnabledTeacher(actor, "CREATE_COURSE", meta, requestPath);
    }

    /**
     * 校验当前操作者是启用的 Web 教师（含兼任管理员的教师，排除独立管理员与学生），供列表与工作台入口使用。
     */
    public SysUser requireEnabledTeacherForRead(LoginUser actor, String action, HttpRequestMeta meta, String requestPath) {
        return requireEnabledTeacher(actor, action, meta, requestPath);
    }

    private SysUser requireEnabledTeacher(LoginUser actor, String action, HttpRequestMeta meta, String requestPath) {
        if (actor == null || actor.getUserId() == null) {
            recordAccessDenied(actor, null, null, action, REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        SysUser user;
        try {
            user = sysUserMapper.selectById(actor.getUserId());
        } catch (DataAccessException ex) {
            log.error("[course-access][db error on teacher check err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (!isEligibleEnabledUserForRole(actor, user, CourseMemberRole.TEACHER)) {
            recordAccessDenied(actor, null, null, action, REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        return user;
    }

    /**
     * 无锁直查 PostgreSQL 复核课程成员关系、身份、负责人与课程状态。
     */
    public CourseAccessContext requireAccess(LoginUser actor,
                                             Long courseId,
                                             CourseAccessRequirement requirement,
                                             HttpRequestMeta meta,
                                             String requestPath) {
        String action = requirement != null ? requirement.action() : "UNKNOWN";
        if (requirement == null || actor == null || actor.getUserId() == null || courseId == null) {
            recordAccessDenied(actor, courseId, null, action, REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        SysUser user;
        Course course;
        CourseMember member;
        try {
            user = sysUserMapper.selectById(actor.getUserId());
            if (!isEligibleEnabledUserForRole(actor, user, requirement.requiredRole())) {
                recordAccessDenied(actor, courseId, null, action, REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            }
            course = courseMapper.selectActiveById(courseId);
            if (course == null) {
                recordAccessDenied(actor, courseId, null, action, REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            }
            member = courseMemberMapper.selectMember(courseId, actor.getUserId());
        } catch (DataAccessException ex) {
            log.error("[course-access][db error on requireAccess courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        return evaluateAccess(actor, user, course, member, requirement, meta, requestPath, false);
    }

    /**
     * 事务内按标准顺序加锁（{@code sys_user} -> {@code sys_session}）复核创建课程的启用教师身份、会话与 RBAC 权限。
     */
    public SysUser lockAndRequireEnabledTeacherForCreateInTx(LoginUser actor,
                                                             HttpRequestMeta meta,
                                                             String requestPath) {
        if (actor == null || actor.getUserId() == null) {
            throw deniedInTx(actor, null, null, "CREATE_COURSE", REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
        }
        SysUser user;
        try {
            user = sysUserMapper.selectByIdForUpdate(actor.getUserId());
            if (!isEligibleEnabledUserForRole(actor, user, CourseMemberRole.TEACHER)) {
                throw deniedInTx(actor, null, null, "CREATE_COURSE", REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            }
            verifyActiveSessionInTx(actor, null, null, "CREATE_COURSE", meta, requestPath);
            verifyPermissionInTx(actor, null, null, "CREATE_COURSE", "course:course:create", meta, requestPath);
        } catch (DataAccessException ex) {
            log.error("[course-access][db error on lockAndRequireEnabledTeacherForCreateInTx err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        return user;
    }

    /**
     * 事务内按标准顺序加锁（{@code sys_user} -> {@code course} -> {@code course_member} -> {@code sys_session}）并复核权限。
     * <p>失败时抛出 {@link CourseAccessDeniedInTxException}，绝不在持有连接时触发 {@code REQUIRES_NEW}。</p>
     */
    public CourseAccessContext lockAndRequireAccessInTx(LoginUser actor,
                                                        Long courseId,
                                                        CourseAccessRequirement requirement,
                                                        HttpRequestMeta meta,
                                                        String requestPath) {
        return lockAndRequireAccessInTx(actor, courseId, requirement, null, meta, requestPath);
    }

    public CourseAccessContext lockAndRequireAccessInTx(LoginUser actor,
                                                        Long courseId,
                                                        CourseAccessRequirement requirement,
                                                        String requiredPermission,
                                                        HttpRequestMeta meta,
                                                        String requestPath) {
        String action = requirement != null ? requirement.action() : "UNKNOWN";
        if (requirement == null || actor == null || actor.getUserId() == null || courseId == null) {
            throw deniedInTx(actor, courseId, null, action, REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
        }
        SysUser user;
        Course course;
        CourseMember member;
        try {
            user = sysUserMapper.selectByIdForUpdate(actor.getUserId());
            if (!isEligibleEnabledUserForRole(actor, user, requirement.requiredRole())) {
                throw deniedInTx(actor, courseId, null, action, REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            }
            course = courseMapper.selectActiveByIdForUpdate(courseId);
            if (course == null) {
                throw deniedInTx(actor, courseId, null, action, REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
            }
            member = courseMemberMapper.selectMemberForUpdate(courseId, actor.getUserId());
            verifyActiveSessionInTx(actor, course.getId(), course.getCourseNo(), action, meta, requestPath);
            if (requiredPermission != null && !requiredPermission.isBlank()) {
                verifyPermissionInTx(actor, course.getId(), course.getCourseNo(), action, requiredPermission, meta, requestPath);
            }
        } catch (DataAccessException ex) {
            log.error("[course-access][db error on lockAndRequireAccessInTx courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        return evaluateAccess(actor, user, course, member, requirement, meta, requestPath, true);
    }

    private void verifyActiveSessionInTx(LoginUser actor,
                                         Long courseId,
                                         String courseNo,
                                         String action,
                                         HttpRequestMeta meta,
                                         String requestPath) {
        Long sessionId = actor.getSessionId();
        if (sessionId == null) {
            throw deniedInTx(actor, courseId, courseNo, action, REASON_SESSION_INVALID, meta, requestPath, null);
        }
        SysSession session = sysSessionMapper.selectByIdForUpdate(sessionId);
        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
        if (session == null
                || !Objects.equals(actor.getUserId(), session.getUserId())
                || session.getRevokedAt() != null
                || session.getExpiresAt() == null
                || !session.getExpiresAt().isAfter(nowUtc)) {
            throw deniedInTx(actor, courseId, courseNo, action, REASON_SESSION_INVALID, meta, requestPath, null);
        }
    }

    private void verifyPermissionInTx(LoginUser actor,
                                      Long courseId,
                                      String courseNo,
                                      String action,
                                      String requiredPermission,
                                      HttpRequestMeta meta,
                                      String requestPath) {
        var granted = sysPermissionMapper.selectPermissionCodesByUserId(actor.getUserId());
        if (granted == null || !granted.contains(requiredPermission)) {
            throw deniedInTx(actor, courseId, courseNo, action, REASON_PERMISSION_REVOKED, meta, requestPath, null);
        }
    }

    /**
     * 校验子资源是否归属于目标课程，防止跨课程 IDOR。
     */
    public void verifyResourceBelongsToCourse(Long expectedCourseId,
                                              Long actualCourseId,
                                              LoginUser actor,
                                              String resourceType,
                                              String action,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        if (expectedCourseId != null && Objects.equals(expectedCourseId, actualCourseId)) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw deniedInTx(actor, expectedCourseId, null, action, REASON_RESOURCE_MISMATCH, meta, requestPath, resourceType);
        }
        recordAccessDenied(actor, expectedCourseId, null, action, REASON_RESOURCE_MISMATCH, meta, requestPath, resourceType);
        throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
    }

    /**
     * 在事务外独立记录 {@code COURSE_ACCESS_DENIED} 审计事件。
     */
    public void recordAccessDenied(CourseAccessDeniedInTxException ex) {
        recordAccessDeniedRaw(
                ex.getActorUserId(),
                ex.getSessionId(),
                ex.getClientType(),
                ex.getIpAddress(),
                ex.getCourseId(),
                ex.getCourseNo(),
                ex.getAction(),
                ex.getReasonCode(),
                ex.getRequestPath(),
                ex.getResourceType()
        );
    }

    public void recordAccessDenied(LoginUser actor,
                                   Long courseId,
                                   String courseNo,
                                   String action,
                                   String reasonCode,
                                   HttpRequestMeta meta,
                                   String requestPath,
                                   String resourceType) {
        recordAccessDeniedRaw(
                actor != null ? actor.getUserId() : null,
                actor != null ? actor.getSessionId() : null,
                actor != null ? actor.getClientType() : null,
                meta != null ? meta.clientIp() : null,
                courseId,
                courseNo,
                action,
                reasonCode,
                requestPath,
                resourceType
        );
    }

    private void recordAccessDeniedRaw(Long actorUserId,
                                       Long sessionId,
                                       String clientType,
                                       String ipAddress,
                                       Long courseId,
                                       String courseNo,
                                       String action,
                                       String reasonCode,
                                       String requestPath,
                                       String resourceType) {
        Map<String, Object> detail = new LinkedHashMap<>();
        if (courseId != null) {
            detail.put("courseId", String.valueOf(courseId));
        }
        if (courseNo != null) {
            detail.put("courseNo", courseNo);
        }
        if (action != null) {
            detail.put("action", action);
        }
        if (reasonCode != null) {
            detail.put("reason", reasonCode);
        }
        if (clientType != null) {
            detail.put("clientType", clientType);
        }
        if (requestPath != null) {
            detail.put("path", requestPath);
        }
        if (resourceType != null) {
            detail.put("resourceType", resourceType);
        }
        auditLogService.recordIndependent(
                AuditEventType.COURSE_ACCESS_DENIED,
                actorUserId,
                null,
                sessionId,
                clientType,
                ipAddress,
                false,
                reasonCode,
                detail
        );
    }

    private CourseAccessContext evaluateAccess(LoginUser actor,
                                               SysUser user,
                                               Course course,
                                               CourseMember member,
                                               CourseAccessRequirement requirement,
                                               HttpRequestMeta meta,
                                               String requestPath,
                                               boolean inTx) {
        String action = requirement.action();
        if (member == null || !CourseMemberStatus.ACTIVE.name().equals(member.getMemberStatus())) {
            throwOrDeny(inTx, actor, course.getId(), course.getCourseNo(), action, REASON_NOT_MEMBER, meta, requestPath);
        }
        if (requirement.requiredRole() != null
                && !requirement.requiredRole().name().equals(member.getMemberRole())) {
            throwOrDeny(inTx, actor, course.getId(), course.getCourseNo(), action, REASON_ROLE_MISMATCH, meta, requestPath);
        }
        boolean owner = Objects.equals(course.getOwnerUserId(), actor.getUserId());
        if (requirement.ownerOnly() && !owner) {
            throwOrDeny(inTx, actor, course.getId(), course.getCourseNo(), action, REASON_OWNER_REQUIRED, meta, requestPath);
        }
        if (requirement.allowedStatuses() != null && !requirement.allowedStatuses().isEmpty()) {
            CourseStatus currentStatus = CourseStatus.fromCode(course.getStatus());
            if (currentStatus == null || !requirement.allowedStatuses().contains(currentStatus)) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
            }
        }
        return new CourseAccessContext(course, member, user, owner);
    }

    private void throwOrDeny(boolean inTx,
                             LoginUser actor,
                             Long courseId,
                             String courseNo,
                             String action,
                             String reasonCode,
                             HttpRequestMeta meta,
                             String requestPath) {
        if (inTx) {
            throw deniedInTx(actor, courseId, courseNo, action, reasonCode, meta, requestPath, null);
        }
        recordAccessDenied(actor, courseId, courseNo, action, reasonCode, meta, requestPath, null);
        throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
    }

    private CourseAccessDeniedInTxException deniedInTx(LoginUser actor,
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
                courseId,
                courseNo,
                action,
                reasonCode,
                requestPath,
                resourceType
        );
    }

    private boolean isEligibleEnabledUserForRole(LoginUser actor, SysUser user, CourseMemberRole requiredRole) {
        if (user == null || Boolean.TRUE.equals(user.getDeleted())) {
            return false;
        }
        if (!UserStatus.ENABLED.getCode().equals(user.getStatus())) {
            return false;
        }
        if (!Objects.equals(actor.getUserType(), user.getUserType())) {
            return false;
        }
        if (requiredRole == CourseMemberRole.TEACHER) {
            return UserType.TEACHER.getCode().equals(user.getUserType())
                    && ClientType.WEB.getCode().equals(actor.getClientType());
        }
        if (requiredRole == CourseMemberRole.STUDENT) {
            return UserType.STUDENT.getCode().equals(user.getUserType())
                    && ClientType.MOBILE.getCode().equals(actor.getClientType());
        }
        return false;
    }
}
