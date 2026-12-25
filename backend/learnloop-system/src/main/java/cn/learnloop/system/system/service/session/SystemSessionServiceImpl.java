package cn.learnloop.system.system.service.session;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.SystemErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.SessionPageFilter;
import cn.learnloop.system.system.domain.bo.SessionPageQueryBO;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.vo.SystemSessionQueryRow;
import cn.learnloop.system.system.domain.vo.SystemSessionVO;
import cn.learnloop.system.system.domain.vo.UserRoleCodeRow;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import cn.learnloop.system.system.service.user.ManagementScope;
import cn.learnloop.system.system.service.user.ManagementScopeGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 管理员在线会话查询与强制下线服务实现。
 * <p>复用 #49 的 {@link SessionDisplaySanitizer} 与 {@link UserSessionRevocationService}，叠加 {@link ManagementScopeGuard}。</p>
 * <p>越权审计均在事务外执行，避免小容量连接池下嵌套 {@code REQUIRES_NEW} 死锁；锁序统一 {@code sys_user -> sys_session -> sys_session_token}。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemSessionServiceImpl implements ISystemSessionService {

    private static final String REASON_FORCE_LOGOUT = "ADMIN_FORCE_LOGOUT";
    private static final String REASON_FORCE_LOGOUT_ALL = "ADMIN_FORCE_LOGOUT_ALL";

    private final SysSessionMapper sysSessionMapper;
    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final ManagementScopeGuard managementScopeGuard;
    private final UserSessionRevocationService userSessionRevocationService;
    private final PlatformTransactionManager transactionManager;

    @Override
    public PageResult<SystemSessionVO> pageSessions(LoginUser actor,
                                                    SessionPageQueryBO query,
                                                    HttpRequestMeta meta,
                                                    String requestPath) {
        ManagementScope scope = managementScopeGuard.requireAnyScope(actor, meta, requestPath);
        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        SessionPageFilter filter = buildFilter(query);
        try {
            long total = sysSessionMapper.countManagedActiveSessions(filter, scope.name());
            if (total == 0L) {
                return PageResult.empty();
            }
            int pageNo = query.getPageNo();
            int pageSize = query.getPageSize();
            long offset = (long) (pageNo - 1) * pageSize;

            List<SystemSessionQueryRow> rows = sysSessionMapper.selectManagedActiveSessionPage(
                    filter, scope.name(), offset, pageSize);
            if (rows == null || rows.isEmpty()) {
                return PageResult.empty(total);
            }

            List<Long> userIds = rows.stream().map(SystemSessionQueryRow::getUserId).distinct().toList();
            Map<Long, List<String>> roleMap = loadRolesByUserIds(userIds);
            Long currentSessionId = actor != null ? actor.getSessionId() : null;

            List<SystemSessionVO> list = new ArrayList<>(rows.size());
            for (SystemSessionQueryRow row : rows) {
                list.add(toSystemSessionVO(row, roleMap.getOrDefault(row.getUserId(), List.of()), currentSessionId));
            }
            return new PageResult<>(list, total);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.warn("[session][postgres unavailable during pageSessions err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public void revokeSessionByAdmin(LoginUser actor,
                                     Long targetSessionId,
                                     HttpRequestMeta meta,
                                     String requestPath) {
        managementScopeGuard.requireAnyScope(actor, meta, requestPath);
        if (targetSessionId == null || targetSessionId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "会话 ID 不合法");
        }
        String clientIp = meta == null ? null : AuditLogService.sanitizeIp(meta.clientIp());
        try {
            SysSession preSession = sysSessionMapper.selectById(targetSessionId);
            if (preSession == null) {
                throw new ServiceException(GlobalErrorCodeConstants.NOT_FOUND, "会话不存在");
            }
            SysUser targetUser = sysUserMapper.selectById(preSession.getUserId());
            if (targetUser == null || Boolean.TRUE.equals(targetUser.getDeleted())) {
                throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
            }
            List<String> targetRoles = safeRoles(sysRoleMapper.selectRoleCodesByUserId(targetUser.getId()));
            // 先校验管理范围（即使目标会话已撤销/过期，兼管教师操作管理员仍返 403 并记越权审计），再做自保护判断
            managementScopeGuard.assertCanManageTarget(
                    actor, targetUser.getId(), targetUser.getUserType(), targetRoles, meta, requestPath);

            if (targetUser.getId().equals(actor.getUserId())) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请前往个人中心管理本人登录设备");
            }

            Long targetUserId = targetUser.getId();
            TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
            txTemplate.executeWithoutResult(status -> {
                SysUser lockedUser = sysUserMapper.selectByIdForUpdate(targetUserId);
                if (lockedUser == null || Boolean.TRUE.equals(lockedUser.getDeleted())) {
                    throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
                }
                List<String> lockedRoles = safeRoles(sysRoleMapper.selectRoleCodesByUserId(targetUserId));
                if (!managementScopeGuard.canManageTarget(actor, lockedUser.getUserType(), lockedRoles)) {
                    throw new ScopeDeniedUnderLockException(targetUserId, lockedUser.getUserType());
                }
                SysSession lockedSession = sysSessionMapper.selectByIdForUpdate(targetSessionId);
                LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
                if (lockedSession == null
                        || lockedSession.getRevokedAt() != null
                        || !lockedSession.getExpiresAt().isAfter(nowUtc)) {
                    return;
                }
                userSessionRevocationService.revokeSessionInCurrentTx(
                        lockedSession, actor.getUserId(), REASON_FORCE_LOGOUT, AuditEventType.SESSION_REVOKED, clientIp);
            });
        } catch (ScopeDeniedUnderLockException ex) {
            throw managementScopeGuard.scopeDenied(actor, ex.targetUserId, meta, requestPath, ex.targetUserType);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.warn("[session][postgres unavailable during revokeSessionByAdmin err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public void revokeUserSessionsByAdmin(LoginUser actor,
                                          Long targetUserId,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        managementScopeGuard.requireAnyScope(actor, meta, requestPath);
        if (targetUserId == null || targetUserId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "用户 ID 不合法");
        }
        String clientIp = meta == null ? null : AuditLogService.sanitizeIp(meta.clientIp());
        try {
            SysUser targetUser = sysUserMapper.selectById(targetUserId);
            if (targetUser == null || Boolean.TRUE.equals(targetUser.getDeleted())) {
                throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
            }
            List<String> targetRoles = safeRoles(sysRoleMapper.selectRoleCodesByUserId(targetUserId));
            managementScopeGuard.assertCanManageTarget(
                    actor, targetUserId, targetUser.getUserType(), targetRoles, meta, requestPath);

            if (targetUserId.equals(actor.getUserId())) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请前往个人中心退出本人全部设备");
            }

            TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
            txTemplate.executeWithoutResult(status -> {
                SysUser lockedUser = sysUserMapper.selectByIdForUpdate(targetUserId);
                if (lockedUser == null || Boolean.TRUE.equals(lockedUser.getDeleted())) {
                    throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
                }
                List<String> lockedRoles = safeRoles(sysRoleMapper.selectRoleCodesByUserId(targetUserId));
                if (!managementScopeGuard.canManageTarget(actor, lockedUser.getUserType(), lockedRoles)) {
                    throw new ScopeDeniedUnderLockException(targetUserId, lockedUser.getUserType());
                }
                userSessionRevocationService.revokeAllUserSessionsInCurrentTx(
                        targetUserId, actor.getUserId(), REASON_FORCE_LOGOUT_ALL, clientIp);
            });
        } catch (ScopeDeniedUnderLockException ex) {
            throw managementScopeGuard.scopeDenied(actor, ex.targetUserId, meta, requestPath, ex.targetUserType);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.warn("[session][postgres unavailable during revokeUserSessionsByAdmin err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private SessionPageFilter buildFilter(SessionPageQueryBO query) {
        Long userId = query.getUserId();
        if (userId != null && userId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "用户 ID 不合法");
        }
        String keywordPattern = toContainsLikePattern(query.getKeyword());
        String clientType = validateClientType(query.getClientType());
        LocalDateTime loginFromUtc = parseUtcDateTime(query.getLoginFrom());
        LocalDateTime loginToUtc = parseUtcDateTime(query.getLoginTo());
        if (loginFromUtc != null && loginToUtc != null && loginFromUtc.isAfter(loginToUtc)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "登录开始时间不能晚于结束时间");
        }
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        return new SessionPageFilter(userId, keywordPattern, clientType, loginFromUtc, loginToUtc, nowUtc);
    }

    private static String validateClientType(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        if (ClientType.WEB.getCode().equals(trimmed) || ClientType.MOBILE.getCode().equals(trimmed)) {
            return trimmed;
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "不支持的终端类型");
    }

    private static LocalDateTime parseUtcDateTime(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(trimmed)
                    .withOffsetSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime()
                    .truncatedTo(ChronoUnit.MICROS);
        } catch (DateTimeParseException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "登录时间筛选格式不正确，须为 ISO-8601 UTC 时间");
        }
    }

    private Map<Long, List<String>> loadRolesByUserIds(List<Long> userIds) {
        Map<Long, List<String>> roleMap = new HashMap<>();
        List<UserRoleCodeRow> roleRows = sysRoleMapper.selectRoleCodesByUserIds(userIds);
        if (roleRows == null) {
            return roleMap;
        }
        for (UserRoleCodeRow row : roleRows) {
            roleMap.computeIfAbsent(row.getUserId(), ignored -> new ArrayList<>()).add(row.getRoleCode());
        }
        return roleMap;
    }

    private static SystemSessionVO toSystemSessionVO(SystemSessionQueryRow row,
                                                     List<String> roles,
                                                     Long currentSessionId) {
        return SystemSessionVO.builder()
                .id(String.valueOf(row.getId()))
                .userId(String.valueOf(row.getUserId()))
                .username(row.getUsername())
                .realName(row.getRealName())
                .userType(row.getUserType())
                .roles(roles)
                .clientType(row.getClientType())
                .deviceInfo(SessionDisplaySanitizer.summarizeDevice(row.getDeviceInfo(), row.getUserAgent()))
                .maskedIp(SessionDisplaySanitizer.maskIp(row.getLoginIp()))
                .loginAt(UtcTimeUtils.formatUtc(row.getLoginAt()))
                .lastActiveAt(UtcTimeUtils.formatUtc(row.getLastActiveAt()))
                .expiresAt(UtcTimeUtils.formatUtc(row.getExpiresAt()))
                .current(Objects.equals(row.getId(), currentSessionId))
                .build();
    }

    private static List<String> safeRoles(List<String> roles) {
        return roles == null ? List.of() : roles;
    }

    private static String toContainsLikePattern(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String escaped = trimmed
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static final class ScopeDeniedUnderLockException extends RuntimeException {
        private final Long targetUserId;
        private final String targetUserType;

        private ScopeDeniedUnderLockException(Long targetUserId, String targetUserType) {
            this.targetUserId = targetUserId;
            this.targetUserType = targetUserType;
        }
    }
}
