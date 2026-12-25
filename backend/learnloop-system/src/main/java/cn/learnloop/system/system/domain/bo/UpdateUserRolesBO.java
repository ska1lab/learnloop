package cn.learnloop.system.system.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 管理员分配用户角色入参（PUT /api/web/system/users/{id}/roles）。
 * <p>严格白名单：仅允许提交完整 {@code roles} 集合，拒绝任何未知或受限字段。</p>
 */
@Getter
public class UpdateUserRolesBO {

    private List<String> roles;
    private boolean rolesPresent;

    @JsonIgnore
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("roles")
    public void setRoles(List<String> roles) {
        this.roles = roles;
        this.rolesPresent = true;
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
