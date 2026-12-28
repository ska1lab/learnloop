package cn.learnloop.system.ai.indexing.service;

import cn.learnloop.system.ai.indexing.config.IndexingProperties;
import cn.learnloop.system.ai.indexing.domain.entity.IndexJob;
import cn.learnloop.system.ai.indexing.mapper.IndexJobMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 索引任务认领与过期租约回收：短事务 + PostgreSQL 事务级咨询锁串行化认领，
 * 条件更新保证全局并发、课程互斥与版本一致。
 */
@Service
@RequiredArgsConstructor
public class IndexJobClaimService {

    private static final int RECLAIM_BATCH = 50;
    private static final int CANDIDATE_BATCH = 100;

    public record ClaimedJob(IndexJob job, String leaseToken) {
    }

    private final IndexJobMapper jobMapper;
    private final IndexStateMapper stateMapper;
    private final IndexingProperties properties;
    private final Clock clock;
    private final PlatformTransactionManager transactionManager;

    /**
     * 回收已过期的 RUNNING 租约：重置为 PENDING 并清空令牌，使旧执行者后续条件更新全部失效。
     */
    public int reclaimExpired() {
        int reclaimed = 0;
        for (int guard = 0; guard < 50; guard++) {
            LocalDateTime now = nowUtc();
            List<IndexJob> expired = jobMapper.selectExpiredRunning(now, RECLAIM_BATCH);
            if (expired == null || expired.isEmpty()) {
                break;
            }
            int batchReclaimed = 0;
            for (IndexJob job : expired) {
                if (job != null && job.getId() != null) {
                    int updated = jobMapper.reclaimExpiredLease(job.getId(), now, "index-reclaimer");
                    if (updated == 1 && job.getVersionId() != null) {
                        stateMapper.markVersionPending(job.getVersionId(), "index-reclaimer", now);
                    }
                    batchReclaimed += updated;
                }
            }
            reclaimed += batchReclaimed;
            if (expired.size() < RECLAIM_BATCH) {
                break;
            }
        }
        return reclaimed;
    }

    /**
     * 在并发上限内认领到期任务（PENDING / BLOCKED / RETRY_WAIT）；全局与同课程并发均由数据库状态复核。
     */
    public List<ClaimedJob> claimAvailable(String leaseOwner, int maxToClaim) {
        if (maxToClaim <= 0 || leaseOwner == null || leaseOwner.isBlank()) {
            return List.of();
        }
        List<ClaimedJob> claimed = new ArrayList<>();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        for (int i = 0; i < maxToClaim; i++) {
            ClaimedJob one = tx.execute(status -> claimOne(leaseOwner));
            if (one == null) {
                break;
            }
            claimed.add(one);
        }
        return claimed;
    }

    private ClaimedJob claimOne(String leaseOwner) {
        jobMapper.acquireClaimLock();
        LocalDateTime now = nowUtc();
        long runningGlobal = jobMapper.countRunningGlobal();
        if (runningGlobal >= properties.getGlobalConcurrency()) {
            return null;
        }
        List<IndexJob> candidates = jobMapper.selectClaimCandidates(now, CANDIDATE_BATCH);
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        for (IndexJob candidate : candidates) {
            if (candidate == null || candidate.getId() == null || candidate.getVersion() == null) {
                continue;
            }
            long runningCourse = jobMapper.countRunningByCourse(candidate.getCourseId());
            if (runningCourse >= properties.getPerCourseConcurrency()) {
                continue;
            }
            String leaseToken = UUID.randomUUID().toString();
            LocalDateTime leaseExpiresAt = now.plus(properties.getLease());
            int updated = jobMapper.claimJob(candidate.getId(), candidate.getVersion(), leaseOwner,
                    leaseToken, now, leaseExpiresAt);
            if (updated == 1) {
                if (candidate.getVersionId() != null) {
                    stateMapper.markVersionIndexing(candidate.getVersionId(), leaseOwner, now);
                }
                candidate.setStatus("RUNNING");
                candidate.setLeaseOwner(leaseOwner);
                candidate.setLeaseToken(leaseToken);
                candidate.setLeaseExpiresAt(leaseExpiresAt);
                return new ClaimedJob(candidate, leaseToken);
            }
        }
        return null;
    }

    /**
     * 续租当前令牌；令牌失效、任务被取消或租约已过期时返回 false。
     */
    public boolean renewLease(Long jobId, String leaseToken) {
        LocalDateTime now = nowUtc();
        return jobMapper.renewLease(jobId, leaseToken, now, now.plus(properties.getLease())) == 1;
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
