package cn.learnloop.system.system.domain.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * M1 预置系统角色编码。
 */
@Getter
@AllArgsConstructor
public enum RoleCode {

    STUDENT("student"),
    TEACHER("teacher"),
    ADMIN("admin");

    private final String code;

    public static RoleCode fromCode(String code) {
        if (code == null) {
            return null;
        }
        for (RoleCode value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        return null;
    }
}
