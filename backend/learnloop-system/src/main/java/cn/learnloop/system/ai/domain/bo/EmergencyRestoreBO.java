package cn.learnloop.system.ai.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.AccessLevel;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 全局模型能力恢复入参（POST /api/web/system/ai-models/emergency-restore）。
 */
@Getter
public class EmergencyRestoreBO {

    private Integer expectedGlobalVersion;
    private Boolean confirmed;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("expectedGlobalVersion")
    public void setExpectedGlobalVersion(Integer expectedGlobalVersion) {
        this.expectedGlobalVersion = expectedGlobalVersion;
    }

    @JsonSetter("confirmed")
    public void setConfirmed(Boolean confirmed) {
        this.confirmed = confirmed;
    }

    @JsonAnySetter
    public void captureUnknownField(String name, Object value) {
        if (name != null) {
            this.unknownFields.add(name);
        }
    }

    @JsonIgnore
    public boolean hasUnknownFields() {
        return !unknownFields.isEmpty();
    }
}
