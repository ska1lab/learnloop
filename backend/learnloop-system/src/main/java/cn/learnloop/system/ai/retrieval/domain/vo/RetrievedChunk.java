package cn.learnloop.system.ai.retrieval.domain.vo;

import lombok.Data;

/**
 * 受控检索命中的切片候选（仅授权范围、当前版本与活动向量空间）。
 */
@Data
public class RetrievedChunk {

    private Long chunkId;
    private Long courseId;
    private Long materialId;
    private Long versionId;
    private Long chunkSetId;
    private Long spaceId;
    private Long materialKnowledgePointId;
    private String materialName;
    private Integer versionNo;
    private Integer chunkIndex;
    private Integer unitIndex;
    private String displayLocation;
    /** JSONB 文本：原始定位结构。 */
    private String location;
    private String content;
    private Double similarity;
}
