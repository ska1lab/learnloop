package cn.learnloop.system.course.domain.task;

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
 * 局部编辑教学任务请求体（PATCH /api/web/courses/{courseId}/tasks/{taskId}）。
 * 省略字段保持不变，显式 null 清空可选字段，pointIds 传入数组时整组替换。
 */
@Getter
@JsonIgnoreProperties(ignoreUnknown = false)
public class UpdateCourseTaskBO {

    @NotNull(message = "version 不能为空")
    @Min(value = 1, message = "version 必须为正整数")
    private Integer version;

    private String title;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean titlePresent;

    private String taskType;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean taskTypePresent;

    private String instructions;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean instructionsPresent;

    private String learningObjective;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean learningObjectivePresent;

    private Integer estimatedMinutes;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean estimatedMinutesPresent;

    private String priority;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean priorityPresent;

    private String requirement;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean requirementPresent;

    private String completionMode;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean completionModePresent;

    private String dueAt;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean dueAtPresent;

    private List<String> pointIds;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean pointIdsPresent;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("version")
    public void setVersion(Integer version) {
        this.version = version;
    }

    @JsonSetter("title")
    public void setTitle(String title) {
        this.title = title;
        this.titlePresent = true;
    }

    @JsonSetter("taskType")
    public void setTaskType(String taskType) {
        this.taskType = taskType;
        this.taskTypePresent = true;
    }

    @JsonSetter("instructions")
    public void setInstructions(String instructions) {
        this.instructions = instructions;
        this.instructionsPresent = true;
    }

    @JsonSetter("learningObjective")
    public void setLearningObjective(String learningObjective) {
        this.learningObjective = learningObjective;
        this.learningObjectivePresent = true;
    }

    @JsonSetter("estimatedMinutes")
    public void setEstimatedMinutes(Integer estimatedMinutes) {
        this.estimatedMinutes = estimatedMinutes;
        this.estimatedMinutesPresent = true;
    }

    @JsonSetter("priority")
    public void setPriority(String priority) {
        this.priority = priority;
        this.priorityPresent = true;
    }

    @JsonSetter("requirement")
    public void setRequirement(String requirement) {
        this.requirement = requirement;
        this.requirementPresent = true;
    }

    @JsonSetter("completionMode")
    public void setCompletionMode(String completionMode) {
        this.completionMode = completionMode;
        this.completionModePresent = true;
    }

    @JsonSetter("dueAt")
    public void setDueAt(String dueAt) {
        this.dueAt = dueAt;
        this.dueAtPresent = true;
    }

    @JsonSetter("pointIds")
    public void setPointIds(List<String> pointIds) {
        this.pointIds = pointIds;
        this.pointIdsPresent = true;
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
        return titlePresent
                || taskTypePresent
                || instructionsPresent
                || learningObjectivePresent
                || estimatedMinutesPresent
                || priorityPresent
                || requirementPresent
                || completionModePresent
                || dueAtPresent
                || pointIdsPresent;
    }

    /**
     * 已发布任务冻结字段：活动类型、必做/选做要求、完成方式与关联知识点，即使传入相同值也拒绝。
     */
    public boolean hasFrozenFieldForPublished() {
        return taskTypePresent || requirementPresent || completionModePresent || pointIdsPresent;
    }
}
