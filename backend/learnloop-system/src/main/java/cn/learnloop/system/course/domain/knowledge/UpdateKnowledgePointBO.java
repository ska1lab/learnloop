package cn.learnloop.system.course.domain.knowledge;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 局部编辑节点属性请求体（PATCH /api/web/courses/{courseId}/knowledge-points/{pointId}）。
 * <p>严格拒绝 nodeType / parentId / status / sortOrder / courseId / id / deleted 等白名单外字段。</p>
 */
@Getter
@JsonIgnoreProperties(ignoreUnknown = false)
public class UpdateKnowledgePointBO {

    @NotNull(message = "version 不能为空")
    @Min(value = 1, message = "version 必须为正整数")
    private Integer version;

    private String name;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean namePresent;

    private String description;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean descriptionPresent;

    private String learningObjective;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean learningObjectivePresent;

    private String difficulty;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean difficultyPresent;

    private Integer estimatedMinutes;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean estimatedMinutesPresent;

    private Boolean isKeyPoint;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean isKeyPointPresent;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("version")
    public void setVersion(Integer version) {
        this.version = version;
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

    @JsonSetter("learningObjective")
    public void setLearningObjective(String learningObjective) {
        this.learningObjective = learningObjective;
        this.learningObjectivePresent = true;
    }

    @JsonSetter("difficulty")
    public void setDifficulty(String difficulty) {
        this.difficulty = difficulty;
        this.difficultyPresent = true;
    }

    @JsonSetter("estimatedMinutes")
    public void setEstimatedMinutes(Integer estimatedMinutes) {
        this.estimatedMinutes = estimatedMinutes;
        this.estimatedMinutesPresent = true;
    }

    @JsonSetter("isKeyPoint")
    public void setIsKeyPoint(Boolean isKeyPoint) {
        this.isKeyPoint = isKeyPoint;
        this.isKeyPointPresent = true;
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
        return namePresent
                || descriptionPresent
                || learningObjectivePresent
                || difficultyPresent
                || estimatedMinutesPresent
                || isKeyPointPresent;
    }
}
