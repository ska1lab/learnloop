package cn.learnloop.system.ai.material.domain.vo;

/**
 * Web 教师资料列表项。
 */
public record MaterialListItemVO(
        String id,
        String name,
        String description,
        String category,
        String visibility,
        Integer version,
        boolean deleted,
        String deletedAt,
        String updateTime,
        MaterialVersionSummaryVO currentVersion
) {
}
