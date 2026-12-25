package cn.learnloop.system.course.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 创建课程请求体（POST /api/web/courses）。
 * <p>严格拒绝白名单外字段（如 courseNo、status、ownerUserId、id、deleted）。
 * Jackson 3 默认关闭 {@code FAIL_ON_UNKNOWN_PROPERTIES}，因此同时使用 {@link JsonAnySetter} 显式捕获未知字段。</p>
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
public class CreateCourseBO {

    @NotBlank(message = "课程名称不能为空")
    @Size(max = 128, message = "课程名称不能超过 128 个字符")
    private String name;

    @NotBlank(message = "教学班名称不能为空")
    @Size(max = 128, message = "教学班名称不能超过 128 个字符")
    private String className;

    @NotNull(message = "学年不能为空")
    @Min(value = 2000, message = "学年必须在 2000 到 2100 之间")
    @Max(value = 2100, message = "学年必须在 2000 到 2100 之间")
    private Integer academicYear;

    /** FIRST / SECOND / SHORT */
    @NotBlank(message = "学期不能为空")
    private String term;

    @Size(max = 2000, message = "课程简介不能超过 2000 个字符")
    private String description;

    @Size(max = 2000, message = "课程目标不能超过 2000 个字符")
    private String objective;

    private String coverKey;

    private LocalDate startDate;

    private LocalDate endDate;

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
