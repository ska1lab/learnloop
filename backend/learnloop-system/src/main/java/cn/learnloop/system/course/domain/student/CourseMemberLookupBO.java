package cn.learnloop.system.course.domain.student;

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
 * 课程成员精确匹配请求（POST /api/web/courses/{courseId}/members/lookup）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
public class CourseMemberLookupBO {

    @NotBlank(message = "学号或工号不能为空")
    @Size(max = 64, message = "学号或工号不能超过 64 个字符")
    private String username;

    /** TEACHER / STUDENT */
    @NotBlank(message = "目标成员身份不能为空")
    private String memberRole;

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
