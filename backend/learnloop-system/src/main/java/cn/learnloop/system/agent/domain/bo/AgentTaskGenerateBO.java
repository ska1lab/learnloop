package cn.learnloop.system.agent.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 教师按知识点生成任务草案请求体（POST /api/web/courses/{courseId}/agent/task-generations）。
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = false)
public class AgentTaskGenerateBO {

    @NotBlank(message = "pointId 不能为空")
    private String pointId;

    @NotBlank(message = "请输入任务要求")
    @Size(max = 2000, message = "任务要求不能超过 2000 个字符")
    private String requirement;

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
