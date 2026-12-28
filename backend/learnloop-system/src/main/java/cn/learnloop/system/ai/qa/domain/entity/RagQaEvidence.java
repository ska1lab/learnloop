package cn.learnloop.system.ai.qa.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class RagQaEvidence {

    private Long id;
    private Long turnId;
    private Long courseId;
    private Long conversationId;
    private Long materialId;
    private Long versionId;
    private Long chunkSetId;
    private Long chunkId;
    private Long spaceId;
    private String materialName;
    private Integer versionNo;
    private Integer chunkIndex;
    private Integer unitIndex;
    private String displayLocation;
    private String location;
    private String snippet;
    private Double similarity;
    private Integer evidenceRank;
    private Boolean cited;
    private LocalDateTime sourcePurgedAt;
    private LocalDateTime createTime;
}
