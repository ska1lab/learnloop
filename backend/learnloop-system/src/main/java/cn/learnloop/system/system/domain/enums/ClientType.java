package cn.learnloop.system.system.domain.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 会话终端类型（与数据库 CHECK 约束和 Cookie 隔离规则一致）。
 */
@Getter
@AllArgsConstructor
public enum ClientType {

    WEB("Web", "ll_web_refresh", "/api/web/auth"),
    MOBILE("Mobile", "ll_mobile_refresh", "/api/mobile/auth");

    private final String code;
    private final String refreshCookieName;
    private final String refreshCookiePath;

    public boolean allowsUserType(String userType) {
        if (userType == null) {
            return false;
        }
        return switch (this) {
            case WEB -> UserType.ADMIN.getCode().equals(userType) || UserType.TEACHER.getCode().equals(userType);
            case MOBILE -> UserType.STUDENT.getCode().equals(userType);
        };
    }
}
