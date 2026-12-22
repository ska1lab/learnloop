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
}
