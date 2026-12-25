package cn.learnloop.system.course.domain.student;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 确认添加或恢复课程成员请求（POST /api/web/courses/{courseId}/members）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
public class CourseMemberAddBO {

    @NotBlank(message = "用户 ID 不能为空")
    @Pattern(regexp = "^[1-9]\\d{0,18}$", message = "用户 ID 格式不正确")
    private String userId;

    @NotBlank(message = "学号或工号不能为空")
    @Size(max = 64, message = "学号或工号不能超过 64 个字符")
    private String username;

    /** TEACHER / STUDENT */
    @NotBlank(message = "目标成员身份不能为空")
    private String memberRole;

    /** 恢复此前被教师移除的学生时必须显式传 true */
    private Boolean confirmRestore = Boolean.FALSE;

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
