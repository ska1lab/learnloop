package cn.learnloop.system.ai.monitoring.maintenance;

public record AiGovernanceMaintenanceResult(
        int invocationLogsDeleted,
        int terminalIndexJobsDeleted,
        int expiredIdempotencyDeleted
) {
}
