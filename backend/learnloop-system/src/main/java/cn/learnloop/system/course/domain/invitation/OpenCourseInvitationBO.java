package cn.learnloop.system.course.domain.invitation;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import lombok.Data;

/**
 * 开启课程邀请码请求体（仅允许 validForSeconds 与可选 version，拒收未知字段）。
 */
@Data
public class OpenCourseInvitationBO {

    private Long validForSeconds;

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
