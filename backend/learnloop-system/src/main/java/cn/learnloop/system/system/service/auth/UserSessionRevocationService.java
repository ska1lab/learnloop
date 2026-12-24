package cn.learnloop.system.system.service.auth;

import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysSessionToken;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysSessionTokenMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 统一服务端会话撤销服务（PostgreSQL 持久化 + outbox 同事务写入 + 事务提交后驱逐 Redis 缓存与尽力补写）。
 * <p>供认证退出、并发会话淘汰、主动改密及后续禁用/重置/角色变更等场景复用。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserSessionRevocationService {

    private final SysSessionMapper sessionMapper;
    private final SysSessionTokenMapper sessionTokenMapper;
    private final OpaqueTokenService tokenService;
    private final SessionCacheService sessionCacheService;
    private final AuditLogService auditLogService;

    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void revokeSessionInCurrentTx(SysSession session,
                                         Long actorUserId,
                                         String reason,
                                         AuditEventType eventType,
                                         String clientIp) {
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        int updated = sessionMapper.revokeIfActive(session.getId(), nowUtc, reason);
        SysSessionToken activeToken = sessionTokenMapper.selectActiveBySessionId(session.getId());
        String activeHashHex = activeToken != null ? tokenService.toHex(activeToken.getAccessTokenHash()) : null;

        if (updated > 0) {
            auditLogService.enqueueOutboxInCurrentTx(
                    eventType,
                    actorUserId,
                    session.getUserId(),
                    session.getId(),
                    session.getClientType(),
                    clientIp,
                    true,
                    reason,
                    Map.of("reason", reason, "clientType", session.getClientType())
            );
            afterCommit(() -> {
                if (activeHashHex != null) {
                    sessionCacheService.evict(activeHashHex);
                }
                try {
                    auditLogService.flushOutboxBatch(20);
                } catch (Exception ex) {
                    log.warn("[audit][afterCommit outbox flush failed sessionId={} err={}]",
                            session.getId(), ex.getClass().getSimpleName());
                }
            });
        } else if (activeHashHex != null) {
            afterCommit(() -> sessionCacheService.evict(activeHashHex));
        }
    }

    /**
     * 在当前事务内锁定并撤销指定用户的全部未撤销会话（调用方应先锁定 {@code sys_user} 行防止并发新登录逃逸）。
     */
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public int revokeAllUserSessionsInCurrentTx(Long userId,
                                                Long actorUserId,
                                                String reason,
                                                String clientIp) {
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        List<SysSession> activeSessions = sessionMapper.selectAllActiveByUserIdForUpdate(userId, nowUtc);
        if (activeSessions == null || activeSessions.isEmpty()) {
            return 0;
        }
        List<String> hashesToEvict = new ArrayList<>(activeSessions.size());
        int revokedCount = 0;

        for (SysSession session : activeSessions) {
            int updated = sessionMapper.revokeIfActive(session.getId(), nowUtc, reason);
            SysSessionToken activeToken = sessionTokenMapper.selectActiveBySessionId(session.getId());
            if (activeToken != null && activeToken.getAccessTokenHash() != null) {
                hashesToEvict.add(tokenService.toHex(activeToken.getAccessTokenHash()));
            }
            if (updated > 0) {
                revokedCount++;
                auditLogService.enqueueOutboxInCurrentTx(
                        AuditEventType.SESSION_REVOKED,
                        actorUserId,
                        userId,
                        session.getId(),
                        session.getClientType(),
                        clientIp,
                        true,
                        reason,
                        Map.of("reason", reason, "clientType", session.getClientType())
                );
            }
        }

        int finalRevokedCount = revokedCount;
        afterCommit(() -> {
            for (String hashHex : hashesToEvict) {
                sessionCacheService.evict(hashHex);
            }
            if (finalRevokedCount > 0) {
                try {
                    auditLogService.flushOutboxBatch(Math.max(20, finalRevokedCount + 5));
                } catch (Exception ex) {
                    log.warn("[audit][afterCommit outbox flush failed userId={} err={}]",
                            userId, ex.getClass().getSimpleName());
                }
            }
        });
        return revokedCount;
    }

    private static void afterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }
}
