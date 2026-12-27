package cn.learnloop.system.ai.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.AccessLevel;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 修改模型配置元信息入参（PATCH /api/web/system/ai-models/{id}，仅 name/remark）。
 */
@Getter
public class UpdateAiModelConfigMetaBO {

    private Integer expectedConfigVersion;
    private String name;
    private String remark;

    @Getter(AccessLevel.NONE)
    private boolean namePresent;
    @Getter(AccessLevel.NONE)
    private boolean remarkPresent;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("expectedConfigVersion")
    public void setExpectedConfigVersion(Integer expectedConfigVersion) {
        this.expectedConfigVersion = expectedConfigVersion;
    }

    @JsonSetter("name")
    public void setName(String name) {
        this.name = name;
        this.namePresent = true;
    }

    @JsonSetter("remark")
    public void setRemark(String remark) {
        this.remark = remark;
        this.remarkPresent = true;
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

    public boolean namePresent() {
        return namePresent;
    }

    public boolean remarkPresent() {
        return remarkPresent;
    }
}
