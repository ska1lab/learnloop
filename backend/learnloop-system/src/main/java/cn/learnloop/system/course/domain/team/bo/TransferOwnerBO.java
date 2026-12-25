package cn.learnloop.system.course.domain.team.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 正常转让课程负责人请求体（POST /api/web/courses/{courseId}/transfer）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
public class TransferOwnerBO {

    @NotBlank(message = "目标教师用户 ID 不能为空")
    @Pattern(regexp = "^[1-9][0-9]*$", message = "目标教师用户 ID 必须为正整数字符串")
    private String targetUserId;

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
