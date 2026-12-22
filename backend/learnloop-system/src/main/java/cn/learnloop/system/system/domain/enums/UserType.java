package cn.learnloop.system.system.domain.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 业务身份（创建后固定，见 GLOSSARY.md 与 ADR-0001）。
 */
@Getter
@AllArgsConstructor
public enum UserType {

    STUDENT("student"),
    TEACHER("teacher"),
    ADMIN("admin");

    private final String code;

    public static UserType fromCode(String code) {
        if (code == null) {
            return null;
        }
        for (UserType value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        return null;
    }
}
