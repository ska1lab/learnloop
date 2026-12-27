package cn.learnloop.system.ai.material.domain.vo;

import java.util.List;

/**
 * Web 教师资料详情：元数据、版本列表、隐藏内容状态与知识点关联。
 */
public record MaterialDetailVO(
        String id,
        String name,
        String description,
        String category,
        String visibility,
        Integer version,
        boolean deleted,
        String deletedAt,
        String purgedAt,
        String createTime,
        String updateTime,
        String currentVersionId,
        List<MaterialVersionVO> versions,
        List<MaterialKnowledgePointVO> knowledgePoints
) {
}
