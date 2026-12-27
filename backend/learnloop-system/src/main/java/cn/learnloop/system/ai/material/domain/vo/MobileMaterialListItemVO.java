package cn.learnloop.system.ai.material.domain.vo;

/**
 * Mobile H5 学生资料列表项（仅未删除、全课可见、当前版本可开放给学生的资料）。
 */
public record MobileMaterialListItemVO(
        String id,
        String name,
        String description,
        String category,
        String currentVersionId,
        Integer versionNo,
        String originalFileName,
        String fileFormat,
        Long sizeBytes,
        String updateTime
) {
}
