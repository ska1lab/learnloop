package cn.learnloop.system.system.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 管理员启停账号入参（PUT /api/web/system/users/{id}/status）。
 * <p>严格白名单：仅允许 {@code status} 字段，拒绝任何未知或受限字段。</p>
 */
@Getter
public class UpdateUserStatusBO {

    private String status;
    private boolean statusPresent;

    @JsonIgnore
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("status")
    public void setStatus(String status) {
        this.status = status;
        this.statusPresent = true;
    }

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
