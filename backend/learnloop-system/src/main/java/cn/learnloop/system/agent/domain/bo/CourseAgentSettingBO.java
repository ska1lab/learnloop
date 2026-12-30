package cn.learnloop.system.agent.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record CourseAgentSettingBO(@NotNull Boolean enabled,
                                   @NotNull @Min(0) Integer version) {
    @JsonAnySetter
    public void unknown(String key, Object value) {
        throw new IllegalArgumentException("未知字段");
    }
}
