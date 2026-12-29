package cn.learnloop.system.course.domain.task;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 教师修正已发布评价请求体（乐观锁 version）。
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = false)
public class CourseTaskEvaluationCorrectBO {

    @NotNull(message = "version 不能为空")
    @Min(value = 1, message = "version 必须为正整数")
    private Integer version;

    private Integer score;

    private String feedback;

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
