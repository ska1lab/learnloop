package cn.learnloop.system.ai.indexing.service;

import cn.learnloop.system.ai.indexing.config.IndexingProperties;
import cn.learnloop.system.ai.indexing.service.IndexJobClaimService.ClaimedJob;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 索引执行调度器：定时回收过期租约、按并发上限认领任务并提交到有界守护工作池，
 * 每个运行中任务拥有独立续租心跳；关闭后可通过 {@link IndexingProperties#isEnabled()} 或配置彻底停用。
 */
@Slf4j
@Component
@EnableScheduling
@ConditionalOnProperty(prefix = "learnloop.indexing", name = "enabled", havingValue = "true", matchIfMissing = true)
public class IndexJobWorker {

    private final IndexJobClaimService claimService;
    private final IndexJobRunner runner;
    private final IndexCourseStateService courseStateService;
    private final IndexingProperties properties;
    private final String leaseOwner;
    private final ThreadPoolExecutor executor;
    private final ScheduledExecutorService heartbeatExecutor;
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger threadSequence = new AtomicInteger();
    private final AtomicReference<Boolean> ticking = new AtomicReference<>(false);

    public IndexJobWorker(IndexJobClaimService claimService,
                          IndexJobRunner runner,
                          IndexCourseStateService courseStateService,
                          IndexingProperties properties) {
        this.claimService = claimService;
        this.runner = runner;
        this.courseStateService = courseStateService;
        this.properties = properties;
        this.leaseOwner = "index-worker-" + UUID.randomUUID().toString().substring(0, 8);
        int poolSize = Math.max(1, properties.getWorkerPool());
        ThreadFactory workerFactory = runnable -> {
            Thread thread = new Thread(runnable, "index-worker-" + threadSequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        this.executor = new ThreadPoolExecutor(poolSize, poolSize, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(poolSize), workerFactory, new ThreadPoolExecutor.AbortPolicy());
        this.heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "index-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Scheduled(fixedDelayString = "#{@indexingProperties.pollInterval.toMillis()}")
    public void tick() {
        if (!properties.isEnabled()) {
            return;
        }
        if (!ticking.compareAndSet(false, true)) {
            return;
        }
        try {
            claimService.reclaimExpired();
            courseStateService.reconcileCourseStates();
            int free = properties.getWorkerPool() - inFlight.get();
            if (free <= 0) {
                return;
            }
            List<ClaimedJob> claimed = claimService.claimAvailable(leaseOwner, free);
            for (ClaimedJob job : claimed) {
                submit(job);
            }
        } catch (RuntimeException ex) {
            log.warn("[indexing][worker tick failed err={}]", ex.getClass().getSimpleName());
        } finally {
            ticking.set(false);
        }
    }

    private void submit(ClaimedJob claimed) {
        inFlight.incrementAndGet();
        try {
            executor.execute(() -> runClaimed(claimed));
        } catch (RejectedExecutionException ex) {
            inFlight.decrementAndGet();
            log.warn("[indexing][worker pool rejected jobId={}]", claimed.job().getId());
        }
    }

    private void runClaimed(ClaimedJob claimed) {
        Long jobId = claimed.job().getId();
        String token = claimed.leaseToken();
        long renewMillis = Math.max(100L, properties.getRenew().toMillis());
        AtomicReference<ScheduledFuture<?>> heartbeatRef = new AtomicReference<>();
        ScheduledFuture<?> heartbeat = heartbeatExecutor.scheduleAtFixedRate(() -> {
            try {
                if (!claimService.renewLease(jobId, token)) {
                    ScheduledFuture<?> self = heartbeatRef.get();
                    if (self != null) {
                        self.cancel(false);
                    }
                }
            } catch (RuntimeException ex) {
                log.warn("[indexing][lease renew failed jobId={} err={}]", jobId, ex.getClass().getSimpleName());
            }
        }, renewMillis, renewMillis, TimeUnit.MILLISECONDS);
        heartbeatRef.set(heartbeat);
        try {
            runner.run(claimed.job(), token);
        } catch (RuntimeException ex) {
            log.warn("[indexing][job wrapper failed jobId={} err={}]", jobId, ex.getClass().getSimpleName());
        } finally {
            heartbeat.cancel(false);
            inFlight.decrementAndGet();
        }
    }

    @PreDestroy
    public void shutdown() {
        try {
            executor.shutdownNow();
        } catch (RuntimeException ignored) {
            // ignore shutdown race
        }
        try {
            heartbeatExecutor.shutdownNow();
        } catch (RuntimeException ignored) {
            // ignore shutdown race
        }
    }
}
