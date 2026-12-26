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
 * 学生标记/撤销任务完成请求体（PUT /api/mobile/courses/{courseId}/tasks/{taskId}/completion）。
 * <p>仅接受 {@code completed} 与 {@code progressVersion}，拒绝缺失、未知字段与非法版本。</p>
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = false)
public class MobileTaskCompletionBO {

    @NotNull(message = "completed 不能为空")
    private Boolean completed;

    @NotNull(message = "progressVersion 不能为空")
    @Min(value = 1, message = "progressVersion 必须为正整数")
    private Integer progressVersion;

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
