package cn.learnloop.system.ai.qa.service;

import cn.learnloop.system.ai.qa.config.QaProperties;
import cn.learnloop.system.ai.qa.domain.entity.RagQaTurn;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 问答异步执行调度器：有界守护工作池按全局并发上限认领持久化轮次，
 * 支持配置停用后由测试/运维同步驱动执行，启动时恢复中断轮次。
 */
@Slf4j
@Component
@EnableScheduling
public class QaTurnWorker {

    private final QaTurnClaimService claimService;
    private final QaTurnRunner runner;
    private final QaProperties properties;
    private final String leaseOwner;
    private final ThreadPoolExecutor executor;
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger threadSequence = new AtomicInteger();
    private final AtomicReference<Boolean> ticking = new AtomicReference<>(false);

    public QaTurnWorker(QaTurnClaimService claimService, QaTurnRunner runner, QaProperties properties) {
        this.claimService = claimService;
        this.runner = runner;
        this.properties = properties;
        this.leaseOwner = "qa-worker-" + UUID.randomUUID().toString().substring(0, 8);
        int poolSize = Math.max(1, Math.max(properties.getGlobalConcurrency(), properties.getWorkerPool()));
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "qa-turn-worker-" + threadSequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        this.executor = new ThreadPoolExecutor(poolSize, poolSize, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(Math.max(1, poolSize)), factory, new ThreadPoolExecutor.AbortPolicy());
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            claimService.recoverAfterRestart();
        } catch (RuntimeException ex) {
            log.warn("[qa][recover interrupted turns failed err={}]", ex.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelayString = "#{@qaProperties.pollInterval.toMillis()}")
    public void tick() {
        if (!properties.isEnabled()) {
            return;
        }
        if (!ticking.compareAndSet(false, true)) {
            return;
        }
        try {
            claimService.expireOverdue();
            List<RagQaTurn> claimed = claimService.claimAvailable(leaseOwner, properties.getGlobalConcurrency());
            for (RagQaTurn turn : claimed) {
                submit(turn);
            }
        } catch (RuntimeException ex) {
            log.warn("[qa][worker tick failed err={}]", ex.getClass().getSimpleName());
        } finally {
            ticking.set(false);
        }
    }

    /**
     * 测试/运维同步驱动：按队列顺序认领并内联执行，返回本轮处理数量。
     */
    public int runPendingInline(int maxTurns) {
        int limit = Math.max(0, maxTurns);
        int processed = 0;
        for (int i = 0; i < limit; i++) {
            List<RagQaTurn> claimed = claimService.claimAvailable("qa-inline", 1);
            if (claimed.isEmpty()) {
                break;
            }
            runner.run(claimed.get(0));
            processed++;
        }
        return processed;
    }

    private void submit(RagQaTurn turn) {
        inFlight.incrementAndGet();
        try {
            executor.execute(() -> {
                try {
                    runner.run(turn);
                } finally {
                    inFlight.decrementAndGet();
                }
            });
        } catch (RejectedExecutionException ex) {
            inFlight.decrementAndGet();
            claimService.releaseClaim(turn.getId());
            log.warn("[qa][worker pool rejected turnId={}]", turn.getId());
        }
    }

    @PreDestroy
    public void shutdown() {
        try {
            executor.shutdownNow();
        } catch (RuntimeException ignored) {
            // ignore shutdown race
        }
    }
}
