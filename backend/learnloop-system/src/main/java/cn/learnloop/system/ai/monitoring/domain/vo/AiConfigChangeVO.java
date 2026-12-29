package cn.learnloop.system.ai.monitoring.domain.vo;

import lombok.Data;

@Data
public class AiConfigChangeVO {

    private String eventId;
    private String eventType;
    private String result;
    private String modelType;
    private String configId;
    private String versionNo;
    private String occurredAt;
}
