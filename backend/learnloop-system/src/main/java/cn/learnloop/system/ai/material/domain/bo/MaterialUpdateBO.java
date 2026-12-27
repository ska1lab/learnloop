package cn.learnloop.system.ai.material.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 局部编辑资料元数据/可见性/知识点关联请求体（PATCH /api/web/courses/{courseId}/materials/{materialId}）。
 * <p>仅允许 expectedVersion / name / description / category / visibility / knowledgePointIds。</p>
 */
@Getter
@JsonIgnoreProperties(ignoreUnknown = false)
public class MaterialUpdateBO {

    @NotNull(message = "expectedVersion 不能为空")
    @Min(value = 1, message = "expectedVersion 必须为正整数")
    private Integer expectedVersion;

    private String name;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean namePresent;

    private String description;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean descriptionPresent;

    private String category;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean categoryPresent;

    private String visibility;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean visibilityPresent;

    private List<Long> knowledgePointIds;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean knowledgePointIdsPresent;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("expectedVersion")
    public void setExpectedVersion(Integer expectedVersion) {
        this.expectedVersion = expectedVersion;
    }

    @JsonSetter("name")
    public void setName(String name) {
        this.name = name;
        this.namePresent = true;
    }

    @JsonSetter("description")
    public void setDescription(String description) {
        this.description = description;
        this.descriptionPresent = true;
    }

    @JsonSetter("category")
    public void setCategory(String category) {
        this.category = category;
        this.categoryPresent = true;
    }

    @JsonSetter("visibility")
    public void setVisibility(String visibility) {
        this.visibility = visibility;
        this.visibilityPresent = true;
    }

    @JsonSetter("knowledgePointIds")
    public void setKnowledgePointIds(List<Long> knowledgePointIds) {
        this.knowledgePointIds = knowledgePointIds;
        this.knowledgePointIdsPresent = true;
    }

    @JsonAnySetter
    public void captureUnknownField(String name, Object value) {
        if (name != null) {
            this.unknownFields.add(name);
        }
    }

    public boolean hasUnknownFields() {
        return !unknownFields.isEmpty();
    }

    public boolean hasAnyMutableField() {
        return namePresent || descriptionPresent || categoryPresent || visibilityPresent || knowledgePointIdsPresent;
    }
}
