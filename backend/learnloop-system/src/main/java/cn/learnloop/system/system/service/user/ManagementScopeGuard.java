package cn.learnloop.system.system.service.user;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.RoleCode;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 管理范围校验与越权审计组件（fail-closed）。
 * <p>区分独立管理员（全平台账号）与兼任管理员的教师（仅限未担任管理员角色的普通师生）。</p>
 */
@Component
@RequiredArgsConstructor
public class ManagementScopeGuard {

    private static final String REASON_SCOPE_DENIED = "TARGET_OUT_OF_MANAGEMENT_SCOPE";

    private final AuditLogService auditLogService;

    public ManagementScope resolveScope(LoginUser actor) {
        if (actor == null || actor.getUserId() == null) {
            return ManagementScope.NONE;
        }
        Set<String> roles = actor.getRoles();
        if (roles == null || !roles.contains(RoleCode.ADMIN.getCode())) {
            return ManagementScope.NONE;
        }
        if (UserType.ADMIN.getCode().equals(actor.getUserType())) {
            return ManagementScope.ALL;
        }
        if (UserType.TEACHER.getCode().equals(actor.getUserType())) {
            return ManagementScope.NON_ADMIN_USERS;
        }
        return ManagementScope.NONE;
    }

    public boolean canManageTarget(LoginUser actor, String targetUserType, Collection<String> targetRoles) {
        ManagementScope scope = resolveScope(actor);
        if (scope == ManagementScope.ALL) {
            return true;
        }
        if (scope == ManagementScope.NON_ADMIN_USERS) {
            boolean isStudentOrTeacher = UserType.STUDENT.getCode().equals(targetUserType)
                    || UserType.TEACHER.getCode().equals(targetUserType);
            return isStudentOrTeacher && targetRoles != null && !targetRoles.contains(RoleCode.ADMIN.getCode());
        }
        return false;
    }

    public void assertCanManageTarget(LoginUser actor,
                                      Long targetUserId,
                                      String targetUserType,
                                      Collection<String> targetRoles,
                                      HttpRequestMeta meta,
                                      String requestPath) {
        if (canManageTarget(actor, targetUserType, targetRoles)) {
            return;
        }
        throwScopeDenied(actor, targetUserId, meta, requestPath);
    }

    public ManagementScope requireAnyScope(LoginUser actor, HttpRequestMeta meta, String requestPath) {
        ManagementScope scope = resolveScope(actor);
        if (scope == ManagementScope.NONE) {
            throwScopeDenied(actor, null, meta, requestPath);
        }
        return scope;
    }

    /**
     * 仅允许独立管理员（{@link ManagementScope#ALL}）执行的操作（如查询可分配角色、授予/撤销教师管理员角色）。
     * <p>兼任管理员的教师虽持有 {@code system:user:assign-role}，仍在此显式拒绝并记录 {@code MANAGEMENT_SCOPE_DENIED}。</p>
     */
    public void requireIndependentAdminScope(LoginUser actor,
                                             Long targetUserId,
                                             HttpRequestMeta meta,
                                             String requestPath) {
        if (resolveScope(actor) == ManagementScope.ALL) {
            return;
        }
        throwScopeDenied(actor, targetUserId, meta, requestPath);
    }

    /**
     * 校验操作者是否允许创建指定业务身份的账号。
     * <p>仅独立管理员（{@link ManagementScope#ALL}）可创建独立管理员账号；
     * 兼任管理员的教师（{@link ManagementScope#NON_ADMIN_USERS}）仅可创建学生和普通教师。</p>
     */
    public void assertCanCreateUserType(ManagementScope scope,
                                        LoginUser actor,
                                        UserType targetUserType,
                                        HttpRequestMeta meta,
                                        String requestPath) {
        if (scope == ManagementScope.ALL) {
            return;
        }
        if (scope == ManagementScope.NON_ADMIN_USERS
                && (targetUserType == UserType.STUDENT || targetUserType == UserType.TEACHER)) {
            return;
        }
        throw scopeDenied(actor, null, meta, requestPath, targetUserType != null ? targetUserType.getCode() : null);
    }

    private void throwScopeDenied(LoginUser actor,
                                  Long targetUserId,
                                  HttpRequestMeta meta,
                                  String requestPath) {
        throw scopeDenied(actor, targetUserId, meta, requestPath, null);
    }

    public ServiceException scopeDenied(LoginUser actor, Long targetUserId, HttpRequestMeta meta,
                                        String requestPath, String targetUserType) {
        Long actorUserId = actor != null ? actor.getUserId() : null;
        Long sessionId = actor != null ? actor.getSessionId() : null;
        String clientType = actor != null ? actor.getClientType() : null;
        String ipAddress = meta != null ? AuditLogService.sanitizeIp(meta.clientIp()) : null;

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("path", requestPath == null ? "" : requestPath);
        detail.put("reason", REASON_SCOPE_DENIED);
        if (clientType != null) {
            detail.put("clientType", clientType);
        }
        if (targetUserType != null) {
            detail.put("userType", targetUserType);
        }

        auditLogService.recordIndependent(
                AuditEventType.MANAGEMENT_SCOPE_DENIED,
                actorUserId,
                targetUserId,
                sessionId,
                clientType,
                ipAddress,
                false,
                REASON_SCOPE_DENIED,
                detail
        );
        return new ServiceException(GlobalErrorCodeConstants.FORBIDDEN, "目标账号超出当前管理范围");
    }
}
