package cn.learnloop.system.ai.material.domain.vo;

import java.util.List;

/**
 * Mobile H5 学生资料详情（仅当前可开放版本与正常知识点，不暴露教师侧版本历史/隐藏检测细节）。
 */
public record MobileMaterialDetailVO(
        String id,
        String name,
        String description,
        String category,
        Integer version,
        String currentVersionId,
        Integer versionNo,
        String originalFileName,
        String fileFormat,
        Long sizeBytes,
        String updateTime,
        List<MaterialKnowledgePointVO> knowledgePoints
) {
}
