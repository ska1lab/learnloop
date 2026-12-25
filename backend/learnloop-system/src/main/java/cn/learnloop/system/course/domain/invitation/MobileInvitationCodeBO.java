package cn.learnloop.system.course.domain.invitation;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Mobile 学生预览或加入课程邀请码请求体（仅允许 code 字段）。
 */
@Data
public class MobileInvitationCodeBO {

    @NotBlank(message = "请输入邀请码")
    @lombok.ToString.Exclude
    private String code;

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
