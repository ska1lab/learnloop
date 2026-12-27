package cn.learnloop.system.ai.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 模型配置列表项。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiModelConfigSummaryVO {

    private String id;
    private String modelType;
    private String name;
    private String remark;
    private String activeVersionId;
    private Integer version;
    private String createTime;
    private String updateTime;
    private AiModelVersionVO activeVersion;
    private AiModelVersionVO draftVersion;
}
