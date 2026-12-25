package cn.learnloop.system.course.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 课程生命周期状态变更版本参数（open / archive / restore）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
public class CourseVersionBO {

    @NotNull(message = "version 不能为空")
    @Min(value = 1, message = "version 必须为正整数")
    private Integer version;

    @Getter(AccessLevel.NONE)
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
