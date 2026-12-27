package cn.learnloop.system.ai.material.service;

import java.util.List;

/**
 * 资料永久清理事件（E03 清理原件与元数据后在同一事务通知 E06/E07 清理切片、向量与引用副本）。
 */
public record MaterialPurgeEvent(
        Long courseId,
        Long materialId,
        List<Long> versionIds,
        Long currentVersionId,
        String materialName
) {
}
