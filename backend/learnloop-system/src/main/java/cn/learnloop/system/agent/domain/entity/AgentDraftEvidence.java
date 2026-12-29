package cn.learnloop.system.agent.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 草案证据快照：保存实际发送给模型的全部证据及引用标记。
 */
@Data
public class AgentDraftEvidence {

    private Long id;

    private Long draftId;

    private Long courseId;

    private Integer evidenceRank;

    private Long materialId;

    private Long versionId;

    private Integer materialVersionNo;

    private String materialName;

    private Integer versionNo;

    private Long chunkSetId;

    private Long chunkId;

    private String displayLocation;

    private String location;

    private String snippet;

    private Double similarity;

    private Boolean cited;

    private LocalDateTime createTime;
}
