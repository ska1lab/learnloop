package cn.learnloop.system.ai.domain.bo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.Getter;

/**
 * 新建模型配置版本草稿入参（POST /api/web/system/ai-models/{id}/versions）。
 */
@Getter
@JsonIgnoreProperties(ignoreUnknown = false)
public class CreateAiModelConfigVersionBO extends AiModelVersionFieldsBO {

    private Integer expectedConfigVersion;

    @JsonSetter("expectedConfigVersion")
    public void setExpectedConfigVersion(Integer expectedConfigVersion) {
        this.expectedConfigVersion = expectedConfigVersion;
    }
}
