package cn.learnloop.system.system.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 个人中心局部更新入参（PATCH /profile）。
 * <p>严格白名单：仅接受 {@code mobile} 与 {@code email}；区分“省略字段”与“显式 null 清空”；
 * 任何其他字段（如 {@code userId}、{@code realName}、{@code roles}、{@code remark}）均会被捕获并拒绝。</p>
 */
@Getter
public class UpdateProfileBO {

    private String mobile;
    private boolean mobilePresent;

    private String email;
    private boolean emailPresent;

    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("mobile")
    public void setMobile(String mobile) {
        this.mobile = mobile;
        this.mobilePresent = true;
    }

    @JsonSetter("email")
    public void setEmail(String email) {
        this.email = email;
        this.emailPresent = true;
    }

    @JsonAnySetter
    public void recordUnknownField(String name, Object value) {
        if (name != null) {
            this.unknownFields.add(name);
        }
    }
}
