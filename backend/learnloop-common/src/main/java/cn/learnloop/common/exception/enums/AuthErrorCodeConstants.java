package cn.learnloop.common.exception.enums;

import cn.learnloop.common.exception.ErrorCode;

/**
 * M1 认证与用户管理六位业务错误码（严格对齐 docs/subsystems/auth-api.md）。
 */
public interface AuthErrorCodeConstants {

    ErrorCode ACCESS_TOKEN_EXPIRED = new ErrorCode(100001, "访问令牌已过期");
    ErrorCode ACCESS_TOKEN_INVALID = new ErrorCode(100002, "访问令牌无效");
    ErrorCode SESSION_REVOKED = new ErrorCode(100003, "会话已撤销");
    ErrorCode REFRESH_TOKEN_INVALID = new ErrorCode(100004, "刷新令牌失效");
    ErrorCode PASSWORD_CHANGE_TOKEN_INVALID = new ErrorCode(100005, "受限凭据失效");
    ErrorCode INVALID_CREDENTIALS = new ErrorCode(100010, "账号或密码错误");
    ErrorCode PASSWORD_CHANGE_REQUIRED = new ErrorCode(100011, "首次登录或密码已重置，请先修改密码");
    ErrorCode PASSWORD_POLICY_VIOLATION = new ErrorCode(100012, "新密码不符合安全要求");

    ErrorCode USERNAME_EXISTS = new ErrorCode(101001, "登录名已存在");
    ErrorCode OLD_PASSWORD_WRONG = new ErrorCode(101002, "原密码错误");
}
