package cn.learnloop.system.ai.monitoring.domain.vo;

import lombok.Data;

@Data
public class AiIndexQueueStatsVO {

    private long pendingCount;
    private long blockedCount;
    private long runningCount;
    private long retryWaitCount;
    private long failedCount;
    private long todaySucceededCount;
}
