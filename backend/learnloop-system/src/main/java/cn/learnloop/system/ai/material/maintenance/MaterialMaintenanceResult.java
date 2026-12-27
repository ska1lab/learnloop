package cn.learnloop.system.ai.material.maintenance;

/**
 * 课程资料维护任务单次执行结果（仅记录计数，不包含文件名、路径或正文）。
 */
public record MaterialMaintenanceResult(
        int purgeRequestsMarked,
        int filesPurged,
        int materialsPurged,
        int purgeFailures,
        int idempotencyDeleted,
        int accessLogsDeleted,
        int orphanFilesDeleted,
        int stagingFilesDeleted) {

    public static MaterialMaintenanceResult empty() {
        return new MaterialMaintenanceResult(0, 0, 0, 0, 0, 0, 0, 0);
    }
}
