package cn.learnloop.system.ai.qa.service;

import cn.learnloop.system.ai.qa.config.QaProperties;
import cn.learnloop.system.ai.qa.domain.entity.RagQaTurn;
import cn.learnloop.system.ai.qa.mapper.QaTurnMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 问答轮次认领、超时回收与重启恢复：短事务 + 咨询锁保证全局并发上限，
 * 已发出生成调用的重启轮次标记失败且不自动重发。
 */
@Service
@RequiredArgsConstructor
public class QaTurnClaimService {

    private static final int CANDIDATE_BATCH = 100;
    private static final Duration LEASE_TTL = Duration.ofSeconds(30);

    private final QaTurnMapper turnMapper;
    private final QaProperties properties;
    private final Clock clock;
    private final PlatformTransactionManager transactionManager;

    public int expireOverdue() {
        LocalDateTime now = nowUtc();
        return turnMapper.expireOverdue("qa-worker", now);
    }

    public void recoverAfterRestart() {
        recoverExpiredLeases();
    }

    public void recoverExpiredLeases() {
        LocalDateTime now = nowUtc();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            turnMapper.expireOverdue("qa-recovery", now);
            turnMapper.recoverGenerating("qa-recovery", now);
            turnMapper.recoverRetrieving("qa-recovery", now);
        });
    }

    public void releaseClaim(Long turnId, String workerOwner) {
        if (turnId == null || workerOwner == null || workerOwner.isBlank()) {
            return;
        }
        try {
            turnMapper.releaseClaim(turnId, workerOwner, workerOwner, nowUtc());
        } catch (RuntimeException ignored) {
            // best effort release; overdue recovery will reclaim if database recovers
        }
    }

    public int renewLeases(String workerOwner) {
        if (workerOwner == null || workerOwner.isBlank()) {
            return 0;
        }
        LocalDateTime now = nowUtc();
        return turnMapper.renewLeases(workerOwner, now.plus(LEASE_TTL), workerOwner, now);
    }

    public List<RagQaTurn> claimAvailable(String workerOwner, int maxToClaim) {
        if (maxToClaim <= 0 || workerOwner == null || workerOwner.isBlank()) {
            return List.of();
        }
        List<RagQaTurn> claimed = new ArrayList<>();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            for (int i = 0; i < maxToClaim; i++) {
                RagQaTurn one = tx.execute(status -> claimOne(workerOwner));
                if (one == null) {
                    break;
                }
                claimed.add(one);
            }
            return claimed;
        } catch (RuntimeException ex) {
            for (RagQaTurn turn : claimed) {
                releaseClaim(turn.getId(), workerOwner);
            }
            throw ex;
        }
    }

    private RagQaTurn claimOne(String workerOwner) {
        turnMapper.acquireClaimLock();
        LocalDateTime now = nowUtc();
        long running = turnMapper.countRunningGlobal();
        if (running >= properties.getGlobalConcurrency()) {
            return null;
        }
        List<RagQaTurn> candidates = turnMapper.selectPendingClaimable(now, CANDIDATE_BATCH);
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        for (RagQaTurn candidate : candidates) {
            if (candidate == null || candidate.getId() == null) {
                continue;
            }
            LocalDateTime leaseExpiresAt = now.plus(LEASE_TTL);
            if (candidate.getDeadlineAt() != null && leaseExpiresAt.isAfter(candidate.getDeadlineAt())) {
                leaseExpiresAt = candidate.getDeadlineAt();
            }
            int updated = turnMapper.claimTurn(candidate.getId(), workerOwner, leaseExpiresAt, workerOwner, now);
            if (updated == 1) {
                candidate.setExecutionStatus("RETRIEVING");
                candidate.setWorkerInstance(workerOwner);
                candidate.setLeaseExpiresAt(leaseExpiresAt);
                if (candidate.getStartedAt() == null) {
                    candidate.setStartedAt(now);
                }
                return candidate;
            }
        }
        return null;
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
