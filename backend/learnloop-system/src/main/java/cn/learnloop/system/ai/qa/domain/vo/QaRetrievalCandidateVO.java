package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

@Data
public class QaRetrievalCandidateVO {

    private Integer rank;
    private String materialId;
    private String materialName;
    private String versionId;
    private Integer versionNo;
    private Integer chunkIndex;
    private Integer unitIndex;
    private String displayLocation;
    private Object location;
    private String content;
    private Double score;
    private Double threshold;
    private Boolean aboveThreshold;
    private Boolean selected;
    private String selectionReason;
}
