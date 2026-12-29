package cn.learnloop.system.agent.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 生成单份作业反馈草案请求体。
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = false)
public class AgentFeedbackGenerateBO {

    @NotBlank(message = "taskId 不能为空")
    private String taskId;

    @NotBlank(message = "submissionId 不能为空")
    private String submissionId;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonAnySetter
    public void captureUnknownField(String name, Object value) {
        if (name != null) {
            this.unknownFields.add(name);
        }
    }

    public boolean hasUnknownFields() {
        return !unknownFields.isEmpty();
    }
}
