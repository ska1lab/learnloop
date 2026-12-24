package cn.learnloop.system.system.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 个人中心主动修改密码入参（POST /profile/change-password）。
 * <p>严格白名单：仅接受 {@code oldPassword} 与 {@code newPassword}；
 * 任何其他字段（如 {@code userId}、{@code roles}）均会被捕获并拒绝。</p>
 */
@Getter
@Setter
public class ChangePasswordBO {

    private String oldPassword;
    private String newPassword;

    @JsonIgnore
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonAnySetter
    public void captureUnknownField(String name, Object value) {
        if (name != null) {
            unknownFields.add(name);
        }
    }

    @Override
    public String toString() {
        return "ChangePasswordBO{oldPassword='[PROTECTED]', newPassword='[PROTECTED]'}";
    }
}
