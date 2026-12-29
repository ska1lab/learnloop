package cn.learnloop.system.ai.monitoring.domain.vo;

import lombok.Data;

@Data
public class AiActiveModelVO {

    private String configId;
    private String name;
    private String modelType;
    private String provider;
    private String modelName;
    private Integer versionNo;
    private boolean credentialPresent;
    private String credentialMask;
    private String spaceId;
    private Integer dimensions;
}
