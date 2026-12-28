package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

@Data
public class QaCitationVO {

    private String id;
    private Integer number;
    private Boolean masked;
    private String materialId;
    private String materialName;
    private String versionId;
    private Integer versionNo;
    private String displayLocation;
    private Object location;
    private String snippet;
}
