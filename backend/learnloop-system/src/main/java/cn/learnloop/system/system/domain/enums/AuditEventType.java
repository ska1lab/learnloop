package cn.learnloop.system.system.domain.enums;

/**
 * M1 安全审计事件编码（对齐 docs/subsystems/auth-security.md）。
 */
public enum AuditEventType {
    LOGIN_SUCCESS,
    LOGIN_FAILURE,
    LOGIN_RATE_LIMITED,
    LOGOUT,
    SESSION_REVOKED,
    TOKEN_REUSE_DETECTED,
    USER_CREATED,
    USER_IMPORTED,
    USER_UPDATED,
    USERNAME_CHANGED,
    USER_ENABLED,
    USER_DISABLED,
    PASSWORD_CHANGED,
    PASSWORD_RESET,
    ROLE_GRANTED,
    ROLE_REVOKED,
    ACCESS_DENIED,
    MANAGEMENT_SCOPE_DENIED
}
