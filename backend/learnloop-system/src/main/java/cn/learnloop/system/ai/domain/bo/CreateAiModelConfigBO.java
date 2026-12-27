package cn.learnloop.system.ai.domain.bo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.Getter;

/**
 * 新建模型配置入参（POST /api/web/system/ai-models）。
 */
@Getter
@JsonIgnoreProperties(ignoreUnknown = false)
public class CreateAiModelConfigBO extends AiModelVersionFieldsBO {

    private String modelType;
    private String name;
    private String remark;

    @JsonSetter("modelType")
    public void setModelType(String modelType) {
        this.modelType = modelType;
    }

    @JsonSetter("name")
    public void setName(String name) {
        this.name = name;
    }

    @JsonSetter("remark")
    public void setRemark(String remark) {
        this.remark = remark;
    }
}
