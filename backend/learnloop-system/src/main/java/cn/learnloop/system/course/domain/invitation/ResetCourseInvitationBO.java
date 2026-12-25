package cn.learnloop.system.course.domain.invitation;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 重置课程邀请码请求体（仅允许 validForSeconds 与必填 version，拒收未知字段）。
 */
@Data
public class ResetCourseInvitationBO {

    private Long validForSeconds;

    @NotNull(message = "版本号不能为空")
    @Min(value = 1, message = "版本号不合法")
    private Integer version;

    @lombok.Getter(lombok.AccessLevel.NONE)
    @lombok.Setter(lombok.AccessLevel.NONE)
    private boolean unknownFields;

    @JsonAnySetter
    public void rejectUnknown(String key, Object value) {
        this.unknownFields = true;
    }

    public boolean hasUnknownFields() {
        return unknownFields;
    }
}
