package cn.learnloop.system.course.service.analytics;

/**
 * 导出成功结果：控制器仅在服务返回本结果后设置 XLSX 响应头并写出字节。
 */
public record AnalyticsExportResult(byte[] bytes,
                                    String fileName,
                                    String source,
                                    String snapshotId,
                                    Integer sequenceNo,
                                    int overviewRowCount,
                                    int studentRowCount,
                                    int taskRowCount,
                                    int knowledgeRowCount) {
}
