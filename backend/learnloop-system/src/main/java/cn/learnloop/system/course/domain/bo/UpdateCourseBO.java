package cn.learnloop.system.course.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Getter;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 局部编辑课程请求体（PATCH /api/web/courses/{courseId}）。
 * <p>严格拒绝白名单外字段（如 courseNo、status、ownerUserId、id、deleted），
 * 并通过 {@code *Present} 区分“省略字段（保持原值）”与“显式 null（仅允许清空可选字段）”。
 * Jackson 3 默认关闭 {@code FAIL_ON_UNKNOWN_PROPERTIES}，因此同时使用 {@link JsonAnySetter} 显式捕获未知字段。</p>
 */
@Getter
@JsonIgnoreProperties(ignoreUnknown = false)
public class UpdateCourseBO {

    @NotNull(message = "version 不能为空")
    @Min(value = 1, message = "version 必须为正整数")
    private Integer version;

    private String name;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean namePresent;

    private String className;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean classNamePresent;

    private Integer academicYear;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean academicYearPresent;

    private String term;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean termPresent;

    private String description;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean descriptionPresent;

    private String objective;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean objectivePresent;

    private String coverKey;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean coverKeyPresent;

    private LocalDate startDate;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean startDatePresent;

    private LocalDate endDate;
    @Getter(onMethod_ = @JsonIgnore)
    private boolean endDatePresent;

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

    @JsonSetter("className")
    public void setClassName(String className) {
        this.className = className;
        this.classNamePresent = true;
    }

    @JsonSetter("academicYear")
    public void setAcademicYear(Integer academicYear) {
        this.academicYear = academicYear;
        this.academicYearPresent = true;
    }

    @JsonSetter("term")
    public void setTerm(String term) {
        this.term = term;
        this.termPresent = true;
    }

    @JsonSetter("description")
    public void setDescription(String description) {
        this.description = description;
        this.descriptionPresent = true;
    }

    @JsonSetter("objective")
    public void setObjective(String objective) {
        this.objective = objective;
        this.objectivePresent = true;
    }

    @JsonSetter("coverKey")
    public void setCoverKey(String coverKey) {
        this.coverKey = coverKey;
        this.coverKeyPresent = true;
    }

    @JsonSetter("startDate")
    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
        this.startDatePresent = true;
    }

    @JsonSetter("endDate")
    public void setEndDate(LocalDate endDate) {
        this.endDate = endDate;
        this.endDatePresent = true;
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
                || classNamePresent
                || academicYearPresent
                || termPresent
                || descriptionPresent
                || objectivePresent
                || coverKeyPresent
                || startDatePresent
                || endDatePresent;
    }
}
