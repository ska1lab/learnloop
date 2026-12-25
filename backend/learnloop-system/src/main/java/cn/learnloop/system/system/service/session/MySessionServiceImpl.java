package cn.learnloop.system.system.service.session;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.vo.MySessionVO;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 个人登录设备查询与指定会话撤销服务实现。
 * <p>越权拒绝审计在事务外执行，避免小容量连接池下嵌套 {@code REQUIRES_NEW} 死锁。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MySessionServiceImpl implements IMySessionService {

    private static final String REASON_OWNER_MISMATCH = "SESSION_OWNER_MISMATCH";
    private static final String REASON_USER_REVOKE = "USER_REVOKE_SESSION";
    private static final String REASON_LOGOUT = "LOGOUT";

    private final SysUserMapper sysUserMapper;
    private final SysSessionMapper sysSessionMapper;
    private final UserSessionRevocationService userSessionRevocationService;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;

    @Override
    public List<MySessionVO> listMySessions(LoginUser actor) {
        Long userId = requireUserId(actor);
        try {
            SysUser user = sysUserMapper.selectById(userId);
            if (user == null || Boolean.TRUE.equals(user.getDeleted()) || !UserStatus.ENABLED.getCode().equals(user.getStatus())) {
                throw new ServiceException(AuthErrorCodeConstants.SESSION_REVOKED);
            }
            LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
            List<SysSession> sessions = sysSessionMapper.selectActiveByUserIdNewestFirst(userId, nowUtc);
            if (sessions == null || sessions.isEmpty()) {
                return List.of();
            }
            Long currentSessionId = actor.getSessionId();
            List<MySessionVO> result = new ArrayList<>(sessions.size());
            for (SysSession session : sessions) {
                result.add(toMySessionVO(session, currentSessionId));
            }
            return result;
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.warn("[session][postgres unavailable during listMySessions err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public boolean revokeMySession(LoginUser actor,
                                   Long targetSessionId,
                                   HttpRequestMeta meta,
                                   String requestPath) {
        Long userId = requireUserId(actor);
        if (targetSessionId == null || targetSessionId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "会话 ID 不合法");
        }
        String clientIp = meta == null ? null : AuditLogService.sanitizeIp(meta.clientIp());

        try {
            // 事务外预检归属，确保拒绝审计绝不在持有外层连接时开启嵌套 REQUIRES_NEW 事务
            SysSession preCheck = sysSessionMapper.selectById(targetSessionId);
            if (preCheck == null || !userId.equals(preCheck.getUserId())) {
                throw ownerMismatchDenied(actor, targetSessionId, preCheck != null ? preCheck.getUserId() : null, clientIp, requestPath);
            }

            TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
            Boolean revokedCurrent = txTemplate.execute(status -> {
                SysSession locked = sysSessionMapper.selectByIdForUpdate(targetSessionId);
                if (locked == null || !userId.equals(locked.getUserId())) {
                    throw new OwnerMismatchUnderLockException(locked != null ? locked.getUserId() : null);
                }
                boolean isCurrent = Objects.equals(locked.getId(), actor.getSessionId());
                LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
                if (locked.getRevokedAt() != null || !locked.getExpiresAt().isAfter(nowUtc)) {
                    return isCurrent;
                }
                String reason = isCurrent ? REASON_LOGOUT : REASON_USER_REVOKE;
                AuditEventType eventType = isCurrent ? AuditEventType.LOGOUT : AuditEventType.SESSION_REVOKED;
                userSessionRevocationService.revokeSessionInCurrentTx(locked, userId, reason, eventType, clientIp);
                return isCurrent;
            });
            return Boolean.TRUE.equals(revokedCurrent);
        } catch (OwnerMismatchUnderLockException ex) {
            throw ownerMismatchDenied(actor, targetSessionId, ex.ownerUserId, clientIp, requestPath);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.warn("[session][postgres unavailable during revokeMySession err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private ServiceException ownerMismatchDenied(LoginUser actor,
                                                 Long targetSessionId,
                                                 Long targetOwnerUserId,
                                                 String clientIp,
                                                 String requestPath) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("path", requestPath == null ? "" : requestPath);
        detail.put("reason", REASON_OWNER_MISMATCH);
        detail.put("revokedSessionId", String.valueOf(targetSessionId));
        if (actor.getClientType() != null) {
            detail.put("clientType", actor.getClientType());
        }
        auditLogService.recordIndependent(
                AuditEventType.ACCESS_DENIED,
                actor.getUserId(),
                targetOwnerUserId,
                actor.getSessionId(),
                actor.getClientType(),
                clientIp,
                false,
                REASON_OWNER_MISMATCH,
                detail
        );
        return new ServiceException(GlobalErrorCodeConstants.FORBIDDEN, "无权操作该登录会话");
    }

    private static MySessionVO toMySessionVO(SysSession session, Long currentSessionId) {
        return MySessionVO.builder()
                .id(String.valueOf(session.getId()))
                .clientType(session.getClientType())
                .deviceInfo(SessionDisplaySanitizer.summarizeDevice(session.getDeviceInfo(), session.getUserAgent()))
                .maskedIp(SessionDisplaySanitizer.maskIp(session.getLoginIp()))
                .loginAt(UtcTimeUtils.formatUtc(session.getLoginAt()))
                .lastActiveAt(UtcTimeUtils.formatUtc(session.getLastActiveAt()))
                .expiresAt(UtcTimeUtils.formatUtc(session.getExpiresAt()))
                .current(Objects.equals(session.getId(), currentSessionId))
                .build();
    }

    private static Long requireUserId(LoginUser actor) {
        if (actor == null || actor.getUserId() == null) {
            throw new ServiceException(GlobalErrorCodeConstants.UNAUTHORIZED);
        }
        return actor.getUserId();
    }

    private static final class OwnerMismatchUnderLockException extends RuntimeException {
        private final Long ownerUserId;

        private OwnerMismatchUnderLockException(Long ownerUserId) {
            this.ownerUserId = ownerUserId;
        }
    }
}
