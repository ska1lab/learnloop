package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

@Data
public class QaCitationDetailVO {

    private String id;
    private Integer number;
    private String materialId;
    private String materialName;
    private String versionId;
    private Integer versionNo;
    private String displayLocation;
    private Object location;
    private String snippet;
    private Boolean currentVersion;
    private Boolean oldVersion;
    private String expand;
    private QaChunkExcerptVO previous;
    private QaChunkExcerptVO next;
}
