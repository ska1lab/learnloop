package cn.learnloop.system.system.domain.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 平台账号状态（与数据库 CHECK 约束一致）。
 */
@Getter
@AllArgsConstructor
public enum UserStatus {

    ENABLED("ENABLED"),
    DISABLED("DISABLED");

    private final String code;

    public static UserStatus fromCode(String code) {
        if (code == null) {
            return null;
        }
        for (UserStatus value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        return null;
    }
}
