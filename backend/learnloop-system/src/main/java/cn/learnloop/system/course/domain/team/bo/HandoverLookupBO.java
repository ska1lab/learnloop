package cn.learnloop.system.course.domain.team.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 异常交接精确工号匹配接管教师请求体（POST /api/web/system/course-handovers/{courseId}/lookup）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
public class HandoverLookupBO {

    @NotBlank(message = "工号不能为空")
    @Size(max = 64, message = "工号长度不能超过 64 个字符")
    private String username;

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
