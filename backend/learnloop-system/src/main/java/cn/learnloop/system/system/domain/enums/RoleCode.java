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
}
