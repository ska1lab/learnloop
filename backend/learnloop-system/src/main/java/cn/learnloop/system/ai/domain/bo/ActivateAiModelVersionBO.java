package cn.learnloop.system.ai.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.AccessLevel;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 启用模型版本入参（POST /api/web/system/ai-models/{id}/versions/{versionNo}/activate）。
 */
@Getter
public class ActivateAiModelVersionBO {

    private Integer expectedConfigVersion;
    private Boolean confirmed;
    private Boolean confirmSpaceChange;

    @Getter(AccessLevel.NONE)
    private boolean confirmSpaceChangePresent;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("expectedConfigVersion")
    public void setExpectedConfigVersion(Integer expectedConfigVersion) {
        this.expectedConfigVersion = expectedConfigVersion;
    }

    @JsonSetter("confirmed")
    public void setConfirmed(Boolean confirmed) {
        this.confirmed = confirmed;
    }

    @JsonSetter("confirmSpaceChange")
    public void setConfirmSpaceChange(Boolean confirmSpaceChange) {
        this.confirmSpaceChange = confirmSpaceChange;
        this.confirmSpaceChangePresent = true;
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

    public boolean confirmSpaceChangePresent() {
        return confirmSpaceChangePresent;
    }
}
