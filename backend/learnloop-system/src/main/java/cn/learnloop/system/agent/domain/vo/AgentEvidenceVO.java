package cn.learnloop.system.agent.domain.vo;

import lombok.Data;

/**
 * 草案证据原文出处。
 */
@Data
public class AgentEvidenceVO {

    private Integer rank;

    private String materialId;

    private String materialName;

    private String versionId;

    private Integer versionNo;

    private String chunkId;

    private String displayLocation;

    private Object location;

    private String snippet;

    private Boolean cited;
}
